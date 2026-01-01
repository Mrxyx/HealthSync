package com.healthsync.strava

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import com.healthsync.BuildConfig
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import android.net.Uri
import javax.inject.Inject

/**
 * Activity to handle Strava OAuth callback deep link
 */
@AndroidEntryPoint
class StravaAuthCallbackActivity : ComponentActivity() {
    
    private val tag = "StravaAuthCallback"
    
    @Inject
    lateinit var stravaAuthManager: StravaAuthManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        intent?.let { handleIntent(it) }
    }

    private fun handleIntent(intent: Intent) {
        val uri = intent.data
        
        if (uri != null && isStravaCallback(uri)) {
            Log.i(tag, "Received Strava OAuth callback")
            
            CoroutineScope(Dispatchers.Main).launch {
                val result = stravaAuthManager.handleAuthCallback(uri)
                
                result.onSuccess {
                    Log.i(tag, "Strava authentication successful")
                    Toast.makeText(this@StravaAuthCallbackActivity, "Strava 已连接", Toast.LENGTH_SHORT).show()
                }.onFailure { error ->
                    Log.e(tag, "Strava authentication failed", error)
                    Toast.makeText(this@StravaAuthCallbackActivity, "Strava 连接失败: ${error.message}", Toast.LENGTH_LONG).show()
                }
                
                // Return to main activity
                val mainIntent = packageManager.getLaunchIntentForPackage(packageName)
                mainIntent?.flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                startActivity(mainIntent)
                finish()
            }
        } else {
            Log.w(tag, "Invalid callback URI: $uri")
            finish()
        }
    }

    private fun isStravaCallback(uri: Uri): Boolean {
        val configured = Uri.parse(BuildConfig.STRAVA_REDIRECT_URI)
        val path = uri.path ?: "/"
        val configuredPath = configured.path ?: "/"

        val httpsMatch = uri.scheme.equals(configured.scheme, ignoreCase = true) &&
                uri.host.equals(configured.host, ignoreCase = true) &&
                path == configuredPath

        val fallbackMatch = uri.scheme == "healthsync" && uri.host == "strava" && path == "/callback"

        return httpsMatch || fallbackMatch
    }
}
