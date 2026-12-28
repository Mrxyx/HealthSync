package com.healthsync.sync

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.healthsync.converter.GpxGenerator
import com.healthsync.data.local.HealthSyncDatabase
import com.healthsync.data.local.SettingsRepository
import com.healthsync.export.FakeSamsungHealth
import com.healthsync.samsung.SamsungHealthConnectionManager
import com.healthsync.samsung.SamsungHealthRepository
import com.healthsync.strava.StravaAuthManager
import com.healthsync.strava.StravaUploadService
import com.healthsync.strava.api.StravaApi
import com.samsung.android.sdk.health.data.data.ChangeType
import com.samsung.android.sdk.health.data.data.HealthDataPoint
import com.samsung.android.sdk.health.data.data.entries.ExerciseSession
import com.samsung.android.sdk.health.data.request.DataType
import com.samsung.android.sdk.health.data.request.DataTypes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
class SyncManagerTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val samsung = FakeSamsungHealth()
    private val database = Room.inMemoryDatabaseBuilder(context, HealthSyncDatabase::class.java).build()
    private val syncManager: SyncManager

    init {
        val connection = SamsungHealthConnectionManager(context)
        SamsungHealthConnectionManager::class.java.getDeclaredField("healthDataStore")
            .apply { isAccessible = true }.set(connection, samsung.store)
        val api = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(StravaApi::class.java)) { _, method, _ ->
            error("Not faked: ${method.name}")
        } as StravaApi
        syncManager = SyncManager(
            SamsungHealthRepository(connection),
            StravaUploadService(api, StravaAuthManager(context, api), GpxGenerator()),
            database.syncedExerciseDao(),
            SettingsRepository(context)
        )
    }

    @After
    fun close() = database.close()

    @Test
    fun `only the first check reads everything`() = runBlocking {
        val now = Instant.now().truncatedTo(ChronoUnit.MILLIS)
        samsung.entries[DataTypes.EXERCISE.name] = mutableListOf(run(now.minusSeconds(90_000)))
        val progress = mutableListOf<Int>()
        assertEquals(1, syncManager.discoverNewExercises { progress += it }.getOrThrow())
        assertEquals(listOf(1), progress)
        assertEquals(listOf("readData"), samsung.calls)

        samsung.calls.clear()
        samsung.changes[DataTypes.EXERCISE.name] = listOf(
            FakeSamsungHealth.change(ChangeType.UPSERT, run(now.minusSeconds(7200)), null),
            FakeSamsungHealth.change(ChangeType.DELETE, null, "old")
        )
        assertEquals(1, syncManager.discoverNewExercises().getOrThrow())
        assertEquals(listOf("readChanges"), samsung.calls)
        assertEquals(2, syncManager.allExercises.first().size)

        // Seeing the same change again must not add it twice.
        assertEquals(0, syncManager.discoverNewExercises().getOrThrow())
    }

    private fun run(start: Instant): HealthDataPoint {
        val type = DataType.ExerciseType.PredefinedExerciseType.RUNNING
        val session = ExerciseSession.builder()
            .setStartTime(start).setEndTime(start.plusSeconds(1800)).setDuration(Duration.ofMinutes(30))
            .setExerciseType(type).setCalories(200f).build()
        return HealthDataPoint.builder()
            .setStartTime(start, ZoneOffset.UTC).setEndTime(start.plusSeconds(1800), ZoneOffset.UTC)
            .addFieldData(DataType.ExerciseType.EXERCISE_TYPE, type)
            .addFieldData(DataType.ExerciseType.SESSIONS, listOf(session))
            .build()
    }
}
