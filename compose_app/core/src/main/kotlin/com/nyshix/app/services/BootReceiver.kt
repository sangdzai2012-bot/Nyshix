package com.nyshix.app.services

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

class BootReceiver : BroadcastReceiver() {
    companion object {
        private const val TAG = "NyshixBootReceiver"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        Log.i(TAG, "Received broadcast action: $action")

        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_LOCKED_BOOT_COMPLETED) {
            val prefs = context.getSharedPreferences("nyshix_settings", Context.MODE_PRIVATE)
            // Keep the old Compose and Flutter preference files as a fallback so an existing
            // auto-start choice can be carried over instead of silently turning it off.
            val legacyCompose = context.getSharedPreferences("aether_settings", Context.MODE_PRIVATE)
            val legacyFlutter = context.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
            val autoStart = prefs.getBoolean("auto_start_boot", false) ||
                legacyCompose.getBoolean("auto_start_boot", false) ||
                legacyFlutter.getBoolean("flutter.auto_start_boot", false)

            if (autoStart) {
                Log.i(TAG, "Auto-start enabled. Launching NyshixForegroundService...")
                NyshixForegroundService.startOnBoot(context)
            } else {
                Log.i(TAG, "Auto-start disabled. Skipping daemon launch.")
            }
        }
    }
}
