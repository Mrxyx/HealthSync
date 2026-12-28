package com.healthsync.samsung

import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import com.healthsync.data.model.RecordKind
import com.healthsync.data.model.StoredRecord
import com.healthsync.data.model.StreamName
import com.samsung.android.sdk.health.data.data.HealthDataPoint
import com.samsung.android.sdk.health.data.data.entries.ExerciseSession
import com.samsung.android.sdk.health.data.request.DataType
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

/**
 * Turns Samsung Health entries into [StoredRecord]s without dropping measurements.
 * Units are part of the field names.
 */
object HealthRecordMapper {

    const val SOURCE = "samsung_health"

    fun exercise(point: HealthDataPoint): List<StoredRecord> {
        val uid = point.uid
        val pointTitle = point.getValue(DataType.ExerciseType.CUSTOM_TITLE)
        val offset = point.offset()

        return point.getValue(DataType.ExerciseType.SESSIONS).orEmpty().mapIndexed { index, session ->
            val data = JsonObject().apply {
                put("type", session.exerciseType.name.lowercase(Locale.ROOT))
                put("title", session.customTitle?.ifBlank { null } ?: pointTitle?.ifBlank { null })
                put("comment", session.comment?.ifBlank { null })
                put("duration_s", session.duration.seconds)
                put("distance_m", session.distance)
                put("calories_kcal", session.calories)
                put("mean_hr_bpm", session.meanHeartRate)
                put("min_hr_bpm", session.minHeartRate)
                put("max_hr_bpm", session.maxHeartRate)
                put("mean_speed_m_per_s", session.meanSpeed)
                put("max_speed_m_per_s", session.maxSpeed)
                put("mean_cadence_per_min", session.meanCadence)
                put("max_cadence_per_min", session.maxCadence)
                put("mean_power_w", session.meanPower)
                put("max_power_w", session.maxPower)
                put("altitude_gain_m", session.altitudeGain)
                put("altitude_loss_m", session.altitudeLoss)
                put("vo2_max", session.vo2Max)
                session.count?.let {
                    put("count", it)
                    put("count_type", session.countType.name.lowercase(Locale.ROOT))
                }
                session.swimmingLog?.let { swim ->
                    put("pool_length", swim.poolLength)
                    put("pool_length_unit", swim.poolLengthUnit)
                    add("swimming_intervals", JsonArray().apply {
                        swim.swimmingIntervals.orEmpty().forEach { interval ->
                            add(JsonObject().apply {
                                put("duration_s", interval.duration.toMillis() / 1000.0)
                                put("stroke_type", interval.strokeType.name.lowercase(Locale.ROOT))
                                put("stroke_count", interval.strokeCount)
                            })
                        }
                    })
                }
            }
            record(
                id = "$SOURCE:$uid#$index",
                uid = uid,
                kind = RecordKind.EXERCISE,
                start = session.startTime,
                end = session.endTime,
                offset = offset,
                updated = point.updateTime,
                data = data,
                streams = exerciseStreams(session)
            )
        }
    }

    private fun exerciseStreams(session: ExerciseSession): Map<String, String> = buildMap {
        session.log?.takeIf { it.isNotEmpty() }?.let { log ->
            put(StreamName.SAMPLES, table(
                listOf("t_ms", "heart_rate_bpm", "cadence_per_min", "speed_m_per_s", "power_w"),
                log.map { listOf(it.timestamp.toEpochMilli(), it.heartRate, it.cadence, it.speed, it.power) }
            ))
        }
        session.route?.takeIf { it.isNotEmpty() }?.let { route ->
            put(StreamName.ROUTE, table(
                listOf("t_ms", "latitude", "longitude", "altitude_m", "accuracy_m"),
                route.map { listOf(it.timestamp.toEpochMilli(), it.latitude, it.longitude, it.altitude, it.accuracy) }
            ))
        }
    }

    fun sleep(point: HealthDataPoint): List<StoredRecord> {
        val uid = point.uid
        val start = point.startTime
        val end = point.endTime ?: start
        val sessions = point.getValue(DataType.SleepType.SESSIONS).orEmpty()
        val stages = sessions.flatMap { it.stages.orEmpty() }

        val data = JsonObject().apply {
            put("duration_s", (point.getValue(DataType.SleepType.DURATION) ?: Duration.between(start, end)).seconds)
            put("score", point.getValue(DataType.SleepType.SLEEP_SCORE))
            stages.groupBy { it.stage }.forEach { (stage, parts) ->
                put(
                    "${stage.name.lowercase(Locale.ROOT)}_s",
                    parts.sumOf { Duration.between(it.startTime, it.endTime).seconds }
                )
            }
            if (stages.isNotEmpty()) {
                add("stages", JsonArray().apply {
                    stages.forEach { part ->
                        add(JsonObject().apply {
                            put("stage", part.stage.name.lowercase(Locale.ROOT))
                            put("start", part.startTime.toString())
                            put("end", part.endTime.toString())
                        })
                    }
                })
            }
        }
        val offset = point.offset()
        return listOf(
            record(
                id = "$SOURCE:$uid",
                uid = uid,
                kind = RecordKind.SLEEP,
                start = start,
                end = end,
                offset = offset,
                updated = point.updateTime,
                data = data,
                // A night belongs to the day you wake up on.
                day = maxOf(start, end).atOffset(offset).toLocalDate()
            )
        )
    }

    fun heartRate(point: HealthDataPoint): List<StoredRecord> {
        val uid = point.uid
        val series = point.getValue(DataType.HeartRateType.SERIES_DATA).orEmpty()
        val mean = point.getValue(DataType.HeartRateType.HEART_RATE)
            ?: series.takeIf { it.isNotEmpty() }?.map { it.heartRate }?.average()?.toFloat()
            ?: return emptyList()

        val data = JsonObject().apply {
            put("mean_bpm", mean)
            put("min_bpm", point.getValue(DataType.HeartRateType.MIN_HEART_RATE))
            put("max_bpm", point.getValue(DataType.HeartRateType.MAX_HEART_RATE))
            put("sample_count", maxOf(series.size, 1))
        }
        val streams = if (series.isEmpty()) emptyMap() else mapOf(
            StreamName.SAMPLES to table(
                listOf("t_ms", "heart_rate_bpm", "min_bpm", "max_bpm"),
                series.map { listOf(it.startTime.toEpochMilli(), it.heartRate, it.min, it.max) }
            )
        )
        return listOf(
            record(
                id = "$SOURCE:$uid",
                uid = uid,
                kind = RecordKind.HEART_RATE,
                start = point.startTime,
                end = point.endTime ?: point.startTime,
                offset = point.offset(),
                updated = point.updateTime,
                data = data,
                streams = streams
            )
        )
    }

    /** Samsung only gives step totals, so each day is one record with an id made from its date. */
    fun steps(date: LocalDate, count: Long, zone: ZoneId, readAt: Instant): StoredRecord {
        val start = date.atStartOfDay(zone)
        return record(
            id = "$SOURCE:steps:$date",
            uid = "steps:$date",
            kind = RecordKind.STEPS,
            start = start.toInstant(),
            end = date.plusDays(1).atStartOfDay(zone).toInstant(),
            offset = start.offset,
            updated = readAt,
            data = JsonObject().apply { put("count", count) },
            day = date
        )
    }

    private fun record(
        id: String,
        uid: String,
        kind: String,
        start: Instant,
        end: Instant,
        offset: ZoneOffset,
        updated: Instant?,
        data: JsonObject,
        day: LocalDate = start.atOffset(offset).toLocalDate(),
        streams: Map<String, String> = emptyMap()
    ) = StoredRecord(
        id = id,
        sourceUid = uid,
        kind = kind,
        source = SOURCE,
        startMs = start.toEpochMilli(),
        endMs = maxOf(start, end).toEpochMilli(),
        utcOffsetSeconds = offset.totalSeconds,
        updatedMs = (updated ?: maxOf(start, end)).toEpochMilli(),
        day = day.toString(),
        dataJson = data.toString(),
        streams = streams
    )

    private fun HealthDataPoint.offset(): ZoneOffset =
        zoneOffset ?: ZoneId.systemDefault().rules.getOffset(startTime)

    private fun table(fields: List<String>, rows: List<List<Number?>>): String = JsonObject().apply {
        add("fields", JsonArray().apply { fields.forEach { add(it) } })
        add("rows", JsonArray().apply {
            rows.forEach { row -> add(JsonArray().apply { row.forEach { add(it.toJson()) } }) }
        })
    }.toString()

    private fun Number?.toJson() =
        if (this == null || !toDouble().isFinite()) JsonNull.INSTANCE else JsonPrimitive(this)

    /** Leaves out values Samsung did not provide, so a missing value is never read as zero. */
    private fun JsonObject.put(name: String, value: Any?) {
        when (value) {
            null -> Unit
            is Number -> if (value.toDouble().isFinite()) addProperty(name, value)
            else -> addProperty(name, value.toString())
        }
    }
}
