package com.healthsync.ui

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Starts the real application, which checks that all its parts can be created. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AppStartTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun `the main screen opens`() {
        compose.onNodeWithText("三星健康").assertExists()
        compose.onNodeWithText("Strava").assertExists()
    }
}
