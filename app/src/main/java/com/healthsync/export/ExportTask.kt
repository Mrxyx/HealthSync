package com.healthsync.export

import com.healthsync.data.local.HealthRecordEntity
import com.healthsync.data.model.RecordKind
import com.healthsync.data.model.StreamName

/** Work left for the next export, stored as text. Deletions sort first, then days, then months. */
sealed interface ExportTask {
    data class Delete(val path: String) : ExportTask
    data class Day(val day: String) : ExportTask
    data class Month(val month: String) : ExportTask

    fun encode(): String = when (this) {
        is Delete -> "1:$path"
        is Day -> "2:$day"
        is Month -> "3:$month"
    }

    companion object {
        fun decode(text: String): ExportTask {
            val value = text.substring(2)
            return when (text.take(2)) {
                "1:" -> Delete(value)
                "2:" -> Day(value)
                "3:" -> Month(value)
                else -> error("Unknown export task: $text")
            }
        }

        fun forDay(day: String): List<ExportTask> = listOf(Day(day), Month(day.take(7)))
    }
}

/** Where each exported file goes, relative to the folder the user chose. */
object ExportPaths {
    fun summary(day: String) = "summary/$day.md"
    fun records(month: String) = "records/$month.jsonl"
    fun heartRateSamples(day: String) = "samples/heart_rate-$day.jsonl"

    /** The file for one workout's stream, or null when the record has no file of its own. */
    fun workout(record: HealthRecordEntity, stream: String): String? {
        if (record.kind != RecordKind.EXERCISE) return null
        val name = "exercise-${record.day}-" +
            record.id.substringAfter(':').replace(Regex("[^A-Za-z0-9_-]"), "_")
        return when (stream) {
            StreamName.SAMPLES -> "samples/$name.jsonl"
            StreamName.ROUTE -> "routes/$name.gpx"
            else -> null
        }
    }

    fun workoutFiles(record: HealthRecordEntity): List<String> =
        listOfNotNull(workout(record, StreamName.SAMPLES), workout(record, StreamName.ROUTE))
}
