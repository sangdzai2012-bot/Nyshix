package com.nyshix.systemmanager.compose.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nyshix.app.core.AppEntry
import com.nyshix.app.core.AppRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The package scan must not keep the list spinner running forever. */
private const val SCAN_TIMEOUT_MS = 20_000L
/** Avoid rescanning all packages on rapid tab switches. */
private const val REQUESTED_CACHE_TTL_MS = 30_000L

enum class PermissionFilter { AUTHORIZED, PENDING, DENIED }

/**
 * Shizuku client list (Permission Center + Home counters) and the full installed-app
 * list (App Manager only). The installed scan is slow, so it runs only when the App
 * Manager needs it, is cached until a forced refresh, and gives up after 20 seconds.
 */
class PermissionsViewModel(application: Application) : AndroidViewModel(application) {

    private val _requested = MutableStateFlow<List<AppEntry>>(emptyList())
    val requested = _requested.asStateFlow()

    private val _installed = MutableStateFlow<List<AppEntry>>(emptyList())
    val installed = _installed.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading = _loading.asStateFlow()

    private val _hasLoadedRequested = MutableStateFlow(false)
    @Volatile private var lastRequestedLoadMs = 0L

    private val _loadingApps = MutableStateFlow(false)
    val loadingApps = _loadingApps.asStateFlow()

    private val _hasLoadedApps = MutableStateFlow(false)
    val hasLoadedApps = _hasLoadedApps.asStateFlow()

    private val _appsError = MutableStateFlow(false)
    val appsError = _appsError.asStateFlow()

    private val _processing = MutableStateFlow(false)
    val processing = _processing.asStateFlow()

    private val _query = MutableStateFlow("")
    val query = _query.asStateFlow()

    private val _filter = MutableStateFlow<PermissionFilter?>(null)
    val filter = _filter.asStateFlow()

    fun setQuery(value: String) {
        _query.value = value
    }

    fun setFilter(value: PermissionFilter?) {
        _filter.value = value
    }

    fun loadRequested(force: Boolean = false) {
        viewModelScope.launch { loadRequestedNow(force) }
    }

    /** Refresh only when never loaded or older than [REQUESTED_CACHE_TTL_MS]. */
    fun loadRequestedIfStale() {
        val stale = android.os.SystemClock.elapsedRealtime() - lastRequestedLoadMs > REQUESTED_CACHE_TTL_MS
        if (!_hasLoadedRequested.value || stale) {
            loadRequested(force = true)
        }
    }

    /**
     * Blocking-friendly variant used by the startup preload; idempotent so composing
     * the Permissions tab afterwards does not repeat the package scan.
     */
    suspend fun loadRequestedNow(force: Boolean = false) {
        if (_loading.value) return
        if (_hasLoadedRequested.value && !force) return
        _loading.value = true
        try {
            refreshRequestedNow()
            _hasLoadedRequested.value = true
        } finally {
            _loading.value = false
        }
    }

    suspend fun refreshRequestedNow() {
        _requested.value = withContext(Dispatchers.IO) {
            runCatching { AppRepository.permissionApps(getApplication()) }
                .getOrDefault(_requested.value)
        }
        lastRequestedLoadMs = android.os.SystemClock.elapsedRealtime()
    }

    fun loadInstalled(force: Boolean = false) {
        viewModelScope.launch { loadInstalledNow(force) }
    }

    suspend fun loadInstalledNow(force: Boolean = false) {
        if (_loadingApps.value) return
        if (_hasLoadedApps.value && !force) return
        _loadingApps.value = true
        try {
            val app = getApplication<Application>()
            val apps = withTimeoutOrNull(SCAN_TIMEOUT_MS) {
                withContext(Dispatchers.IO) {
                    runCatching { AppRepository.installedApps(app) }.getOrDefault(emptyList())
                }
            }.orEmpty()
            if (apps.isNotEmpty()) {
                _installed.value = apps
                _hasLoadedApps.value = true
                _appsError.value = false
            } else if (!_hasLoadedApps.value) {
                // An empty result means the scan failed or timed out; do not cache it.
                _appsError.value = true
            }
        } finally {
            _loadingApps.value = false
        }
    }

    fun grant(app: AppEntry, onResult: (Boolean) -> Unit) = mutate(app, revoke = false, onResult)

    fun revoke(app: AppEntry, onResult: (Boolean) -> Unit) = mutate(app, revoke = true, onResult)

    private fun mutate(app: AppEntry, revoke: Boolean, onResult: (Boolean) -> Unit) {
        if (_processing.value) return
        viewModelScope.launch {
            _processing.value = true
            val ok = withContext(Dispatchers.IO) {
                if (revoke) {
                    AppRepository.revoke(app.uid, app.packageName, app.appName)
                } else {
                    AppRepository.grant(
                        getApplication(),
                        app.uid,
                        app.packageName,
                        app.appName,
                        false,
                    )
                }
            }
            if (ok) refreshRequestedNow()
            _processing.value = false
            onResult(ok)
        }
    }
}
