package com.healthsync.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.healthsync.data.local.ExportResult
import com.healthsync.data.local.SettingsRepository
import com.healthsync.data.local.SyncedExerciseEntity
import com.healthsync.data.model.SyncStatus
import com.healthsync.export.ExportProgress
import com.healthsync.export.ExportWorker
import com.healthsync.export.HealthRecordStore
import com.healthsync.samsung.ConnectionState
import com.healthsync.samsung.SamsungHealthConnectionManager
import com.healthsync.strava.AthleteInfo
import com.healthsync.strava.StravaAuthManager
import com.healthsync.sync.SyncManager
import com.healthsync.sync.SyncStats
import com.healthsync.sync.SyncWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    private val samsungHealthConnectionManager: SamsungHealthConnectionManager,
    private val stravaAuthManager: StravaAuthManager,
    private val syncManager: SyncManager,
    private val settingsRepository: SettingsRepository,
    private val healthRecordStore: HealthRecordStore,
    @ApplicationContext private val appContext: Context
) : ViewModel() {

    val samsungHealthState: StateFlow<ConnectionState> = samsungHealthConnectionManager.connectionState

    val isStravaConnected: StateFlow<Boolean> = stravaAuthManager.isAuthenticated.state(false)
    val stravaAthlete: StateFlow<AthleteInfo?> = stravaAuthManager.currentAthlete.state(null)

    val exercises: StateFlow<List<SyncedExerciseEntity>> = syncManager.allExercises.state(emptyList())

    /** Counted from the list, so the numbers always match what is on the screen. */
    val syncStats: StateFlow<SyncStats> = syncManager.allExercises.map { all ->
        SyncStats(
            pending = all.count { it.syncStatus == SyncStatus.PENDING },
            synced = all.count { it.syncStatus == SyncStatus.SYNCED },
            error = all.count { it.syncStatus == SyncStatus.ERROR }
        )
    }.state(SyncStats(0, 0, 0))

    val autoSyncEnabled: StateFlow<Boolean> = settingsRepository.autoSyncEnabled.state(false)

    val exportFolder: StateFlow<String?> = settingsRepository.exportFolder.state(null)
    val dailyExportEnabled: StateFlow<Boolean> = settingsRepository.dailyExportEnabled.state(false)
    val lastExport: StateFlow<ExportResult?> = settingsRepository.lastExport.state(null)

    val exportStatus: StateFlow<ExportStatus> = WorkManager.getInstance(appContext)
        .getWorkInfosByTagFlow(ExportWorker.TAG_ANY)
        .map { infos ->
            val running = infos.firstOrNull { it.state == WorkInfo.State.RUNNING }
            // The daily export is always waiting for its next turn, so only a waiting manual one counts.
            val waiting = infos.any { ExportWorker.MANUAL_WORK in it.tags && !it.state.isFinished }
            ExportStatus(running != null || waiting, running?.let { ExportProgress.fromData(it.progress) })
        }
        .state(ExportStatus(false, null))

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private var connectJob: Job? = null
    private var refreshJob: Job? = null
    private var syncJob: Job? = null

    init {
        connectJob = viewModelScope.launch {
            if (settingsRepository.samsungConnected.first() == true) {
                samsungHealthConnectionManager.reconnect()
                    .onSuccess { discoverExercises(announce = false) }
                    .onFailure { showError(it) }
            }
        }
    }

    fun connectSamsungHealth(activity: Activity) {
        connectJob?.cancel()
        connectJob = viewModelScope.launch {
            samsungHealthConnectionManager.connect(activity)
                .onSuccess {
                    settingsRepository.setSamsungConnected(true)
                    discoverExercises()
                }
                .onFailure { showError(it) }
        }
    }

    /**
     * Stop reading Samsung Health, or stop waiting for it to connect. Samsung offers no way to give the permission back from
     * here, so the background jobs check this setting before they read anything.
     */
    fun disconnectSamsungHealth() {
        connectJob?.cancel()
        refreshJob?.cancel()
        _uiState.update { it.copy(isRefreshing = false) }
        stopUploading()
        ExportWorker.stop(appContext)
        samsungHealthConnectionManager.disconnect()
        viewModelScope.launch { settingsRepository.setSamsungConnected(false) }
    }

    fun getStravaAuthIntent() = stravaAuthManager.buildAuthIntent()

    fun disconnectStrava() {
        stopUploading()
        viewModelScope.launch { stravaAuthManager.logout() }
    }

    // A cancelled job may still wait for Samsung Health to answer, so whoever cancels it
    // updates the screen, and the job itself touches nothing any more.
    private fun stopUploading() {
        syncJob?.cancel()
        _uiState.update { it.copy(syncingExerciseId = null, uploading = null) }
    }

    /**
     * Look for new exercises. They appear in the list as they are read.
     */
    fun discoverExercises(announce: Boolean = true) {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true, readCount = 0) }
            val result = syncManager.discoverNewExercises { read ->
                if (isActive) _uiState.update { it.copy(readCount = read) }
            }
            ensureActive()
            _uiState.update { it.copy(isRefreshing = false) }
            result
                .onSuccess { count ->
                    if (count > 0) showMessage("发现 $count 个新运动") else if (announce) showMessage("没有新运动")
                }
                .onFailure { showError(it) }
        }
    }

    fun syncExercise(exerciseId: String) {
        if (syncJob?.isActive == true) return
        syncJob = viewModelScope.launch {
            _uiState.update { it.copy(syncingExerciseId = exerciseId) }
            val result = syncManager.syncExercise(exerciseId)
            ensureActive()
            _uiState.update { it.copy(syncingExerciseId = null) }
            result.onSuccess { showMessage("已上传到 Strava") }.onFailure { showError(it) }
        }
    }

    fun syncAllPending() {
        if (syncJob?.isActive == true) return
        syncJob = viewModelScope.launch {
            val result = syncManager.syncAllPending { done, total ->
                ensureActive()
                _uiState.update { it.copy(uploading = done + 1 to total) }
            }
            ensureActive()
            _uiState.update { it.copy(uploading = null) }
            showMessage("上传完成：${result.success}/${result.total} 成功")
        }
    }

    fun toggleAutoSync(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAutoSyncEnabled(enabled)
            if (enabled) SyncWorker.schedule(appContext) else SyncWorker.cancel(appContext)
        }
    }

    /**
     * Remember the folder the user picked and fill it
     */
    fun chooseExportFolder(folder: Uri) {
        // Keeps the permission after a restart, so that the daily export can write.
        appContext.contentResolver.takePersistableUriPermission(
            folder,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
        viewModelScope.launch {
            settingsRepository.setExportFolder(folder.toString())
            healthRecordStore.exportEverythingAgain()
            ExportWorker.runNow(appContext)
        }
    }

    fun exportNow() = ExportWorker.runNow(appContext)

    fun toggleDailyExport(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setDailyExportEnabled(enabled)
            ExportWorker.setDaily(appContext, enabled)
        }
    }

    fun clearMessage() = _uiState.update { it.copy(message = null) }

    private fun showMessage(text: String) = _uiState.update { it.copy(message = text) }

    private fun showError(error: Throwable) = showMessage("出错了：${error.message ?: "未知错误"}")

    private fun <T> Flow<T>.state(initial: T): StateFlow<T> =
        stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initial)
}

/** Whether an export is running or about to, and what it is doing. */
data class ExportStatus(val active: Boolean, val progress: ExportProgress?)

data class UiState(
    val isRefreshing: Boolean = false,
    val readCount: Int = 0,
    val syncingExerciseId: String? = null,
    /** Which upload is running, out of how many. */
    val uploading: Pair<Int, Int>? = null,
    val message: String? = null
)
