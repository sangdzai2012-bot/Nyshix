package com.nyshix.systemmanager.compose.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nyshix.app.core.AppLanguage
import com.nyshix.app.core.ThemeModeSetting
import com.nyshix.app.services.StubInstaller
import com.nyshix.systemmanager.compose.i18n.tr
import com.nyshix.systemmanager.compose.ui.ExpressiveGroupHeader
import com.nyshix.systemmanager.compose.ui.ExpressiveIconBadge
import com.nyshix.systemmanager.compose.ui.SettingsViewModel
import com.nyshix.systemmanager.compose.ui.UpdateCenter
import com.nyshix.systemmanager.compose.ui.expressiveGroupShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    snackbarHostState: SnackbarHostState? = null,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var showLicenses by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var stubVersion by remember { mutableStateOf(StubInstaller.installedVersion(context)) }
    var stubMessage by remember { mutableStateOf<String?>(null) }
    var stubBusy by remember { mutableStateOf(false) }
    val currentVersion = remember(context) { UpdateCenter.installedVersion(context) }

    var notificationsOn by remember { mutableStateOf(isNotificationsEnabled(context)) }
    var batteryFree by remember { mutableStateOf(isBatteryUnrestricted(context)) }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { notificationsOn = isNotificationsEnabled(context) }

    val batteryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { batteryFree = isBatteryUnrestricted(context) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationsOn = isNotificationsEnabled(context)
                batteryFree = isBatteryUnrestricted(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val update by UpdateCenter.state.collectAsStateWithLifecycle()
    val updateMessage = when {
        update.installing -> tr("Đang cài đặt bản mới…")
        update.downloading -> "${tr("Đang tải bản mới…")} ${(update.progress * 100f).toInt().coerceIn(0, 100)}%"
        update.checking -> tr("Đang kiểm tra…")
        update.error != null -> tr("Không tải được bản mới. Xem lại kết nối mạng.")
        update.newer -> "${tr("Có bản cập nhật mới.")} ${update.latestVersion.orEmpty()} • ${tr("Chạm để tải & cài.")}"
        update.failed -> tr("Không kiểm tra được. Xem lại kết nối mạng.")
        update.checked -> tr("Bạn đang dùng bản mới nhất.")
        else -> tr("Chạm để tìm bản mới trên GitHub")
    }

    val cs = MaterialTheme.colorScheme

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // ── Expressive Brand & Palette Hero ──────────────────────────────
        SettingsHeroCard(version = currentVersion)

        // ── Giao diện & Material You ─────────────────────────────────────
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            ExpressiveGroupHeader(
                title = tr("Giao diện & Material You"),
                subtitle = tr("Tùy biến ngôn ngữ, màu sắc và chế độ sáng tối"),
            )
            Spacer(Modifier.height(4.dp))

            SettingsGroupSurface(shape = expressiveGroupShape(0, 3)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ExpressiveIconBadge(
                            icon = Icons.Outlined.Language,
                            container = cs.primaryContainer,
                            tint = cs.onPrimaryContainer,
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                tr("Ngôn ngữ hiển thị"),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                if (settings.language == AppLanguage.VIETNAMESE) "Tiếng Việt" else "English",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                    LanguageButtonGroup(
                        language = settings.language,
                        onSelect = viewModel::setLanguage,
                    )
                }
            }

            SettingsGroupSurface(shape = expressiveGroupShape(1, 3)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ExpressiveIconBadge(
                            icon = Icons.Outlined.Palette,
                            container = cs.secondaryContainer,
                            tint = cs.onSecondaryContainer,
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                tr("Chế độ giao diện"),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                when (settings.themeMode) {
                                    ThemeModeSetting.LIGHT -> tr("Sáng")
                                    ThemeModeSetting.SYSTEM -> tr("Hệ thống")
                                    ThemeModeSetting.DARK -> tr("Tối")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                    ThemeModeButtonGroup(
                        selected = settings.themeMode,
                        onSelect = viewModel::setThemeMode,
                    )
                }
            }

            SettingsSwitchItem(
                shape = expressiveGroupShape(2, 3),
                icon = Icons.Outlined.ColorLens,
                iconContainer = cs.tertiaryContainer,
                iconTint = cs.onTertiaryContainer,
                title = tr("Màu động Material 3"),
                subtitle = tr("Đồng bộ bảng màu theo hình nền thiết bị"),
                checked = settings.dynamicColor,
                onCheckedChange = viewModel::setDynamicColor,
            )
        }

        // ── Khởi động & Vòng đời ─────────────────────────────────────────
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            ExpressiveGroupHeader(
                title = tr("Khởi động & Vòng đời"),
                subtitle = tr("Giữ dịch vụ nền hoạt động ổn định"),
            )
            Spacer(Modifier.height(4.dp))

            SettingsSwitchItem(
                shape = expressiveGroupShape(0, 4),
                icon = Icons.Outlined.PowerSettingsNew,
                iconContainer = cs.primaryContainer,
                iconTint = cs.onPrimaryContainer,
                title = tr("Tự khởi chạy khi mở máy"),
                subtitle = tr("Khởi động daemon nền sau khi thiết bị khởi động lại"),
                checked = settings.autoStartOnBoot,
                onCheckedChange = viewModel::setAutoStartOnBoot,
            )
            SettingsSwitchItem(
                shape = expressiveGroupShape(1, 4),
                icon = Icons.Outlined.Visibility,
                iconContainer = cs.secondaryContainer,
                iconTint = cs.onSecondaryContainer,
                title = tr("Giám sát Server (Watchdog)"),
                subtitle = tr("Theo dõi trạng thái tiến trình và Binder định kỳ"),
                checked = settings.watchdogEnabled,
                onCheckedChange = viewModel::setWatchdogEnabled,
            )
            SettingsStatusItem(
                shape = expressiveGroupShape(2, 4),
                icon = Icons.Outlined.NotificationsActive,
                iconContainer = if (notificationsOn) cs.primaryContainer else cs.tertiaryContainer,
                iconTint = if (notificationsOn) cs.onPrimaryContainer else cs.onTertiaryContainer,
                title = tr("Thông báo"),
                subtitle = tr("Hiện tiến trình ghép nối và trạng thái server"),
                badgeText = if (notificationsOn) tr("Đã bật") else tr("Chưa bật"),
                badgePositive = notificationsOn,
                onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationsOn) {
                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    }
                },
            )
            SettingsStatusItem(
                shape = expressiveGroupShape(3, 4),
                icon = Icons.Outlined.BatterySaver,
                iconContainer = if (batteryFree) cs.primaryContainer else cs.tertiaryContainer,
                iconTint = if (batteryFree) cs.onPrimaryContainer else cs.onTertiaryContainer,
                title = tr("Tối ưu hoá pin"),
                subtitle = tr("Miễn tối ưu hoá để hệ thống không dừng Nyshix"),
                badgeText = if (batteryFree) tr("Không hạn chế") else tr("Đang tối ưu"),
                badgePositive = batteryFree,
                onClick = {
                    val direct = Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:${context.packageName}"),
                    )
                    val ok = runCatching { batteryLauncher.launch(direct) }.isSuccess
                    if (!ok) {
                        runCatching {
                            batteryLauncher.launch(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        }
                    }
                },
            )
        }

        // ── Bảo mật & An toàn ────────────────────────────────────────────
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            ExpressiveGroupHeader(title = tr("Bảo mật & An toàn"))
            Spacer(Modifier.height(4.dp))

            SettingsSwitchItem(
                shape = expressiveGroupShape(0, 1),
                icon = Icons.Outlined.Security,
                iconContainer = cs.errorContainer,
                iconTint = cs.onErrorContainer,
                title = tr("Xác nhận lệnh nguy hiểm"),
                subtitle = tr("Hỏi lại trước khi chạy lệnh có nguy cơ thay đổi hệ thống"),
                checked = settings.confirmDangerousCommands,
                onCheckedChange = viewModel::setConfirmDangerousCommands,
            )
        }

        // ── Gói phụ (Shevery Stub) ───────────────────────────────────────
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            ExpressiveGroupHeader(title = tr("Gói phụ (cho app khác)"))
            Spacer(Modifier.height(4.dp))

            SettingsGroupSurface(shape = expressiveGroupShape(0, 1)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ExpressiveIconBadge(
                            icon = Icons.Outlined.Extension,
                            container = cs.secondaryContainer,
                            tint = cs.onSecondaryContainer,
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Shevery Stub",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                stubVersion?.let { tr("Đã cài (phiên bản $it)") } ?: tr("Chưa cài"),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        FilledTonalButton(
                            onClick = {
                                stubBusy = true
                                stubMessage = null
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        StubInstaller.install(context)
                                    }
                                    stubBusy = false
                                    when (result) {
                                        is StubInstaller.Outcome.Installed -> stubMessage = result.message
                                        is StubInstaller.Outcome.Prompt -> {
                                            stubMessage = result.message
                                            runCatching {
                                                val uri = FileProvider.getUriForFile(
                                                    context,
                                                    "${context.packageName}.fileprovider",
                                                    result.apk,
                                                )
                                                context.startActivity(
                                                    Intent(Intent.ACTION_VIEW)
                                                        .setDataAndType(uri, "application/vnd.android.package-archive")
                                                        .addFlags(
                                                            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                                                Intent.FLAG_ACTIVITY_NEW_TASK,
                                                        ),
                                                )
                                            }.onFailure {
                                                stubMessage = tr("Không mở được bộ cài: ${it.message}")
                                            }
                                        }
                                        is StubInstaller.Outcome.Failed -> stubMessage = result.message
                                    }
                                    stubVersion = StubInstaller.installedVersion(context)
                                }
                            },
                            enabled = !stubBusy,
                            shape = CircleShape,
                        ) {
                            if (stubBusy) {
                                LoadingIndicator(modifier = Modifier.size(18.dp))
                            } else {
                                Text(if (stubVersion != null) tr("Cài lại") else tr("Tải & cài gói phụ"))
                            }
                        }
                    }
                    stubMessage?.let { message ->
                        Surface(
                            color = cs.surfaceContainerHighest,
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(
                                text = message,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // ── Thông tin Nyshix ─────────────────────────────────────────────
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            ExpressiveGroupHeader(title = tr("Thông tin Nyshix"))
            Spacer(Modifier.height(4.dp))

            SettingsActionItem(
                shape = expressiveGroupShape(0, 4),
                icon = Icons.Outlined.Info,
                iconContainer = cs.primaryContainer,
                iconTint = cs.onPrimaryContainer,
                title = "Nyshix System Manager",
                subtitle = tr("Phiên bản $currentVersion • Rust Core + Compose M3"),
                trailing = {
                    Surface(
                        color = cs.primaryContainer,
                        shape = CircleShape,
                    ) {
                        Text(
                            "v$currentVersion",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = cs.onPrimaryContainer,
                        )
                    }
                },
                onClick = null,
            )

            SettingsActionItem(
                shape = expressiveGroupShape(1, 4),
                icon = Icons.Outlined.SystemUpdate,
                iconContainer = if (update.newer) cs.tertiaryContainer else cs.secondaryContainer,
                iconTint = if (update.newer) cs.onTertiaryContainer else cs.onSecondaryContainer,
                title = tr("Kiểm tra cập nhật"),
                subtitle = updateMessage,
                trailing = {
                    when {
                        update.checking || update.downloading || update.installing -> {
                            LoadingIndicator(modifier = Modifier.size(22.dp))
                        }
                        update.newer -> {
                            Surface(color = cs.primary, shape = CircleShape) {
                                Text(
                                    update.latestVersion?.let { "v$it" } ?: tr("Mới"),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = cs.onPrimary,
                                )
                            }
                        }
                        else -> Icon(
                            Icons.Outlined.ChevronRight,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                        )
                    }
                },
                onClick = {
                    val busy = update.downloading || update.installing
                    if (busy) return@SettingsActionItem
                    if (update.newer) {
                        scope.launch {
                            val message = UpdateCenter.downloadAndInstall(context)
                            if (message.isNotBlank()) {
                                snackbarHostState?.showSnackbar(message)
                            }
                        }
                    } else {
                        scope.launch { UpdateCenter.check(currentVersion) }
                    }
                },
            )

            SettingsActionItem(
                shape = expressiveGroupShape(2, 4),
                icon = Icons.Outlined.Code,
                iconContainer = cs.surfaceContainerHighest,
                iconTint = cs.onSurfaceVariant,
                title = tr("Kiến trúc"),
                subtitle = "Rust Systems Daemon + Tokio + Binder IPC + M3 Expressive",
                trailing = null,
                onClick = null,
            )

            SettingsActionItem(
                shape = expressiveGroupShape(3, 4),
                icon = Icons.Outlined.Description,
                iconContainer = cs.secondaryContainer,
                iconTint = cs.onSecondaryContainer,
                title = tr("Giấy phép mã nguồn mở"),
                subtitle = "Apache 2.0 • MIT",
                trailing = {
                    Icon(
                        Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                    )
                },
                onClick = { showLicenses = true },
            )
        }
    }

    if (showLicenses) {
        LicensesDialog(onDismiss = { showLicenses = false })
    }
}

@Composable
private fun SettingsHeroCard(version: String) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = cs.primaryContainer.copy(alpha = 0.55f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    modifier = Modifier.size(56.dp),
                    shape = RoundedCornerShape(20.dp),
                    color = cs.primary,
                    contentColor = cs.onPrimary,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Outlined.Shield,
                            contentDescription = null,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Nyshix",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            color = cs.primary,
                            shape = CircleShape,
                        ) {
                            Text(
                                "v$version",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = cs.onPrimary,
                            )
                        }
                    }
                    Text(
                        tr("Bảng màu Material 3 Expressive đang hoạt động"),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }

            // Live expressive swatch strip reflecting dynamic color & theme mode immediately.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PaletteSwatch(color = cs.primary, modifier = Modifier.weight(1f))
                PaletteSwatch(color = cs.secondary, modifier = Modifier.weight(1f))
                PaletteSwatch(color = cs.tertiary, modifier = Modifier.weight(1f))
                PaletteSwatch(color = cs.surfaceContainerHighest, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PaletteSwatch(color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .height(14.dp)
            .clip(CircleShape)
            .background(color),
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LanguageButtonGroup(
    language: AppLanguage,
    onSelect: (AppLanguage) -> Unit,
) {
    val options = listOf(AppLanguage.VIETNAMESE, AppLanguage.ENGLISH)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        options.forEachIndexed { index, option ->
            val selected = language == option
            ToggleButton(
                checked = selected,
                onCheckedChange = { if (!selected) onSelect(option) },
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp),
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    else -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                },
                colors = ToggleButtonDefaults.colors(
                    checkedContainerColor = MaterialTheme.colorScheme.primary,
                    checkedContentColor = MaterialTheme.colorScheme.onPrimary,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            ) {
                Text(
                    // Language names stay in their native script.
                    text = if (option == AppLanguage.VIETNAMESE) "Tiếng Việt" else "English",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ThemeModeButtonGroup(
    selected: ThemeModeSetting,
    onSelect: (ThemeModeSetting) -> Unit,
) {
    val modes = listOf(
        Triple(ThemeModeSetting.LIGHT, tr("Sáng"), Icons.Outlined.LightMode),
        Triple(ThemeModeSetting.SYSTEM, tr("Hệ thống"), Icons.Outlined.BrightnessAuto),
        Triple(ThemeModeSetting.DARK, tr("Tối"), Icons.Outlined.DarkMode),
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        modes.forEachIndexed { index, (mode, label, icon) ->
            val isSelected = selected == mode
            ToggleButton(
                checked = isSelected,
                onCheckedChange = { if (!isSelected) onSelect(mode) },
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp),
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    modes.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                colors = ToggleButtonDefaults.colors(
                    checkedContainerColor = MaterialTheme.colorScheme.primary,
                    checkedContentColor = MaterialTheme.colorScheme.onPrimary,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SettingsGroupSurface(
    shape: Shape,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        content = content,
    )
}

@Composable
private fun SettingsSwitchItem(
    shape: Shape,
    icon: ImageVector,
    iconContainer: Color,
    iconTint: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable { onCheckedChange(!checked) },
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExpressiveIconBadge(icon = icon, container = iconContainer, tint = iconTint)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(10.dp))
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                thumbContent = {
                    Icon(
                        imageVector = if (checked) Icons.Rounded.Check else Icons.Rounded.Close,
                        contentDescription = null,
                        modifier = Modifier.size(SwitchDefaults.IconSize),
                    )
                },
            )
        }
    }
}

@Composable
private fun SettingsStatusItem(
    shape: Shape,
    icon: ImageVector,
    iconContainer: Color,
    iconTint: Color,
    title: String,
    subtitle: String,
    badgeText: String,
    badgePositive: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    SettingsActionItem(
        shape = shape,
        icon = icon,
        iconContainer = iconContainer,
        iconTint = iconTint,
        title = title,
        subtitle = subtitle,
        trailing = {
            Surface(
                color = if (badgePositive) cs.primaryContainer else cs.tertiaryContainer,
                shape = CircleShape,
            ) {
                Text(
                    text = badgeText,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (badgePositive) cs.onPrimaryContainer else cs.onTertiaryContainer,
                )
            }
        },
        onClick = onClick,
    )
}

@Composable
private fun SettingsActionItem(
    shape: Shape,
    icon: ImageVector,
    iconContainer: Color,
    iconTint: Color,
    title: String,
    subtitle: String?,
    trailing: (@Composable () -> Unit)?,
    onClick: (() -> Unit)?,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExpressiveIconBadge(icon = icon, container = iconContainer, tint = iconTint)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(10.dp))
                trailing()
            }
        }
    }
}

@Composable
private fun LicensesDialog(onDismiss: () -> Unit) {
    val licenses = listOf(
        "AndroidX / Jetpack Compose" to "Apache License 2.0",
        "Kotlin & Kotlin Coroutines" to "Apache License 2.0",
        "Shizuku API & Provider" to "Apache License 2.0",
        "Gson" to "Apache License 2.0",
        "BouncyCastle" to "MIT License",
        "Rust crates (Tokio, serde, …)" to "MIT / Apache License 2.0",
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        title = { Text(tr("Giấy phép mã nguồn mở"), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    tr("Nyshix sử dụng các thành phần mã nguồn mở sau:"),
                    modifier = Modifier.padding(bottom = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                licenses.forEachIndexed { index, (name, license) ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = expressiveGroupShape(index, licenses.size),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text(
                                name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                license,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            FilledTonalButton(onClick = onDismiss, shape = CircleShape) {
                Text(tr("Đóng"))
            }
        },
    )
}

private fun isNotificationsEnabled(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

private fun isBatteryUnrestricted(context: Context): Boolean = runCatching {
    context.getSystemService(PowerManager::class.java)
        ?.isIgnoringBatteryOptimizations(context.packageName) == true
}.getOrDefault(false)
