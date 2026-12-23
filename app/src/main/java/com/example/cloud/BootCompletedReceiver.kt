package com.example.cloud

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Restarts the transparent CloudSyncService after device reboot or APK update
 * when signed in as the managed work device account.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            CloudSyncService.start(context)
        }
    }
}
