package com.healthsync.sync

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.healthsync.data.local.SettingsRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Background worker for automatic sync
 */
@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted workerParams: WorkerParameters,
    private val syncManager: SyncManager,
    private val settingsRepository: SettingsRepository
) : CoroutineWorker(context, workerParams) {

    private val tag = "SyncWorker"

    override suspend fun doWork(): Result {
        if (settingsRepository.samsungConnected.first() == false) return Result.success()
        Log.i(tag, "Starting automatic sync")

        return try {
            // Discover new exercises
            val discoverResult = syncManager.discoverNewExercises()
            discoverResult.onFailure { error ->
                Log.w(tag, "Failed to discover exercises", error)
            }

            // Sync pending exercises
            val syncResult = syncManager.syncAllPending()
            Log.i(tag, "Sync complete: ${syncResult.success}/${syncResult.total} synced")

            if (syncResult.error > 0) {
                // Retry on next scheduled run
                Result.retry()
            } else {
                Result.success()
            }
        } catch (e: Exception) {
            Log.e(tag, "Sync worker failed", e)
            Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "healthsync_auto_sync"

        /**
         * Schedule periodic background sync
         */
        fun schedule(context: Context, intervalHours: Long = 6) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()

            val workRequest = PeriodicWorkRequestBuilder<SyncWorker>(
                intervalHours, TimeUnit.HOURS
            )
                .setConstraints(constraints)
                .setInitialDelay(1, TimeUnit.MINUTES)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                workRequest
            )

            Log.i("SyncWorker", "Scheduled periodic sync every $intervalHours hours")
        }

        /**
         * Cancel scheduled sync
         */
        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
            Log.i("SyncWorker", "Cancelled periodic sync")
        }
    }
}
