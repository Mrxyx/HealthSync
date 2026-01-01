package com.healthsync.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.healthsync.data.model.SyncStatus
import java.time.Instant

/**
 * Room entity to track synced exercises
 */
@Entity(tableName = "synced_exercises")
data class SyncedExerciseEntity(
    @PrimaryKey
    val samsungHealthId: String,
    val exerciseType: String,
    val name: String,
    val startTime: Instant,
    val endTime: Instant,
    val durationSeconds: Long,
    val distanceMeters: Float?,
    val calories: Float?,
    val syncStatus: SyncStatus,
    val stravaActivityId: Long?,
    val syncedAt: Instant?,
    val errorMessage: String?,
    val lastAttemptAt: Instant?
)
