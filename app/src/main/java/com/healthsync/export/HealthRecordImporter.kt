package com.healthsync.export

import com.healthsync.data.local.HealthRecordDao
import com.healthsync.data.local.ImportStateEntity
import com.healthsync.data.model.RecordKind
import com.healthsync.samsung.HealthRecordReader
import com.healthsync.samsung.RecordChanges
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Copies Samsung Health data into the phone's record store. The first run reads the whole
 * history and can be interrupted at any point; later runs read only what changed.
 */
@Singleton
class HealthRecordImporter @Inject constructor(
    private val reader: HealthRecordReader,
    private val store: HealthRecordStore,
    private val dao: HealthRecordDao
) {
    /** @return the kinds that could be read. */
    suspend fun importAll(onProgress: suspend (ExportProgress) -> Unit = {}): Set<String> {
        val kinds = reader.readableKinds()
        kinds.forEachIndexed { index, kind ->
            var count = 0
            suspend fun report(added: Int, readTo: String?) {
                count += added
                onProgress(ExportProgress.Reading(kind, index + 1, kinds.size, count, readTo))
            }
            report(0, null)
            if (kind == RecordKind.STEPS) importSteps(::report) else importEntries(kind, ::report)
        }
        return kinds
    }

    private suspend fun importEntries(kind: String, report: suspend (Int, String?) -> Unit) {
        var state = dao.importState(kind) ?: ImportStateEntity(
            kind = kind,
            changesSinceMs = Instant.now().toEpochMilli(),
            historyReadTo = null,
            historyDone = false
        ).also { dao.saveImportState(it) }

        if (!state.historyDone) {
            val from = state.historyReadTo?.let(LocalDateTime::parse) ?: EARLIEST.atStartOfDay()
            reader.readAll(kind, from) { page, lastStart ->
                store.apply(page)
                if (lastStart != null) {
                    state = state.copy(historyReadTo = lastStart.toString())
                    dao.saveImportState(state)
                }
                report(page.upserts.size, lastStart?.toLocalDate()?.toString())
            }
            state = state.copy(historyDone = true)
            dao.saveImportState(state)
        }

        val readAt = Instant.now()
        val since = Instant.ofEpochMilli(state.changesSinceMs).minus(OVERLAP)
        reader.readChanges(kind, since) {
            store.apply(it)
            report(it.upserts.size, null)
        }
        dao.saveImportState(state.copy(changesSinceMs = readAt.toEpochMilli()))
    }

    private suspend fun importSteps(report: suspend (Int, String?) -> Unit) {
        val today = LocalDate.now()
        val readTo = dao.importState(RecordKind.STEPS)?.historyReadTo?.let(LocalDate::parse)

        // A watch can deliver steps days late, so recent days are read again every time.
        var from = readTo?.minusDays(LATE_STEP_DAYS) ?: EARLIEST
        while (!from.isAfter(today)) {
            val to = minOf(from.plusYears(1).minusDays(1), today)
            val days = reader.readSteps(from, to)
            // Every uid in the range is listed, so that a day whose steps are gone is removed.
            val uids = generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }
                .map { "steps:$it" }.toSet()
            store.apply(RecordChanges(days, uids))
            dao.saveImportState(
                ImportStateEntity(RecordKind.STEPS, Instant.now().toEpochMilli(), to.toString(), to == today)
            )
            report(days.size, to.toString())
            from = to.plusDays(1)
        }
    }

    private companion object {
        /** Before Samsung released its first health app, so nothing older can exist. */
        val EARLIEST: LocalDate = LocalDate.of(2012, 1, 1)
        val OVERLAP: Duration = Duration.ofHours(1)
        const val LATE_STEP_DAYS = 14L
    }
}
