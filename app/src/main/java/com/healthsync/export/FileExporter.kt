package com.healthsync.export

import com.google.gson.JsonParser
import com.healthsync.data.local.HealthRecordDao
import com.healthsync.data.local.HealthRecordEntity
import com.healthsync.data.model.RecordKind
import com.healthsync.data.model.StreamName
import com.healthsync.export.rust.HealthRecord
import com.healthsync.export.rust.renderDaySummary
import com.healthsync.export.rust.renderGpx
import com.healthsync.export.rust.renderRecords
import com.healthsync.export.rust.renderSamples
import javax.inject.Inject
import javax.inject.Singleton

/** Brings the exported files up to date. The Rust library decides what goes in them. */
@Singleton
class FileExporter @Inject constructor(
    private val dao: HealthRecordDao,
    private val store: HealthRecordStore
) {
    /**
     * Runs every waiting task. Each one is removed once its files are written, so an
     * interrupted export continues where it stopped.
     *
     * @return the number of days that were written.
     */
    suspend fun exportPending(
        folder: ExportFolder,
        onProgress: suspend (ExportProgress) -> Unit = {}
    ): Int {
        var days = 0
        val tasks = dao.pendingExports()
        tasks.forEachIndexed { index, encoded ->
            onProgress(ExportProgress.Writing(index, tasks.size))
            when (val task = ExportTask.decode(encoded)) {
                is ExportTask.Delete -> folder.delete(task.path)
                is ExportTask.Day -> {
                    exportDay(task.day, folder)
                    days++
                }
                is ExportTask.Month -> exportMonth(task.month, folder)
            }
            dao.removePendingExport(encoded)
        }
        return days
    }

    private suspend fun exportDay(day: String, folder: ExportFolder) {
        val records = dao.recordsOfDay(day)
        if (records.isEmpty()) {
            folder.delete(ExportPaths.summary(day))
        } else {
            folder.write(ExportPaths.summary(day), renderDaySummary(day, records.map { it.toRust() }))
        }

        val heartRate = records.filter { it.kind == RecordKind.HEART_RATE }
            .mapNotNull { store.streamJson(it.id, StreamName.SAMPLES) }
        if (heartRate.isEmpty()) {
            folder.delete(ExportPaths.heartRateSamples(day))
        } else {
            folder.write(ExportPaths.heartRateSamples(day), renderSamples(heartRate))
        }

        for (workout in records.filter { it.kind == RecordKind.EXERCISE }) {
            store.streamJson(workout.id, StreamName.SAMPLES)?.let { json ->
                folder.write(ExportPaths.workout(workout, StreamName.SAMPLES)!!, renderSamples(listOf(json)))
            }
            store.streamJson(workout.id, StreamName.ROUTE)?.let { json ->
                val data = JsonParser.parseString(workout.dataJson).asJsonObject
                val type = data["type"]?.asString ?: "other"
                val gpx = renderGpx(data["title"]?.asString ?: "$type $day", type, json)
                folder.write(ExportPaths.workout(workout, StreamName.ROUTE)!!, gpx)
            }
        }
    }

    private suspend fun exportMonth(month: String, folder: ExportFolder) {
        val records = dao.recordsOfMonth(month)
        if (records.isEmpty()) {
            folder.delete(ExportPaths.records(month))
        } else {
            folder.write(ExportPaths.records(month), renderRecords(records.map { it.toRust() }))
        }
    }

    private fun HealthRecordEntity.toRust() = HealthRecord(
        id = id,
        kind = kind,
        source = source,
        startMs = startMs,
        endMs = endMs,
        utcOffsetSeconds = utcOffsetSeconds,
        updatedMs = updatedMs,
        dataJson = dataJson
    )
}
