package com.nyshix.app.services

import android.content.Context
import android.util.Log
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Installs the optional compatibility stub APK (`com.hamondev.shevery`).
 *
 * Two sources, in this order:
 *  1. a copy bundled in `assets/shevery_stub.apk` (works offline, like Shevery's stubs);
 *  2. [STUB_URL], when it is not blank — the download is checked against [STUB_SHA256].
 *
 * The install runs through the privileged channel Nyshix already has: `pm install` as
 * UID 2000 through the starter, then `su` as a fallback. Both run off the main thread.
 */
object StubInstaller {
    private const val TAG = "NyshixStub"

    /** Package id of the stub APK. */
    const val STUB_PACKAGE = "com.hamondev.shevery"

    /** Bundled copy, kept in `core/src/main/assets/`. */
    private const val STUB_ASSET = "shevery_stub.apk"

    /** Optional update source. Leave blank to always use the bundled copy. */
    const val STUB_URL = ""

    /** SHA-256 of the bundled stub; a download must match it. */
    private const val STUB_SHA256 =
        "c8319291684952a13d7813ee2b2f9eedc43a91271ba37398ce57800421c0d6ca"

    sealed class Outcome {
        /** The stub was installed silently through the shell channel. */
        data class Installed(val message: String) : Outcome()

        /** Silent install not possible: the caller must open the system installer for [apk]. */
        data class Prompt(val apk: File, val message: String) : Outcome()

        data class Failed(val message: String) : Outcome()
    }

    /** Version name of the installed stub, or null when it is not installed. */
    fun installedVersion(context: Context): String? = try {
        context.packageManager.getPackageInfo(STUB_PACKAGE, 0).versionName ?: "đã cài"
    } catch (_: Throwable) {
        null
    }

    /**
     * Download (when needed) and install the stub. Blocking: call from an IO coroutine.
     *
     * `pm install` runs in the system server, and that process cannot read files on
     * `/storage`, so the shell channel first copies the APK to `/data/local/tmp`. When no
     * shell channel exists, the caller gets [Outcome.Prompt] and opens the system installer.
     */
    fun install(context: Context): Outcome {
        val apk = prepare(context)
            ?: return Outcome.Failed("Không có file gói phụ và không tải được từ mạng.")

        val path = apk.absolutePath
        val installCommand = "cp '$path' /data/local/tmp/nyshix_stub.apk && " +
            "pm install -r -d -t -g /data/local/tmp/nyshix_stub.apk; " +
            "rm -f /data/local/tmp/nyshix_stub.apk"

        NyshixStarter.exec(installCommand)?.let { result ->
            if (succeeded(result.stdout, result.stderr)) {
                Log.i(TAG, "installed via starter")
                return Outcome.Installed("Đã cài gói phụ Shevery.")
            }
            Log.w(TAG, "starter install failed: ${result.stdout.trim()} ${result.stderr.trim()}")
        }

        runSu(installCommand)?.let { output ->
            if (succeeded(output, output)) {
                Log.i(TAG, "installed via su")
                return Outcome.Installed("Đã cài gói phụ Shevery.")
            }
            Log.w(TAG, "su install failed: ${output.trim()}")
        }

        return Outcome.Prompt(
            apk = apk,
            message = "Chuyển sang bộ cài của hệ thống. Bạn bấm Cài đặt ở hộp thoại tiếp theo.",
        )
    }

    /** Returns a readable APK file: bundled asset first, then the optional URL. */
    private fun prepare(context: Context): File? {
        val target = File(context.getExternalFilesDir(null) ?: context.filesDir, STUB_ASSET)
        if (target.exists() && target.length() > 0 && sha256(target) == STUB_SHA256) {
            return target
        }

        // 1. Bundled copy.
        try {
            context.assets.open(STUB_ASSET).use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            if (sha256(target) == STUB_SHA256) return target
            Log.w(TAG, "bundled asset checksum mismatch")
        } catch (t: Throwable) {
            Log.w(TAG, "no bundled asset: ${t.message}")
        }

        // 2. Download.
        if (STUB_URL.isBlank()) return null
        return try {
            val connection = (URL(STUB_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
            }
            connection.inputStream.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            connection.disconnect()
            if (sha256(target) == STUB_SHA256) {
                target
            } else {
                Log.w(TAG, "downloaded stub checksum mismatch")
                target.delete()
                null
            }
        } catch (t: Throwable) {
            Log.w(TAG, "download failed: ${t.message}")
            null
        }
    }

    private fun sha256(file: File): String? = try {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(8 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    } catch (_: Throwable) {
        null
    }

    private fun succeeded(stdout: String, stderr: String): Boolean {
        val text = (stdout + "\n" + stderr).trim()
        return text.contains("Success", ignoreCase = true) && !text.contains("Failure", ignoreCase = true)
    }

    private fun runSu(command: String): String? = try {
        val process = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
        val output = process.inputStream.bufferedReader().use { it.readText() }
        if (!process.waitFor(60, TimeUnit.SECONDS)) {
            process.destroy()
            null
        } else {
            output
        }
    } catch (t: Throwable) {
        Log.w(TAG, "su unavailable: ${t.message}")
        null
    }
}
