package com.healthsync.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * Health records live in their own file, apart from the Strava sync list, so that
 * the backup rules can keep them out of cloud backups.
 */
@Database(
    entities = [
        HealthRecordEntity::class,
        RecordStreamEntity::class,
        ImportStateEntity::class,
        PendingExportEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class HealthRecordDatabase : RoomDatabase() {
    abstract fun healthRecordDao(): HealthRecordDao

    companion object {
        /** Also named in res/xml/backup_rules.xml and res/xml/data_extraction_rules.xml. */
        const val FILE_NAME = "health_records.db"
    }
}
