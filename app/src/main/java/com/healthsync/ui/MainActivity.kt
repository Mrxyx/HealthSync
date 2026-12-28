package com.healthsync.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.healthsync.ui.theme.HealthSyncTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val stravaAuthLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { /* Callback handled in StravaAuthCallbackActivity */ }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (!isGranted) {
            Toast.makeText(this, "通知权限未授予，自动同步通知将不可用", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Request notification permission for Android 13+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setContent {
            HealthSyncTheme {
                MainScreen(
                    viewModel = viewModel,
                    onConnectSamsung = { viewModel.connectSamsungHealth(this) },
                    onConnectStrava = ::openStravaSignIn
                )
            }
        }
    }

    private fun openStravaSignIn() {
        try {
            stravaAuthLauncher.launch(viewModel.getStravaAuthIntent())
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "没有可以打开 Strava 登录页面的浏览器", Toast.LENGTH_SHORT).show()
        }
    }
}
