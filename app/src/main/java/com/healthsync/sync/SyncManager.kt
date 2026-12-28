package com.healthsync.sync

import android.util.Log
import com.healthsync.data.local.SettingsRepository
import com.healthsync.data.local.SyncedExerciseDao
import com.healthsync.data.local.SyncedExerciseEntity
import com.healthsync.data.model.ExerciseData
import com.healthsync.data.model.SyncStatus
import com.healthsync.samsung.SamsungHealthRepository
import com.healthsync.strava.StravaUploadService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages the synchronization between Samsung Health and Strava
 */
@Singleton
class SyncManager @Inject constructor(
    private val samsungHealthRepository: SamsungHealthRepository,
    private val stravaUploadService: StravaUploadService,
    private val syncedExerciseDao: SyncedExerciseDao,
    private val settingsRepository: SettingsRepository
) {
    private val tag = "SyncManager"

    private companion object {
        /** Reads a little further back than needed, so that nothing falls between two checks. */
        val CHECK_OVERLAP: Duration = Duration.ofHours(1)
    }

    /**
     * Observable list of all synced exercises
     */
    val allExercises: Flow<List<SyncedExerciseEntity>> = syncedExerciseDao.getAllExercises()

    /**
     * Find new exercises in Samsung Health and add them to the pending list.
     * The first time reads the last [days] days; after that only what changed is read.
     *
     * @param onProgress called with the number of exercises read so far
     */
    suspend fun discoverNewExercises(days: Int = 365, onProgress: (Int) -> Unit = {}): Result<Int> {
        val startedAt = Instant.now()
        val earliest = LocalDateTime.now().minusDays(days.toLong())
        var read = 0
        var added = 0

        suspend fun add(exercises: List<ExerciseData>) {
            for (exercise in exercises) {
                if (syncedExerciseDao.insertExerciseIfNotExists(exercise.toEntity()) != -1L) added++
            }
            read += exercises.size
            onProgress(read)
        }

        return try {
            val checkedAt = settingsRepository.exercisesCheckedAt.first()
            if (checkedAt == null) {
                samsungHealthRepository.readExerciseList(earliest, LocalDateTime.now()) { add(it) }
            } else {
                val oldest = earliest.atZone(ZoneId.systemDefault()).toInstant()
                val since = Instant.ofEpochMilli(checkedAt).minus(CHECK_OVERLAP)
                add(samsungHealthRepository.readChangedExercises(since).filter { it.startTime >= oldest })
            }
            settingsRepository.setExercisesCheckedAt(startedAt.toEpochMilli())
            Log.i(tag, "Read $read exercises, $added new")
            Result.success(added)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(tag, "Failed to discover exercises", e)
            Result.failure(e)
        }
    }

    /**
     * Sync a single exercise to Strava
     */
    suspend fun syncExercise(exerciseId: String): Result<Long> = try {
        upload(exerciseId)
    } catch (e: CancellationException) {
        // Stopped halfway, for example by disconnecting: leave it ready for another try
        withContext(NonCancellable) { syncedExerciseDao.updateStatus(exerciseId, SyncStatus.PENDING) }
        throw e
    }

    private suspend fun upload(exerciseId: String): Result<Long> {
        Log.i(tag, "Syncing exercise: $exerciseId")

        // Update status to syncing
        syncedExerciseDao.updateStatus(exerciseId, SyncStatus.SYNCING)

        // Only around its own time: reading everything for each upload took far too long
        val startedAt = syncedExerciseDao.getExerciseById(exerciseId)?.startTime
            ?: return Result.failure(Exception("Unknown exercise: $exerciseId"))
        val around = LocalDateTime.ofInstant(startedAt, ZoneId.systemDefault())

        val exercisesResult = samsungHealthRepository.readExercises(around.minusDays(1), around.plusDays(1))
        if (exercisesResult.isFailure) {
            val error = exercisesResult.exceptionOrNull()?.message ?: "Unknown error"
            syncedExerciseDao.markAsError(exerciseId, error, Instant.now())
            return Result.failure(exercisesResult.exceptionOrNull()!!)
        }

        val exercise = exercisesResult.getOrNull()?.find { it.id == exerciseId }
        if (exercise == null) {
            val error = "Exercise not found in Samsung Health"
            syncedExerciseDao.markAsError(exerciseId, error, Instant.now())
            return Result.failure(Exception(error))
        }

        // Upload to Strava
        val uploadResult = stravaUploadService.uploadExercise(exercise)

        return uploadResult.fold(
            onSuccess = { activityId ->
                syncedExerciseDao.markAsSynced(exerciseId, activityId, Instant.now())
                Log.i(tag, "Successfully synced exercise $exerciseId to Strava (activity: $activityId)")
                Result.success(activityId)
            },
            onFailure = { error ->
                syncedExerciseDao.markAsError(exerciseId, error.message ?: "Unknown error", Instant.now())
                Log.e(tag, "Failed to sync exercise $exerciseId", error)
                Result.failure(error)
            }
        )
    }

    /**
     * Sync all pending exercises
     */
    suspend fun syncAllPending(onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): SyncResult {
        val pending = syncedExerciseDao.getPendingExercises()
        Log.i(tag, "Starting sync of ${pending.size} pending exercises")

        var successCount = 0
        var errorCount = 0

        pending.forEachIndexed { index, entity ->
            onProgress(index, pending.size)
            val result = syncExercise(entity.samsungHealthId)
            if (result.isSuccess) {
                successCount++
            } else {
                errorCount++
            }
        }

        Log.i(tag, "Sync complete: $successCount success, $errorCount errors")
        return SyncResult(
            total = pending.size,
            success = successCount,
            error = errorCount
        )
    }

    /**
     * Retry syncing exercises that previously failed
     */
    suspend fun retryFailed(): SyncResult {
        val failed = syncedExerciseDao.getExercisesByStatus(SyncStatus.ERROR).first()
        Log.i(tag, "Retrying ${failed.size} failed exercises")

        // Reset status to pending and re-sync
        for (entity in failed) {
            syncedExerciseDao.updateStatus(entity.samsungHealthId, SyncStatus.PENDING)
        }

        return syncAllPending()
    }

    /**
     * Convert ExerciseData to SyncedExerciseEntity
     */
    private fun ExerciseData.toEntity(): SyncedExerciseEntity {
        return SyncedExerciseEntity(
            samsungHealthId = id,
            exerciseType = type.name,
            name = name,
            startTime = startTime,
            endTime = endTime,
            durationSeconds = duration.seconds,
            distanceMeters = distance,
            calories = calories,
            syncStatus = SyncStatus.PENDING,
            stravaActivityId = null,
            syncedAt = null,
            errorMessage = null,
            lastAttemptAt = null
        )
    }
}

/**
 * Result of a sync operation
 */
data class SyncResult(
    val total: Int,
    val success: Int,
    val error: Int
)

/**
 * Sync statistics
 */
data class SyncStats(
    val pending: Int,
    val synced: Int,
    val error: Int
)
