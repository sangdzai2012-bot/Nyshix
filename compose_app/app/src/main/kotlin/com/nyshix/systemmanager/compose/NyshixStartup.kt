package com.nyshix.systemmanager.compose

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nyshix.systemmanager.compose.i18n.tr
import com.nyshix.systemmanager.compose.ui.PermissionsViewModel
import com.nyshix.systemmanager.compose.ui.ServerViewModel
import com.nyshix.systemmanager.compose.ui.SettingsViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The work that must finish before the main shell is shown.
 *
 * [label] stays in Vietnamese and is translated where it is shown: an enum entry is
 * built once, so a translation there would keep the language it was built with.
 */
private enum class PreloadTask(val label: String, val bit: Int) {
    CORE("Khởi tạo lõi hệ thống", 1),
    PERMISSIONS("Đọc danh sách quyền Shizuku", 2),
    APPS("Lập chỉ mục ứng dụng đã cài", 4),
}

// The server status is the only preload the shell waits for. The cap keeps a slow
// binder call from holding the loading screen.
private val CORE_TIMEOUT_MS = 1_500L
// Short floor so a warm start does not flash the loading screen for one frame.
private val MIN_LOADING_MS = 350L

/**
 * Shows a Material 3 loading screen while the app data and the first composition of
 * the tab screens are prepared.
 *
 * The shell used to be the first thing composed after the theme. Every tab then paid
 * its first-composition cost when it was opened, which looked like the app "lagging"
 * for a moment and becoming smooth later. The shell is still composed behind the
 * loading surface, but only the visible tab is composed there: the other tabs are
 * warmed one at a time after the shell shows, so opening the app stays short and a
 * tap on a tab still finds its screen ready.
 */
@Composable
fun NyshixStartup(settingsViewModel: SettingsViewModel) {
    val serverViewModel: ServerViewModel = viewModel()
    val permissionsViewModel: PermissionsViewModel = viewModel()

    var showShell by remember { mutableStateOf(false) }
    var showLoading by remember { mutableStateOf(true) }
    var completedMask by remember { mutableIntStateOf(0) }
    val preloadScope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        val startedAt = SystemClock.elapsedRealtime()

        // The permission list and the installed-app index are the slow part: the app
        // index walks every installed package. Both screens show their own progress,
        // so fill them behind the shell instead of holding this screen for them.
        preloadScope.launch {
            permissionsViewModel.loadRequestedNow()
            completedMask = completedMask or PreloadTask.PERMISSIONS.bit
        }
        preloadScope.launch {
            permissionsViewModel.loadInstalledNow()
            completedMask = completedMask or PreloadTask.APPS.bit
        }

        // Home only needs the server status, so the shell waits for that alone.
        withTimeoutOrNull(CORE_TIMEOUT_MS) { serverViewModel.refreshNow() }
        completedMask = completedMask or PreloadTask.CORE.bit

        // Avoid a flash when the cached process starts almost instantly.
        val elapsed = SystemClock.elapsedRealtime() - startedAt
        if (elapsed < MIN_LOADING_MS) delay(MIN_LOADING_MS - elapsed)

        // Compose the shell under the opaque loading surface, then let it render one
        // full frame before revealing it.
        showShell = true
        withFrameNanos { }
        withFrameNanos { }
        showLoading = false
    }

    Box(Modifier.fillMaxSize()) {
        if (showShell) {
            NyshixApp(
                settingsViewModel = settingsViewModel,
                serverViewModel = serverViewModel,
                permissionsViewModel = permissionsViewModel,
            )
        }

        AnimatedVisibility(
            visible = showLoading,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(240)),
        ) {
            StartupLoadingScreen(completedMask = completedMask)
        }
    }
}

@Composable
private fun StartupLoadingScreen(completedMask: Int) {
    val total = PreloadTask.entries.size
    val completed = PreloadTask.entries.count { completedMask and it.bit != 0 }
    val progress by animateFloatAsState(
        targetValue = completed.toFloat() / total,
        animationSpec = tween(320),
        label = "preloadProgress",
    )
    val current = PreloadTask.entries.firstOrNull { completedMask and it.bit == 0 }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Surface(
                modifier = Modifier.size(104.dp),
                shape = RoundedCornerShape(32.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Outlined.Shield,
                        contentDescription = null,
                        modifier = Modifier.size(56.dp),
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
            Text(
                "Nyshix",
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                tr("Đang chuẩn bị hệ thống"),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(32.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 280.dp),
            )
            Spacer(Modifier.height(14.dp))
            Text(
                current?.label?.let(::tr) ?: tr("Hoàn tất"),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                tr("Lần đầu khởi động có thể mất vài giây."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
