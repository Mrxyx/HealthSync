package com.healthsync.export

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.healthsync.data.local.HealthRecordDatabase
import com.healthsync.samsung.HealthRecordReader
import com.healthsync.samsung.SamsungHealthConnectionManager
import com.samsung.android.sdk.health.data.data.ChangeType
import com.samsung.android.sdk.health.data.data.HealthDataPoint
import com.samsung.android.sdk.health.data.data.entries.ExerciseLocation
import com.samsung.android.sdk.health.data.data.entries.ExerciseLog
import com.samsung.android.sdk.health.data.data.entries.ExerciseSession
import com.samsung.android.sdk.health.data.data.entries.HeartRate
import com.samsung.android.sdk.health.data.data.entries.SleepSession
import com.samsung.android.sdk.health.data.request.DataType
import com.samsung.android.sdk.health.data.request.DataTypes
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Samsung Health entries in, finished files out, through the real database and Rust library. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
class ExportEndToEndTest {

    private val samsung = FakeSamsungHealth()
    private val database = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext(), HealthRecordDatabase::class.java
    ).build()
    private val store = HealthRecordStore(database)
    private val importer = HealthRecordImporter(reader(), store, database.healthRecordDao())
    private val exporter = FileExporter(database.healthRecordDao(), store)
    private val folder = MemoryFolder()

    @After
    fun close() = database.close()

    @Test
    fun `every kind ends up in the files`() = runBlocking {
        fillSamsungHealth()
        export()

        assertEquals(
            setOf(
                "records/2026-12.jsonl",
                "routes/exercise-2026-12-26-run_0.gpx",
                "samples/exercise-2026-12-26-run_0.jsonl",
                "samples/heart_rate-2026-12-26.jsonl",
                "summary/2026-12-26.md"
            ),
            folder.files.keys
        )
        val summary = folder.files.getValue("summary/2026-12-26.md")
        listOf("## Sleep", "deep 1 h 00 min", "9000 steps", "running, 42 min", "7.20 km", "## Heart rate")
            .forEach { assertTrue("$it missing in\n$summary", it in summary) }
        assertTrue("\"kind\":\"sleep\"" in folder.files.getValue("records/2026-12.jsonl"))
    }

    @Test
    fun `a workout with GPS keeps its heart rate, cadence and power`() = runBlocking {
        fillSamsungHealth()
        export()

        val sample = folder.files.getValue("samples/exercise-2026-12-26-run_0.jsonl")
        assertTrue(sample, "\"heart_rate_bpm\":150.0" in sample && "\"cadence_per_min\":170.0" in sample && "\"power_w\":240.0" in sample)
        val route = folder.files.getValue("routes/exercise-2026-12-26-run_0.gpx")
        assertTrue(route, "lat=\"31.2\" lon=\"121.5\"" in route)
    }

    @Test
    fun `an interrupted first read is finished by the next run`() = runBlocking {
        fillSamsungHealth()
        samsung.failOnce = DataTypes.SLEEP.name
        assertTrue(runCatching { importer.importAll() }.isFailure)
        export()

        assertTrue("## Sleep" in folder.files.getValue("summary/2026-12-26.md"))
    }

    @Test
    fun `a second run without changes writes nothing`() = runBlocking {
        fillSamsungHealth()
        export()
        folder.writes = 0
        export()
        assertEquals(0, folder.writes)
    }

    @Test
    fun `a workout deleted in Samsung Health disappears from the files`() = runBlocking {
        fillSamsungHealth()
        export()
        samsung.changes[DataTypes.EXERCISE.name] =
            listOf(FakeSamsungHealth.change(ChangeType.DELETE, null, "run"))
        export()

        assertTrue(folder.files.keys.none { "exercise" in it })
        assertTrue("## Workouts" !in folder.files.getValue("summary/2026-12-26.md"))
    }

    private suspend fun export() {
        importer.importAll()
        exporter.exportPending(folder)
    }

    private fun reader(): HealthRecordReader {
        val connection = SamsungHealthConnectionManager(ApplicationProvider.getApplicationContext())
        SamsungHealthConnectionManager::class.java.getDeclaredField("healthDataStore")
            .apply { isAccessible = true }
            .set(connection, samsung.store)
        return HealthRecordReader(connection)
    }

    private fun fillSamsungHealth() {
        val start = Instant.parse("2026-12-26T07:00:00Z")
        val session = ExerciseSession.builder()
            .setStartTime(start).setEndTime(start.plusSeconds(2520)).setDuration(Duration.ofMinutes(42))
            .setExerciseType(DataType.ExerciseType.PredefinedExerciseType.RUNNING)
            .setDistance(7200f).setCalories(510f).setMeanHeartRate(148f).setMaxHeartRate(171f)
            .setLog(listOf(ExerciseLog.of(start, heartRate = 150f, cadence = 170f, count = null, power = 240f, speed = 3f)))
            .setRoute(listOf(ExerciseLocation.of(start, latitude = 31.2f, longitude = 121.5f, altitude = 4f, accuracy = 3f)))
            .build()
        add(DataTypes.EXERCISE, "run", start, start.plusSeconds(2520)) {
            addFieldData(DataType.ExerciseType.EXERCISE_TYPE, DataType.ExerciseType.PredefinedExerciseType.RUNNING)
            addFieldData(DataType.ExerciseType.SESSIONS, listOf(session))
        }

        val bed = Instant.parse("2026-12-25T23:00:00Z")
        val deep = SleepSession.SleepStage.of(bed, bed.plusSeconds(3600), DataType.SleepType.StageType.DEEP)
        add(DataTypes.SLEEP, "night", bed, bed.plusSeconds(25200)) {
            addFieldData(DataType.SleepType.DURATION, Duration.ofHours(7))
            addFieldData(
                DataType.SleepType.SESSIONS,
                listOf(SleepSession.of(bed, bed.plusSeconds(25200), Duration.ofHours(7), listOf(deep)))
            )
        }

        add(DataTypes.HEART_RATE, "pulse", start, start.plusSeconds(60)) {
            addFieldData(DataType.HeartRateType.HEART_RATE, 60f)
            addFieldData(DataType.HeartRateType.SERIES_DATA, listOf(HeartRate.of(60f, 58f, 62f, start, start.plusSeconds(60))))
        }
        samsung.steps[LocalDate.of(2026, 12, 26)] = 9000
    }

    private fun add(
        type: DataType, uid: String, start: Instant, end: Instant,
        fields: HealthDataPoint.Builder.() -> Unit
    ) {
        val point = HealthDataPoint.builder()
            .setStartTime(start, ZoneOffset.UTC).setEndTime(end, ZoneOffset.UTC).apply(fields).build()
        samsung.entries.getOrPut(type.name) { mutableListOf() } += FakeSamsungHealth.withUid(point, uid)
    }

    private class MemoryFolder : ExportFolder {
        val files = sortedMapOf<String, String>()
        var writes = 0
        override fun write(path: String, text: String) {
            files[path] = text
            writes++
        }
        override fun delete(path: String) {
            files.remove(path)
        }
    }
}
