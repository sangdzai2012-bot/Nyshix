package com.nyshix.app.core

import android.content.Context
import android.os.Build
import android.util.Log
import com.nyshix.app.native_bridge.AdbKey
import com.nyshix.app.native_bridge.NyshixNative
import com.nyshix.app.provider.NyshixBinderProvider
import com.nyshix.app.services.AdbDeviceClient
import com.nyshix.app.services.NyshixForegroundService
import com.nyshix.app.services.NyshixPairingManager
import com.nyshix.app.services.NyshixShizuku
import com.nyshix.app.services.NyshixStarter
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Owns the server lifecycle: Rust state machine, privileged starter attach, Binder
 * publication and the foreground service. This is the logic that used to live inside
 * Flutter's `MainActivity`; Compose calls it directly, with no MethodChannel.
 */
object ServerController {
    private const val TAG = "NyshixServerController"

    const val APP_VERSION = "3.0.0"

    @Volatile private var initialized = false
    private val lifecycleLock = Any()

    @Volatile var isServerRunning = false
        private set

    @Volatile var statusString = "Stopped"
        private set

    @Volatile var errorMessage: String? = null
        private set

    @Volatile var startMethod = "Wireless Debugging"
        private set

    @Volatile var serverUid: Int? = null
        private set

    @Volatile var serverPid: Int? = null
        private set

    @Volatile private var coreUptimeSecs = 0L

    /**
     * Initialise the Rust core and the Shizuku client once.
     *
     * Blocking: loading `libnyshix_core.so` and creating the Tokio runtime takes long
     * enough to drop frames, so callers must be on a background dispatcher (the
     * ViewModel does this) rather than on the Compose/Activity thread.
     *
     * mDNS discovery is intentionally not started here. It used to run on every cold
     * start even when the user only wanted the Home tab; it now starts when the
     * Connection screen is opened or when a wireless start actually needs the port.
     */
    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val app = context.applicationContext
            NyshixNative.init(app.filesDir.absolutePath)
            NyshixPairingManager.restoreState(app)
            NyshixShizuku.init(app)
            initialized = true
        }
    }

    fun setStartMethod(method: String) {
        startMethod = method
        errorMessage = null
    }

    /** Read the authoritative Rust state plus the current counts. Blocking; call from IO. */
    fun status(context: Context): ServerStatus {
        init(context)
        syncFromCore()
        val counts = AppRepository.permissionCounts()
        return ServerStatus(
            status = if (isServerRunning) "Running" else statusString,
            startMethod = startMethod,
            uid = if (isServerRunning) serverUid else null,
            pid = if (isServerRunning) serverPid else null,
            version = APP_VERSION,
            uptimeSecs = if (isServerRunning) coreUptimeSecs else 0L,
            seContext = if (isServerRunning && serverUid != null) readSeLinux() else null,
            errorMessage = errorMessage,
            isPaired = NyshixPairingManager.isPaired,
            authorizedAppsCount = counts.authorized,
            pendingAppsCount = counts.pending,
            deniedAppsCount = counts.denied,
        )
    }

    /** Blocking start. Call from a background dispatcher. */
    fun start(context: Context, method: String): Boolean = synchronized(lifecycleLock) {
        try {
            init(context)
            performStartServer(context.applicationContext, method)
        } catch (t: Throwable) {
            Log.e(TAG, "start failed", t)
            errorMessage = t.message ?: "Không thể khởi động Server."
            false
        }
    }

    fun stop(context: Context): Boolean = synchronized(lifecycleLock) {
        NyshixNative.stopServer()
        NyshixBinderProvider.unregisterDaemon()
        NyshixStarter.stop()
        NyshixForegroundService.stop(context.applicationContext)
        isServerRunning = false
        statusString = "Stopped"
        errorMessage = null
        serverUid = null
        serverPid = null
        coreUptimeSecs = 0L
        true
    }

    fun restart(context: Context): Boolean = synchronized(lifecycleLock) {
        val method = startMethod
        stop(context)
        start(context, method)
    }

    fun prepareUsbAdb(context: Context): NyshixStarter.UsbCommand? =
        NyshixStarter.prepareUsbAdb(context.applicationContext, APP_VERSION)

    fun currentUsbCommand(): NyshixStarter.UsbCommand? = NyshixStarter.currentUsbCommand()

    fun cancelUsbAdb() = NyshixStarter.cancelUsbAdb()

    /** Validate the 6-digit code and run the TLS + SPAKE2 pairing handshake. Blocking. */
    fun pair(context: Context, host: String, port: Int, code: String): Boolean {
        if (!Regex("^\\d{6}$").matches(code) || port !in 1..65535) {
            errorMessage = "Mã ghép nối phải gồm đúng 6 chữ số và cổng phải hợp lệ."
            return false
        }
        init(context)
        val paired = try {
            NyshixPairingManager.pairWithCode(context.applicationContext, host, port, code)
        } catch (t: Throwable) {
            Log.e(TAG, "pair failed", t)
            false
        }
        NyshixPairingManager.markPaired(context.applicationContext, paired)
        if (paired) {
            // The ADB connect port is published separately from the one-shot pairing
            // port; discover it now that the handshake has completed.
            NyshixPairingManager.startConnectDiscovery(context.applicationContext)
        }
        errorMessage = if (paired) {
            null
        } else {
            "Cổng $port đang mở nhưng handshake SPAKE2 thất bại. Hãy kiểm tra mã ghép nối và thử lại."
        }
        return paired
    }

    /** Probe the ADB connect port with the paired key, then remember it for start. Blocking. */
    fun connectAdb(context: Context, host: String, port: Int): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            errorMessage = "Kết nối ADB thủ công cần Android 11 (API 30) trở lên."
            return false
        }
        if (port !in 1..65535) {
            errorMessage = "Cổng ADB không hợp lệ."
            return false
        }
        return try {
            val reachable = AdbDeviceClient(AdbKey(context.applicationContext)).use {
                it.probe(host, port)
            }
            if (reachable) {
                NyshixPairingManager.saveConnectEndpoint(context.applicationContext, host, port)
                NyshixPairingManager.markPaired(context.applicationContext, true)
                errorMessage = null
            } else {
                errorMessage = "Không kết nối được tới $host:$port."
            }
            reachable
        } catch (t: Throwable) {
            Log.e(TAG, "connectAdb failed", t)
            errorMessage = "Không kết nối được tới $host:$port."
            false
        }
    }

    /** Run [command] as shell (starter/Shizuku) or root (`su`). */
    fun runPrivileged(context: Context, command: String): Boolean {
        val viaStarter = NyshixStarter.exec(command)
        if (viaStarter != null) return viaStarter.exitCode == 0
        if (NyshixShizuku.isGranted()) {
            if (NyshixShizuku.shell(context.applicationContext, command) != null) return true
        }
        return runSu(command)
    }

    fun readSeLinux(): String = try {
        when (File("/sys/fs/selinux/enforce").readText().trim()) {
            "1" -> "Enforcing"
            "0" -> "Permissive"
            else -> "Unknown"
        }
    } catch (_: Throwable) {
        "Unknown"
    }

    fun suBinaryPresent(): Boolean = listOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/debug_ramdisk/su",
    ).any { File(it).exists() }

    // ── internals ───────────────────────────────────────────────────────────

    private fun performStartServer(context: Context, method: String): Boolean {
        startMethod = method
        val methodCode = when (method.lowercase()) {
            "root" -> 2
            "usb adb" -> 1
            "samsung system uid" -> 3
            else -> 0
        }

        // Root: `nativeServerStart(2)` probes `su -c id -u`, which is what makes
        // Magisk / KernelSU / APatch show the Superuser prompt.
        if (methodCode == 2) {
            NyshixNative.stopServer()
            NyshixBinderProvider.unregisterDaemon()
            NyshixStarter.stop()
            if (!NyshixNative.startServer(2, 0)) {
                syncFromCore()
                if (errorMessage == null) {
                    errorMessage = "Thiết bị chưa Root hoặc quyền Superuser bị từ chối."
                }
                return false
            }
            val rootHandle = NyshixStarter.ensureStartedRoot(context, APP_VERSION)
            if (rootHandle == null) {
                errorMessage = "Đã có quyền Superuser nhưng chưa mở được starter chạy UID 0."
                NyshixNative.stopServer()
                NyshixBinderProvider.unregisterDaemon()
                syncFromCore()
                return false
            }
            return attachStarter(context, rootHandle, method)
        }

        // USB ADB: the user runs the generated script on a computer over the cable.
        if (methodCode == 1) {
            NyshixNative.stopServer()
            NyshixBinderProvider.unregisterDaemon()
            NyshixStarter.stop()
            NyshixStarter.lastError = null

            val prepared = NyshixStarter.currentUsbCommand()
                ?: NyshixStarter.prepareUsbAdb(context, APP_VERSION)
            if (prepared == null) {
                errorMessage = "Không ghi được file khởi động USB ADB trong bộ nhớ ứng dụng."
                syncFromCore()
                return false
            }

            if (!NyshixNative.startServer(1, prepared.port)) {
                NyshixStarter.cancelUsbAdb()
                syncFromCore()
                if (errorMessage == null) {
                    errorMessage = "Core từ chối khởi động qua USB ADB (cổng ${prepared.port})."
                }
                return false
            }
            NyshixStarter.releaseUsbPort()

            val usbHandle = NyshixStarter.awaitUsbStarter(120_000)
            if (usbHandle == null) {
                errorMessage = "Chưa thấy starter USB ADB sau 2 phút. Hãy chạy trên máy tính: " +
                    prepared.command
                NyshixStarter.cancelUsbAdb()
                NyshixNative.stopServer()
                NyshixBinderProvider.unregisterDaemon()
                syncFromCore()
                return false
            }
            return attachStarter(context, usbHandle, method)
        }

        if (methodCode == 3) {
            NyshixNative.stopServer()
            errorMessage = "Samsung System UID không khả dụng trên thiết bị này."
            syncFromCore()
            return false
        }

        // Starting from Home may be the first wireless action, so make sure mDNS
        // discovery is running before waiting for the ADB connect port.
        NyshixPairingManager.startConnectDiscovery(context)
        var connectPort = NyshixPairingManager.awaitConnectPort(12_000)
        if (connectPort <= 0) {
            NyshixNative.stopServer()
            errorMessage = "Chưa biết cổng kết nối ADB. Bật Wireless Debugging, ghép nối rồi thử lại."
            syncFromCore()
            return false
        }

        if (!NyshixNative.startServer(0, connectPort)) {
            syncFromCore()
            return false
        }

        NyshixStarter.lastError = null
        var handle = NyshixStarter.ensureStarted(context, connectPort, APP_VERSION)
        if (handle == null) {
            // The mDNS port can be stale after the screen turns off or Wi-Fi reconnects.
            // Drop it, wait for a fresh advertisement and try once more.
            Log.w(TAG, "Wireless attach failed on port $connectPort, rediscovering")
            NyshixNative.stopServer()
            NyshixBinderProvider.unregisterDaemon()
            NyshixStarter.stop()
            NyshixPairingManager.invalidateConnectPort()
            NyshixPairingManager.restartConnectDiscovery(context)
            connectPort = NyshixPairingManager.awaitConnectPort(12_000)
            if (connectPort > 0 && NyshixNative.startServer(0, connectPort)) {
                handle = NyshixStarter.ensureStarted(context, connectPort, APP_VERSION)
            }
        }
        if (handle == null) {
            errorMessage = NyshixStarter.lastError?.takeIf { it.isNotBlank() }
                ?: ("Đã pairing nhưng chưa mở được kênh shell UID 2000. " +
                    "Kiểm tra Wireless Debugging còn bật rồi thử lại.")
            NyshixNative.stopServer()
            NyshixBinderProvider.unregisterDaemon()
            syncFromCore()
            return false
        }

        return attachStarter(context, handle, method)
    }

    private fun attachStarter(context: Context, handle: NyshixStarter.Handle, method: String): Boolean {
        NyshixBinderProvider.registerDaemon(
            APP_VERSION,
            { NyshixNative.serverStatusJson() },
        ) { command -> NyshixStarter.exec(command) }

        val attached = NyshixNative.serverAttached(
            handle.uid,
            handle.pid,
            handle.seContext,
            APP_VERSION,
        )
        syncFromCore()

        if (attached && isServerRunning) {
            NyshixForegroundService.start(context, handle.uid, method)
            val shizukuOk = NyshixShizuku.startServer(context)
            if (!shizukuOk) {
                Log.w(TAG, "Embedded Shizuku server did not start: ${NyshixShizuku.lastError}")
            }
            Log.i(TAG, "Server running as uid=${handle.uid} pid=${handle.pid} se=${handle.seContext} shizuku=$shizukuOk")
            return true
        }

        NyshixBinderProvider.unregisterDaemon()
        NyshixStarter.stop()
        NyshixNative.stopServer()
        syncFromCore()
        Log.w(TAG, "Server did not reach Running (attached=$attached)")
        return false
    }

    /**
     * Mirror the authoritative Rust state. `Running` is only reported when the core says
     * Running *and* a live Binder is published.
     */
    private fun syncFromCore() {
        val raw = NyshixNative.serverStatusJson()
        if (raw.isBlank() || raw == "{}") return
        val obj = try {
            JSONObject(raw)
        } catch (_: Throwable) {
            return
        }
        val status = obj.optString("status", "Stopped")
        val method = obj.optString("startMethod", "")
        // The core keeps the method of the last run. Mirror it only while a session is
        // active, otherwise the 3-second status poll resets the user's fresh choice and
        // the selector jumps back to the previous method.
        if (method.isNotEmpty() && status != "Stopped") startMethod = method
        coreUptimeSecs = obj.optLong("uptimeSecs", 0L)

        val hasBinder = NyshixBinderProvider.hasBinder()
        if (status == "Running" && !hasBinder) {
            isServerRunning = false
            statusString = "Error"
            errorMessage = "Binder của daemon không còn sống. Hãy khởi động lại Server."
        } else {
            isServerRunning = hasBinder && status == "Running"
            statusString = status
            errorMessage = if (obj.isNull("errorMessage")) {
                null
            } else {
                obj.optString("errorMessage").takeIf { it.isNotBlank() }
            }
        }

        if (isServerRunning) {
            serverUid = if (obj.isNull("uid")) null else obj.optInt("uid")
            serverPid = if (obj.isNull("pid")) null else obj.optInt("pid")
        } else {
            serverUid = null
            serverPid = null
        }
    }

    private fun runSu(command: String): Boolean = try {
        val process = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
        val finished = process.waitFor(20, TimeUnit.SECONDS)
        if (!finished) {
            process.destroy()
            false
        } else {
            process.exitValue() == 0
        }
    } catch (_: Throwable) {
        false
    }
}
