package com.healthsync.export

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.healthsync.data.local.HealthRecordDatabase
import com.healthsync.data.model.RecordKind
import com.healthsync.data.model.StoredRecord
import com.healthsync.data.model.StreamName
import com.healthsync.samsung.RecordChanges
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
class HealthRecordStoreTest {

    private val database = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext(),
        HealthRecordDatabase::class.java
    ).build()
    private val dao = database.healthRecordDao()
    private val store = HealthRecordStore(database)

    @After
    fun close() = database.close()

    @Test
    fun `a new workout schedules its day and month`() = runBlocking {
        save(workout())

        assertEquals(listOf("2:2026-12-27", "3:2026-12"), dao.pendingExports())
        assertEquals(listOf("samsung_health:a#0"), dao.recordsOfDay("2026-12-27").map { it.id })
        assertEquals(1, dao.recordsOfMonth("2026-12").size)
        assertEquals("table", store.streamJson("samsung_health:a#0", StreamName.SAMPLES))
    }

    @Test
    fun `reading the same workout again schedules nothing`() = runBlocking {
        save(workout())
        clearTasks()
        save(workout())

        assertEquals(emptyList<String>(), dao.pendingExports())
        assertEquals("table", store.streamJson("samsung_health:a#0", StreamName.SAMPLES))
    }

    @Test
    fun `a workout moved to another day removes its old files`() = runBlocking {
        save(workout())
        clearTasks()
        save(workout(day = "2026-11-30"))

        assertEquals(
            listOf(
                "1:routes/exercise-2026-12-27-a_0.gpx",
                "1:samples/exercise-2026-12-27-a_0.jsonl",
                "2:2026-11-30", "2:2026-12-27",
                "3:2026-11", "3:2026-12"
            ),
            dao.pendingExports()
        )
    }

    @Test
    fun `a deleted workout is gone with its samples`() = runBlocking {
        save(workout())
        store.apply(RecordChanges(emptyList(), setOf("a")))

        assertEquals(0, dao.recordsOfDay("2026-12-27").size)
        assertNull(store.streamJson("samsung_health:a#0", StreamName.SAMPLES))
    }

    @Test
    fun `unchanged steps are not exported again but new steps are`() = runBlocking {
        save(steps(count = 100, readAt = 1))
        clearTasks()
        save(steps(count = 100, readAt = 2))
        assertEquals(emptyList<String>(), dao.pendingExports())

        save(steps(count = 200, readAt = 3))
        assertEquals(listOf("2:2026-12-27", "3:2026-12"), dao.pendingExports())
    }

    private suspend fun save(record: StoredRecord) =
        store.apply(RecordChanges(listOf(record), setOf(record.sourceUid)))

    private suspend fun clearTasks() = dao.pendingExports().forEach { dao.removePendingExport(it) }

    private fun workout(day: String = "2026-12-27") = StoredRecord(
        id = "samsung_health:a#0", sourceUid = "a", kind = RecordKind.EXERCISE, source = "samsung_health",
        startMs = 1, endMs = 2, utcOffsetSeconds = 0, updatedMs = 3, day = day, dataJson = "{}",
        streams = mapOf(StreamName.SAMPLES to "table")
    )

    private fun steps(count: Int, readAt: Long) = StoredRecord(
        id = "samsung_health:steps:2026-12-27", sourceUid = "steps:2026-12-27", kind = RecordKind.STEPS,
        source = "samsung_health", startMs = 1, endMs = 2, utcOffsetSeconds = 0, updatedMs = readAt,
        day = "2026-12-27", dataJson = "{\"count\":$count}"
    )
}
