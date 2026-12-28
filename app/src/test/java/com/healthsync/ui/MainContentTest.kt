package com.healthsync.ui

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.healthsync.data.local.ExportResult
import com.healthsync.export.ExportProgress
import com.healthsync.samsung.ConnectionState
import com.samsung.android.sdk.health.data.HealthDataStore
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33], qualifiers = "h1200dp")
class MainContentTest {

    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()
    private val actions = MainActions(
        disconnectSamsung = { calls += "samsung" },
        disconnectStrava = { calls += "strava" },
        chooseFolder = { calls += "folder" },
        export = { calls += "export" }
    )

    private fun show(state: MainState) = compose.setContent { MainContent(state, actions) }

    @Test
    fun `each disconnect button works after confirming`() {
        show(CONNECTED.copy(stravaConnected = true))

        compose.onAllNodesWithText("断开").onFirst().performClick()
        assertEquals(emptyList<String>(), calls)
        compose.onAllNodesWithText("断开").onLast().performClick()
        assertEquals(listOf("samsung"), calls)

        compose.onAllNodesWithText("断开").onLast().performClick()
        compose.onAllNodesWithText("断开").onLast().performClick()
        assertEquals(listOf("samsung", "strava"), calls)
    }

    @Test
    fun `without a folder only the folder can be chosen`() {
        show(CONNECTED)
        compose.onNodeWithText("立即导出").assertDoesNotExist()
        compose.onNodeWithText("选择文件夹").performClick()
        assertEquals(listOf("folder"), calls)
    }

    @Test
    fun `with a folder it exports and shows the last error`() {
        show(CONNECTED.copy(exportFolder = FOLDER, lastExport = ExportResult(0, "磁盘已满")))
        compose.onNodeWithText("保存到 Documents/Health").assertExists()
        compose.onNodeWithText("磁盘已满", substring = true).assertExists()
        compose.onNodeWithText("立即导出").performClick()
        assertEquals(listOf("export"), calls)
    }

    @Test
    fun `reading shows the kind, the count and the date reached`() {
        val progress = ExportProgress.Reading("heart_rate", 4, 4, 12300, "2025-03-14")
        show(CONNECTED.copy(exportFolder = FOLDER, export = ExportStatus(true, progress)))
        compose.onNodeWithText("正在读取心率（4/4）").assertExists()
        compose.onNodeWithText("已读取 12,300 条，到 2025-03-14").assertExists()
        compose.onNodeWithText("立即导出").assertDoesNotExist()
    }

    @Test
    fun `writing shows a percentage`() {
        show(CONNECTED.copy(exportFolder = FOLDER, export = ExportStatus(true, ExportProgress.Writing(30, 120))))
        compose.onNodeWithText("正在写入文件 25%").assertExists()
    }

    @Test
    fun `progress survives the trip through the background worker`() {
        listOf(ExportProgress.Reading("sleep", 2, 4, 7, null), ExportProgress.Writing(1, 9)).forEach {
            assertEquals(it, ExportProgress.fromData(it.toData()))
        }
    }

    private companion object {
        const val FOLDER = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FHealth"
        val CONNECTED = MainState(
            samsung = ConnectionState.Connected(
                Proxy.newProxyInstance(
                    HealthDataStore::class.java.classLoader, arrayOf(HealthDataStore::class.java)
                ) { _, _, _ -> null } as HealthDataStore
            )
        )
    }
}
