package com.nyshix.app.services

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.nyshix.app.native_bridge.AdbKey
import com.nyshix.app.native_bridge.NyshixNative
import java.io.IOException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import java.util.ArrayDeque

object NyshixPairingManager {
    private const val TAG = "NyshixPairing"
    private const val PREFS_NAME = "nyshix_pairing_state"
    private const val KEY_IS_PAIRED = "is_paired"
    private const val KEY_CONNECT_PORT = "adb_connect_port"
    private const val KEY_CONNECT_HOST = "adb_connect_host"

    const val CHANNEL_ID = "nyshix_wireless_pairing"
    const val NOTIFICATION_ID = 2002
    const val KEY_PAIRING_CODE = "extra_pairing_code"
    const val ACTION_PAIR_REPLY = "com.nyshix.ACTION_PAIR_REPLY"
    const val EXTRA_PAIRING_PORT = "extra_pairing_port"

    @Volatile var isPaired: Boolean = false
    @Volatile var discoveredPort: Int = 0
    @Volatile var pairingHost: String = "127.0.0.1"
    @Volatile var discoveredHost: String = "127.0.0.1"
    @Volatile var adbConnectPort: Int = 0

    @Volatile private var pairingServiceName: String? = null
    @Volatile private var connectServiceName: String? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val lock = Any()

    private var pairingListener: NsdManager.DiscoveryListener? = null
    @Volatile private var pairingSearching = false
    @Volatile private var pairingStarting = false
    @Volatile private var pairingRestartPending = false
    @Volatile private var resolvingPairing = false
    private val pairingQueue = ArrayDeque<NsdServiceInfo>()

    private var connectListener: NsdManager.DiscoveryListener? = null
    @Volatile private var connectSearching = false
    @Volatile private var connectStarting = false
    @Volatile private var connectRestartPending = false
    @Volatile private var resolvingConnect = false
    private val connectQueue = ArrayDeque<NsdServiceInfo>()

    /** Load persisted pairing state once so reopening the app remembers a paired device. */
    fun restoreState(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!isPaired) {
            isPaired = prefs.getBoolean(KEY_IS_PAIRED, false)
        }
        val savedPort = prefs.getInt(KEY_CONNECT_PORT, 0)
        if (adbConnectPort <= 0 && savedPort in 1..65535) {
            adbConnectPort = savedPort
        }
        val savedHost = prefs.getString(KEY_CONNECT_HOST, null)?.takeIf { it.isNotBlank() }
        if (savedHost != null && discoveredHost == "127.0.0.1") {
            discoveredHost = savedHost
        }
    }

    fun markPaired(context: Context, paired: Boolean) {
        isPaired = paired
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_IS_PAIRED, paired)
            .apply()
    }

    fun saveConnectEndpoint(context: Context, host: String, port: Int) {
        val cleanHost = sanitizeHost(host) ?: "127.0.0.1"
        discoveredHost = cleanHost
        adbConnectPort = port
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CONNECT_HOST, cleanHost)
            .putInt(KEY_CONNECT_PORT, port)
            .apply()
    }

    fun testTcpPort(host: String, port: Int, timeoutMs: Int = 1200): Boolean {
        if (port !in 1..65535) return false
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Run the real wireless pairing handshake: TLS socket + exported keying material on the
     * Kotlin side, SPAKE2 / AES-128-GCM in the Rust PairingContext.
     *
     * Retries once with `127.0.0.1` ONLY if the initial TCP connection failed before any
     * pairing packet was exchanged (never after sending the one-shot code).
     */
    fun pairWithCode(context: Context, host: String, port: Int, code: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Log.w(TAG, "Wireless pairing requires Android 11 (API 30) or newer")
            return false
        }
        val cleanCode = code.filter(Char::isDigit)
        if (cleanCode.length != 6 || port !in 1..65535) return false

        val preferred = sanitizeHost(host) ?: "127.0.0.1"
        val adbKey = try {
            AdbKey(context.applicationContext)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to load ADB key: ${t.message}", t)
            return false
        }

        return try {
            val ok = AdbPairingClient(preferred, port, cleanCode, adbKey).use { it.start() }
            if (ok) markPaired(context, true)
            ok
        } catch (e: AdbInvalidPairingCodeException) {
            Log.w(TAG, "Invalid pairing code")
            false
        } catch (e: IOException) {
            if (preferred != "127.0.0.1") {
                Log.w(TAG, "Pairing IO error on $preferred:$port (${e.message}), trying 127.0.0.1")
                return try {
                    val ok = AdbPairingClient("127.0.0.1", port, cleanCode, adbKey).use { it.start() }
                    if (ok) {
                        pairingHost = "127.0.0.1"
                        markPaired(context, true)
                    }
                    ok
                } catch (retryErr: Throwable) {
                    Log.e(TAG, "Pairing fallback failed: ${retryErr.message}", retryErr)
                    false
                }
            }
            Log.e(TAG, "Pairing failed: ${e.message}", e)
            false
        } catch (t: Throwable) {
            Log.e(TAG, "Pairing failed: ${t.message}", t)
            false
        }
    }

    fun startPairingFlow(context: Context) {
        val app = context.applicationContext
        // Every "Pair device with pairing code" dialog starts a new server on a new port.
        discoveredPort = 0
        pairingHost = "127.0.0.1"
        pairingServiceName = null
        synchronized(lock) { pairingQueue.clear() }
        createChannel(app)
        restartPairingDiscovery(app)
        showNotification(
            app,
            "Đang tìm dịch vụ Ghép nối...",
            "Hãy vào Cài đặt cho nhà phát triển > Gỡ lỗi qua Wi-Fi > Ghép nối bằng mã.",
            port = 0,
        )
    }

    fun stopPairingFlow(context: Context) {
        val app = context.applicationContext
        stopPairingDiscovery(app)
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(NOTIFICATION_ID)
    }

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Ghép nối Wireless Debugging",
                NotificationManager.IMPORTANCE_HIGH,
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

        val devSettingsIntent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val devSettingsPendingIntent = PendingIntent.getActivity(
            context,
            10,
            devSettingsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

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
            flagMutable,
        )

        val replyAction = NotificationCompat.Action.Builder(
            android.R.drawable.ic_input_add,
            "Nhập mã ghép nối",
            replyPendingIntent,
        ).addRemoteInput(remoteInput).build()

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
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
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

    // ── Pairing discovery (_adb-tls-pairing._tcp) ───────────────────────────

    private fun restartPairingDiscovery(context: Context) {
        val app = context.applicationContext
        if (pairingSearching || pairingStarting) {
            pairingRestartPending = true
            stopPairingDiscovery(app, clearRestartFlag = false)
            return
        }
        pairingRestartPending = false
        startPairingDiscovery(app)
    }

    private fun startPairingDiscovery(context: Context) {
        val app = context.applicationContext
        if (pairingSearching || pairingStarting) return
        pairingStarting = true
        try {
            val manager = app.getSystemService(Context.NSD_SERVICE) as NsdManager
            val listener = object : NsdManager.DiscoveryListener {
                override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {
                    Log.e(TAG, "pairing discovery start failed: $errorCode")
                    pairingSearching = false
                    pairingStarting = false
                    pairingListener = null
                }

                override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {
                    pairingSearching = false
                    pairingStarting = false
                    pairingListener = null
                    if (pairingRestartPending) {
                        pairingRestartPending = false
                        mainHandler.postDelayed({ startPairingDiscovery(app) }, 180)
                    }
                }

                override fun onDiscoveryStarted(serviceType: String?) {
                    Log.i(TAG, "pairing discovery started: $serviceType")
                    pairingSearching = true
                    pairingStarting = false
                }

                override fun onDiscoveryStopped(serviceType: String?) {
                    Log.i(TAG, "pairing discovery stopped")
                    pairingSearching = false
                    pairingStarting = false
                    pairingListener = null
                    if (pairingRestartPending) {
                        pairingRestartPending = false
                        mainHandler.postDelayed({ startPairingDiscovery(app) }, 120)
                    }
                }

                override fun onServiceFound(serviceInfo: NsdServiceInfo?) {
                    if (serviceInfo == null) return
                    val type = serviceInfo.serviceType.orEmpty()
                    if (!type.contains("adb-tls-pairing") && !serviceInfo.serviceName.orEmpty().contains("adb")) {
                        return
                    }
                    Log.i(TAG, "pairing service found: ${serviceInfo.serviceName}")
                    enqueuePairingResolve(app, manager, serviceInfo)
                }

                override fun onServiceLost(serviceInfo: NsdServiceInfo?) {
                    val lostName = serviceInfo?.serviceName
                    Log.i(TAG, "pairing service lost: $lostName")
                    if (lostName != null && lostName == pairingServiceName) {
                        discoveredPort = 0
                        pairingServiceName = null
                    }
                }
            }
            pairingListener = listener
            manager.discoverServices("_adb-tls-pairing._tcp", NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (t: Throwable) {
            pairingSearching = false
            pairingStarting = false
            pairingListener = null
            Log.e(TAG, "Failed to start pairing NSD", t)
        }
    }

    private fun stopPairingDiscovery(context: Context, clearRestartFlag: Boolean = true) {
        if (clearRestartFlag) pairingRestartPending = false
        val listener = pairingListener ?: run {
            pairingSearching = false
            pairingStarting = false
            return
        }
        try {
            val manager = context.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
            manager.stopServiceDiscovery(listener)
        } catch (t: Throwable) {
            Log.e(TAG, "Error stopping pairing NSD", t)
            pairingSearching = false
            pairingStarting = false
            pairingListener = null
        }
    }

    private fun enqueuePairingResolve(context: Context, manager: NsdManager, info: NsdServiceInfo) {
        synchronized(lock) {
            pairingQueue.addLast(info)
            if (resolvingPairing) return
            resolvingPairing = true
        }
        drainPairingQueue(context, manager)
    }

    @Suppress("DEPRECATION")
    private fun drainPairingQueue(context: Context, manager: NsdManager, retryCount: Int = 0) {
        val next = synchronized(lock) {
            if (pairingQueue.isEmpty()) {
                resolvingPairing = false
                return
            }
            pairingQueue.removeFirst()
        }
        try {
            manager.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) {
                    Log.w(TAG, "pairing resolve failed: code=$errorCode name=${serviceInfo?.serviceName}")
                    if (errorCode == NsdManager.FAILURE_ALREADY_ACTIVE && retryCount < 2 && serviceInfo != null) {
                        mainHandler.postDelayed({
                            synchronized(lock) { pairingQueue.addFirst(serviceInfo) }
                            drainPairingQueue(context, manager, retryCount + 1)
                        }, 200)
                    } else {
                        drainPairingQueue(context, manager)
                    }
                }

                override fun onServiceResolved(info: NsdServiceInfo?) {
                    if (info != null && info.port in 1..65535) {
                        val host = preferredHost(info)
                        discoveredPort = info.port
                        pairingHost = host
                        pairingServiceName = info.serviceName
                        Log.i(TAG, "pairing resolved port=$discoveredPort host=$pairingHost")
                        showNotification(
                            context,
                            "Đã tìm thấy cổng: $discoveredPort",
                            "Nhấn 'Nhập mã ghép nối' bên dưới và gõ mã 6 số để kết nối.",
                            discoveredPort,
                        )
                    }
                    drainPairingQueue(context, manager)
                }
            })
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to resolve pairing service", t)
            drainPairingQueue(context, manager)
        }
    }

    // ── Connect discovery (_adb-tls-connect._tcp) ───────────────────────────

    fun startConnectDiscovery(context: Context) {
        val app = context.applicationContext
        if (connectSearching || connectStarting) return
        connectStarting = true
        try {
            val manager = app.getSystemService(Context.NSD_SERVICE) as NsdManager
            val listener = object : NsdManager.DiscoveryListener {
                override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {
                    Log.e(TAG, "connect discovery start failed: $errorCode")
                    connectSearching = false
                    connectStarting = false
                    connectListener = null
                }

                override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {
                    connectSearching = false
                    connectStarting = false
                    connectListener = null
                    if (connectRestartPending) {
                        connectRestartPending = false
                        mainHandler.postDelayed({ startConnectDiscovery(app) }, 180)
                    }
                }

                override fun onDiscoveryStarted(serviceType: String?) {
                    Log.i(TAG, "connect discovery started: $serviceType")
                    connectSearching = true
                    connectStarting = false
                }

                override fun onDiscoveryStopped(serviceType: String?) {
                    Log.i(TAG, "connect discovery stopped")
                    connectSearching = false
                    connectStarting = false
                    connectListener = null
                    if (connectRestartPending) {
                        connectRestartPending = false
                        mainHandler.postDelayed({ startConnectDiscovery(app) }, 120)
                    }
                }

                override fun onServiceFound(serviceInfo: NsdServiceInfo?) {
                    if (serviceInfo == null) return
                    if (serviceInfo.serviceType?.contains("adb-tls-connect") != true) return
                    Log.i(TAG, "connect service found: ${serviceInfo.serviceName}")
                    enqueueConnectResolve(app, manager, serviceInfo)
                }

                override fun onServiceLost(serviceInfo: NsdServiceInfo?) {
                    val lostName = serviceInfo?.serviceName
                    Log.i(TAG, "connect service lost: $lostName")
                    if (lostName != null && lostName == connectServiceName) {
                        adbConnectPort = 0
                        connectServiceName = null
                    }
                }
            }
            connectListener = listener
            manager.discoverServices("_adb-tls-connect._tcp", NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (t: Throwable) {
            connectSearching = false
            connectStarting = false
            connectListener = null
            Log.e(TAG, "Failed to start connect discovery", t)
        }
    }

    /** Safely restart connect discovery without racing into FAILURE_ALREADY_ACTIVE. */
    fun restartConnectDiscovery(context: Context) {
        val app = context.applicationContext
        synchronized(lock) { connectQueue.clear() }
        if (connectSearching || connectStarting) {
            connectRestartPending = true
            stopConnectDiscovery(app, clearRestartFlag = false)
            return
        }
        connectRestartPending = false
        startConnectDiscovery(app)
    }

    private fun enqueueConnectResolve(context: Context, manager: NsdManager, info: NsdServiceInfo) {
        synchronized(lock) {
            connectQueue.addLast(info)
            if (resolvingConnect) return
            resolvingConnect = true
        }
        drainConnectQueue(context, manager)
    }

    @Suppress("DEPRECATION")
    private fun drainConnectQueue(context: Context, manager: NsdManager, retryCount: Int = 0) {
        val next = synchronized(lock) {
            if (connectQueue.isEmpty()) {
                resolvingConnect = false
                return
            }
            connectQueue.removeFirst()
        }
        try {
            manager.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) {
                    Log.w(TAG, "connect resolve failed: code=$errorCode name=${serviceInfo?.serviceName}")
                    if (errorCode == NsdManager.FAILURE_ALREADY_ACTIVE && retryCount < 2 && serviceInfo != null) {
                        mainHandler.postDelayed({
                            synchronized(lock) { connectQueue.addFirst(serviceInfo) }
                            drainConnectQueue(context, manager, retryCount + 1)
                        }, 200)
                    } else {
                        drainConnectQueue(context, manager)
                    }
                }

                override fun onServiceResolved(info: NsdServiceInfo?) {
                    if (info != null && info.port in 1..65535) {
                        val host = preferredHost(info)
                        connectServiceName = info.serviceName
                        saveConnectEndpoint(context, host, info.port)
                        Log.i(TAG, "ADB connect port resolved: $host:${info.port}")
                    }
                    drainConnectQueue(context, manager)
                }
            })
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to resolve connect service", t)
            drainConnectQueue(context, manager)
        }
    }

    fun stopConnectDiscovery(context: Context, clearRestartFlag: Boolean = true) {
        if (clearRestartFlag) connectRestartPending = false
        val listener = connectListener ?: run {
            connectSearching = false
            connectStarting = false
            return
        }
        try {
            val manager = context.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
            manager.stopServiceDiscovery(listener)
        } catch (t: Throwable) {
            Log.e(TAG, "Error stopping connect discovery", t)
            connectSearching = false
            connectStarting = false
            connectListener = null
        }
    }

    /** Forget a port that no longer answers, so discovery looks for the current one. */
    fun invalidateConnectPort() {
        adbConnectPort = 0
        connectServiceName = null
    }

    /** Wait briefly for mDNS to publish the ADB connect port after pairing. */
    fun awaitConnectPort(timeoutMs: Int = 4000): Int {
        if (adbConnectPort in 1..65535) return adbConnectPort
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (adbConnectPort in 1..65535) return adbConnectPort
            try {
                Thread.sleep(150)
            } catch (_: InterruptedException) {
                break
            }
        }
        return adbConnectPort
    }

    /** Prefer IPv4 addresses and strip IPv6 zone suffixes if any. */
    private fun preferredHost(info: NsdServiceInfo): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val addrs = info.hostAddresses
            val ipv4 = addrs.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress
            if (!ipv4.isNullOrBlank()) return ipv4
            val first = addrs.firstOrNull()?.hostAddress
            if (!first.isNullOrBlank()) return sanitizeHost(first) ?: "127.0.0.1"
        }
        @Suppress("DEPRECATION")
        val legacy = info.host
        return sanitizeHost(legacy?.hostAddress) ?: "127.0.0.1"
    }

    private fun sanitizeHost(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().substringBefore('%')
        return cleaned.takeIf { it.isNotBlank() }
    }
}

class PairingNotificationReceiver : BroadcastReceiver() {
    companion object {
        private const val TAG = "PairingReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != NyshixPairingManager.ACTION_PAIR_REPLY) return
        val remoteInputBundle = RemoteInput.getResultsFromIntent(intent)
        val rawCode = remoteInputBundle?.getCharSequence(NyshixPairingManager.KEY_PAIRING_CODE)?.toString().orEmpty()
        val code = rawCode.filter(Char::isDigit)
        // Prefer the port resolved by the current discovery: the one baked into the
        // notification may belong to a pairing dialog that is already gone.
        val port = NyshixPairingManager.discoveredPort.takeIf { it > 0 }
            ?: intent.getIntExtra(NyshixPairingManager.EXTRA_PAIRING_PORT, 0)

        if (rawCode.isBlank()) return

        val pendingResult = goAsync()
        val app = context.applicationContext
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        Log.i(TAG, "Received pairing code from notification on port=$port len=${code.length}")
        val inProgressNotif = NotificationCompat.Builder(app, NyshixPairingManager.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Đang thực hiện ghép nối...")
            .setContentText("Cổng: $port")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setProgress(0, 0, true)
            .build()
        nm.notify(NyshixPairingManager.NOTIFICATION_ID, inProgressNotif)

        Thread({
            try {
                val validCode = code.length == 6
                if (!validCode || port !in 1..65535) {
                    val failNotif = NotificationCompat.Builder(app, NyshixPairingManager.CHANNEL_ID)
                        .setSmallIcon(android.R.drawable.ic_dialog_alert)
                        .setContentTitle("Ghép nối chưa hợp lệ")
                        .setContentText(
                            if (!validCode) "Mã ghép nối phải gồm đúng 6 chữ số."
                            else "Chưa quét được cổng ghép nối qua mDNS. Hãy giữ hộp thoại ghép nối luôn mở.",
                        )
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .build()
                    nm.notify(NyshixPairingManager.NOTIFICATION_ID, failNotif)
                    return@Thread
                }

                val host = NyshixPairingManager.pairingHost
                NyshixNative.init(app.filesDir.absolutePath)

                val paired = NyshixPairingManager.pairWithCode(app, host, port, code)
                if (paired) {
                    NyshixPairingManager.startConnectDiscovery(app)
                    val pairedNotif = NotificationCompat.Builder(app, NyshixPairingManager.CHANNEL_ID)
                        .setSmallIcon(android.R.drawable.ic_dialog_info)
                        .setContentTitle("Đã ghép nối Wireless Debugging")
                        .setContentText("Mở Nyshix và bấm Start để mở kênh shell UID 2000.")
                        .setStyle(
                            NotificationCompat.BigTextStyle().bigText(
                                "Handshake SPAKE2 thành công trên cổng $port. " +
                                    "Mở Nyshix và nhấn Bắt đầu Server để kích hoạt daemon.",
                            ),
                        )
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setAutoCancel(true)
                        .build()
                    nm.notify(NyshixPairingManager.NOTIFICATION_ID, pairedNotif)
                    Thread.sleep(3_000)
                    NyshixPairingManager.stopPairingFlow(app)
                } else {
                    val failNotif = NotificationCompat.Builder(app, NyshixPairingManager.CHANNEL_ID)
                        .setSmallIcon(android.R.drawable.ic_dialog_alert)
                        .setContentTitle("Handshake ghép nối thất bại")
                        .setContentText("Cổng $port mở nhưng ghép nối SPAKE2 chưa thành công.")
                        .setStyle(
                            NotificationCompat.BigTextStyle().bigText(
                                "Hãy chắc chắn hộp thoại ghép nối trên thiết bị vẫn đang mở, " +
                                    "mã 6 số chính xác, và thử lại.",
                            ),
                        )
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .build()
                    nm.notify(NyshixPairingManager.NOTIFICATION_ID, failNotif)
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Pairing failed", t)
                val failNotif = NotificationCompat.Builder(app, NyshixPairingManager.CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_dialog_alert)
                    .setContentTitle("Ghép nối thất bại")
                    .setContentText("Vui lòng kiểm tra lại mã và thử lại: ${t.message}")
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .build()
                nm.notify(NyshixPairingManager.NOTIFICATION_ID, failNotif)
            } finally {
                pendingResult.finish()
            }
        }, "nyshix-pair-reply").apply { isDaemon = true }.start()
    }
}
