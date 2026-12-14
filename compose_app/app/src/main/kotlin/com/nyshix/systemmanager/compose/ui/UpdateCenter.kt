package com.nyshix.systemmanager.compose.ui

import android.content.Context
import com.nyshix.app.core.UpdateChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * One update check for the whole app.
 *
 * The shell runs [check] once at start, so a new release shows up without a tap.
 * The row in Settings calls the same function to check again by hand.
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
        _state.value = State(
            checked = true,
            checking = false,
            newer = latest != null && UpdateChecker.isNewer(latest.version, currentVersion),
            latestVersion = latest?.version,
            downloadUrl = latest?.let { it.apkUrl.ifBlank { it.pageUrl } },
            failed = latest == null,
        )
    }
}
