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
                    value == null && ok -> "Đã gửi lệnh đặt lại mật độ."
                    value == null -> "Không đặt lại được. Lệnh wm density cần quyền root."
                    ok -> "Đã gửi lệnh đặt DPI $value."
                    else -> "Không đổi được DPI. Lệnh wm density cần quyền root."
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
                    "Đã gửi lệnh ${action.label}."
                } else {
                    "Không thực hiện được. Thiết bị không cấp su hoặc lệnh bị từ chối."
                },
            )
        }
    }

    fun runAppOps(packageName: String, reset: Boolean) {
        val trimmed = packageName.trim()
        if (!VALID_PACKAGE_NAME.matches(trimmed)) {
            toast("Tên package không hợp lệ.")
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
                        "Đã đặt lại AppOps cho $trimmed"
                    } else {
                        "Đặt lại AppOps thất bại (mã ${result.exitCode})"
                    },
                )
            } else {
                appOpsTarget = trimmed
                appOpsOutput = result.stdout.ifBlank {
                    result.stderr.ifBlank { "Không có dữ liệu AppOps." }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ToolTile(
            title = "ADB Shell Terminal",
            description = "Chạy lệnh shell tương tác kèm lịch sử và kiểm tra an toàn",
            icon = Icons.Outlined.Terminal,
            iconBackground = MaterialTheme.colorScheme.primaryContainer,
            iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
            onClick = onOpenShell,
        )
        ToolTile(
            title = "Thông tin & Chẩn đoán hệ thống",
            description = "Xem CPU, RAM, pin, kernel, SELinux và xuất báo cáo",
            icon = Icons.Outlined.MonitorHeart,
            iconBackground = MaterialTheme.colorScheme.secondaryContainer,
            iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
            onClick = onOpenDiagnostics,
        )
        ToolTile(
            title = "Mật độ hiển thị (DPI)",
            description = "Tùy chỉnh DPI màn hình hoặc khôi phục thông số gốc",
            icon = Icons.Outlined.AspectRatio,
            iconBackground = MaterialTheme.colorScheme.tertiaryContainer,
            iconTint = MaterialTheme.colorScheme.onTertiaryContainer,
            onClick = { showDpi = true },
        )
        ToolTile(
            title = "Điều khiển nguồn nâng cao",
            description = "Khởi động lại máy, vào chế độ Recovery hoặc Bootloader",
            icon = Icons.Outlined.PowerSettingsNew,
            iconBackground = MaterialTheme.colorScheme.surfaceContainerHighest,
            iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
            onClick = { showPower = true },
        )
        ToolTile(
            title = "App Operations (AppOps)",
            description = "Kiểm tra và đặt lại quyền vận hành chi tiết theo gói",
            icon = Icons.Outlined.Security,
            iconBackground = MaterialTheme.colorScheme.primaryContainer,
            iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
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
            title = { Text("Xác nhận thao tác nguồn") },
            text = {
                Text(
                    "Thao tác này sẽ ${action.label}. Cần quyền root (su) và chỉ thành công khi hệ thống chấp nhận lệnh.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingPower = null
                        runPower(action)
                    },
                ) {
                    Text("Thực hiện")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingPower = null }) { Text("Hủy") }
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
                TextButton(onClick = { appOpsOutput = null }) { Text("Đóng") }
            },
        )
    }
}

@Composable
private fun ToolTile(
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
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        shape = MaterialTheme.shapes.large,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = iconBackground),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.size(48.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(24.dp))
                }
            }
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
        title = { Text("Mật độ hiển thị (DPI)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Thay đổi mật độ điểm ảnh màn hình qua lệnh wm density.")
                OutlinedTextField(
                    value = dpi,
                    onValueChange = { dpi = it.filter(Char::isDigit).take(3) },
                    label = { Text("DPI màn hình (VD: 400, 480)") },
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
                Text("Áp dụng")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onApply(null) }) { Text("Mặc định") }
                TextButton(onClick = onDismiss) { Text("Hủy") }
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
        title = { Text("Điều khiển nguồn") },
        text = {
            Column {
                PowerRow(Icons.Outlined.RestartAlt, "Khởi động lại thiết bị") {
                    onSelect(PowerAction("", "khởi động lại"))
                }
                PowerRow(Icons.Outlined.Build, "Vào Recovery") {
                    onSelect(PowerAction("recovery", "vào Recovery"))
                }
                PowerRow(Icons.Outlined.Terminal, "Vào Bootloader") {
                    onSelect(PowerAction("bootloader", "vào Bootloader"))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Hủy") }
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
                Text("Kiểm tra và điều chỉnh quyền vận hành chi tiết (AppOps) của ứng dụng Android.")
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
                Text("Kiểm tra")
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
                    Text("Đặt lại")
                }
                TextButton(onClick = onDismiss) { Text("Hủy") }
            }
        },
    )
}
