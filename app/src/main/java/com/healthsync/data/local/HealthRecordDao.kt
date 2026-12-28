package com.healthsync.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface HealthRecordDao {

    @Query("SELECT * FROM health_records WHERE sourceUid IN (:uids)")
    suspend fun recordsBySourceUid(uids: List<String>): List<HealthRecordEntity>

    @Query("SELECT * FROM health_records WHERE day = :day ORDER BY startMs")
    suspend fun recordsOfDay(day: String): List<HealthRecordEntity>

    @Query("SELECT * FROM health_records WHERE day LIKE :month || '-%' ORDER BY startMs")
    suspend fun recordsOfMonth(month: String): List<HealthRecordEntity>

    @Query("SELECT DISTINCT day FROM health_records")
    suspend fun allDays(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecords(records: List<HealthRecordEntity>)

    @Query("DELETE FROM health_records WHERE id IN (:ids)")
    suspend fun deleteRecords(ids: List<String>)

    @Query("SELECT * FROM record_streams WHERE recordId = :recordId AND name = :name")
    suspend fun stream(recordId: String, name: String): RecordStreamEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStreams(streams: List<RecordStreamEntity>)

    @Query("DELETE FROM record_streams WHERE recordId IN (:recordIds)")
    suspend fun deleteStreams(recordIds: List<String>)

    @Query("SELECT * FROM import_state WHERE kind = :kind")
    suspend fun importState(kind: String): ImportStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveImportState(state: ImportStateEntity)

    @Query("SELECT task FROM pending_exports ORDER BY task")
    suspend fun pendingExports(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addPendingExports(tasks: List<PendingExportEntity>)

    @Query("DELETE FROM pending_exports WHERE task = :task")
    suspend fun removePendingExport(task: String)
}
