package com.healthsync.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import com.healthsync.data.local.ExportResult
import com.healthsync.data.local.SyncedExerciseEntity
import com.healthsync.data.local.SettingsRepository
import com.healthsync.export.ExportWorker
import com.healthsync.export.HealthRecordStore
import com.healthsync.samsung.ConnectionState
import com.healthsync.samsung.SamsungHealthConnectionManager
import com.healthsync.strava.AthleteInfo
import com.healthsync.strava.StravaAuthManager
import com.healthsync.sync.SyncManager
import com.healthsync.sync.SyncStats
import com.healthsync.sync.SyncWorker
import com.samsung.android.sdk.health.data.HealthDataStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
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

    // Samsung Health connection state
    val samsungHealthState: StateFlow<ConnectionState> =
        samsungHealthConnectionManager.connectionState

    // Strava authentication state
    val isStravaConnected: StateFlow<Boolean> = stravaAuthManager.isAuthenticated
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val stravaAthlete: StateFlow<AthleteInfo?> = stravaAuthManager.currentAthlete
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    // Exercises list
    val exercises: StateFlow<List<SyncedExerciseEntity>> = syncManager.allExercises
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // UI State
    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    // Sync stats
    private val _syncStats = MutableStateFlow(SyncStats(0, 0, 0))
    val syncStats: StateFlow<SyncStats> = _syncStats.asStateFlow()

    // Auto-sync enabled
    val autoSyncEnabled: StateFlow<Boolean> = settingsRepository.autoSyncEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    // Export to files
    val exportFolder: StateFlow<String?> = settingsRepository.exportFolder
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val dailyExportEnabled: StateFlow<Boolean> = settingsRepository.dailyExportEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val lastExport: StateFlow<ExportResult?> = settingsRepository.lastExport
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val isExporting: StateFlow<Boolean> = WorkManager.getInstance(appContext)
        .getWorkInfosForUniqueWorkFlow(ExportWorker.MANUAL_WORK)
        .map { infos -> infos.any { !it.state.isFinished } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    init {
        refreshSyncStats()
    }

    /**
     * Connect to Samsung Health
     */
    fun connectSamsungHealth(activity: Activity) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)

            val result = samsungHealthConnectionManager.connect()
            result.fold(
                onSuccess = { dataStore ->
                    // Request permissions with activity
                    val permResult = samsungHealthConnectionManager.requestPermissions(activity, dataStore)
                    permResult.fold(
                        onSuccess = {
                            _uiState.value = _uiState.value.copy(isLoading = false)
                            discoverExercises()
                        },
                        onFailure = { error ->
                            _uiState.value = _uiState.value.copy(
                                isLoading = false,
                                error = error.message
                            )
                        }
                    )
                },
                onFailure = { error ->
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = error.message
                    )
                }
            )
        }
    }

    /**
     * Get Strava auth intent
     */
    fun getStravaAuthIntent() = stravaAuthManager.buildAuthIntent()

    /**
     * Disconnect from Strava
     */
    fun disconnectStrava() {
        viewModelScope.launch {
            stravaAuthManager.logout()
        }
    }

    /**
     * Discover new exercises from Samsung Health
     */
    fun discoverExercises() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)

            val result = syncManager.discoverNewExercises()
            result.fold(
                onSuccess = { count ->
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        message = if (count > 0) "发现 $count 个新运动" else "没有新运动"
                    )
                    refreshSyncStats()
                },
                onFailure = { error ->
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = error.message
                    )
                }
            )
        }
    }

    /**
     * Sync a single exercise
     */
    fun syncExercise(exerciseId: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(syncingExerciseId = exerciseId)

            val result = syncManager.syncExercise(exerciseId)
            result.fold(
                onSuccess = { activityId ->
                    _uiState.value = _uiState.value.copy(
                        syncingExerciseId = null,
                        message = "同步成功! Strava活动ID: $activityId"
                    )
                    refreshSyncStats()
                },
                onFailure = { error ->
                    _uiState.value = _uiState.value.copy(
                        syncingExerciseId = null,
                        error = error.message
                    )
                    refreshSyncStats()
                }
            )
        }
    }

    /**
     * Sync all pending exercises
     */
    fun syncAllPending() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)

            val result = syncManager.syncAllPending()
            _uiState.value = _uiState.value.copy(
                isLoading = false,
                message = "同步完成: ${result.success}/${result.total} 成功"
            )
            refreshSyncStats()
        }
    }

    /**
     * Toggle auto-sync
     */
    fun toggleAutoSync(context: android.content.Context, enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAutoSyncEnabled(enabled)

            if (enabled) {
                SyncWorker.schedule(context)
            } else {
                SyncWorker.cancel(context)
            }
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

    /**
     * Refresh sync statistics
     */
    private fun refreshSyncStats() {
        viewModelScope.launch {
            _syncStats.value = syncManager.getSyncStats()
        }
    }

    /**
     * Clear current message
     */
    fun clearMessage() {
        _uiState.value = _uiState.value.copy(message = null)
    }

    /**
     * Clear current error
     */
    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }
}

/**
 * UI State
 */
data class UiState(
    val isLoading: Boolean = false,
    val syncingExerciseId: String? = null,
    val message: String? = null,
    val error: String? = null
)
