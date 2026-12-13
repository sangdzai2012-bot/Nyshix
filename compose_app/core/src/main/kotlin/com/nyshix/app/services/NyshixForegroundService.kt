package com.nyshix.app.services

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.nyshix.app.core.ServerController
import com.nyshix.app.core.SettingsRepository
import com.nyshix.app.native_bridge.NyshixNative
import com.nyshix.app.provider.NyshixBinderProvider
import java.util.concurrent.atomic.AtomicBoolean

class NyshixForegroundService : Service() {

    companion object {
        private const val TAG = "NyshixForegroundService"
        const val CHANNEL_ID = "nyshix_daemon_channel"
        const val NOTIFICATION_ID = 1001
        const val ACTION_START = "com.nyshix.ACTION_START"
        const val ACTION_START_ON_BOOT = "com.nyshix.ACTION_START_ON_BOOT"
        const val ACTION_STOP = "com.nyshix.ACTION_STOP"
        const val EXTRA_UID = "extra_uid"
        const val EXTRA_METHOD = "extra_method"

        fun start(context: Context, uid: Int = 2000, method: String = "Wireless Debugging") {
            val intent = Intent(context, NyshixForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_UID, uid)
                putExtra(EXTRA_METHOD, method)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun startOnBoot(context: Context) {
            val intent = Intent(context, NyshixForegroundService::class.java).apply {
                action = ACTION_START_ON_BOOT
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, NyshixForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    private val watchdogRunning = AtomicBoolean(false)
    @Volatile private var userStopped = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            userStopped = true
            watchdogRunning.set(false)
            NyshixNative.stopServer()
            NyshixBinderProvider.unregisterDaemon()
            NyshixStarter.stop()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        userStopped = false

        if (intent?.action == ACTION_START_ON_BOOT) {
            startForegroundNotification("Nyshix đang tự khởi chạy...", "Đang kiểm tra Root / Wireless Debugging")
            Thread({
                ServerController.init(applicationContext)
                val started = if (ServerController.suBinaryPresent()) {
                    ServerController.start(applicationContext, "Root")
                } else {
                    ServerController.start(applicationContext, "Wireless Debugging")
                }
                if (!started && !NyshixBinderProvider.hasBinder()) {
                    Log.w(TAG, "Boot auto-start did not attach daemon; stopping foreground service")
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }, "nyshix-boot-start").apply { isDaemon = true }.start()
            return START_STICKY
        }

        val uid = intent?.getIntExtra(EXTRA_UID, ServerController.serverUid ?: 2000) ?: 2000
        val method = intent?.getStringExtra(EXTRA_METHOD) ?: ServerController.startMethod
        val role = if (uid == 0) "root" else "shell"
        startForegroundNotification(
            "Nyshix Daemon đang chạy",
            "Hoạt động • UID: $uid ($role) • $method",
        )
        ensureWatchdogLoop()
        return START_STICKY
    }

    override fun onDestroy() {
        watchdogRunning.set(false)
        super.onDestroy()
    }

    private fun startForegroundNotification(title: String, content: String) {
        try {
            val notification = buildNotification(title, content)
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start foreground notification", t)
        }
    }

    private fun ensureWatchdogLoop() {
        if (!watchdogRunning.compareAndSet(false, true)) return
        Thread({
            var retries = 0
            while (watchdogRunning.get() && !userStopped) {
                try {
                    Thread.sleep(5_000)
                } catch (_: InterruptedException) {
                    break
                }
                if (!watchdogRunning.get() || userStopped) break
                val enabled = runCatching { SettingsRepository(applicationContext).load().watchdogEnabled }
                    .getOrDefault(true)
                if (!enabled) continue

                if (!NyshixBinderProvider.hasBinder() || !NyshixStarter.isReady) {
                    if (retries >= 5) {
                        Log.w(TAG, "Watchdog max retries reached; stopping")
                        break
                    }
                    retries++
                    Log.w(TAG, "Watchdog detected dropped daemon; restart attempt #$retries")
                    val method = ServerController.startMethod
                    val ok = ServerController.restart(applicationContext)
                    if (ok) retries = 0
                } else {
                    retries = 0
                }
            }
            watchdogRunning.set(false)
        }, "nyshix-watchdog").apply { isDaemon = true }.start()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Nyshix Service Status",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows persistent status of the Nyshix background server"
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(title: String, content: String): Notification {
        val openAppPendingIntent = packageManager
            .getLaunchIntentForPackage(packageName)
            ?.apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            ?.let { launchIntent ->
                PendingIntent.getActivity(
                    this,
                    0,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }

        val stopIntent = Intent(this, NyshixForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(content)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop Service", stopPendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (openAppPendingIntent != null) {
            builder.setContentIntent(openAppPendingIntent)
        }
        return builder.build()
    }
}
