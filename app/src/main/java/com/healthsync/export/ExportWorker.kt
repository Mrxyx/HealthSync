package com.healthsync.export

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.healthsync.data.local.SettingsRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

/** Reads what changed in Samsung Health and updates the files in the user's folder. */
@HiltWorker
class ExportWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted workerParams: WorkerParameters,
    private val importer: HealthRecordImporter,
    private val exporter: FileExporter,
    private val settings: SettingsRepository
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result = running.withLock {
        if (settings.samsungConnected.first() == false) return@withLock Result.success()
        val folderUri = settings.exportFolder.first() ?: return@withLock Result.success()
        try {
            val kinds = importer.importAll(::report)
            check(kinds.isNotEmpty()) { "没有读取三星健康数据的权限" }
            val folder = DocumentTreeFolder(applicationContext.contentResolver, Uri.parse(folderUri))
            val days = exporter.exportPending(folder, ::report)
            settings.setExportResult(System.currentTimeMillis(), null)
            Log.i(TAG, "Exported $days days (${kinds.joinToString()})")
            Result.success()
        } catch (e: CancellationException) {
            // Android stops long work; everything finished so far is kept.
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Export failed", e)
            settings.setExportResult(System.currentTimeMillis(), e.message ?: e.javaClass.simpleName)
            if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
        }
    }

    private var reportedAt = 0L
    private var reported: ExportProgress? = null

    /** Shows progress on the screen, but not for every single file: each report is a database write. */
    private suspend fun report(progress: ExportProgress) {
        val now = SystemClock.elapsedRealtime()
        val samePhase = reported?.javaClass == progress.javaClass &&
            (reported as? ExportProgress.Reading)?.kind == (progress as? ExportProgress.Reading)?.kind
        if (samePhase && now - reportedAt < REPORT_INTERVAL_MS) return
        reportedAt = now
        reported = progress
        setProgress(progress.toData())
    }

    companion object {
        private const val TAG = "ExportWorker"
        private const val DAILY_WORK = "healthsync_daily_export"
        private const val MAX_RETRIES = 2
        private const val REPORT_INTERVAL_MS = 300L

        /** On every export, so that the screen can follow both the manual and the daily one. */
        const val TAG_ANY = "healthsync_export"
        const val MANUAL_WORK = "healthsync_manual_export"

        /** A manual and a daily export must not write the same files at once. */
        private val running = Mutex()

        fun runNow(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                MANUAL_WORK,
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<ExportWorker>().addTag(TAG_ANY).addTag(MANUAL_WORK).build()
            )
        }

        fun stop(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(MANUAL_WORK)
        }

        fun setDaily(context: Context, enabled: Boolean) {
            val workManager = WorkManager.getInstance(context)
            if (!enabled) {
                workManager.cancelUniqueWork(DAILY_WORK)
                return
            }
            workManager.enqueueUniquePeriodicWork(
                DAILY_WORK,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ExportWorker>(1, TimeUnit.DAYS)
                    .addTag(TAG_ANY)
                    .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                    .build()
            )
        }
    }
}
