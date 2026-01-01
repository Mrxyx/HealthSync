package com.healthsync.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [SyncedExerciseEntity::class],
    version = 1,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class HealthSyncDatabase : RoomDatabase() {
    abstract fun syncedExerciseDao(): SyncedExerciseDao
}
