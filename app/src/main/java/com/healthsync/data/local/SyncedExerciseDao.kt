package com.healthsync.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.healthsync.data.model.SyncStatus
import kotlinx.coroutines.flow.Flow
import java.time.Instant

@Dao
interface SyncedExerciseDao {
    
    @Query("SELECT * FROM synced_exercises ORDER BY startTime DESC")
    fun getAllExercises(): Flow<List<SyncedExerciseEntity>>
    
    @Query("SELECT * FROM synced_exercises WHERE syncStatus = :status ORDER BY startTime DESC")
    fun getExercisesByStatus(status: SyncStatus): Flow<List<SyncedExerciseEntity>>
    
    @Query("SELECT * FROM synced_exercises WHERE samsungHealthId = :id")
    suspend fun getExerciseById(id: String): SyncedExerciseEntity?
    
    @Query("SELECT samsungHealthId FROM synced_exercises WHERE syncStatus = :status")
    suspend fun getSyncedExerciseIds(status: SyncStatus = SyncStatus.SYNCED): List<String>
    
    @Query("SELECT * FROM synced_exercises WHERE syncStatus = :status")
    suspend fun getPendingExercises(status: SyncStatus = SyncStatus.PENDING): List<SyncedExerciseEntity>
    
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExercise(exercise: SyncedExerciseEntity)
    
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertExerciseIfNotExists(exercise: SyncedExerciseEntity): Long
    
    @Update
    suspend fun updateExercise(exercise: SyncedExerciseEntity)
    
    @Query("UPDATE synced_exercises SET syncStatus = :status, stravaActivityId = :stravaId, syncedAt = :syncedAt, errorMessage = null WHERE samsungHealthId = :id")
    suspend fun markAsSynced(id: String, stravaId: Long, syncedAt: Instant, status: SyncStatus = SyncStatus.SYNCED)
    
    @Query("UPDATE synced_exercises SET syncStatus = :status, errorMessage = :error, lastAttemptAt = :attemptAt WHERE samsungHealthId = :id")
    suspend fun markAsError(id: String, error: String, attemptAt: Instant, status: SyncStatus = SyncStatus.ERROR)
    
    @Query("UPDATE synced_exercises SET syncStatus = :status WHERE samsungHealthId = :id")
    suspend fun updateStatus(id: String, status: SyncStatus)
    
    @Query("DELETE FROM synced_exercises WHERE samsungHealthId = :id")
    suspend fun deleteExercise(id: String)
    
    @Query("SELECT COUNT(*) FROM synced_exercises WHERE syncStatus = :status")
    suspend fun countByStatus(status: SyncStatus): Int
}
