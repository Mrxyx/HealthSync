package com.healthsync.data.model

/** The kinds of record the app reads today. Other sources can add their own later. */
object RecordKind {
    const val EXERCISE = "exercise"
    const val SLEEP = "sleep"
    const val STEPS = "steps"
    const val HEART_RATE = "heart_rate"
}

/** Detailed measurements that are stored apart from the record they belong to. */
object StreamName {
    const val SAMPLES = "samples"
    const val ROUTE = "route"
}

/**
 * One thing that happened, whatever part of life it comes from. Only [dataJson] differs by kind.
 *
 * @property sourceUid the id the source uses. One source entry can produce several records.
 * @property day the local date (YYYY-MM-DD) the record counts towards.
 * @property streams sample tables by [StreamName], as JSON: `{"fields":["t_ms",…],"rows":[[…],…]}`.
 */
data class StoredRecord(
    val id: String,
    val sourceUid: String,
    val kind: String,
    val source: String,
    val startMs: Long,
    val endMs: Long,
    val utcOffsetSeconds: Int,
    val updatedMs: Long,
    val day: String,
    val dataJson: String,
    val streams: Map<String, String> = emptyMap()
)
