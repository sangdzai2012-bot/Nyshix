package com.nyshix.app.services

import android.content.Context
import android.os.Build
import android.util.Base64
import android.util.Log
import com.nyshix.app.native_bridge.AdbKey
import com.nyshix.app.native_bridge.NyshixNative
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Owns the privileged channel that makes `Running` mean something.
 *
 * Wireless Debugging: pairing → ADB AUTH on the connect port → `shell` → `app_process`
 * runs [ServiceStarter](file:starter/src/com/aether/systemmanager/starter/ServiceStarter.java)
 * as UID 2000 (shell). The starter then serves commands to the app over loopback with a
 * per-run token, exactly like Shizuku's server runs as the shell user.
 *
 * Shizuku itself is no longer reimplemented here: Shizuku (or Shizuku-Next) runs its own
 * server and shows its own permission dialog, and the app talks to it through the official
 * `dev.rikka.shizuku:api` library (see `NyshixShizuku`).
 *
 * Nothing here reports success on its own: [ensureStarted] returns a [Handle] with the
 * starter's real UID/PID/SELinux context, and the core only becomes `Running` when that
 * handle is attached.
 */
object NyshixStarter {
    private const val TAG = "NyshixStarter"
    private const val DEX_ASSET = "nyshix_starter.dex"
    private const val DEX_PATH = "/data/local/tmp/nyshix_starter.dex"
    private const val LOG_PATH = "/data/local/tmp/nyshix_server.log"
    private const val MAIN_CLASS = "com.aether.systemmanager.starter.ServiceStarter"
    private const val USB_DEX = "nyshix_starter.dex"
    private const val USB_SCRIPT = "nyshix_usb_start.sh"
    private const val USB_TMP_DIR = "/data/local/tmp/nyshix"

    // app → starter
    private const val TYPE_AUTH = 1
    private const val TYPE_PING = 2
    private const val TYPE_STATUS = 3
    private const val TYPE_EXEC = 4
    private const val TYPE_STOP = 5

    // starter → app
    private const val TYPE_REPLY = 9
    private const val TYPE_EVENT = 10
    private const val TYPE_EVENT_REPLY = 11

    data class Handle(
        val port: Int,
        val pid: Int,
        val uid: Int,
        val seContext: String,
        val version: String,
    )

    @Volatile private var session: Session? = null
    @Volatile private var appContext: Context? = null

    @Volatile
    var handle: Handle? = null
        private set

    /** Why the last [ensureStarted]/[awaitUsbStarter] failed, for the UI to show. */
    @Volatile
    var lastError: String? = null

    val isReady: Boolean
        get() = handle != null && session?.isAlive == true

    /**
     * Make sure a shell-UID starter is attached, launching it over [connectPort] if needed.
     * Returns null when the ADB channel cannot be opened or the starter never answers.
     */
    fun ensureStarted(context: Context, connectPort: Int, version: String): Handle? = synchronized(this) {
        if (isReady) return handle

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            lastError = "Wireless ADB cần Android 11 (API 30) trở lên."
            Log.w(TAG, "Wireless ADB requires Android 11 (API 30) or newer")
            return null
        }
        if (connectPort <= 0) {
            lastError = "Chưa tìm được cổng kết nối ADB."
            Log.w(TAG, "No ADB connect port discovered yet")
            return null
        }

        val adb = AdbDeviceClient(AdbKey(context.applicationContext))
        val preferredHost = NyshixPairingManager.discoveredHost.takeIf { it.isNotBlank() } ?: "127.0.0.1"
        val hosts = listOf(preferredHost, "127.0.0.1").distinct()
        var connected = false
        var lastConnectErr: Throwable? = null
        for (targetHost in hosts) {
            try {
                adb.connect(targetHost, connectPort, 10_000)
                connected = true
                NyshixPairingManager.saveConnectEndpoint(context.applicationContext, targetHost, connectPort)
                NyshixPairingManager.markPaired(context.applicationContext, true)
                break
            } catch (t: Throwable) {
                lastConnectErr = t
                Log.w(TAG, "ADB channel to $targetHost:$connectPort failed: ${t.message}")
            }
        }
        if (!connected) {
            lastError = lastConnectErr?.message?.takeIf { it.isNotBlank() }
                ?: "Không kết nối được tới cổng ADB $connectPort."
            Log.e(TAG, "ADB channel failed: $lastError", lastConnectErr)
            adb.close()
            return null
        }

        return try {
            launchOverAdb(context, adb, version)
        } finally {
            adb.close()
        }
    }

    /** What the user has to run on the computer to bring USB ADB up. */
    data class UsbCommand(
        val port: Int,
        val dexPath: String,
        val scriptPath: String,
        val command: String,
    )

    private class UsbPending(
        val command: UsbCommand,
        val token: ByteArray,
        val version: String,
        val placeholder: ServerSocket,
    )

    @Volatile private var usbPending: UsbPending? = null

    /**
     * USB ADB means "launch the starter from the computer". The app writes the starter
     * dex and a start script into its external files dir, then tells the user to run:
     *
     *     adb shell sh /sdcard/Android/data/<pkg>/files/nyshix_usb_start.sh
     *
     * adbd executes it as the shell user (UID 2000), so the starter comes up exactly like
     * the wireless one — the difference is only who launches it. The loopback port is
     * reserved here and kept open until the core's transport probe passes, because the
     * core refuses to leave Stopped while nothing is listening.
     */
    fun prepareUsbAdb(context: Context, version: String): UsbCommand? = synchronized(this) {
        cancelUsbAdb()
        val appContext = context.applicationContext
        this.appContext = appContext
        val dex = readAsset(appContext) ?: return null
        val dir = appContext.getExternalFilesDir(null) ?: return null

        val placeholder = try {
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        } catch (t: Throwable) {
            Log.e(TAG, "usb: cannot reserve loopback port: ${t.message}", t)
            return null
        }
        val port = placeholder.localPort
        val token = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val tokenHex = token.joinToString("") { "%02x".format(it) }

        val dexFile = File(dir, USB_DEX)
        val scriptFile = File(dir, USB_SCRIPT)
        try {
            dexFile.writeBytes(dex)
            scriptFile.writeText(
                buildString {
                    appendLine("#!/system/bin/sh")
                    appendLine("# Nyshix USB ADB starter. Chay tu may tinh:")
                    appendLine("#   adb shell sh ${scriptFile.absolutePath}")
                    appendLine("set -e")
                    appendLine("BASE=$USB_TMP_DIR")
                    appendLine("mkdir -p \$BASE")
                    appendLine("cp '${dexFile.absolutePath}' \$BASE/$USB_DEX")
                    appendLine("chmod 644 \$BASE/$USB_DEX")
                    appendLine("CLASSPATH=\$BASE/$USB_DEX nohup app_process /system/bin " +
                        "--nice-name=nyshix_server $MAIN_CLASS $port $tokenHex $version " +
                        "${appContext.packageName} >>$LOG_PATH 2>&1 &")
                    appendLine("echo \"Nyshix starter: uid=\$(id -u) port=$port\"")
                }
            )
        } catch (t: Throwable) {
            Log.e(TAG, "usb: cannot write start files: ${t.message}", t)
            try {
                placeholder.close()
            } catch (_: Throwable) {
            }
            return null
        }

        val command = UsbCommand(
            port = port,
            dexPath = dexFile.absolutePath,
            scriptPath = scriptFile.absolutePath,
            command = "adb shell sh ${scriptFile.absolutePath}",
        )
        usbPending = UsbPending(command, token, version, placeholder)
        Log.i(TAG, "usb: prepared port=$port script=${scriptFile.absolutePath}")
        return command
    }

    /** A prepared USB session, if the app already showed the command to the user. */
    fun currentUsbCommand(): UsbCommand? = usbPending?.command

    /** The core's transport probe passed: free the port so the starter can bind it. */
    fun releaseUsbPort() {
        val pending = usbPending ?: return
        try {
            pending.placeholder.close()
        } catch (_: Throwable) {
        }
    }

    /** Wait for the starter the user launched from the computer to authenticate. */
    fun awaitUsbStarter(timeoutMs: Long): Handle? = synchronized(this) {
        if (isReady) return handle
        val pending = usbPending ?: return null
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val connected = Session.connect(pending.command.port, pending.token, pending.version)
            if (connected != null) {
                connected.start()
                session = connected
                handle = connected.handle
                releaseUsbPort()
                usbPending = null
                Log.i(
                    TAG,
                    "usb starter attached uid=${connected.handle.uid} pid=${connected.handle.pid}",
                )
                return connected.handle
            }
            try {
                Thread.sleep(250)
            } catch (_: InterruptedException) {
                return null
            }
        }
        Log.w(TAG, "usb starter did not answer on 127.0.0.1:${pending.command.port}")
        return null
    }

    fun cancelUsbAdb() = synchronized(this) {
        usbPending?.let { pending ->
            try {
                pending.placeholder.close()
            } catch (_: Throwable) {
            }
        }
        usbPending = null
    }

    /** Push the starter dex over an authenticated adbd session and launch it detached. */
    private fun launchOverAdb(context: Context, adb: AdbDeviceClient, version: String): Handle? {
        val appContext = context.applicationContext
        this.appContext = appContext
        val managerPackage = appContext.packageName
        val dex = readAsset(appContext) ?: return null

        val port = freeLoopbackPort()
        val token = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val tokenHex = token.joinToString("") { "%02x".format(it) }

        try {
            // Drop any starter left over from a previous app process.
            val probe = adb.exec("echo nyshix-probe", timeoutMs = 15_000)
            Log.i(TAG, "probe exit=${probe.exitCode} out=${probe.stdout.trim().take(40)} err=${probe.stderr.take(80)}")

            val kill = adb.exec("pkill -f $MAIN_CLASS 2>/dev/null; true", timeoutMs = 15_000)
            Log.i(TAG, "cleanup exit=${kill.exitCode}")

            // Skip the 18-chunk base64 upload when the exact same starter dex is already staged.
            val localSha = sha256Hex(dex)
            val remoteSha = adb.exec("sha256sum $DEX_PATH 2>/dev/null | cut -d' ' -f1", timeoutMs = 15_000)
                .stdout.trim().lowercase()
            if (remoteSha == localSha) {
                Log.i(TAG, "dex already up to date (sha256=${localSha.take(12)})")
            } else {
                // Stage into a temp file and atomically replace so an interrupted upload
                // never leaves a corrupt dex behind.
                val tmpPath = "$DEX_PATH.tmp"
                val encoded = Base64.encodeToString(dex, Base64.NO_WRAP)
                var offset = 0
                var chunks = 0
                var pushExit = 0
                var pushErr = ""
                while (offset < encoded.length) {
                    val end = minOf(offset + 4096, encoded.length)
                    val redirect = if (offset == 0) ">" else ">>"
                    val chunk = encoded.substring(offset, end)
                    val res = adb.exec("echo '$chunk' | base64 -d $redirect $tmpPath", timeoutMs = 15_000)
                    if (res.exitCode != 0) {
                        pushExit = res.exitCode
                        pushErr = res.stderr.take(200)
                        break
                    }
                    offset = end
                    chunks++
                }
                val pushedSize = adb.exec("wc -c < $tmpPath", timeoutMs = 15_000).stdout.trim().toIntOrNull()
                Log.i(
                    TAG,
                    "dex push exit=$pushExit chunks=$chunks size=$pushedSize/${dex.size} err=$pushErr",
                )
                if (pushExit != 0 || pushedSize != dex.size) {
                    lastError = "Không đẩy được starter dex ($pushedSize/${dex.size})."
                    return null
                }
                adb.exec("chmod 644 $tmpPath && mv -f $tmpPath $DEX_PATH", timeoutMs = 15_000)
            }

            val launch = adb.exec(
                "nohup env CLASSPATH=$DEX_PATH app_process /system/bin --nice-name=nyshix_server " +
                    "$MAIN_CLASS $port $tokenHex $version $managerPackage </dev/null >>$LOG_PATH 2>&1 &",
                timeoutMs = 15_000,
            )
            val starterPid = adb.exec("pidof nyshix_server", timeoutMs = 15_000).stdout.trim()
            Log.i(
                TAG,
                "starter launch exit=${launch.exitCode} pid=$starterPid " +
                    "stdout=${launch.stdout.take(120)} stderr=${launch.stderr.take(200)}",
            )
        } catch (t: Throwable) {
            Log.e(TAG, "ADB channel failed: ${t.message}", t)
            lastError = "Kênh ADB lỗi: ${t.message}"
            return null
        }

        return awaitSession(port, token, version)
    }

    /**
     * Start the same starter as UID 0 through `su`.
     *
     * The first `su -c id -u` is what makes Magisk / KernelSU / APatch show the
     * Superuser prompt, so nothing is reported as starting until it exits 0. The dex
     * is pushed to the shell-writable tmp path (root can read it there) and the
     * starter is launched detached, exactly like the ADB path.
     */
    fun ensureStartedRoot(context: Context, version: String): Handle? = synchronized(this) {
        if (isReady) return handle

        val appContext = context.applicationContext
        this.appContext = appContext
        val managerPackage = appContext.packageName
        val dex = readAsset(appContext) ?: return null

        val port = freeLoopbackPort()
        val token = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val tokenHex = token.joinToString("") { "%02x".format(it) }

        if (!suShell("id -u")) {
            Log.w(TAG, "su missing or Superuser denied")
            return null
        }
        // Drop any starter left over from a previous run.
        suShell("pkill -f $MAIN_CLASS 2>/dev/null; true")

        val encoded = Base64.encodeToString(dex, Base64.NO_WRAP).toByteArray(Charsets.UTF_8)
        if (!suShell("base64 -d > $DEX_PATH", encoded)) {
            Log.e(TAG, "root: dex push failed")
            return null
        }
        if (!suShell("test \"\$(wc -c < $DEX_PATH)\" -eq ${dex.size}")) {
            Log.e(TAG, "root: dex size mismatch at $DEX_PATH")
            return null
        }

        val launch = suShell(
            "nohup env CLASSPATH=$DEX_PATH app_process /system/bin --nice-name=nyshix_server " +
                "$MAIN_CLASS $port $tokenHex $version $managerPackage </dev/null >>$LOG_PATH 2>&1 &"
        )
        Log.i(TAG, "root starter launch ok=$launch")

        return awaitSession(port, token, version)
    }

    /** Wait for the starter to authenticate on its loopback port. */
    private fun awaitSession(port: Int, token: ByteArray, version: String): Handle? {
        val deadline = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < deadline) {
            val connected = Session.connect(port, token, version)
            if (connected != null) {
                connected.start()
                session = connected
                handle = connected.handle
                Log.i(TAG, "starter attached uid=${connected.handle.uid} pid=${connected.handle.pid}")
                return connected.handle
            }
            try {
                Thread.sleep(200)
            } catch (_: InterruptedException) {
                return null
            }
        }

        lastError = "Starter không phản hồi trên cổng 127.0.0.1:$port."
        Log.e(TAG, "Starter did not answer on 127.0.0.1:$port")
        return null
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

    /** Run one shell command through `su`; [stdin] is piped into it. */
    private fun suShell(command: String, stdin: ByteArray? = null): Boolean = try {
        val process = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
        if (stdin != null) {
            process.outputStream.use { it.write(stdin) }
        } else {
            process.outputStream.close()
        }
        val output = process.inputStream.readBytes()
        val finished = process.waitFor(60, TimeUnit.SECONDS)
        if (!finished) process.destroy()
        val ok = finished && process.exitValue() == 0
        if (!ok) {
            Log.w(TAG, "su failed: ${command.take(70)} out=${String(output).take(160)}")
        }
        ok
    } catch (t: Throwable) {
        Log.e(TAG, "su exec failed: ${t.message}", t)
        false
    }

    /** Execute [command] as UID 2000, or null when no privileged channel exists. */
    fun exec(command: String): ShellResult? {
        val current = session ?: return null
        return try {
            current.exec(command)
        } catch (t: Throwable) {
            Log.e(TAG, "exec failed: ${t.message}")
            closeSession()
            null
        }
    }

    fun status(): Handle? = if (isReady) handle else null

    fun stop() = synchronized(this) {
        session?.stop()
        closeSession()
    }

    private fun closeSession() {
        try {
            session?.close()
        } catch (_: Throwable) {
        }
        session = null
        handle = null
    }

    private fun readAsset(context: Context): ByteArray? = try {
        context.assets.open(DEX_ASSET).use { it.readBytes() }
    } catch (t: Throwable) {
        Log.e(TAG, "Missing asset $DEX_ASSET — run scripts/build_starter_dex.sh", t)
        null
    }

    private fun freeLoopbackPort(): Int =
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }

    // ── loopback session with the starter ───────────────────────────────────

    private class Session private constructor(
        private val socket: Socket,
        private val input: DataInputStream,
        private val output: DataOutputStream,
        val handle: Handle,
    ) {

        private val pending = ConcurrentHashMap<Int, CompletableFuture<String>>()
        private val nextId = AtomicInteger(1)
        private val events = Executors.newFixedThreadPool(2) { r -> Thread(r, "nyshix-starter-event").apply { isDaemon = true } }

        @Volatile private var closed = false

        val isAlive: Boolean
            get() = !closed && socket.isConnected && !socket.isClosed

        fun start() {
            Thread(::readLoop, "nyshix-starter-reader").apply { isDaemon = true }.start()
        }

        fun exec(command: String): ShellResult {
            val json = request(TYPE_EXEC, command) ?: throw IllegalStateException("starter disconnected")
            val obj = JSONObject(json)
            if (!obj.optBoolean("ok", false)) {
                return ShellResult(-1, "", obj.optString("error", "starter rejected command"))
            }
            return ShellResult(
                obj.optInt("exit", -1),
                obj.optString("stdout", ""),
                obj.optString("stderr", ""),
            )
        }

        /** Send one request and wait for its typed reply. */
        fun request(type: Int, body: String, timeoutMs: Long = 20_000): String? {
            if (!isAlive) return null
            val id = nextId.getAndIncrement()
            val future = CompletableFuture<String>()
            pending[id] = future
            return try {
                writeFrame(type, id, body.toByteArray(Charsets.UTF_8))
                future.get(timeoutMs, TimeUnit.MILLISECONDS)
            } catch (t: Throwable) {
                Log.w(TAG, "request type=$type failed: ${t.message}")
                null
            } finally {
                pending.remove(id)
            }
        }

        fun stop() {
            try {
                request(TYPE_STOP, "", 2_000)
            } catch (_: Throwable) {
            }
        }

        fun close() {
            closed = true
            events.shutdownNow()
            try {
                socket.close()
            } catch (_: Throwable) {
            }
        }

        private fun readLoop() {
            while (!closed) {
                val frame = try {
                    val length = input.readInt()
                    if (length < 5 || length > 8 * 1024 * 1024) {
                        Log.w(TAG, "bad frame length $length")
                        null
                    } else {
                        val bytes = ByteArray(length)
                        input.readFully(bytes)
                        bytes
                    }
                } catch (t: Throwable) {
                    null
                }
                if (frame == null) {
                    Log.i(TAG, "starter session closed")
                    closed = true
                    pending.values.forEach { it.completeExceptionally(IllegalStateException("starter disconnected")) }
                    return
                }

                val type = frame[0].toInt() and 0xff
                val id = ((frame[1].toInt() and 0xff) shl 24) or
                    ((frame[2].toInt() and 0xff) shl 16) or
                    ((frame[3].toInt() and 0xff) shl 8) or
                    (frame[4].toInt() and 0xff)
                val body = String(frame, 5, frame.size - 5, Charsets.UTF_8)

                when (type) {
                    TYPE_REPLY -> pending.remove(id)?.complete(body)
                    TYPE_EVENT -> events.execute {
                        val reply = handleEvent(body)
                        try {
                            writeFrame(TYPE_EVENT_REPLY, id, reply.toByteArray(Charsets.UTF_8))
                        } catch (t: Throwable) {
                            Log.w(TAG, "event reply failed: ${t.message}")
                        }
                    }
                    else -> Log.w(TAG, "unknown frame type=$type")
                }
            }
        }

        /** Answer a decision the starter's Binder endpoint needs. */
        private fun handleEvent(json: String): String {
            val reply = JSONObject()
            try {
                val event = JSONObject(json)
                when (event.optString("op")) {
                    "check_uid" -> {
                        val uid = event.optInt("uid", -1)
                        reply.put("ok", true).put("allowed", NyshixNative.checkPermission(uid))
                    }
                    "attach" -> {
                        val uid = event.optInt("uid", -1)
                        val pid = event.optInt("pid", -1)
                        val pkg = event.optString("package")
                        val api = event.optInt("apiVersion", -1)
                        val allowed = NyshixNative.shizukuAttach(uid, pid, pkg, api)
                        reply.put("ok", true).put("allowed", allowed)
                        Log.i(TAG, "shizuku attach uid=$uid pid=$pid pkg=$pkg api=$api allowed=$allowed")
                    }
                    else -> reply.put("ok", false).put("error", "unknown op")
                }
            } catch (t: Throwable) {
                Log.w(TAG, "event failed: ${t.message}")
                reply.put("ok", false).put("error", t.message ?: "error")
            }
            return reply.toString()
        }

        @Synchronized
        private fun writeFrame(type: Int, id: Int, body: ByteArray) {
            output.writeInt(body.size + 5)
            output.writeByte(type)
            output.writeInt(id)
            if (body.isNotEmpty()) output.write(body)
            output.flush()
        }

        companion object {
            fun connect(port: Int, token: ByteArray, version: String): Session? = try {
                val socket = Socket().apply {
                    tcpNoDelay = true
                    connect(InetSocketAddress("127.0.0.1", port), 700)
                    soTimeout = 30_000
                }
                val input = DataInputStream(socket.getInputStream())
                val output = DataOutputStream(socket.getOutputStream())

                output.writeInt(token.size + 5)
                output.writeByte(TYPE_AUTH)
                output.writeInt(0)
                output.write(token)
                output.flush()

                val length = input.readInt()
                if (length < 5 || length > 64 * 1024) {
                    socket.close()
                    return null
                }
                val bytes = ByteArray(length)
                input.readFully(bytes)
                val obj = JSONObject(String(bytes, 5, bytes.size - 5, Charsets.UTF_8))
                if (!obj.optBoolean("ok", false)) {
                    socket.close()
                    return null
                }

                Session(
                    socket,
                    input,
                    output,
                    Handle(
                        port = port,
                        pid = obj.optInt("pid", -1),
                        uid = obj.optInt("uid", -1),
                        seContext = obj.optString("se", "unknown"),
                        version = obj.optString("version", version),
                    ),
                )
            } catch (t: Throwable) {
                Log.d(TAG, "starter connect $port: ${t.message}")
                null
            }
        }
    }
}
