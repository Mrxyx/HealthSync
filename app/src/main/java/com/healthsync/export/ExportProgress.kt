package com.healthsync.export

import androidx.work.Data
import androidx.work.workDataOf

/** What a running export is doing, passed from the background worker to the screen. */
sealed interface ExportProgress {
    /** Reading one [kind] from Samsung Health. [readTo] is the date reached, while reading history. */
    data class Reading(
        val kind: String,
        val step: Int,
        val steps: Int,
        val count: Int,
        val readTo: String?
    ) : ExportProgress

    data class Writing(val done: Int, val total: Int) : ExportProgress

    fun toData(): Data = when (this) {
        is Reading -> workDataOf(
            "kind" to kind, "step" to step, "steps" to steps, "count" to count, "readTo" to readTo
        )
        is Writing -> workDataOf("done" to done, "total" to total)
    }

    companion object {
        fun fromData(data: Data): ExportProgress? {
            val kind = data.getString("kind")
            return when {
                kind != null -> Reading(
                    kind, data.getInt("step", 1), data.getInt("steps", 1),
                    data.getInt("count", 0), data.getString("readTo")
                )
                data.getInt("total", 0) > 0 -> Writing(data.getInt("done", 0), data.getInt("total", 0))
                else -> null
            }
        }
    }
}
