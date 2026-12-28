package com.healthsync.samsung

import android.util.Log
import com.healthsync.data.model.ExerciseData
import com.healthsync.data.model.ExerciseType
import com.healthsync.data.model.TrackPoint
import com.samsung.android.sdk.health.data.HealthDataStore
import com.samsung.android.sdk.health.data.data.ChangeType
import com.samsung.android.sdk.health.data.data.HealthDataPoint
import com.samsung.android.sdk.health.data.data.entries.ExerciseLocation
import com.samsung.android.sdk.health.data.data.entries.ExerciseLog
import com.samsung.android.sdk.health.data.data.entries.ExerciseSession
import com.samsung.android.sdk.health.data.request.DataType
import com.samsung.android.sdk.health.data.request.DataTypes
import com.samsung.android.sdk.health.data.request.InstantTimeFilter
import com.samsung.android.sdk.health.data.request.LocalTimeFilter
import com.samsung.android.sdk.health.data.request.Ordering
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * Repository for reading exercise data from Samsung Health
 * 
 * Samsung Health Data SDK Reference:
 * https://developer.samsung.com/health/data/guide/introduction.html
 */
@Singleton
class SamsungHealthRepository @Inject constructor(
    private val connectionManager: SamsungHealthConnectionManager
) {
    private val tag = "SamsungHealthRepository"

    /**
     * Read exercises from Samsung Health within the specified time range
     */
    suspend fun readExercises(
        startTime: LocalDateTime,
        endTime: LocalDateTime
    ): Result<List<ExerciseData>> {
        return try {
            val dataStore = connectionManager.requireDataStore()
            val exercises = readExercisesFromStore(dataStore, startTime, endTime)
            Log.i(tag, "Read ${exercises.size} exercises from Samsung Health")
            Result.success(exercises)
        } catch (e: Exception) {
            Log.e(tag, "Failed to read exercises", e)
            Result.failure(SamsungHealthException("Failed to read exercises: ${e.message}", e))
        }
    }
    
    private suspend fun readExercisesFromStore(
        dataStore: HealthDataStore,
        startTime: LocalDateTime,
        endTime: LocalDateTime
    ): List<ExerciseData> {
        val exercises = mutableListOf<ExerciseData>()
        forEachPage(dataStore, startTime, endTime) { page ->
            exercises += page.flatMap { toExercises(it, withTrack = true) }
        }
        return exercises
    }

    /**
     * Read exercises newest first, without their tracks, and hand over each page as it arrives
     */
    suspend fun readExerciseList(
        startTime: LocalDateTime,
        endTime: LocalDateTime,
        onPage: suspend (List<ExerciseData>) -> Unit
    ) {
        forEachPage(connectionManager.requireDataStore(), startTime, endTime) { page ->
            onPage(page.flatMap { toExercises(it, withTrack = false) })
        }
    }

    /**
     * Read only the exercises added or edited since [since], without their tracks
     */
    suspend fun readChangedExercises(since: Instant): List<ExerciseData> {
        val dataStore = connectionManager.requireDataStore()
        val exercises = mutableListOf<ExerciseData>()
        var pageToken: String? = null
        do {
            val builder = DataTypes.EXERCISE.changedDataRequestBuilder
                .setChangeTimeFilter(InstantTimeFilter.since(since))
                .setPageSize(PAGE_SIZE)
            pageToken?.let { builder.setPageToken(it) }

            val response = dataStore.readChanges(builder.build())
            response.dataList.filter { it.changeType == ChangeType.UPSERT }.forEach { change ->
                exercises += toExercises(change.upsertDataPoint, withTrack = false)
            }
            pageToken = response.pageToken
        } while (!pageToken.isNullOrEmpty())
        return exercises
    }

    private suspend fun forEachPage(
        dataStore: HealthDataStore,
        startTime: LocalDateTime,
        endTime: LocalDateTime,
        onPage: suspend (List<HealthDataPoint>) -> Unit
    ) {
        var pageToken: String? = null
        do {
            val builder = DataTypes.EXERCISE.readDataRequestBuilder
                .setLocalTimeFilter(LocalTimeFilter.of(startTime, endTime))
                .setOrdering(Ordering.DESC)
                .setPageSize(PAGE_SIZE)
            pageToken?.let { builder.setPageToken(it) }

            val response = dataStore.readData(builder.build())
            onPage(response.dataList)
            pageToken = response.pageToken
        } while (!pageToken.isNullOrEmpty())
    }

    /**
     * Generate a unique ID for the exercise based on timestamp and type
     */
    private fun generateExerciseId(startTime: Instant, exerciseType: Int): String {
        return "samsung_${startTime.toEpochMilli()}_$exerciseType"
    }

    /**
     * Generate a human-readable name for the exercise
     */
    private fun generateExerciseName(type: ExerciseType, startTime: Instant): String {
        val localDateTime = LocalDateTime.ofInstant(startTime, ZoneId.systemDefault())
        val timeStr = String.format(
            "%02d:%02d",
            localDateTime.hour,
            localDateTime.minute
        )
        return "${type.displayName} $timeStr"
    }

    private fun toExercises(dataPoint: HealthDataPoint, withTrack: Boolean): List<ExerciseData> {
        val predefinedType = dataPoint.getValue(DataType.ExerciseType.EXERCISE_TYPE)
        val sessions = dataPoint.getValue(DataType.ExerciseType.SESSIONS) ?: emptyList()
        val customTitle = dataPoint.getValueOrDefault(DataType.ExerciseType.CUSTOM_TITLE, "")
        val mappedType = mapExerciseType(predefinedType)

        return sessions.map { session ->
            val id = generateExerciseId(session.startTime, (predefinedType ?: DataType.ExerciseType.PredefinedExerciseType.OTHER).ordinal)
            val name = customTitle.takeIf { it.isNotBlank() } ?: generateExerciseName(mappedType, session.startTime)

            ExerciseData(
                id = id,
                type = mappedType,
                name = name,
                startTime = session.startTime,
                endTime = session.endTime,
                duration = session.duration,
                distance = session.distance,
                calories = session.calories,
                avgHeartRate = session.meanHeartRate?.roundToInt(),
                maxHeartRate = session.maxHeartRate?.roundToInt(),
                trackPoints = if (withTrack) buildTrackPoints(session) else emptyList()
            )
        }
    }

    private fun buildTrackPoints(session: ExerciseSession): List<TrackPoint> {
        val routePoints = session.route?.map { location: ExerciseLocation ->
            TrackPoint(
                time = location.timestamp,
                latitude = location.latitude.toDouble(),
                longitude = location.longitude.toDouble(),
                elevation = location.altitude
            )
        }.orEmpty()

        if (routePoints.isNotEmpty()) return routePoints

        val logPoints = session.log?.map { log: ExerciseLog ->
            TrackPoint(
                time = log.timestamp,
                heartRate = log.heartRate?.roundToInt(),
                cadence = log.cadence?.roundToInt(),
                speed = log.speed,
                power = log.power?.roundToInt()
            )
        }.orEmpty()

        return logPoints
    }

    private fun mapExerciseType(predefined: DataType.ExerciseType.PredefinedExerciseType?): ExerciseType {
        return when (predefined) {
            DataType.ExerciseType.PredefinedExerciseType.RUNNING,
            DataType.ExerciseType.PredefinedExerciseType.TRACK_RUNNING -> ExerciseType.RUNNING

            DataType.ExerciseType.PredefinedExerciseType.TREADMILL -> ExerciseType.TREADMILL
            DataType.ExerciseType.PredefinedExerciseType.WALKING -> ExerciseType.WALKING
            DataType.ExerciseType.PredefinedExerciseType.HIKING,
            DataType.ExerciseType.PredefinedExerciseType.BACKPACKING -> ExerciseType.HIKING

            DataType.ExerciseType.PredefinedExerciseType.BIKING -> ExerciseType.CYCLING
            DataType.ExerciseType.PredefinedExerciseType.STATIONARY_BIKING -> ExerciseType.INDOOR_CYCLING
            DataType.ExerciseType.PredefinedExerciseType.MOUNTAIN_BIKING -> ExerciseType.MOUNTAIN_BIKING

            DataType.ExerciseType.PredefinedExerciseType.POOL_SWIMMING -> ExerciseType.POOL_SWIMMING
            DataType.ExerciseType.PredefinedExerciseType.OPEN_WATER_SWIMMING -> ExerciseType.OPEN_WATER_SWIMMING

            DataType.ExerciseType.PredefinedExerciseType.ELLIPTICAL -> ExerciseType.ELLIPTICAL
            DataType.ExerciseType.PredefinedExerciseType.ROWING,
            DataType.ExerciseType.PredefinedExerciseType.ROWING_MACHINE -> ExerciseType.ROWING
            DataType.ExerciseType.PredefinedExerciseType.STAIR_CLIMBING,
            DataType.ExerciseType.PredefinedExerciseType.STAIR_CLIMBING_MACHINE,
            DataType.ExerciseType.PredefinedExerciseType.STEP_MACHINE -> ExerciseType.STAIR_CLIMBING

            DataType.ExerciseType.PredefinedExerciseType.CROSS_COUNTRY_SKIING -> ExerciseType.CROSS_COUNTRY_SKIING
            DataType.ExerciseType.PredefinedExerciseType.ALPINE_SKIING,
            DataType.ExerciseType.PredefinedExerciseType.SKIING -> ExerciseType.DOWNHILL_SKIING
            DataType.ExerciseType.PredefinedExerciseType.SNOWBOARDING -> ExerciseType.SNOWBOARDING

            DataType.ExerciseType.PredefinedExerciseType.KAYAKING -> ExerciseType.KAYAKING
            DataType.ExerciseType.PredefinedExerciseType.WINDSURFING -> ExerciseType.STAND_UP_PADDLING

            DataType.ExerciseType.PredefinedExerciseType.YOGA -> ExerciseType.YOGA
            DataType.ExerciseType.PredefinedExerciseType.PILATES -> ExerciseType.PILATES

            DataType.ExerciseType.PredefinedExerciseType.CIRCUIT_TRAINING,
            DataType.ExerciseType.PredefinedExerciseType.WEIGHT_MACHINE,
            DataType.ExerciseType.PredefinedExerciseType.DEADLIFTS,
            DataType.ExerciseType.PredefinedExerciseType.BENCH_PRESS,
            DataType.ExerciseType.PredefinedExerciseType.SQUATS,
            DataType.ExerciseType.PredefinedExerciseType.LUNGES,
            DataType.ExerciseType.PredefinedExerciseType.LEG_PRESSES,
            DataType.ExerciseType.PredefinedExerciseType.LEG_EXTENSIONS,
            DataType.ExerciseType.PredefinedExerciseType.LEG_CURLS,
            DataType.ExerciseType.PredefinedExerciseType.BACK_EXTENSIONS,
            DataType.ExerciseType.PredefinedExerciseType.LAT_PULLDOWNS,
            DataType.ExerciseType.PredefinedExerciseType.SHOULDER_PRESSES,
            DataType.ExerciseType.PredefinedExerciseType.FRONT_RAISES,
            DataType.ExerciseType.PredefinedExerciseType.LATERAL_RAISES,
            DataType.ExerciseType.PredefinedExerciseType.ARM_CURLS,
            DataType.ExerciseType.PredefinedExerciseType.ARM_EXTENSIONS,
            DataType.ExerciseType.PredefinedExerciseType.PLANK,
            DataType.ExerciseType.PredefinedExerciseType.PUSH_UPS,
            DataType.ExerciseType.PredefinedExerciseType.PULL_UPS,
            DataType.ExerciseType.PredefinedExerciseType.SIT_UPS,
            DataType.ExerciseType.PredefinedExerciseType.CRUNCH,
            DataType.ExerciseType.PredefinedExerciseType.LEG_RAISES,
            DataType.ExerciseType.PredefinedExerciseType.MOUNTAIN_CLIMBERS,
            DataType.ExerciseType.PredefinedExerciseType.JUMPING_JACKS,
            DataType.ExerciseType.PredefinedExerciseType.BURPEES,
            DataType.ExerciseType.PredefinedExerciseType.HIGH_KNEES,
            DataType.ExerciseType.PredefinedExerciseType.SKATERS -> ExerciseType.STRENGTH_TRAINING

            else -> ExerciseType.OTHER
        }
    }

    private companion object {
        /** Entries carry their whole GPS track, so small pages show the first results sooner. */
        const val PAGE_SIZE = 30
    }
}
