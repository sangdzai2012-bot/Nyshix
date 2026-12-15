package com.nyshix.systemmanager.compose

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nyshix.app.core.ThemeModeSetting
import com.nyshix.systemmanager.compose.i18n.Strings
import com.nyshix.systemmanager.compose.i18n.tr
import com.nyshix.systemmanager.compose.navigation.TopDestination
import com.nyshix.systemmanager.compose.screens.AppManagerScreen
import com.nyshix.systemmanager.compose.screens.ConnectionScreen
import com.nyshix.systemmanager.compose.screens.DiagnosticsScreen
import com.nyshix.systemmanager.compose.screens.HomeScreen
import com.nyshix.systemmanager.compose.screens.LabsScreen
import com.nyshix.systemmanager.compose.screens.OnboardingScreen
import com.nyshix.systemmanager.compose.screens.PermissionsScreen
import com.nyshix.systemmanager.compose.screens.SettingsScreen
import com.nyshix.systemmanager.compose.screens.ShellScreen
import com.nyshix.systemmanager.compose.theme.NyshixTheme
import com.nyshix.systemmanager.compose.ui.ExpressiveNavigationBar
import com.nyshix.systemmanager.compose.ui.ExpressiveNavigationRail
import com.nyshix.systemmanager.compose.ui.NavItem
import com.nyshix.systemmanager.compose.ui.PermissionsViewModel
import com.nyshix.systemmanager.compose.ui.ServerViewModel
import com.nyshix.systemmanager.compose.ui.SettingsViewModel
import com.nyshix.systemmanager.compose.ui.UpdateCenter
import com.nyshix.systemmanager.compose.i18n.tr

private const val ROUTE_SETTINGS = "settings"
private const val ROUTE_SHELL = "shell"
private const val ROUTE_DIAGNOSTICS = "diagnostics"

/** Applies the saved theme settings, then hosts the navigation shell. */
@Composable
fun NyshixRoot(
    settingsViewModel: SettingsViewModel = viewModel(),
) {
    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
    // The whole UI reads text through Strings.translate(), so switching the language here
    // re-renders every screen without a restart.
    SideEffect { Strings.language = settings.language }
    val systemDark = isSystemInDarkTheme()
    val dark = when (settings.themeMode) {
        ThemeModeSetting.LIGHT -> false
        ThemeModeSetting.DARK -> true
        ThemeModeSetting.SYSTEM -> systemDark
    }

    NyshixTheme(darkTheme = dark, dynamicColor = settings.dynamicColor) {
        if (settings.onboardingCompleted) {
            // The server ViewModel (and its native warm-up) is only created once the
            // onboarding flow is done, so a first launch stays light.
            NyshixStartup(settingsViewModel)
        } else {
            OnboardingScreen(onFinish = settingsViewModel::completeOnboarding)
        }
    }
}

/**
 * Root shell: five top-level tabs with a bottom bar on phones and a rail from 600dp,
 * plus full-screen settings/shell/diagnostics routes.
 *
 * Tabs are not a NavHost: a tab that was opened once stays composed and is only laid
 * out at 0dp while another one shows. Navigation used to throw the outgoing screen
 * away and rebuild the next one on every tap, which showed up as a stutter.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NyshixApp(
    settingsViewModel: SettingsViewModel,
    serverViewModel: ServerViewModel = viewModel(),
    permissionsViewModel: PermissionsViewModel = viewModel(),
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val destinations = TopDestination.entries

    // Runs once per app start. The row in Settings can run it again by hand.
    val context = LocalContext.current
    val update by UpdateCenter.state.collectAsStateWithLifecycle()
    val updateScope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        UpdateCenter.check(UpdateCenter.installedVersion(context))
    }

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var overlay by rememberSaveable { mutableStateOf<String?>(null) }
    // Compose the visible tab first. The other tabs are warmed one at a time after the
    // first frame: composing all five before the shell showed made the app take
    // longer to open, while a tab that is warmed before a tap costs nothing on the tap.
    val visited = remember {
        mutableStateListOf<Int>().apply { add(tab) }
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        destinations.indices.forEach { index ->
            if (index !in visited) {
                delay(70)
                visited.add(index)
            }
        }
    }
    val saveableState = rememberSaveableStateHolder()

    // One collector for every screen, so a hidden tab cannot post the same
    // snackbar a second time.
    LaunchedEffect(Unit) {
        serverViewModel.events.collect { snackbarHostState.showSnackbar(it) }
    }

    // Only Home and Connection show the server status: every other tab would otherwise
    // keep asking for it because the screens below stay composed.
    LaunchedEffect(tab, overlay) {
        serverViewModel.setPollingEnabled(overlay == null && (tab == 0 || tab == 1))
    }

    val isTopLevel = overlay == null
    val route = overlay ?: destinations[tab].route

    BackHandler(enabled = overlay != null) { overlay = null }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val expanded = maxWidth >= 600.dp && maxHeight >= 480.dp

        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                Column {
                TopAppBar(
                    title = {
                        Text(
                            titleFor(route),
                            fontWeight = FontWeight.SemiBold,
                        )
                    },
                    navigationIcon = {
                        if (!isTopLevel) {
                            IconButton(onClick = { overlay = null }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = tr("Quay lại"),
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                    actions = {
                        if (route != ROUTE_SETTINGS) {
                            IconButton(onClick = { overlay = ROUTE_SETTINGS }) {
                                Icon(Icons.Outlined.Settings, contentDescription = tr("Cài đặt"))
                            }
                        }
                    },
                )
                    // Small line under the title bar while a newer release exists.
                    if (update.newer) {
                        val busy = update.downloading || update.installing
                        val percent = (update.progress * 100f).toInt().coerceIn(0, 100)
                        val label = when {
                            update.installing -> tr("Đang cài đặt bản mới…")
                            update.downloading -> "${tr("Đang tải bản mới…")} $percent%"
                            else -> tr("Có bản cập nhật mới. Chạm để tải.")
                        }
                        UpdateLine(
                            text = label,
                            busy = busy,
                            progress = if (update.downloading) update.progress else null,
                            onClick = {
                                if (!busy) {
                                    updateScope.launch {
                                        val message = UpdateCenter.downloadAndInstall(context)
                                        if (message.isNotBlank()) {
                                            snackbarHostState.showSnackbar(message)
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
            },
            bottomBar = {
                if (!expanded && isTopLevel) {
                    ExpressiveNavigationBar(
                        items = destinations.map { NavItem(tr(it.label), it.icon, it.selectedIcon) },
                        selectedIndex = tab,
                        onItemSelected = { index -> tab = index },
                    )
                }
            },
        ) { innerPadding ->
            Row(Modifier.fillMaxSize().padding(innerPadding)) {
                if (expanded && isTopLevel) {
                    ExpressiveNavigationRail(
                        items = destinations.map { NavItem(tr(it.label), it.icon, it.selectedIcon) },
                        selectedIndex = tab,
                        onItemSelected = { index -> tab = index },
                    )
                }

                Box(Modifier.weight(1f)) {
                    destinations.forEachIndexed { index, destination ->
                        if (index in visited || index == tab) {
                            val visible = isTopLevel && index == tab
                            Box(
                                if (visible) Modifier.fillMaxSize() else Modifier.size(0.dp),
                            ) {
                                saveableState.SaveableStateProvider(destination.route) {
                                    when (destination) {
                                        TopDestination.Home -> HomeScreen(
                                            viewModel = serverViewModel,
                                            snackbarHostState = snackbarHostState,
                                            onOpenConnection = { tab = 1 },
                                            onOpenPermissions = { tab = 2 },
                                            onOpenLabs = { tab = 4 },
                                            onOpenShell = { overlay = ROUTE_SHELL },
                                            onOpenDiagnostics = { overlay = ROUTE_DIAGNOSTICS },
                                        )

                                        TopDestination.Connection -> ConnectionScreen(
                                            viewModel = serverViewModel,
                                            snackbarHostState = snackbarHostState,
                                            startDiscovery = visible,
                                        )

                                        TopDestination.Permissions -> PermissionsScreen(
                                            viewModel = permissionsViewModel,
                                            snackbarHostState = snackbarHostState,
                                            isVisible = visible,
                                        )

                                        TopDestination.Apps -> AppManagerScreen(
                                            viewModel = permissionsViewModel,
                                            snackbarHostState = snackbarHostState,
                                        )

                                        TopDestination.Labs -> LabsScreen(
                                            onOpenShell = { overlay = ROUTE_SHELL },
                                            onOpenDiagnostics = { overlay = ROUTE_DIAGNOSTICS },
                                            snackbarHostState = snackbarHostState,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    when (overlay) {
                        ROUTE_SETTINGS -> SettingsScreen(
                            viewModel = settingsViewModel,
                            snackbarHostState = snackbarHostState,
                        )

                        ROUTE_SHELL -> ShellScreen(
                            settingsViewModel = settingsViewModel,
                            serverViewModel = serverViewModel,
                            snackbarHostState = snackbarHostState,
                        )

                        ROUTE_DIAGNOSTICS -> DiagnosticsScreen(snackbarHostState = snackbarHostState)
                    }
                }
            }
        }
    }
}

/** Small line under the title bar: a newer release is on GitHub. */
@Composable
private fun UpdateLine(
    text: String,
    busy: Boolean,
    progress: Float?,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !busy, onClick = onClick),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Column {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Outlined.SystemUpdate,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            if (busy) {
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

private fun titleFor(route: String): String = when (route) {
    TopDestination.Home.route -> "Nyshix"
    TopDestination.Connection.route -> tr("Kết nối & Ghép nối")
    TopDestination.Permissions.route -> tr("Quản lý quyền")
    TopDestination.Apps.route -> tr("Ứng dụng")
    TopDestination.Labs.route -> tr("Công cụ hệ thống")
    ROUTE_SETTINGS -> tr("Cài đặt")
    ROUTE_SHELL -> "ADB Shell"
    ROUTE_DIAGNOSTICS -> tr("Chẩn đoán thiết bị")
    else -> "Nyshix"
}
