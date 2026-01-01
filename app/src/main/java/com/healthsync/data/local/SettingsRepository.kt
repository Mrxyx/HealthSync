package com.healthsync.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

val Context.settingsDataStore by preferencesDataStore(name = "settings")
internal val AUTO_SYNC_ENABLED_KEY = booleanPreferencesKey("auto_sync_enabled")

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
}
