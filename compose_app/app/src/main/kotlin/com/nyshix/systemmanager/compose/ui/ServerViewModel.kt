package com.nyshix.systemmanager.compose.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nyshix.app.core.ServerController
import com.nyshix.app.core.ServerStatus
import com.nyshix.app.services.NyshixStarter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.nyshix.systemmanager.compose.i18n.tr

/**
 * Direct Kotlin → Rust/Shizuku bridge for the UI. No MethodChannel: [ServerController]
 * calls the JNI exports in `libnyshix_core.so` and the existing starter.
 */
class ServerViewModel(application: Application) : AndroidViewModel(application) {

    private val _status = MutableStateFlow(ServerStatus())
    val status = _status.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events = _events.asSharedFlow()

    /**
     * True while a screen that shows the status is on top. Tabs stay composed after
     * their first visit, so the subscription count alone would keep this polling
     * forever in the background of another tab.
     */
    @Volatile
    private var pollingEnabled = false

    fun setPollingEnabled(enabled: Boolean) {
        val wasEnabled = pollingEnabled
        pollingEnabled = enabled
        if (enabled && !wasEnabled && _status.subscriptionCount.value > 0) {
            viewModelScope.launch { refreshNow() }
        }
    }

    init {
        // Loading libnyshix_core.so, creating the Tokio runtime and attaching the
        // Shizuku listeners used to run inside the ViewModel constructor, i.e. on the
        // main thread before the first Compose frame. Do it on IO instead so the UI
        // appears immediately; status()/start() also guard themselves with init().
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ServerController.init(getApplication()) }
            refreshNow()
        }
        viewModelScope.launch {
            // Adaptive polling: 5s while running (for uptime/health), 10s while idle.
            // Stops completely while no visible screen collects the status.
            while (isActive) {
                val intervalMs = if (_status.value.isRunning) 5_000L else 10_000L
                delay(intervalMs)
                if (pollingEnabled && _status.subscriptionCount.value > 0) {
                    refreshNow()
                }
            }
        }
    }

    fun setMethod(method: String) {
        ServerController.setStartMethod(method)
        _status.value = _status.value.copy(startMethod = method, errorMessage = null)
    }

    fun start(method: String = _status.value.startMethod) {
        if (_busy.value) return
        ServerController.setStartMethod(method)
        _status.value = _status.value.copy(startMethod = method, errorMessage = null)
        viewModelScope.launch {
            _busy.value = true
            val ok = withContext(Dispatchers.IO) {
                ServerController.start(getApplication(), method)
            }
            refreshNow()
            _busy.value = false
            if (!ok) {
                _events.emit(
                    _status.value.errorMessage ?: tr("Không thể khởi động Server."),
                )
            }
        }
    }

    fun stop() {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            withContext(Dispatchers.IO) { ServerController.stop(getApplication()) }
            refreshNow()
            _busy.value = false
        }
    }

    fun restart() {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            val ok = withContext(Dispatchers.IO) { ServerController.restart(getApplication()) }
            refreshNow()
            _busy.value = false
            if (!ok) {
                _events.emit(_status.value.errorMessage ?: tr("Khởi động lại thất bại."))
            }
        }
    }

    fun refresh() {
        viewModelScope.launch { refreshNow() }
    }

    suspend fun refreshNow() {
        _status.value = withContext(Dispatchers.IO) {
            runCatching { ServerController.status(getApplication()) }
                .getOrElse { ServerStatus(errorMessage = it.message) }
        }
    }

    suspend fun prepareUsb(): NyshixStarter.UsbCommand? = withContext(Dispatchers.IO) {
        ServerController.prepareUsbAdb(getApplication())
    }

    fun cancelUsb() = ServerController.cancelUsbAdb()

    fun report(message: String) {
        _events.tryEmit(message)
    }
}
