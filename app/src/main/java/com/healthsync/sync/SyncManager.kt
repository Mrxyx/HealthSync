package com.healthsync.sync

import android.util.Log
import com.healthsync.data.local.SyncedExerciseDao
import com.healthsync.data.local.SyncedExerciseEntity
import com.healthsync.data.model.ExerciseData
import com.healthsync.data.model.SyncStatus
import com.healthsync.samsung.SamsungHealthRepository
import com.healthsync.strava.StravaUploadService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages the synchronization between Samsung Health and Strava
 */
@Singleton
class SyncManager @Inject constructor(
    private val samsungHealthRepository: SamsungHealthRepository,
    private val stravaUploadService: StravaUploadService,
    private val syncedExerciseDao: SyncedExerciseDao
) {
    private val tag = "SyncManager"

    /**
     * Observable list of all synced exercises
     */
    val allExercises: Flow<List<SyncedExerciseEntity>> = syncedExerciseDao.getAllExercises()

    /**
     * Count of pending exercises
     */
    val pendingCount: Flow<Int> = syncedExerciseDao.getExercisesByStatus(SyncStatus.PENDING)
        .map { it.size }

    /**
     * Discover new exercises from Samsung Health and add them to pending list
     */
    suspend fun discoverNewExercises(days: Int = 365): Result<Int> {
        Log.i(tag, "Discovering new exercises from the last $days days")

        // Get already synced exercise IDs
        val syncedIds = syncedExerciseDao.getSyncedExerciseIds(SyncStatus.SYNCED).toSet() +
                syncedExerciseDao.getSyncedExerciseIds(SyncStatus.PENDING).toSet() +
                syncedExerciseDao.getSyncedExerciseIds(SyncStatus.SYNCING).toSet()

        // Read exercises from Samsung Health
        val exercisesResult = samsungHealthRepository.getUnsyncedExercises(days, syncedIds)

        return exercisesResult.map { exercises ->
            var newCount = 0
            for (exercise in exercises) {
                val entity = exercise.toEntity()
                val insertResult = syncedExerciseDao.insertExerciseIfNotExists(entity)
                if (insertResult != -1L) {
                    newCount++
                    Log.d(tag, "Added new exercise to pending: ${exercise.name}")
                }
            }
            Log.i(tag, "Discovered $newCount new exercises")
            newCount
        }
    }

    /**
     * Sync a single exercise to Strava
     */
    suspend fun syncExercise(exerciseId: String): Result<Long> {
        Log.i(tag, "Syncing exercise: $exerciseId")

        // Update status to syncing
        syncedExerciseDao.updateStatus(exerciseId, SyncStatus.SYNCING)

        // Read full exercise data from Samsung Health
        val endTime = LocalDateTime.now()
        val startTime = endTime.minusDays(365) // Look back 365 days

        val exercisesResult = samsungHealthRepository.readExercises(startTime, endTime)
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
    suspend fun syncAllPending(): SyncResult {
        val pending = syncedExerciseDao.getPendingExercises()
        Log.i(tag, "Starting sync of ${pending.size} pending exercises")

        var successCount = 0
        var errorCount = 0

        for (entity in pending) {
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
     * Get sync statistics
     */
    suspend fun getSyncStats(): SyncStats {
        return SyncStats(
            pending = syncedExerciseDao.countByStatus(SyncStatus.PENDING),
            synced = syncedExerciseDao.countByStatus(SyncStatus.SYNCED),
            error = syncedExerciseDao.countByStatus(SyncStatus.ERROR)
        )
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
