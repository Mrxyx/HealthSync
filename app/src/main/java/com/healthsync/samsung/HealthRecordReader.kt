package com.healthsync.samsung

import com.healthsync.data.model.RecordKind
import com.healthsync.data.model.StoredRecord
import com.samsung.android.sdk.health.data.HealthDataStore
import com.samsung.android.sdk.health.data.data.ChangeType
import com.samsung.android.sdk.health.data.data.HealthDataPoint
import com.samsung.android.sdk.health.data.permission.AccessType
import com.samsung.android.sdk.health.data.permission.Permission
import com.samsung.android.sdk.health.data.request.DataType
import com.samsung.android.sdk.health.data.request.DataTypes
import com.samsung.android.sdk.health.data.request.InstantTimeFilter
import com.samsung.android.sdk.health.data.request.LocalTimeFilter
import com.samsung.android.sdk.health.data.request.LocalTimeGroup
import com.samsung.android.sdk.health.data.request.LocalTimeGroupUnit
import com.samsung.android.sdk.health.data.request.Ordering
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** What one page of changes says to do. Upserts replace everything stored for their source id. */
data class RecordChanges(
    val upserts: List<StoredRecord>,
    val replacedUids: Set<String>
)

/** Reads every supported kind of record from Samsung Health, a page at a time. */
@Singleton
class HealthRecordReader @Inject constructor(
    private val connectionManager: SamsungHealthConnectionManager
) {
    /** The kinds the user allows the app to read. */
    suspend fun readableKinds(): Set<String> {
        val wanted = PERMISSIONS.values.toSet()
        val granted = connectionManager.requireDataStore().getGrantedPermissions(wanted)
        return PERMISSIONS.filterValues { it in granted }.keys
    }

    /** Reads all entries that start at or after [from], oldest first. */
    suspend fun readAll(
        kind: String,
        from: LocalDateTime,
        onPage: suspend (records: RecordChanges, lastStart: LocalDateTime?) -> Unit
    ) {
        val store = connectionManager.requireDataStore()
        var pageToken: String? = null
        do {
            val builder = readBuilder(kind)
                .setLocalTimeFilter(LocalTimeFilter.since(from))
                .setOrdering(Ordering.ASC)
                .setPageSize(PAGE_SIZE)
            pageToken?.let { builder.setPageToken(it) }
            val response = store.readData(builder.build())
            val points = response.dataList
            onPage(
                RecordChanges(
                    upserts = points.flatMap { map(kind, it) },
                    replacedUids = points.map { it.uid }.toSet()
                ),
                points.lastOrNull()?.getStartLocalDateTime()
            )
            pageToken = response.pageToken
        } while (!pageToken.isNullOrEmpty())
    }

    /** Reads everything added, edited or deleted since [since]. */
    suspend fun readChanges(
        kind: String,
        since: Instant,
        onPage: suspend (RecordChanges) -> Unit
    ) {
        val store = connectionManager.requireDataStore()
        var pageToken: String? = null
        do {
            val builder = changeBuilder(kind)
                .setChangeTimeFilter(InstantTimeFilter.since(since))
                .setPageSize(PAGE_SIZE)
            pageToken?.let { builder.setPageToken(it) }
            val response = store.readChanges(builder.build())

            // The last change to an entry wins if a page mentions it more than once.
            val latest = LinkedHashMap<String, HealthDataPoint?>()
            response.dataList.sortedBy { it.changeTime }.forEach { change ->
                if (change.changeType == ChangeType.DELETE) {
                    change.deleteDataUid?.let { latest[it] = null }
                } else {
                    change.upsertDataPoint.let { latest[it.uid] = it }
                }
            }
            onPage(RecordChanges(latest.values.filterNotNull().flatMap { map(kind, it) }, latest.keys.toSet()))
            pageToken = response.pageToken
        } while (!pageToken.isNullOrEmpty())
    }

    /** Reads daily step totals from [from] up to and including [to]. Days without steps are left out. */
    suspend fun readSteps(from: LocalDate, to: LocalDate): List<StoredRecord> {
        val store = connectionManager.requireDataStore()
        val zone = ZoneId.systemDefault()
        val readAt = Instant.now()
        val records = mutableListOf<StoredRecord>()
        var pageToken: String? = null
        do {
            val builder = DataType.StepsType.TOTAL.requestBuilder.setLocalTimeFilterWithGroup(
                LocalTimeFilter.of(from.atStartOfDay(), to.plusDays(1).atStartOfDay()),
                LocalTimeGroup.of(LocalTimeGroupUnit.DAILY, 1)
            )
            pageToken?.let { builder.setPageToken(it) }
            val response = store.aggregateData(builder.build())
            response.dataList.forEach { day ->
                val count = day.value ?: 0L
                if (count > 0) {
                    records += HealthRecordMapper.steps(day.startTime.atZone(zone).toLocalDate(), count, zone, readAt)
                }
            }
            pageToken = response.pageToken
        } while (!pageToken.isNullOrEmpty())
        return records
    }

    private fun map(kind: String, point: HealthDataPoint): List<StoredRecord> = when (kind) {
        RecordKind.EXERCISE -> HealthRecordMapper.exercise(point)
        RecordKind.SLEEP -> HealthRecordMapper.sleep(point)
        RecordKind.HEART_RATE -> HealthRecordMapper.heartRate(point)
        else -> error("Unsupported kind: $kind")
    }

    private fun readBuilder(kind: String) = when (kind) {
        RecordKind.EXERCISE -> DataTypes.EXERCISE.readDataRequestBuilder
        RecordKind.SLEEP -> DataTypes.SLEEP.readDataRequestBuilder
        RecordKind.HEART_RATE -> DataTypes.HEART_RATE.readDataRequestBuilder
        else -> error("Unsupported kind: $kind")
    }

    private fun changeBuilder(kind: String) = when (kind) {
        RecordKind.EXERCISE -> DataTypes.EXERCISE.changedDataRequestBuilder
        RecordKind.SLEEP -> DataTypes.SLEEP.changedDataRequestBuilder
        RecordKind.HEART_RATE -> DataTypes.HEART_RATE.changedDataRequestBuilder
        else -> error("Unsupported kind: $kind")
    }

    companion object {
        private const val PAGE_SIZE = 100

        /** The permission each kind needs before the app can read it. */
        val PERMISSIONS: Map<String, Permission> = mapOf(
            RecordKind.EXERCISE to Permission.of(DataTypes.EXERCISE, AccessType.READ),
            RecordKind.SLEEP to Permission.of(DataTypes.SLEEP, AccessType.READ),
            RecordKind.STEPS to Permission.of(DataTypes.STEPS, AccessType.READ),
            RecordKind.HEART_RATE to Permission.of(DataTypes.HEART_RATE, AccessType.READ)
        )
    }
}
