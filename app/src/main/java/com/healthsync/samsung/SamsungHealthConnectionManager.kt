package com.healthsync.samsung

import android.app.Activity
import android.content.Context
import android.util.Log
import com.samsung.android.sdk.health.data.HealthDataService
import com.samsung.android.sdk.health.data.HealthDataStore
import com.samsung.android.sdk.health.data.permission.AccessType
import com.samsung.android.sdk.health.data.permission.Permission
import com.samsung.android.sdk.health.data.request.DataTypes
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/**
 * Manages the connection to Samsung Health app
 * 
 * Samsung Health Data SDK API Reference:
 * https://developer.samsung.com/health/data/guide/introduction.html
 */
@Singleton
class SamsungHealthConnectionManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val tag = "SamsungHealthConnection"
    
    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()
    
    private var healthDataStore: HealthDataStore? = null
    
    /**
     * Connect, asking the user for permission only if it is still missing
     */
    suspend fun connect(activity: Activity): Result<Unit> = connecting { store ->
        val required = buildExercisePermissions()
        // Sleep and steps are only used by the export, so refusing them does not block Strava.
        val wanted = required + HealthRecordReader.PERMISSIONS.values

        var granted = store.getGrantedPermissions(wanted)
        if (!granted.containsAll(wanted)) granted = store.requestPermissions(wanted, activity)
        Log.i(tag, "Granted ${granted.size} of ${wanted.size} permissions")
        if (!granted.containsAll(required)) throw SamsungHealthException("未获得读取运动数据的权限")
    }

    /**
     * Connect again after the app was closed, without showing anything to the user
     */
    suspend fun reconnect(): Result<Unit> = connecting { store ->
        val required = buildExercisePermissions()
        if (!store.getGrantedPermissions(required).containsAll(required)) {
            throw SamsungHealthException("三星健康的授权已失效，请重新连接")
        }
    }

    private suspend fun connecting(authorize: suspend (HealthDataStore) -> Unit): Result<Unit> {
        _connectionState.value = ConnectionState.Connecting
        return try {
            val store = requireDataStore()
            authorize(store)
            coroutineContext.ensureActive()
            _connectionState.value = ConnectionState.Connected(store)
            Result.success(Unit)
        } catch (e: CancellationException) {
            // Whoever cancelled decides what comes next; setting the state here could undo it.
            throw e
        } catch (e: Exception) {
            coroutineContext.ensureActive()
            Log.e(tag, "Failed to connect to Samsung Health", e)
            val message = explain(e)
            _connectionState.value = ConnectionState.Error(message)
            Result.failure(SamsungHealthException(message, e))
        }
    }

    private fun explain(error: Exception): String {
        val message = error.message ?: error.javaClass.simpleName
        // Samsung refuses apps it has not registered unless this switch is on.
        return if (message.startsWith("2003")) {
            "请在三星健康的开发者模式中打开 Developer Mode for Data Read，然后重试"
        } else {
            message
        }
    }

    /** Without these the app cannot do anything useful. */
    private fun buildExercisePermissions(): Set<Permission> {
        return setOf(
            Permission.of(DataTypes.EXERCISE, AccessType.READ),
            Permission.of(DataTypes.EXERCISE_LOCATION, AccessType.READ),
            Permission.of(DataTypes.HEART_RATE, AccessType.READ)
        )
    }
    
    /**
     * Disconnect from Samsung Health
     */
    fun disconnect() {
        healthDataStore = null
        _connectionState.value = ConnectionState.Disconnected
        Log.i(tag, "Disconnected from Samsung Health")
    }
    
    /**
     * Get the HealthDataStore. Works without the user having opened the app,
     * because background work can start in a fresh process.
     */
    fun requireDataStore(): HealthDataStore =
        healthDataStore ?: HealthDataService.getStore(context).also { healthDataStore = it }
}

/**
 * Connection state for Samsung Health
 */
sealed class ConnectionState {
    data object Disconnected : ConnectionState()
    data object Connecting : ConnectionState()
    data object NotAvailable : ConnectionState()
    data class Connected(val dataStore: HealthDataStore) : ConnectionState()
    data class Error(val message: String) : ConnectionState()
}

/**
 * Custom exception for Samsung Health operations
 */
class SamsungHealthException(
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)
