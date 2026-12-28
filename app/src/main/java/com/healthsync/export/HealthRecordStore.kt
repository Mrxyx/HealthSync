package com.healthsync.export

import androidx.room.withTransaction
import com.healthsync.data.local.HealthRecordDatabase
import com.healthsync.data.local.HealthRecordEntity
import com.healthsync.data.local.PendingExportEntity
import com.healthsync.data.local.RecordStreamEntity
import com.healthsync.data.model.RecordKind
import com.healthsync.data.model.StoredRecord
import com.healthsync.samsung.RecordChanges
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/** Saves records and remembers which exported files they make out of date. */
@Singleton
class HealthRecordStore @Inject constructor(
    private val database: HealthRecordDatabase
) {
    private val dao = database.healthRecordDao()

    suspend fun apply(changes: RecordChanges) {
        if (changes.replacedUids.isEmpty()) return
        database.withTransaction {
            val before = dao.recordsBySourceUid(changes.replacedUids.toList()).associateBy { it.id }
            val after = changes.upserts.associateBy { it.id }
            val changed = after.values.filterNot { isSame(before[it.id], it) }
            val removed = before.values.filter { it.id !in after }
            val replaced = changed.mapNotNull { before[it.id] }

            val outdated = (removed + replaced).map { it.id }
            dao.deleteStreams(outdated)
            dao.deleteRecords(outdated)
            dao.insertRecords(changed.map { it.toEntity() })
            dao.insertStreams(changed.flatMap { record ->
                record.streams.map { (name, json) -> RecordStreamEntity(record.id, name, gzip(json)) }
            })

            val tasks = (removed + replaced).flatMap { old ->
                ExportPaths.workoutFiles(old).map { ExportTask.Delete(it) } + ExportTask.forDay(old.day)
            } + changed.flatMap { ExportTask.forDay(it.day) }
            addTasks(tasks)
        }
    }

    /** Schedules every file again, for example because the user chose another folder. */
    suspend fun exportEverythingAgain() {
        addTasks(dao.allDays().flatMap { ExportTask.forDay(it) })
    }

    suspend fun streamJson(recordId: String, name: String): String? =
        dao.stream(recordId, name)?.let { ungzip(it.gzip) }

    private suspend fun addTasks(tasks: List<ExportTask>) {
        dao.addPendingExports(tasks.distinct().map { PendingExportEntity(it.encode()) })
    }

    private fun isSame(old: HealthRecordEntity?, new: StoredRecord): Boolean {
        // Step totals carry the time they were read, which changes on every read.
        val newEntity = new.toEntity()
        return old == if (new.kind == RecordKind.STEPS && old != null) {
            newEntity.copy(updatedMs = old.updatedMs)
        } else {
            newEntity
        }
    }

    private fun StoredRecord.toEntity() = HealthRecordEntity(
        id = id,
        sourceUid = sourceUid,
        kind = kind,
        source = source,
        startMs = startMs,
        endMs = endMs,
        utcOffsetSeconds = utcOffsetSeconds,
        updatedMs = updatedMs,
        day = day,
        dataJson = dataJson
    )

    private fun gzip(text: String): ByteArray = ByteArrayOutputStream().also { bytes ->
        GZIPOutputStream(bytes).use { it.write(text.toByteArray()) }
    }.toByteArray()

    private fun ungzip(bytes: ByteArray): String =
        GZIPInputStream(bytes.inputStream()).use { it.readBytes().decodeToString() }
}
