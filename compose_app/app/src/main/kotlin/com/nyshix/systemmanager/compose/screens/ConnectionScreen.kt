package com.nyshix.systemmanager.compose.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.SendToMobile
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeveloperMode
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Phonelink
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nyshix.app.core.DeviceInfoRepository
import com.nyshix.app.core.ServerController
import com.nyshix.app.services.NyshixPairingManager
import com.nyshix.app.services.NyshixStarter
import com.nyshix.systemmanager.compose.ui.ServerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.nyshix.systemmanager.compose.i18n.tr

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ConnectionScreen(
    viewModel: ServerViewModel,
    snackbarHostState: SnackbarHostState,
    startDiscovery: Boolean = true,
) {
    val status by viewModel.status.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var host by rememberSaveable { mutableStateOf("127.0.0.1") }
    var port by rememberSaveable { mutableStateOf("5555") }
    var showPairDialog by remember { mutableStateOf(false) }
    var usbCommand by remember { mutableStateOf(NyshixStarter.currentUsbCommand()?.command) }
    var creatingUsb by remember { mutableStateOf(false) }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    // Start mDNS discovery only while the Connection tab is visible and stop it on leave
    // so multicast listening does not keep the Wi-Fi radio awake in the background.
    DisposableEffect(startDiscovery, context) {
        if (startDiscovery) {
            scope.launch(Dispatchers.IO) {
                NyshixPairingManager.startConnectDiscovery(context)
            }
        } else {
            NyshixPairingManager.stopConnectDiscovery(context)
        }
        onDispose {
            NyshixPairingManager.stopConnectDiscovery(context)
        }
    }

    val startPairingNotification: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        NyshixPairingManager.startPairingFlow(context)
        scope.launch {
            snackbarHostState.showSnackbar(
                tr("Đã bật thông báo tìm cổng mDNS. Mở Tùy chọn nhà phát triển > Ghép nối bằng mã."),
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // ── Live status banner ───────────────────────────────────────────
        val bannerColor = when {
            status.isRunning -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            status.isPaired -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        }
        Card(
            colors = CardDefaults.cardColors(containerColor = bannerColor),
            shape = MaterialTheme.shapes.large,
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    when {
                        status.isRunning -> Icons.Outlined.CheckCircle
                        status.isPaired -> Icons.Outlined.Phonelink
                        else -> Icons.Outlined.LinkOff
                    },
                    contentDescription = null,
                    modifier = Modifier.size(26.dp),
                    tint = when {
                        status.isRunning -> MaterialTheme.colorScheme.primary
                        status.isPaired -> MaterialTheme.colorScheme.secondary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        when {
                            status.isRunning -> tr("Đã kết nối & Server đang hoạt động")
                            status.isPaired -> tr("Đã nhận thông tin ghép nối")
                            else -> tr("Thiết bị chưa ghép nối ADB")
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        if (status.isRunning) {
                            tr("UID: ${status.uid ?: 2000} • Phương thức: ${status.startMethod}")
                        } else {
                            tr("Hoàn tất ghép nối Wi-Fi, chạy qua USB ADB hoặc dùng Root để kích hoạt.")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // ── Wireless debugging ───────────────────────────────────────────
        SectionCard {
            SectionHeader(
                icon = Icons.Outlined.Wifi,
                container = MaterialTheme.colorScheme.primaryContainer,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                title = "Wireless Debugging (Android 11+)",
                subtitle = tr("Khởi động trực tiếp trên máy không cần cáp USB"),
            )

            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.NotificationsActive,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            tr("Ghép nối nhanh qua thanh thông báo"),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    StepLine("1", tr("Bật thông báo ghép nối bên dưới."))
                    StepLine("2", tr("Vào Tùy chọn nhà phát triển > Gỡ lỗi qua Wi-Fi > Ghép nối bằng mã."))
                    StepLine("3", tr("Kéo thanh thông báo xuống và nhập mã 6 số."))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(onClick = startPairingNotification) {
                            Icon(
                                Icons.AutoMirrored.Outlined.SendToMobile,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Bật thông báo ghép nối"))
                        }
                        OutlinedButton(
                            onClick = { DeviceInfoRepository.openDeveloperSettings(context) },
                        ) {
                            Icon(
                                Icons.Outlined.DeveloperMode,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Tùy chọn nhà phát triển"))
                        }
                    }
                }
            }

            Text(
                tr("Hoặc kết nối thủ công qua IP & Port"),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it.trim() },
                    modifier = Modifier.weight(2f),
                    label = { Text("Host IP") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it.filter(Char::isDigit).take(5) },
                    modifier = Modifier.weight(1f),
                    label = { Text("Port") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = { showPairDialog = true }) {
                    Icon(
                        Icons.Outlined.Phonelink,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Nhập mã ghép nối"))
                }
                FilledTonalButton(
                    onClick = {
                        val targetPort = port.toIntOrNull() ?: 5555
                        scope.launch {
                            val adbOk = withContext(Dispatchers.IO) {
                                ServerController.connectAdb(context, host, targetPort)
                            }
                            if (adbOk) {
                                viewModel.start("Wireless Debugging")
                            } else {
                                snackbarHostState.showSnackbar(
                                    ServerController.errorMessage
                                        ?: tr("Không kết nối được tới $host:$targetPort."),
                                )
                            }
                        }
                    },
                ) {
                    Icon(
                        Icons.Outlined.Bolt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Kết nối & Khởi động"))
                }
            }
            status.errorMessage?.takeIf { it.isNotBlank() }?.let { error ->
                Text(
                    error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        // ── USB ADB ──────────────────────────────────────────────────────
        SectionCard {
            SectionHeader(
                icon = Icons.Outlined.Usb,
                container = MaterialTheme.colorScheme.secondaryContainer,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                title = tr("USB Debugging (qua máy tính)"),
                subtitle = tr("Tương thích Android 7.0 – 15+"),
            )
            Text(
                tr("Kết nối điện thoại với máy tính qua cáp USB (bật USB Debugging), sau đó chạy lệnh sau trên terminal máy tính:"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val command = usbCommand
            if (command == null) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            creatingUsb = true
                            val prepared = viewModel.prepareUsb()
                            creatingUsb = false
                            if (prepared != null) {
                                usbCommand = prepared.command
                            } else {
                                viewModel.report(tr("Không ghi được file khởi động USB ADB."))
                            }
                        }
                    },
                    enabled = !creatingUsb,
                ) {
                    if (creatingUsb) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Text(tr("Tạo lệnh USB"))
                    }
                }
            } else {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            command,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                        IconButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(command))
                                scope.launch {
                                    snackbarHostState.showSnackbar(tr("Đã sao chép lệnh ADB"))
                                }
                            },
                        ) {
                            Icon(
                                Icons.Outlined.ContentCopy,
                                contentDescription = tr("Sao chép lệnh"),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }

        // ── Root ─────────────────────────────────────────────────────────
        SectionCard {
            SectionHeader(
                icon = Icons.Outlined.Shield,
                container = MaterialTheme.colorScheme.tertiaryContainer,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                title = tr("Chế độ Root (Magisk / KernelSU / APatch)"),
                subtitle = tr("Dành cho thiết bị đã Root: chạy trực tiếp với UID 0"),
            )
            FilledTonalButton(onClick = { viewModel.start("Root") }) {
                Icon(
                    Icons.Outlined.LockOpen,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(tr("Khởi động bằng Root (su)"))
            }
        }
    }

    if (showPairDialog) {
        PairingDialog(
            host = host,
            onDismiss = { showPairDialog = false },
            onPair = { pairingPort, code, done ->
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        ServerController.pair(context, host, pairingPort, code)
                    }
                    viewModel.refreshNow()
                    done(ok)
                }
            },
        )
    }
}

@Composable
private fun PairingDialog(
    host: String,
    onDismiss: () -> Unit,
    onPair: (port: Int, code: String, done: (Boolean) -> Unit) -> Unit,
) {
    var code by remember { mutableStateOf("") }
    var pairingPort by remember { mutableStateOf("") }
    var pairing by remember { mutableStateOf(false) }
    var pairError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!pairing) onDismiss() },
        title = { Text(tr("Ghép nối Wireless Debugging")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    tr("1. Mở Tùy chọn nhà phát triển > Gỡ lỗi qua Wi-Fi\n") +
                        tr("2. Chọn \"Ghép nối thiết bị bằng mã ghép nối\"\n") +
                        tr("3. Nhập mã 6 chữ số và số cổng hiển thị trên màn hình:"),
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.filter(Char::isDigit).take(6) },
                    label = { Text(tr("Mã ghép nối (6 số)")) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                OutlinedTextField(
                    value = pairingPort,
                    onValueChange = { pairingPort = it.filter(Char::isDigit).take(5) },
                    label = { Text(tr("Cổng ghép nối (VD: 37123)")) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Text(
                    "Host: $host",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                pairError?.let { message ->
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !pairing,
                onClick = {
                    val targetPort = pairingPort.toIntOrNull() ?: 0
                    pairing = true
                    pairError = null
                    onPair(targetPort, code) { ok ->
                        pairing = false
                        if (ok) {
                            onDismiss()
                        } else {
                            pairError = ServerController.errorMessage
                                ?: tr("Ghép nối thất bại. Kiểm tra lại mã và cổng.")
                        }
                    }
                },
            ) {
                if (pairing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text(tr("Ghép nối"))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !pairing) { Text(tr("Hủy")) }
        },
    )
}

@Composable
private fun SectionCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        shape = MaterialTheme.shapes.large,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
private fun SectionHeader(
    icon: ImageVector,
    container: Color,
    tint: Color,
    title: String,
    subtitle: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(
            modifier = Modifier.size(44.dp),
            color = container,
            shape = MaterialTheme.shapes.medium,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StepLine(number: String, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Surface(
            modifier = Modifier.size(20.dp),
            color = MaterialTheme.colorScheme.primary,
            shape = CircleShape,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    number,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
    }
}
