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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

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
     * Initialize connection to Samsung Health
     */
    suspend fun connect(): Result<HealthDataStore> {
        return try {
            _connectionState.value = ConnectionState.Connecting
            
            // Get the HealthDataStore from Samsung Health
            val dataStore = HealthDataService.getStore(context)
            
            healthDataStore = dataStore
            _connectionState.value = ConnectionState.Connected(dataStore)
            
            Log.i(tag, "Successfully connected to Samsung Health")
            Result.success(dataStore)
        } catch (e: Exception) {
            Log.e(tag, "Failed to connect to Samsung Health", e)
            _connectionState.value = ConnectionState.Error(e.message ?: "Unknown error")
            Result.failure(SamsungHealthException("Failed to connect: ${e.message}", e))
        }
    }
    
    /**
     * Request permissions from the user
     * 
     * Note: Permission request requires an Activity context and the specific
     * permissions need to be built using the Permission class from the SDK.
     */
    suspend fun requestPermissions(activity: Activity, dataStore: HealthDataStore): Result<Boolean> {
        return try {
            // Build permission set for exercise data
            // Note: The exact API may vary based on SDK version
            // See: https://developer.samsung.com/health/data/guide/requesting-permissions.html
            val required = buildExercisePermissions()

            // Sleep and steps are only used by the export, so refusing them does not block Strava.
            val wanted = required + HealthRecordReader.PERMISSIONS.values

            val grantedPermissions = dataStore.requestPermissions(wanted, activity)
            
            if (grantedPermissions.containsAll(required)) {
                Log.i(tag, "Granted ${grantedPermissions.size} of ${wanted.size} permissions")
                Result.success(true)
            } else {
                Log.w(tag, "Some permissions not granted")
                Result.failure(SamsungHealthException("Permissions not granted"))
            }
        } catch (e: Exception) {
            Log.e(tag, "Failed to request permissions", e)
            Result.failure(SamsungHealthException("Permission request failed: ${e.message}", e))
        }
    }
    
    /**
     * Build the set of permissions needed for exercise data
     * 
     * TODO: Implement with correct Samsung Health SDK Permission API
     * The exact API depends on your SDK version. Check the SDK documentation for:
     * - Permission class constructors or factory methods
     * - DataType or HealthDataType constants for exercise data
     */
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
     * Get current HealthDataStore if connected
     */
    fun getDataStore(): HealthDataStore? = healthDataStore

    /**
     * Get the HealthDataStore, connecting first if needed.
     * Background work can start in a fresh process where nothing has connected yet.
     */
    suspend fun requireDataStore(): HealthDataStore = healthDataStore ?: connect().getOrThrow()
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
