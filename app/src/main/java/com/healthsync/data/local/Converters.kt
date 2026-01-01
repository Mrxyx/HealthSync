package com.healthsync.data.local

import androidx.room.TypeConverter
import com.healthsync.data.model.SyncStatus
import java.time.Instant

class Converters {
    
    @TypeConverter
    fun fromInstant(value: Instant?): Long? = value?.toEpochMilli()
    
    @TypeConverter
    fun toInstant(value: Long?): Instant? = value?.let { Instant.ofEpochMilli(it) }
    
    @TypeConverter
    fun fromSyncStatus(status: SyncStatus): String = status.name
    
    @TypeConverter
    fun toSyncStatus(value: String): SyncStatus = SyncStatus.valueOf(value)
}
