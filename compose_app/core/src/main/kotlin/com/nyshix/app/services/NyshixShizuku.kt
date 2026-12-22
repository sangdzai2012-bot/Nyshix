package com.nyshix.app.services

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import rikka.shizuku.Shizuku
import rikka.shizuku.server.ConfigManager
import java.util.concurrent.TimeUnit

/**
 * Nyshix as a Shizuku server + manager.
 *
 * The privileged side is Shizuku-Next's own server code (compiled into this app and shipped in
 * `libs/`), started as the shell UID through Nyshix's ADB channel:
 *
 * ```
 * CLASSPATH=<this APK> app_process /system/bin --nice-name=shizuku_server \
 *     rikka.shizuku.server.ShizukuService
 * ```
 *
 * `ShizukuService` derives the manager package from the APK path in `CLASSPATH`, so the manager
 * is this app's package id (now `moe.shizuku.privileged.api`) and this app may use the manager-only calls
 * (`getFlagsForUid` / `updateFlagsForUid`) and receives the permission prompt intent.
 *
 * Client apps keep using the standard Shizuku API: they declare
 * `moe.shizuku.manager.permission.API_V23` (defined here) and the server pushes its Binder into
 * their `<pkg>.shizuku` provider.
 */
object NyshixShizuku {
    private const val TAG = "NyshixShizuku"

    const val CLIENT_PERMISSION = "moe.shizuku.manager.permission.API_V23"
    const val REQUEST_PERMISSION_ACTION = "moe.shizuku.privileged.api.intent.action.REQUEST_PERMISSION"
    private const val PROVIDER_SUFFIX = ".shizuku"
    private const val SERVER_CLASS = "rikka.shizuku.server.ShizukuService"
    private const val SERVER_NAME = "shizuku_server"
    private const val SERVER_LOG = "/data/local/tmp/shizuku_server.log"
    private const val REQUEST_CODE = 4210

    data class ClientApp(
        val uid: Int,
        val packageName: String,
        val appName: String,
        val version: String,
        val isSystem: Boolean,
        val granted: Boolean,
        val denied: Boolean = false,
    )

    @Volatile private var initialized = false
    @Volatile private var requested = false
    @Volatile var lastError: String? = null
        private set

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            initialized = true
            try {
                Shizuku.addBinderReceivedListenerSticky { onBinderReceived() }
                Shizuku.addBinderDeadListener { requested = false }
                Shizuku.addRequestPermissionResultListener { requestCode, grantResult ->
                    Log.i(TAG, "permission result code=$requestCode result=$grantResult")
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Shizuku API unavailable: ${t.message}")
            }
        }
    }

    private fun onBinderReceived() {
        if (requested) return
        requested = true
        Log.i(TAG, "binder received version=${version()} uid=${serverUid()}")
    }

    val isAvailable: Boolean
        get() = try {
            Shizuku.pingBinder()
        } catch (_: Throwable) {
            false
        }

    fun isGranted(): Boolean = try {
        isAvailable && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    fun version(): Int = try {
        if (isAvailable) Shizuku.getVersion() else -1
    } catch (_: Throwable) {
        -1
    }

    fun serverUid(): Int = try {
        if (isAvailable) Shizuku.getUid() else -1
    } catch (_: Throwable) {
        -1
    }

    /** Ask Shizuku for the permission of this app (only relevant for non-manager callers). */
    fun requestPermission(): Boolean = try {
        if (!isAvailable) {
            false
        } else {
            Shizuku.requestPermission(REQUEST_CODE)
            true
        }
    } catch (_: Throwable) {
        false
    }

    // ── server process ──────────────────────────────────────────────────────

    /** Start the embedded Shizuku server as the shell user, once. */
    fun startServer(context: Context): Boolean = synchronized(this) {
        if (isAvailable) {
            lastError = null
            return true
        }
        val apk = try {
            context.applicationInfo.sourceDir
        } catch (t: Throwable) {
            lastError = "Không lấy được đường dẫn APK: ${t.message}"
            Log.w(TAG, "no APK path: ${t.message}")
            return false
        }
        if (!NyshixStarter.isReady) {
            lastError = "Starter chưa sẵn sàng để khởi động server Shizuku."
            Log.w(TAG, lastError!!)
            return false
        }
        var running = readServerPids()
        if (running.isNotEmpty() && !isAvailable) {
            // Give a fresh server a moment to deliver its binder, then replace a stale
            // one left from a previous app version.
            val waitUntil = System.currentTimeMillis() + 1_500
            while (System.currentTimeMillis() < waitUntil && !isAvailable) {
                try {
                    Thread.sleep(150)
                } catch (_: InterruptedException) {
                    break
                }
            }
            if (!isAvailable) {
                Log.w(TAG, "Replacing stale $SERVER_NAME pids=$running")
                NyshixStarter.exec("kill -9 ${running.joinToString(" ")} 2>/dev/null; true")
                running = emptyList()
            }
        }
        if (running.isEmpty()) {
            // Clear the previous log so diagnostics reflect this launch attempt, and fully
            // detach stdin/stdout/stderr with nohup so exiting the subshell never sends SIGHUP.
            val command = "rm -f $SERVER_LOG 2>/dev/null; " +
                "nohup env CLASSPATH='$apk' app_process /system/bin --nice-name=$SERVER_NAME " +
                "$SERVER_CLASS </dev/null >>$SERVER_LOG 2>&1 &"
            val result = NyshixStarter.exec(command)
            Log.i(
                TAG,
                "server launch exit=${result?.exitCode} stdout=${result?.stdout?.take(120)} " +
                    "stderr=${result?.stderr?.take(200)}",
            )
            if (result == null) {
                lastError = "Không thể gửi lệnh khởi động shizuku_server."
                return false
            }
        }
        val startedAt = System.currentTimeMillis()
        val deadline = startedAt + 12_000
        while (System.currentTimeMillis() < deadline) {
            if (isAvailable) {
                lastError = null
                Log.i(TAG, "server binder received in ${System.currentTimeMillis() - startedAt}ms")
                return true
            }
            // Fail fast if the launched process already exited instead of waiting 12 seconds.
            if (System.currentTimeMillis() - startedAt > 2_000 && readServerPids().isEmpty()) {
                val tail = readServerLogTail()
                lastError = if (tail.isNotBlank()) tail else "shizuku_server đã thoát ngay sau khi chạy."
                Log.w(TAG, "server exited early: $lastError")
                return false
            }
            try {
                Thread.sleep(200)
            } catch (_: InterruptedException) {
                return false
            }
        }
        val tail = readServerLogTail()
        lastError = if (tail.isNotBlank()) tail else "shizuku_server không gửi Binder về ứng dụng."
        Log.w(TAG, "server did not publish a binder: $lastError")
        return false
    }

    /** Safely ensure the embedded Shizuku server is running when the shell starter is attached. */
    fun ensureServer(context: Context): Boolean {
        if (isAvailable) return true
        if (!NyshixStarter.isReady) return false
        return startServer(context.applicationContext)
    }

    private fun readServerPids(): List<Int> = try {
        NyshixStarter.exec("pidof $SERVER_NAME")
            ?.stdout
            ?.trim()
            ?.split(Regex("\\s+"))
            ?.mapNotNull { it.toIntOrNull() }
            .orEmpty()
    } catch (_: Throwable) {
        emptyList()
    }

    private fun readServerLogTail(): String = try {
        NyshixStarter.exec("tail -n 8 $SERVER_LOG 2>/dev/null")
            ?.stdout
            ?.trim()
            .orEmpty()
    } catch (_: Throwable) {
        ""
    }

    fun serverPid(): Int = readServerPids().firstOrNull() ?: -1

    // ── manager side ────────────────────────────────────────────────────────

    private fun flagsFor(uid: Int): Int = try {
        if (isAvailable) Shizuku.getFlagsForUid(uid, ConfigManager.MASK_PERMISSION) else 0
    } catch (t: Throwable) {
        Log.w(TAG, "getFlagsForUid($uid): ${t.message}")
        0
    }

    /** Grant or revoke access; the server also mirrors the runtime permission and force-stops. */
    fun setAllowed(uid: Int, allowed: Boolean): Boolean = try {
        if (!isAvailable) {
            false
        } else {
            Shizuku.updateFlagsForUid(
                uid,
                ConfigManager.MASK_PERMISSION,
                if (allowed) ConfigManager.FLAG_ALLOWED else ConfigManager.FLAG_DENIED,
            )
            true
        }
    } catch (t: Throwable) {
        Log.w(TAG, "updateFlagsForUid($uid, $allowed): ${t.message}")
        false
    }

    /** Installed apps that use the Shizuku API, with their real grant state. */
    fun clientApps(context: Context): List<ClientApp> {
        val pm = context.packageManager
        val installed = try {
            pm.getInstalledPackages(
                PackageManager.GET_PERMISSIONS or PackageManager.GET_PROVIDERS
            )
        } catch (t: Throwable) {
            Log.w(TAG, "getInstalledPackages failed: ${t.message}")
            return emptyList()
        }

        val clients = ArrayList<ClientApp>()
        for (info in installed) {
            val packageName = info.packageName
            if (packageName == context.packageName) continue
            val appInfo = info.applicationInfo ?: continue

            val requestsPermission =
                info.requestedPermissions?.contains(CLIENT_PERMISSION) == true
            val hasProvider = info.providers?.any { it?.authority == packageName + PROVIDER_SUFFIX } == true
            if (!requestsPermission && !hasProvider) continue

            val label = try {
                pm.getApplicationLabel(appInfo).toString()
            } catch (_: Throwable) {
                packageName
            }
            clients.add(
                ClientApp(
                    uid = appInfo.uid,
                    packageName = packageName,
                    appName = label,
                    version = info.versionName ?: "1.0",
                    isSystem = (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0,
                    granted = false,
                )
            )
        }

        val sorted = clients.sortedBy { it.appName.lowercase() }
        if (isAvailable) {
            return sorted.map {
                val flags = flagsFor(it.uid)
                it.copy(
                    granted = (flags and ConfigManager.FLAG_ALLOWED) != 0,
                    denied = (flags and ConfigManager.FLAG_DENIED) != 0,
                )
            }
        }
        return applyGrantState(context, sorted)
    }

    /** Binder-less fallback: read the mirrored runtime permission through the shell. */
    private fun applyGrantState(context: Context, apps: List<ClientApp>): List<ClientApp> {
        if (apps.isEmpty()) return apps
        if (!NyshixStarter.isReady && !isGranted()) return apps
        val command = apps.joinToString("; ") {
            "echo @@${it.packageName}; dumpsys package '${it.packageName}' | grep -F '$CLIENT_PERMISSION'"
        }
        val output = shell(context, command) ?: return apps

        val granted = HashMap<String, Boolean>()
        var current: String? = null
        for (line in output.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("@@")) {
                current = trimmed.substring(2).trim()
                granted[current] = false
                continue
            }
            val pkg = current ?: continue
            if (!trimmed.contains(CLIENT_PERMISSION)) continue
            if (trimmed.contains("granted=true")) granted[pkg] = true
        }
        return apps.map { it.copy(granted = granted[it.packageName] ?: false) }
    }

    /** Run a command as the shell user: Nyshix's starter first, then Shizuku's server. */
    fun shell(context: Context, command: String): String? {
        NyshixStarter.exec(command)?.let { result ->
            if (result.exitCode == 0) return result.stdout
        }
        return shizukuShell(command)
    }

    private fun shizukuShell(command: String): String? {
        if (!isGranted()) return null
        return try {
            val method = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java,
            )
            method.isAccessible = true
            val process = method.invoke(null, arrayOf("sh", "-c", command), null, null) as Process
            val stdout = process.inputStream.bufferedReader().use { it.readText() }
            process.waitFor(20, TimeUnit.SECONDS)
            stdout
        } catch (t: Throwable) {
            Log.w(TAG, "shizuku shell failed: ${t.message}")
            null
        }
    }

    fun openManager(context: Context): Boolean = false

    fun managerInstalled(context: Context): Boolean = true
}
