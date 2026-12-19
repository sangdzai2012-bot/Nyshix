package com.nyshix.app.services

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import com.nyshix.app.native_bridge.AdbKey
import com.nyshix.app.native_bridge.NyshixNative
import android.content.Context
import android.content.Intent
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import java.net.InetSocketAddress
import java.net.Socket

object NyshixPairingManager {
    private const val TAG = "NyshixPairing"
    const val CHANNEL_ID = "nyshix_wireless_pairing"
    const val NOTIFICATION_ID = 2002
    const val KEY_PAIRING_CODE = "extra_pairing_code"
    const val ACTION_PAIR_REPLY = "com.nyshix.ACTION_PAIR_REPLY"
    const val EXTRA_PAIRING_PORT = "extra_pairing_port"

    @Volatile var isPaired: Boolean = false
    @Volatile var discoveredPort: Int = 0
    @Volatile var discoveredHost: String = "127.0.0.1"
    @Volatile var adbConnectPort: Int = 0

    private var nsdManager: NsdManager? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var isSearching = false

    private var connectDiscoveryListener: NsdManager.DiscoveryListener? = null
    @Volatile private var connectSearching = false
    @Volatile private var connectStarting = false
    @Volatile private var resolvingPairing = false
    @Volatile private var resolvingConnect = false

    fun testTcpPort(host: String, port: Int, timeoutMs: Int = 1200): Boolean {
        if (port <= 0 || port > 65535) return false
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * Run the real wireless pairing handshake: TLS socket + exported keying material on the
     * Kotlin side, SPAKE2 / AES-128-GCM in the Rust PairingContext. This is the single entry
     * point for both the in-app dialog and the notification reply, replacing the old call to
     * a `nativePairWireless` symbol that the Rust core does not export.
     */
    fun pairWithCode(context: Context, host: String, port: Int, code: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Log.w(TAG, "Wireless pairing requires Android 11 (API 30) or newer")
            return false
        }
        return try {
            val adbKey = AdbKey(context.applicationContext)
            AdbPairingClient(host, port, code, adbKey).use { it.start() }
        } catch (e: AdbInvalidPairingCodeException) {
            Log.w(TAG, "Invalid pairing code")
            false
        } catch (t: Throwable) {
            Log.e(TAG, "Pairing failed: ${t.message}", t)
            false
        }
    }

    fun startPairingFlow(context: Context) {
        // Every "Pair device with pairing code" dialog starts a new server on a new
        // port. Reusing the endpoint of a previous flow makes SPAKE2 run with an old
        // code, which only shows up as an AEAD failure at the PeerInfo step.
        discoveredPort = 0
        discoveredHost = "127.0.0.1"
        stopNsdDiscovery(context)
        createChannel(context)
        startNsdDiscovery(context)
        showNotification(context, "Đang tìm dịch vụ Ghép nối...", "Hãy vào Cài đặt cho nhà phát triển > Ghép nối bằng mã.")
    }

    fun stopPairingFlow(context: Context) {
        stopNsdDiscovery(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(NOTIFICATION_ID)
    }

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Ghép nối Wireless Debugging",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Cho phép nhập mã ghép nối Wireless Debugging trực tiếp từ thanh thông báo"
                setShowBadge(true)
            }
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    fun showNotification(context: Context, title: String, content: String, port: Int = discoveredPort) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // 1. Open Developer Settings action
        val devSettingsIntent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val devSettingsPendingIntent = PendingIntent.getActivity(
            context,
            10,
            devSettingsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // 2. Inline remote input for pairing code
        val remoteInput = RemoteInput.Builder(KEY_PAIRING_CODE)
            .setLabel("Nhập mã 6 số (VD: 123456)")
            .build()

        val replyIntent = Intent(context, PairingNotificationReceiver::class.java).apply {
            action = ACTION_PAIR_REPLY
            putExtra(EXTRA_PAIRING_PORT, port)
        }

        val flagMutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }

        val replyPendingIntent = PendingIntent.getBroadcast(
            context,
            20,
            replyIntent,
            flagMutable
        )

        val replyAction = NotificationCompat.Action.Builder(
            android.R.drawable.ic_input_add,
            "Nhập mã ghép nối",
            replyPendingIntent
        ).addRemoteInput(remoteInput).build()

        // 3. Open main app intent
        val openAppPendingIntent = context.packageManager
            .getLaunchIntentForPackage(context.packageName)
            ?.apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            ?.let { launchIntent ->
                PendingIntent.getActivity(
                    context,
                    0,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_preferences, "Cài đặt phát triển", devSettingsPendingIntent)
            .addAction(replyAction)
        if (openAppPendingIntent != null) {
            builder.setContentIntent(openAppPendingIntent)
        }

        nm.notify(NOTIFICATION_ID, builder.build())
    }

    private fun startNsdDiscovery(context: Context) {
        if (isSearching) return
        try {
            nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
            discoveryListener = object : NsdManager.DiscoveryListener {
                override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {
                    Log.e(TAG, "NSD discovery start failed: $errorCode")
                    isSearching = false
                }

                override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {
                    isSearching = false
                }

                override fun onDiscoveryStarted(serviceType: String?) {
                    Log.i(TAG, "NSD discovery started: $serviceType")
                    isSearching = true
                }

                override fun onDiscoveryStopped(serviceType: String?) {
                    Log.i(TAG, "NSD discovery stopped")
                    isSearching = false
                }

                override fun onServiceFound(serviceInfo: NsdServiceInfo?) {
                    Log.i(TAG, "NSD Service found: ${serviceInfo?.serviceName}")
                    if (serviceInfo?.serviceType?.contains("adb-tls-pairing") == true ||
                        serviceInfo?.serviceName?.contains("adb") == true) {
                        resolveService(context, serviceInfo)
                    }
                }

                override fun onServiceLost(serviceInfo: NsdServiceInfo?) {
                    Log.i(TAG, "NSD Service lost")
                }
            }

            nsdManager?.discoverServices("_adb-tls-pairing._tcp", NsdManager.PROTOCOL_DNS_SD, discoveryListener)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start NSD", t)
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveService(context: Context, serviceInfo: NsdServiceInfo) {
        if (resolvingPairing) return
        resolvingPairing = true
        try {
            nsdManager?.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) {
                    resolvingPairing = false
                    Log.e(TAG, "NSD resolve failed: $errorCode")
                }

                override fun onServiceResolved(info: NsdServiceInfo?) {
                    resolvingPairing = false
                    if (info != null) {
                        discoveredPort = info.port
                        discoveredHost = info.host?.hostAddress ?: "127.0.0.1"
                        Log.i(TAG, "NSD resolved port=$discoveredPort, host=$discoveredHost")
                        showNotification(
                            context,
                            "Đã tìm thấy cổng: $discoveredPort",
                            "Nhấn 'Nhập mã ghép nối' bên dưới và gõ mã 6 số để kết nối.",
                            discoveredPort
                        )
                    }
                }
            })
        } catch (t: Throwable) {
            resolvingPairing = false
            Log.e(TAG, "Failed to resolve NSD service", t)
        }
    }

    /**
     * Wireless Debugging publishes two mDNS services: `_adb-tls-pairing._tcp` for the
     * one-shot code handshake and `_adb-tls-connect._tcp` for the real ADB port. Pairing
     * is useless without the second one, so it is discovered separately.
     */
    fun startConnectDiscovery(context: Context) {
        if (connectSearching || connectStarting) return
        connectStarting = true
        try {
            val manager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
            val listener = object : NsdManager.DiscoveryListener {
                override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {
                    Log.e(TAG, "connect discovery start failed: $errorCode")
                    connectSearching = false
                    connectStarting = false
                }

                override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {
                    connectSearching = false
                    connectStarting = false
                }

                override fun onDiscoveryStarted(serviceType: String?) {
                    Log.i(TAG, "connect discovery started: $serviceType")
                    connectSearching = true
                    connectStarting = false
                }

                override fun onDiscoveryStopped(serviceType: String?) {
                    connectSearching = false
                    connectStarting = false
                }

                override fun onServiceFound(serviceInfo: NsdServiceInfo?) {
                    if (serviceInfo == null) return
                    if (serviceInfo.serviceType?.contains("adb-tls-connect") != true) return
                    Log.i(TAG, "connect service found: ${serviceInfo.serviceName}")
                    resolveConnectService(manager, serviceInfo)
                }

                override fun onServiceLost(serviceInfo: NsdServiceInfo?) {
                    Log.i(TAG, "connect service lost")
                }
            }
            connectDiscoveryListener = listener
            manager.discoverServices("_adb-tls-connect._tcp", NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (t: Throwable) {
            connectSearching = false
            connectStarting = false
            Log.e(TAG, "Failed to start connect discovery", t)
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveConnectService(manager: NsdManager, serviceInfo: NsdServiceInfo) {
        if (resolvingConnect) return
        resolvingConnect = true
        try {
            manager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) {
                    resolvingConnect = false
                    Log.e(TAG, "connect resolve failed: $errorCode")
                }

                override fun onServiceResolved(info: NsdServiceInfo?) {
                    resolvingConnect = false
                    if (info == null) return
                    adbConnectPort = info.port
                    discoveredHost = info.host?.hostAddress ?: discoveredHost
                    Log.i(TAG, "ADB connect port resolved: $adbConnectPort")
                }
            })
        } catch (t: Throwable) {
            resolvingConnect = false
            Log.e(TAG, "Failed to resolve connect service", t)
        }
    }

    fun stopConnectDiscovery(context: Context) {
        if (!connectSearching && !connectStarting) return
        try {
            val manager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
            connectDiscoveryListener?.let { manager.stopServiceDiscovery(it) }
        } catch (t: Throwable) {
            Log.e(TAG, "Error stopping connect discovery", t)
        } finally {
            connectSearching = false
            connectStarting = false
            connectDiscoveryListener = null
        }
    }

    /** Forget a port that no longer answers, so discovery looks for the current one. */
    fun invalidateConnectPort() {
        adbConnectPort = 0
    }

    /** Wait briefly for mDNS to publish the ADB connect port after pairing. */
    fun awaitConnectPort(timeoutMs: Int = 4000): Int {
        if (adbConnectPort > 0) return adbConnectPort
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (adbConnectPort > 0) return adbConnectPort
            try {
                Thread.sleep(150)
            } catch (_: InterruptedException) {
                break
            }
        }
        return adbConnectPort
    }

    private fun stopNsdDiscovery(context: Context) {
        if (!isSearching) return
        try {
            discoveryListener?.let { nsdManager?.stopServiceDiscovery(it) }
        } catch (t: Throwable) {
            Log.e(TAG, "Error stopping NSD", t)
        } finally {
            isSearching = false
            discoveryListener = null
        }
    }
}

class PairingNotificationReceiver : BroadcastReceiver() {
    companion object {
        private const val TAG = "PairingReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == NyshixPairingManager.ACTION_PAIR_REPLY) {
            val remoteInputBundle = RemoteInput.getResultsFromIntent(intent)
            val code = remoteInputBundle?.getCharSequence(NyshixPairingManager.KEY_PAIRING_CODE)?.toString()?.trim()
            // Prefer the port resolved by the current discovery: the one baked into the
            // notification may belong to a pairing dialog that is already gone.
            val port = NyshixPairingManager.discoveredPort.takeIf { it > 0 }
                ?: intent.getIntExtra(NyshixPairingManager.EXTRA_PAIRING_PORT, 0)

            if (!code.isNullOrEmpty()) {
                Log.i(TAG, "Received pairing code from notification: $code on port: $port")

                // Update notification state to pairing in progress
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val inProgressNotif = NotificationCompat.Builder(context, NyshixPairingManager.CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("Đang thực hiện ghép nối...")
                    .setContentText("Mã: $code • Cổng: $port")
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setProgress(0, 0, true)
                    .build()
                nm.notify(NyshixPairingManager.NOTIFICATION_ID, inProgressNotif)

                // Run pairing validation in background thread
                Thread {
                    try {
                        val validCode = Regex("^\\d{6}$").matches(code)
                        if (!validCode || port <= 0) {
                            NyshixPairingManager.isPaired = false
                            val failNotif = NotificationCompat.Builder(context, NyshixPairingManager.CHANNEL_ID)
                                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                                .setContentTitle("Ghép nối chưa hợp lệ")
                                .setContentText(
                                    if (!validCode) "Mã ghép nối phải gồm đúng 6 chữ số."
                                    else "Chưa quét được cổng ghép nối qua mDNS. Hãy giữ hộp thoại ghép nối luôn mở."
                                )
                                .setPriority(NotificationCompat.PRIORITY_HIGH)
                                .build()
                            nm.notify(NyshixPairingManager.NOTIFICATION_ID, failNotif)
                            return@Thread
                        }

                        val host = NyshixPairingManager.discoveredHost
                        NyshixNative.init(context.applicationContext.filesDir.absolutePath)

                        // TLS + SPAKE2 pairing (Shizuku protocol) via the shared entry point.
                        val paired = NyshixPairingManager.pairWithCode(
                            context.applicationContext, host, port, code
                        )
                        NyshixPairingManager.isPaired = paired
                        if (paired) {
                            // The connect port is published separately from the pairing port.
                            NyshixPairingManager.startConnectDiscovery(context.applicationContext)
                        }
                        if (!paired) {
                            val failNotif = NotificationCompat.Builder(context, NyshixPairingManager.CHANNEL_ID)
                                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                                .setContentTitle("Handshake ghép nối thất bại")
                                .setContentText("Cổng $port mở nhưng ghép nối SPAKE2 chưa thành công.")
                                .setStyle(NotificationCompat.BigTextStyle().bigText(
                                    "Cổng $port đang lắng nghe. Hãy chắc chắn hộp thoại ghép nối " +
                                    "trên thiết bị vẫn đang mở, mã 6 số chính xác, và thử lại."
                                ))
                                .setPriority(NotificationCompat.PRIORITY_HIGH)
                                .build()
                            nm.notify(NyshixPairingManager.NOTIFICATION_ID, failNotif)
                            return@Thread
                        }

                        val pairedNotif = NotificationCompat.Builder(context, NyshixPairingManager.CHANNEL_ID)
                            .setSmallIcon(android.R.drawable.ic_dialog_info)
                            .setContentTitle("Đã ghép nối Wireless Debugging")
                            .setContentText("Mở Nyshix và bấm Start để mở kênh shell UID 2000.")
                            .setStyle(NotificationCompat.BigTextStyle().bigText(
                                "Handshake SPAKE2 thành công trên cổng $port. " +
                                    "Nyshix cần thêm một bước nữa: kết nối ADB tới cổng adb-tls-connect " +
                                    "và chạy starter dưới UID 2000."
                            ))
                            .setPriority(NotificationCompat.PRIORITY_HIGH)
                            .setAutoCancel(true)
                            .build()
                        nm.notify(NyshixPairingManager.NOTIFICATION_ID, pairedNotif)
                        Thread.sleep(4000)
                        NyshixPairingManager.stopPairingFlow(context)
                    } catch (t: Throwable) {
                        NyshixPairingManager.isPaired = false
                        Log.e(TAG, "Pairing failed", t)
                        val failNotif = NotificationCompat.Builder(context, NyshixPairingManager.CHANNEL_ID)
                            .setSmallIcon(android.R.drawable.ic_dialog_alert)
                            .setContentTitle("Ghép nối thất bại")
                            .setContentText("Vui lòng kiểm tra lại mã và thử lại: ${t.message}")
                            .setPriority(NotificationCompat.PRIORITY_HIGH)
                            .build()
                        nm.notify(NyshixPairingManager.NOTIFICATION_ID, failNotif)
                    }
                }.start()
            }
        }
    }
}
