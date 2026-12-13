package com.nyshix.systemmanager.compose.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nyshix.app.core.ServerStatus
import com.nyshix.app.services.NyshixStarter
import com.nyshix.systemmanager.compose.ui.ServerViewModel
import kotlinx.coroutines.launch
import com.nyshix.systemmanager.compose.i18n.tr

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun HomeScreen(
    viewModel: ServerViewModel,
    snackbarHostState: SnackbarHostState,
    onOpenConnection: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenLabs: () -> Unit,
    onOpenShell: () -> Unit,
    onOpenDiagnostics: () -> Unit,
) {
    val status by viewModel.status.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var refreshing by remember { mutableStateOf(false) }
    var usbCommand by remember { mutableStateOf<NyshixStarter.UsbCommand?>(null) }
    var showUsbDialog by remember { mutableStateOf(false) }
    val pullToRefreshState = rememberPullToRefreshState()

    val startServer: () -> Unit = {
        if (status.startMethod == "USB ADB") {
            scope.launch {
                val prepared = viewModel.prepareUsb()
                if (prepared == null) {
                    viewModel.report(tr("Không ghi được file khởi động USB ADB."))
                } else {
                    usbCommand = prepared
                    showUsbDialog = true
                }
            }
        } else {
            viewModel.start()
        }
    }

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            refreshing = true
            scope.launch {
                viewModel.refreshNow()
                refreshing = false
            }
        },
        state = pullToRefreshState,
        indicator = {
            PullToRefreshDefaults.LoadingIndicator(
                state = pullToRefreshState,
                isRefreshing = refreshing,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ServerHero(
                status = status,
                busy = busy,
                onMethodChange = viewModel::setMethod,
                onStart = startServer,
                onStop = viewModel::stop,
                onRestart = viewModel::restart,
                onOpenConnection = onOpenConnection,
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        tr("Tổng quan quyền hạn"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        tr("Các ứng dụng sử dụng API Nyshix / Shizuku"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onOpenPermissions) { Text(tr("Chi tiết")) }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard(
                    label = tr("Đã cấp phép"),
                    count = status.authorizedAppsCount,
                    icon = Icons.Outlined.VerifiedUser,
                    container = MaterialTheme.colorScheme.primaryContainer,
                    content = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenPermissions,
                )
                StatCard(
                    label = tr("Chờ duyệt"),
                    count = status.pendingAppsCount,
                    icon = Icons.Outlined.Schedule,
                    container = MaterialTheme.colorScheme.tertiaryContainer,
                    content = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenPermissions,
                )
                StatCard(
                    label = tr("Từ chối"),
                    count = status.deniedAppsCount,
                    icon = Icons.Outlined.Block,
                    container = MaterialTheme.colorScheme.errorContainer,
                    content = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenPermissions,
                )
            }

            Column {
                Text(
                    tr("Thao tác nhanh"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    tr("Truy cập nhanh cấu hình ADB và công cụ hệ thống"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuickActionCard(
                    title = tr("Ghép nối Wi-Fi"),
                    subtitle = "Wireless Debugging",
                    icon = Icons.Outlined.WifiTethering,
                    iconBackground = MaterialTheme.colorScheme.primaryContainer,
                    iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenConnection,
                )
                QuickActionCard(
                    title = tr("Hướng dẫn USB"),
                    subtitle = tr("Lệnh ADB máy tính"),
                    icon = Icons.Outlined.Usb,
                    iconBackground = MaterialTheme.colorScheme.secondaryContainer,
                    iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenConnection,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuickActionCard(
                    title = "ADB Shell",
                    subtitle = tr("Terminal tương tác"),
                    icon = Icons.Outlined.Terminal,
                    iconBackground = MaterialTheme.colorScheme.tertiaryContainer,
                    iconTint = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenShell,
                )
                QuickActionCard(
                    title = tr("Công cụ Labs"),
                    subtitle = tr("AppOps, DPI, Nguồn"),
                    icon = Icons.Outlined.Build,
                    iconBackground = MaterialTheme.colorScheme.primaryContainer,
                    iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenLabs,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuickActionCard(
                    title = tr("Chẩn đoán máy"),
                    subtitle = "RAM, CPU, SELinux",
                    icon = Icons.Outlined.MonitorHeart,
                    iconBackground = MaterialTheme.colorScheme.secondaryContainer,
                    iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenDiagnostics,
                )
                QuickActionCard(
                    title = tr("Làm mới"),
                    subtitle = tr("Cập nhật trạng thái"),
                    icon = Icons.Outlined.Refresh,
                    iconBackground = MaterialTheme.colorScheme.surfaceContainerHighest,
                    iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    onClick = viewModel::refresh,
                )
            }
        }
    }

    val prepared = usbCommand
    if (showUsbDialog && prepared != null) {
        UsbAdbDialog(
            command = prepared.command,
            onCopy = { clipboard.setText(AnnotatedString(prepared.command)) },
            onCancel = {
                showUsbDialog = false
                viewModel.cancelUsb()
            },
            onConfirm = {
                showUsbDialog = false
                viewModel.start("USB ADB")
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ServerHero(
    status: ServerStatus,
    busy: Boolean,
    onMethodChange: (String) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onRestart: () -> Unit,
    onOpenConnection: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val running = status.isRunning
    val starting = status.status.equals("Starting", ignoreCase = true) ||
        status.status.equals("Connecting", ignoreCase = true)
    val waiting = status.status.equals("WaitingForPairing", ignoreCase = true)
    val isError = status.status.equals("Error", ignoreCase = true)

    val cardBg: Color
    val badgeBg: Color
    val badgeFg: Color
    val borderColor: Color
    val statusLabel: String
    val statusTitle: String
    val statusSubtitle: String
    val statusIcon: ImageVector

    when {
        running -> {
            cardBg = cs.primaryContainer.copy(alpha = 0.45f)
            badgeBg = cs.primary
            badgeFg = cs.onPrimary
            borderColor = cs.primary.copy(alpha = 0.35f)
            statusLabel = tr("Đang chạy")
            statusTitle = tr("Nyshix Server đang hoạt động")
            statusSubtitle = tr("Sẵn sàng cấp quyền & thực thi lệnh hệ thống")
            statusIcon = Icons.Outlined.VerifiedUser
        }
        starting -> {
            cardBg = cs.tertiaryContainer.copy(alpha = 0.45f)
            badgeBg = cs.tertiary
            badgeFg = cs.onTertiary
            borderColor = cs.tertiary.copy(alpha = 0.35f)
            statusLabel = tr("Đang kết nối")
            statusTitle = tr("Đang khởi chạy Nyshix...")
            statusSubtitle = tr("Đang kiểm tra kết nối và tiến trình daemon")
            statusIcon = Icons.Outlined.Sync
        }
        waiting -> {
            cardBg = cs.surfaceContainerHigh
            badgeBg = cs.tertiaryContainer
            badgeFg = cs.onTertiaryContainer
            borderColor = cs.tertiary.copy(alpha = 0.45f)
            statusLabel = tr("Cần ghép nối")
            statusTitle = tr("Chưa ghép nối thiết bị")
            statusSubtitle = tr("Cần ghép nối Wireless Debugging hoặc chạy qua USB ADB")
            statusIcon = Icons.Outlined.LinkOff
        }
        isError -> {
            cardBg = cs.errorContainer.copy(alpha = 0.4f)
            badgeBg = cs.error
            badgeFg = cs.onError
            borderColor = cs.error.copy(alpha = 0.4f)
            statusLabel = tr("Lỗi khởi động")
            statusTitle = tr("Không thể khởi chạy Server")
            statusSubtitle = tr("Kiểm tra quyền hoặc kết nối bên dưới")
            statusIcon = Icons.Outlined.ErrorOutline
        }
        else -> {
            cardBg = cs.surfaceContainerHigh
            badgeBg = cs.surfaceContainerHighest
            badgeFg = cs.onSurfaceVariant
            borderColor = cs.outlineVariant.copy(alpha = 0.7f)
            statusLabel = tr("Chưa kích hoạt")
            statusTitle = tr("Nyshix Server đang dừng")
            statusSubtitle = tr("Chọn phương thức và ghép nối để bắt đầu")
            statusIcon = Icons.Outlined.PowerSettingsNew
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = cardBg),
        border = BorderStroke(1.dp, borderColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    modifier = Modifier.size(52.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = badgeBg,
                        shape = MaterialTheme.shapes.large,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                statusIcon,
                                contentDescription = null,
                                tint = badgeFg,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            color = badgeBg,
                            shape = CircleShape,
                        ) {
                            Text(
                                statusLabel,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = badgeFg,
                            )
                        }
                        if (starting) {
                            Spacer(Modifier.width(8.dp))
                            LoadingIndicator(
                                modifier = Modifier.size(18.dp),
                                color = cs.tertiary,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        statusTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        statusSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }

            Surface(
                color = cs.surfaceContainerLowest,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.5f)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Outlined.Tune,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            tr("Phương thức khởi động"),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                        Text(
                            status.startMethod,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!running) {
                        MethodMenu(
                            current = status.startMethod,
                            enabled = !busy,
                            onMethodChange = onMethodChange,
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetadataTile(
                    label = tr("UID tiến trình"),
                    value = status.uid?.let { uid ->
                        when (uid) {
                            0 -> "0 (root)"
                            2000 -> "2000 (shell)"
                            else -> uid.toString()
                        }
                    } ?: tr("Chưa cấp"),
                    modifier = Modifier.weight(1f),
                )
                MetadataTile(
                    label = "Process PID",
                    value = status.pid?.toString() ?: "--",
                    modifier = Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetadataTile(
                    label = tr("Phiên bản Core"),
                    value = "v${status.version}",
                    modifier = Modifier.weight(1f),
                )
                MetadataTile(
                    label = tr("Thời gian chạy"),
                    value = if (running) formatUptime(status.uptimeSecs) else "--:--:--",
                    modifier = Modifier.weight(1f),
                )
            }

            val error = status.errorMessage
            if (!error.isNullOrEmpty()) {
                Surface(
                    color = if (isError) cs.errorContainer else cs.tertiaryContainer.copy(alpha = 0.7f),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            if (isError) Icons.Outlined.ErrorOutline else Icons.Outlined.Info,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = if (isError) cs.onErrorContainer else cs.onTertiaryContainer,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            error,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = if (isError) cs.onErrorContainer else cs.onTertiaryContainer,
                        )
                    }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!running) {
                    if (status.startMethod == "Wireless Debugging" && !status.isPaired) {
                        OutlinedButton(onClick = onOpenConnection) {
                            Icon(Icons.Outlined.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Ghép nối ngay"))
                        }
                    }
                    Button(onClick = onStart, enabled = !busy) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("Bắt đầu Server"))
                    }
                } else {
                    OutlinedButton(onClick = onRestart, enabled = !busy) {
                        Icon(Icons.Outlined.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("Khởi động lại"))
                    }
                    FilledTonalButton(onClick = onStop, enabled = !busy) {
                        Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("Dừng Server"))
                    }
                }
            }
        }
    }
}

@Composable
private fun MethodMenu(
    current: String,
    enabled: Boolean,
    onMethodChange: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }, enabled = enabled) {
            Text(tr("Đổi"))
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            listOf(
                "Wireless Debugging" to "Wireless Debugging",
                "USB ADB" to tr("USB ADB (máy tính)"),
                "Root" to "Root (su)",
            ).forEach { (value, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        expanded = false
                        onMethodChange(value)
                    },
                    trailingIcon = {
                        if (current == value) {
                            Icon(
                                Icons.Outlined.Verified,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun MetadataTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.75f),
        shape = MaterialTheme.shapes.small,
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun StatCard(
    label: String,
    count: Int,
    icon: ImageVector,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = modifier.height(96.dp),
        colors = CardDefaults.cardColors(containerColor = container),
        shape = MaterialTheme.shapes.large,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
            Text(
                count.toString(),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = content.copy(alpha = 0.9f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun QuickActionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    iconBackground: Color,
    iconTint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = modifier.height(108.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        ),
        shape = MaterialTheme.shapes.large,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(
                modifier = Modifier.size(36.dp),
                color = iconBackground,
                shape = MaterialTheme.shapes.small,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
                }
            }
            Column {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun UsbAdbDialog(
    command: String,
    onCopy: () -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(tr("Khởi động qua USB ADB")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("1. Bật Gỡ lỗi USB trên điện thoại rồi cắm cáp vào máy tính."))
                Text(tr("2. Chạy lệnh này trên máy tính:"))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Text(
                        command,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                Text(tr("3. Nhấn \"Kiểm tra\". Nyshix sẽ chờ starter tối đa 2 phút."))
            }
        },
        confirmButton = {
            Button(onClick = onConfirm) { Text(tr("Kiểm tra")) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onCancel) { Text(tr("Hủy")) }
                TextButton(onClick = onCopy) { Text(tr("Sao chép")) }
            }
        },
    )
}

private fun formatUptime(secs: Long): String {
    val hours = secs / 3600
    val minutes = (secs % 3600) / 60
    val seconds = secs % 60
    return "%02d:%02d:%02d".format(hours, minutes, seconds)
}
