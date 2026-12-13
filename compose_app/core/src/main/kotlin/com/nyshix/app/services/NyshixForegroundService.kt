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

        /** How often the watchdog looks at the daemon. */
        private const val WATCHDOG_INTERVAL_MS = 15_000L
        /** Restarts allowed before the watchdog gives up and stops. */
        private const val WATCHDOG_MAX_RESTARTS = 3
        private const val WATCHDOG_FIRST_BACKOFF_MS = 20_000L
        private const val WATCHDOG_MAX_BACKOFF_MS = 120_000L
        private const val STOPPED_NOTIFICATION_ID = 1002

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

    /**
     * Restart the daemon when it drops, but never in a fast loop.
     *
     * Every restart opens a new ADB connection, and Android posts a "Wireless debugging"
     * notice for each one. The old loop checked every 5 s and reset its retry count after
     * every successful restart, so a daemon that came back and died again made the phone
     * flash that notice forever. Now a drop must be seen twice, each retry waits longer
     * than the one before, and after [WATCHDOG_MAX_RESTARTS] the watchdog stops and says
     * why instead of trying again.
     */
    private fun ensureWatchdogLoop() {
        if (!watchdogRunning.compareAndSet(false, true)) return
        Thread({
            var unhealthy = 0
            var restarts = 0
            var backoffMs = WATCHDOG_FIRST_BACKOFF_MS
            while (watchdogRunning.get() && !userStopped) {
                try {
                    Thread.sleep(WATCHDOG_INTERVAL_MS)
                } catch (_: InterruptedException) {
                    break
                }
                if (!watchdogRunning.get() || userStopped) break
                val enabled = runCatching { SettingsRepository(applicationContext).load().watchdogEnabled }
                    .getOrDefault(true)
                if (!enabled) {
                    unhealthy = 0
                    continue
                }

                if (NyshixBinderProvider.hasBinder() && NyshixStarter.isReady) {
                    unhealthy = 0
                    continue
                }

                unhealthy++
                if (unhealthy < 2) continue

                if (restarts >= WATCHDOG_MAX_RESTARTS) {
                    Log.w(TAG, "Watchdog gave up after $restarts restarts")
                    notifyStopped()
                    watchdogRunning.set(false)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return@Thread
                }

                restarts++
                Log.w(TAG, "Watchdog restart #$restarts after $unhealthy failed checks")
                val ok = ServerController.restart(applicationContext)
                unhealthy = 0
                if (ok) {
                    backoffMs = WATCHDOG_FIRST_BACKOFF_MS
                } else {
                    try {
                        Thread.sleep(backoffMs)
                    } catch (_: InterruptedException) {
                        break
                    }
                    backoffMs = (backoffMs * 2).coerceAtMost(WATCHDOG_MAX_BACKOFF_MS)
                }
            }
            watchdogRunning.set(false)
        }, "nyshix-watchdog").apply { isDaemon = true }.start()
    }

    /** One dismissable notice after the watchdog gives up, in place of a retry loop. */
    private fun notifyStopped() {
        try {
            val notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle("Nyshix đã dừng")
                .setContentText("Server không giữ được kết nối. Kiểm tra Wireless Debugging rồi khởi động lại.")
                .setStyle(
                    NotificationCompat.BigTextStyle().bigText(
                        "Server không giữ được kết nối. Kiểm tra Wireless Debugging còn bật, " +
                            "rồi mở Nyshix và khởi động lại Server.",
                    ),
                )
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .build()
            getSystemService(NotificationManager::class.java)
                .notify(STOPPED_NOTIFICATION_ID, notification)
        } catch (t: Throwable) {
            Log.w(TAG, "Could not post the stop notification", t)
        }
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
