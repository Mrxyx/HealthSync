package com.healthsync.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.healthsync.data.local.AUTO_SYNC_ENABLED_KEY
import com.healthsync.data.local.settingsDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Receiver to reschedule sync worker after device boot
 */
class BootReceiver : BroadcastReceiver() {
    
    override fun onReceive(context: Context?, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED && context != null) {
            Log.i("BootReceiver", "Device booted, checking auto-sync setting")

            val pendingResult = goAsync()

            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val prefs = context.settingsDataStore.data.first()
                    val autoSyncEnabled = prefs[AUTO_SYNC_ENABLED_KEY] ?: false

                    if (autoSyncEnabled) {
                        SyncWorker.schedule(context)
                        Log.i("BootReceiver", "Re-scheduled auto-sync after boot")
                    }
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }
}
