package com.nyshix.systemmanager.compose.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nyshix.app.core.DeviceInfoRepository
import com.nyshix.app.core.ShellRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.nyshix.systemmanager.compose.i18n.tr
import com.nyshix.systemmanager.compose.ui.ExpressiveIconBadge
import com.nyshix.systemmanager.compose.ui.expressiveGroupShape

private val VALID_PACKAGE_NAME = Regex("^[a-zA-Z0-9._]+$")

private data class PowerAction(val mode: String, val label: String)

@Composable
fun LabsScreen(
    onOpenShell: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    snackbarHostState: SnackbarHostState,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showDpi by remember { mutableStateOf(false) }
    var showPower by remember { mutableStateOf(false) }
    var showAppOps by remember { mutableStateOf(false) }
    var pendingPower by remember { mutableStateOf<PowerAction?>(null) }
    var appOpsTarget by remember { mutableStateOf("") }
    var appOpsOutput by remember { mutableStateOf<String?>(null) }

    fun toast(message: String) {
        scope.launch { snackbarHostState.showSnackbar(message) }
    }

    fun applyDpi(value: Int?) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                if (value == null) {
                    DeviceInfoRepository.resetDensity(context)
                } else {
                    DeviceInfoRepository.setDensity(context, value)
                }
            }
            toast(
                when {
                    value == null && ok -> tr("Đã gửi lệnh đặt lại mật độ.")
                    value == null -> tr("Không đặt lại được. Lệnh wm density cần quyền root.")
                    ok -> tr("Đã gửi lệnh đặt DPI $value.")
                    else -> tr("Không đổi được DPI. Lệnh wm density cần quyền root.")
                },
            )
        }
    }

    fun runPower(action: PowerAction) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                DeviceInfoRepository.reboot(context, action.mode)
            }
            toast(
                if (ok) {
                    tr("Đã gửi lệnh ${action.label}.")
                } else {
                    tr("Không thực hiện được. Thiết bị không cấp su hoặc lệnh bị từ chối.")
                },
            )
        }
    }

    fun runAppOps(packageName: String, reset: Boolean) {
        val trimmed = packageName.trim()
        if (!VALID_PACKAGE_NAME.matches(trimmed)) {
            toast(tr("Tên package không hợp lệ."))
            return
        }
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                ShellRepository.execute(
                    context,
                    if (reset) "appops reset $trimmed" else "appops get $trimmed",
                    confirmed = true,
                )
            }
            if (reset) {
                toast(
                    if (result.exitCode == 0) {
                        tr("Đã đặt lại AppOps cho $trimmed")
                    } else {
                        tr("Đặt lại AppOps thất bại (mã ${result.exitCode})")
                    },
                )
            } else {
                appOpsTarget = trimmed
                appOpsOutput = result.stdout.ifBlank {
                    result.stderr.ifBlank { tr("Không có dữ liệu AppOps.") }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        val cs = MaterialTheme.colorScheme
        ToolTile(
            index = 0,
            count = 5,
            title = "ADB Shell Terminal",
            description = tr("Chạy lệnh shell tương tác kèm lịch sử và kiểm tra an toàn"),
            icon = Icons.Outlined.Terminal,
            iconBackground = cs.primaryContainer,
            iconTint = cs.onPrimaryContainer,
            onClick = onOpenShell,
        )
        ToolTile(
            index = 1,
            count = 5,
            title = tr("Thông tin & Chẩn đoán hệ thống"),
            description = tr("Xem CPU, RAM, pin, kernel, SELinux và xuất báo cáo"),
            icon = Icons.Outlined.MonitorHeart,
            iconBackground = cs.secondaryContainer,
            iconTint = cs.onSecondaryContainer,
            onClick = onOpenDiagnostics,
        )
        ToolTile(
            index = 2,
            count = 5,
            title = tr("Mật độ hiển thị (DPI)"),
            description = tr("Tùy chỉnh DPI màn hình hoặc khôi phục thông số gốc"),
            icon = Icons.Outlined.AspectRatio,
            iconBackground = cs.tertiaryContainer,
            iconTint = cs.onTertiaryContainer,
            onClick = { showDpi = true },
        )
        ToolTile(
            index = 3,
            count = 5,
            title = tr("Điều khiển nguồn nâng cao"),
            description = tr("Khởi động lại máy, vào chế độ Recovery hoặc Bootloader"),
            icon = Icons.Outlined.PowerSettingsNew,
            iconBackground = cs.surfaceContainerHighest,
            iconTint = cs.onSurfaceVariant,
            onClick = { showPower = true },
        )
        ToolTile(
            index = 4,
            count = 5,
            title = "App Operations (AppOps)",
            description = tr("Kiểm tra và đặt lại quyền vận hành chi tiết theo gói"),
            icon = Icons.Outlined.Security,
            iconBackground = cs.primaryContainer,
            iconTint = cs.onPrimaryContainer,
            onClick = { showAppOps = true },
        )
    }

    if (showDpi) {
        DpiDialog(
            onDismiss = { showDpi = false },
            onApply = { dpi ->
                showDpi = false
                applyDpi(dpi)
            },
        )
    }

    if (showPower) {
        PowerDialog(
            onDismiss = { showPower = false },
            onSelect = { action ->
                showPower = false
                pendingPower = action
            },
        )
    }

    pendingPower?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingPower = null },
            title = { Text(tr("Xác nhận thao tác nguồn")) },
            text = {
                Text(
                    tr("Thao tác này sẽ ${action.label}. Cần quyền root (su) và chỉ thành công khi hệ thống chấp nhận lệnh."),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingPower = null
                        runPower(action)
                    },
                ) {
                    Text(tr("Thực hiện"))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingPower = null }) { Text(tr("Hủy")) }
            },
        )
    }

    if (showAppOps) {
        AppOpsDialog(
            onDismiss = { showAppOps = false },
            onReset = { packageName ->
                showAppOps = false
                runAppOps(packageName, reset = true)
            },
            onCheck = { packageName ->
                showAppOps = false
                runAppOps(packageName, reset = false)
            },
        )
    }

    appOpsOutput?.let { output ->
        AlertDialog(
            onDismissRequest = { appOpsOutput = null },
            title = { Text("AppOps: $appOpsTarget") },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        output,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { appOpsOutput = null }) { Text(tr("Đóng")) }
            },
        )
    }
}

@Composable
private fun ToolTile(
    index: Int,
    count: Int,
    title: String,
    description: String,
    icon: ImageVector,
    iconBackground: Color,
    iconTint: Color,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        shape = expressiveGroupShape(index, count),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExpressiveIconBadge(
                icon = icon,
                container = iconBackground,
                tint = iconTint,
                size = 46.dp,
                cornerRadius = 16.dp,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DpiDialog(
    onDismiss: () -> Unit,
    onApply: (Int?) -> Unit,
) {
    var dpi by remember { mutableStateOf("420") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Mật độ hiển thị (DPI)")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("Thay đổi mật độ điểm ảnh màn hình qua lệnh wm density."))
                OutlinedTextField(
                    value = dpi,
                    onValueChange = { dpi = it.filter(Char::isDigit).take(3) },
                    label = { Text(tr("DPI màn hình (VD: 400, 480)")) },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                    ),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val value = dpi.toIntOrNull()
                    if (value != null && value in 120..800) onApply(value)
                },
            ) {
                Text(tr("Áp dụng"))
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onApply(null) }) { Text(tr("Mặc định")) }
                TextButton(onClick = onDismiss) { Text(tr("Hủy")) }
            }
        },
    )
}

@Composable
private fun PowerDialog(
    onDismiss: () -> Unit,
    onSelect: (PowerAction) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Điều khiển nguồn")) },
        text = {
            Column {
                PowerRow(Icons.Outlined.RestartAlt, tr("Khởi động lại thiết bị")) {
                    onSelect(PowerAction("", tr("khởi động lại")))
                }
                PowerRow(Icons.Outlined.Build, tr("Vào Recovery")) {
                    onSelect(PowerAction("recovery", tr("vào Recovery")))
                }
                PowerRow(Icons.Outlined.Terminal, tr("Vào Bootloader")) {
                    onSelect(PowerAction("bootloader", tr("vào Bootloader")))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(tr("Hủy")) }
        },
    )
}

@Composable
private fun PowerRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null)
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun AppOpsDialog(
    onDismiss: () -> Unit,
    onReset: (String) -> Unit,
    onCheck: (String) -> Unit,
) {
    var packageName by remember { mutableStateOf("android") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("App Operations (AppOps)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("Kiểm tra và điều chỉnh quyền vận hành chi tiết (AppOps) của ứng dụng Android."))
                OutlinedTextField(
                    value = packageName,
                    onValueChange = { packageName = it.trim() },
                    label = { Text("Package Name") },
                    placeholder = { Text("VD: com.android.chrome") },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val pkg = packageName.trim()
                    if (pkg.isNotEmpty()) onCheck(pkg)
                },
            ) {
                Text(tr("Kiểm tra"))
            }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = {
                        val pkg = packageName.trim()
                        if (pkg.isNotEmpty()) onReset(pkg)
                    },
                ) {
                    Text(tr("Đặt lại"))
                }
                TextButton(onClick = onDismiss) { Text(tr("Hủy")) }
            }
        },
    )
}
