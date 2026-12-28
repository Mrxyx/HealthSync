package com.healthsync.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** One exported thing, whatever part of life it comes from. Only [dataJson] differs by kind. */
@Entity(tableName = "health_records", indices = [Index("sourceUid"), Index("day")])
data class HealthRecordEntity(
    @PrimaryKey val id: String,
    val sourceUid: String,
    val kind: String,
    val source: String,
    val startMs: Long,
    val endMs: Long,
    val utcOffsetSeconds: Int,
    val updatedMs: Long,
    /** Local date (YYYY-MM-DD) the record counts towards. */
    val day: String,
    val dataJson: String
)

/**
 * Detailed measurements of one record. They are compressed because a database row
 * must stay under about 2 MB to be readable, and a long workout can exceed that.
 */
@Entity(tableName = "record_streams", primaryKeys = ["recordId", "name"])
class RecordStreamEntity(
    val recordId: String,
    val name: String,
    val gzip: ByteArray
)

/** How far reading one kind of record has got. */
@Entity(tableName = "import_state")
data class ImportStateEntity(
    @PrimaryKey val kind: String,
    /** Changes after this time have not been read yet. */
    val changesSinceMs: Long,
    /** Local start time the first full read has reached, so that it can resume. */
    val historyReadTo: String?,
    val historyDone: Boolean
)

/** A file, day or month that has to be written or removed at the next export. */
@Entity(tableName = "pending_exports")
data class PendingExportEntity(@PrimaryKey val task: String)
