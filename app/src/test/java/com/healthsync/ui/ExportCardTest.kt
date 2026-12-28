package com.healthsync.ui

import android.app.Application
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.healthsync.data.local.ExportResult
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
class ExportCardTest {

    @get:Rule
    val compose = createComposeRule()

    private var chosen = false
    private var exported = false

    private fun show(folder: String?, exporting: Boolean = false, result: ExportResult? = null) = compose.setContent {
        ExportCard(folder, exporting, result, false, { chosen = true }, { exported = true }, {})
    }

    @Test
    fun `without a folder only the folder can be chosen`() {
        show(folder = null)
        compose.onNodeWithText("立即导出").assertDoesNotExist()
        compose.onNodeWithText("选择文件夹").performClick()
        assertTrue(chosen)
    }

    @Test
    fun `with a folder it exports and shows the last error`() {
        show(FOLDER, result = ExportResult(0, "磁盘已满"))
        compose.onNodeWithText("文件夹：Documents/Health").assertExists()
        compose.onNodeWithText("磁盘已满", substring = true).assertExists()
        compose.onNodeWithText("立即导出").performClick()
        assertTrue(exported)
    }

    @Test
    fun `a running export cannot be started twice`() {
        show(FOLDER, exporting = true)
        compose.onNodeWithText("正在导出…").assertIsNotEnabled()
    }

    private companion object {
        const val FOLDER = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FHealth"
    }
}
