package com.healthsync.ui

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import com.healthsync.samsung.ConnectionState
import com.healthsync.samsung.SamsungHealthConnectionManager
import com.samsung.android.sdk.health.data.HealthDataStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED

/** Starts the real application, which checks that all its parts can be created. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "h1200dp")
class AppStartTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun `the main screen opens`() {
        compose.onNodeWithText("三星健康").assertExists()
        compose.onNodeWithText("Strava").assertExists()
    }

    @Test
    fun `disconnect works while Samsung Health is still being read`() {
        connectTo(silentSamsungHealth(answersPermissions = true))
        compose.onNodeWithText("已连接").assertExists()
        compose.onNodeWithText("正在读取三星健康…").assertExists()

        compose.onNodeWithText("断开").performClick()
        compose.onAllNodesWithText("断开").onLast().performClick()
        compose.waitForIdle()

        assertEquals(ConnectionState.Disconnected, viewModel.samsungHealthState.value)
        assertFalse(viewModel.uiState.value.isRefreshing)
        compose.onNodeWithText("已连接").assertDoesNotExist()
    }

    @Test
    fun `connecting can be cancelled when Samsung Health does not answer`() {
        connectTo(silentSamsungHealth(answersPermissions = false))
        compose.onNodeWithText("正在连接…").assertExists()

        compose.onNodeWithText("取消").performClick()
        compose.waitForIdle()
        assertEquals(ConnectionState.Disconnected, viewModel.samsungHealthState.value)

        // An answer that comes too late must not connect after all.
        val permissions = waiting!!.first
        compose.runOnUiThread { waiting!!.second.resumeWith(Result.success(permissions)) }
        compose.waitForIdle()
        assertEquals(ConnectionState.Disconnected, viewModel.samsungHealthState.value)
    }

    /** The permission question that Samsung Health has not answered, and where its answer goes. */
    private var waiting: Pair<Any, Continuation<Any>>? = null

    private val viewModel get() = ViewModelProvider(compose.activity)[MainViewModel::class.java]

    private fun connectTo(store: HealthDataStore) {
        val connection = MainViewModel::class.java.getDeclaredField("samsungHealthConnectionManager")
            .apply { isAccessible = true }.get(viewModel)
        SamsungHealthConnectionManager::class.java.getDeclaredField("healthDataStore")
            .apply { isAccessible = true }.set(connection, store)
        compose.runOnUiThread { viewModel.connectSamsungHealth(compose.activity) }
        compose.waitUntil(5000) {
            viewModel.samsungHealthState.value is ConnectionState.Connecting || viewModel.uiState.value.isRefreshing
        }
        compose.waitForIdle()
    }

    /** A Samsung Health in which every read takes forever. */
    private fun silentSamsungHealth(answersPermissions: Boolean) = Proxy.newProxyInstance(
        javaClass.classLoader, arrayOf(HealthDataStore::class.java)
    ) { store, method, args ->
        when (method.name) {
            "getGrantedPermissions" -> if (answersPermissions) {
                args[0]
            } else {
                @Suppress("UNCHECKED_CAST")
                waiting = args[0] to args[1] as Continuation<Any>
                COROUTINE_SUSPENDED
            }
            "equals" -> store === args[0]
            "hashCode" -> 1
            "toString" -> "silent"
            else -> COROUTINE_SUSPENDED
        }
    } as HealthDataStore
}
