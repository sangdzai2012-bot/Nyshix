package com.nyshix.systemmanager.compose.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.nyshix.app.core.UpdateChecker
import com.nyshix.app.services.NyshixStarter
import com.nyshix.systemmanager.compose.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * One update check for the whole app.
 *
 * The shell runs [check] once at start, so a new release shows up without a tap.
 * The row in Settings calls the same function to check again by hand. A newer
 * release is downloaded and installed in the app, with no browser.
 */
object UpdateCenter {
    data class State(
        /** A check has finished at least once. */
        val checked: Boolean = false,
        /** A check is running now. */
        val checking: Boolean = false,
        /** The latest release is newer than the installed build. */
        val newer: Boolean = false,
        /** Tag of the latest release, for example `1.1`. */
        val latestVersion: String? = null,
        /** APK download link, or the release page when the release has no APK. */
        val downloadUrl: String? = null,
        /** The last check failed, for example because the network is down. */
        val failed: Boolean = false,
        /** The new APK is downloading now. */
        val downloading: Boolean = false,
        /** Download progress from 0 to 1. */
        val progress: Float = 0f,
        /** The new APK is being installed now. */
        val installing: Boolean = false,
        /** Last install attempt error, if any. */
        val error: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** Version name of the installed build. */
    fun installedVersion(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull().orEmpty().ifBlank { "1.0" }

    /** Reads the latest GitHub release and updates [state]. Two calls never overlap. */
    suspend fun check(currentVersion: String) {
        if (_state.value.checking) return
        _state.value = _state.value.copy(checking = true, failed = false)
        val latest = withContext(Dispatchers.IO) { UpdateChecker.latest() }
        _state.value = _state.value.copy(
            checked = true,
            checking = false,
            newer = latest != null && UpdateChecker.isNewer(latest.version, currentVersion),
            latestVersion = latest?.version,
            downloadUrl = latest?.let { it.apkUrl.ifBlank { it.pageUrl } },
            failed = latest == null,
        )
    }

    /**
     * Download the new APK and install it in the app.
     *
     * The install goes through the paired ADB starter first, so it needs no screen.
     * When that is not available, the system installer opens on the downloaded file.
     * Returns a message for the snackbar. Blocking parts run on IO; call from a coroutine.
     */
    suspend fun downloadAndInstall(context: Context): String {
        val current = _state.value
        if (current.downloading || current.installing) return ""
        if (!current.newer) return tr("Bạn đang dùng bản mới nhất.")

        val url = current.downloadUrl.orEmpty()
        if (!url.endsWith(".apk", ignoreCase = true)) {
            return tr("Bản phát hành không có file APK.")
        }

        _state.value = current.copy(
            downloading = true,
            progress = 0f,
            installing = false,
            error = null,
        )

        val app = context.applicationContext
        val apk = withContext(Dispatchers.IO) {
            downloadApk(app, url, current.latestVersion.orEmpty())
        }
        if (apk == null) {
            _state.value = _state.value.copy(
                downloading = false,
                error = "download",
            )
            return tr("Không tải được bản mới. Xem lại kết nối mạng.")
        }

        _state.value = _state.value.copy(downloading = false, installing = true, progress = 1f)

        val silent = withContext(Dispatchers.IO) {
            installWithStarter(apk)
        }
        if (silent) {
            _state.value = _state.value.copy(installing = false)
            return tr("Đã cài bản mới. Ứng dụng sẽ tự khởi động lại.")
        }

        val opened = openSystemInstaller(app, apk)
        _state.value = _state.value.copy(
            installing = false,
            error = if (opened) null else "installer",
        )
        return if (opened) {
            tr("Đang mở bộ cài hệ thống. Hãy bấm Cài đặt.")
        } else {
            tr("Không mở được bộ cài.")
        }
    }

    private fun downloadApk(context: Context, url: String, version: String): File? = try {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "update")
        if (!dir.exists()) dir.mkdirs()
        val safeVersion = version.ifBlank { "new" }.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(dir, "nyshix-$safeVersion.apk")
        if (target.exists()) target.delete()

        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/octet-stream")
            setRequestProperty("User-Agent", "Nyshix")
        }
        val total = connection.contentLengthLong
        try {
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var copied = 0L
                    var lastPercent = -1
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        copied += read
                        if (total > 0) {
                            val percent = ((copied * 100) / total).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                _state.value = _state.value.copy(progress = percent / 100f)
                            }
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        if (target.length() > 0) target else null
    } catch (_: Throwable) {
        null
    }

    /** Silent install with the paired ADB starter. The system server cannot read /storage. */
    private fun installWithStarter(apk: File): Boolean {
        val install = "cp '${apk.absolutePath}' /data/local/tmp/nyshix_update.apk && " +
            "pm install -r /data/local/tmp/nyshix_update.apk; " +
            "rc=\$?; rm -f /data/local/tmp/nyshix_update.apk; exit \$rc"
        val result = NyshixStarter.exec(install) ?: return false
        val text = (result.stdout + "\n" + result.stderr)
        return text.contains("Success", ignoreCase = true) &&
            !text.contains("Failure", ignoreCase = true)
    }

    /** Opens the system installer for the downloaded APK, with no browser involved. */
    private suspend fun openSystemInstaller(context: Context, apk: File): Boolean =
        withContext(Dispatchers.Main) {
            runCatching {
                val uri: Uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    apk,
                )
                context.startActivity(
                    Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                Intent.FLAG_ACTIVITY_NEW_TASK,
                        ),
                )
            }.isSuccess
        }
}
