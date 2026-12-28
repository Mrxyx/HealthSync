package com.healthsync.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

val Context.settingsDataStore by preferencesDataStore(name = "settings")
internal val AUTO_SYNC_ENABLED_KEY = booleanPreferencesKey("auto_sync_enabled")
private val SAMSUNG_CONNECTED_KEY = booleanPreferencesKey("samsung_connected")
private val EXERCISES_CHECKED_KEY = longPreferencesKey("exercises_checked_at")
private val EXPORT_FOLDER_KEY = stringPreferencesKey("export_folder")
private val DAILY_EXPORT_KEY = booleanPreferencesKey("daily_export_enabled")
private val EXPORT_TIME_KEY = longPreferencesKey("last_export_at")
private val EXPORT_ERROR_KEY = stringPreferencesKey("last_export_error")

/** How the most recent export ended. [error] is null when it worked. */
data class ExportResult(val atMs: Long, val error: String?)

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {

    val autoSyncEnabled: Flow<Boolean> = context.settingsDataStore.data
        .map { prefs -> prefs[AUTO_SYNC_ENABLED_KEY] ?: false }

    suspend fun setAutoSyncEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[AUTO_SYNC_ENABLED_KEY] = enabled
        }
    }

    /** Whether the user connected (true) or disconnected (false) Samsung Health. Null before either. */
    val samsungConnected: Flow<Boolean?> = context.settingsDataStore.data.map { it[SAMSUNG_CONNECTED_KEY] }

    /** When Samsung Health was last checked for new exercises. Null before the first full read. */
    val exercisesCheckedAt: Flow<Long?> = context.settingsDataStore.data.map { it[EXERCISES_CHECKED_KEY] }

    suspend fun setSamsungConnected(connected: Boolean) {
        context.settingsDataStore.edit { it[SAMSUNG_CONNECTED_KEY] = connected }
    }

    suspend fun setExercisesCheckedAt(atMs: Long) {
        context.settingsDataStore.edit { it[EXERCISES_CHECKED_KEY] = atMs }
    }

    /** Address of the folder the user picked for exports, or null before they picked one. */
    val exportFolder: Flow<String?> = context.settingsDataStore.data.map { it[EXPORT_FOLDER_KEY] }

    val dailyExportEnabled: Flow<Boolean> = context.settingsDataStore.data
        .map { it[DAILY_EXPORT_KEY] ?: false }

    val lastExport: Flow<ExportResult?> = context.settingsDataStore.data.map { prefs ->
        prefs[EXPORT_TIME_KEY]?.let { ExportResult(it, prefs[EXPORT_ERROR_KEY]) }
    }

    suspend fun setExportFolder(uri: String) {
        context.settingsDataStore.edit { it[EXPORT_FOLDER_KEY] = uri }
    }

    suspend fun setDailyExportEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[DAILY_EXPORT_KEY] = enabled }
    }

    suspend fun setExportResult(atMs: Long, error: String?) {
        context.settingsDataStore.edit { prefs ->
            prefs[EXPORT_TIME_KEY] = atMs
            if (error == null) prefs.remove(EXPORT_ERROR_KEY) else prefs[EXPORT_ERROR_KEY] = error
        }
    }
}
