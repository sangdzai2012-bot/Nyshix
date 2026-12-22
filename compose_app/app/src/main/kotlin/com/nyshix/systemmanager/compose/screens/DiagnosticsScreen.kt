package com.nyshix.systemmanager.compose.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nyshix.app.core.DeviceInfoRepository
import com.nyshix.app.core.DeviceSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.nyshix.systemmanager.compose.i18n.tr
import com.nyshix.systemmanager.compose.ui.ExpressiveIconBadge
import com.nyshix.systemmanager.compose.ui.expressiveGroupShape

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DiagnosticsScreen(snackbarHostState: SnackbarHostState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var info by remember { mutableStateOf<DeviceSnapshot?>(null) }
    var loading by remember { mutableStateOf(true) }

    suspend fun load() {
        loading = true
        info = withContext(Dispatchers.IO) { DeviceInfoRepository.read(context) }
        loading = false
    }

    LaunchedEffect(Unit) { load() }

    if (loading && info == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            LoadingIndicator(modifier = Modifier.size(44.dp))
        }
        return
    }

    val data = info ?: return

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = {
                    clipboard.setText(AnnotatedString(buildReport(data)))
                    scope.launch {
                        snackbarHostState.showSnackbar(tr("Đã sao chép báo cáo chẩn đoán thiết bị"))
                    }
                },
            ) {
                Text(tr("Sao chép báo cáo"))
            }
            IconButton(
                onClick = { scope.launch { load() } },
                enabled = !loading,
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = tr("Làm mới"))
            }
        }

        InfoSection(
            title = tr("Phần cứng & Thiết bị"),
            icon = Icons.Outlined.PhoneAndroid,
            rows = listOf(
                tr("Nhà sản xuất") to data.manufacturer,
                "Model" to data.model,
                tr("Thương hiệu") to data.brand,
                tr("Bo mạch (Board)") to data.board,
                tr("Kiến trúc CPU (ABI)") to data.supportedAbis,
            ),
        )

        InfoSection(
            title = tr("Hệ điều hành & Bảo mật"),
            icon = Icons.Outlined.Shield,
            rows = listOf(
                tr("Phiên bản Android") to data.androidVersion,
                "API Level (SDK)" to data.sdkInt.toString(),
                tr("Bản vá bảo mật") to data.securityPatch,
                "SELinux" to data.selinuxStatus,
                tr("Trạng thái Root") to if (data.isRooted) tr("Có binary su") else tr("Không thấy binary su"),
            ),
        )

        InfoSection(
            title = tr("Bộ nhớ & Pin"),
            icon = Icons.Outlined.Memory,
            rows = listOf(
                tr("Tổng RAM") to "${data.totalRamMb} MB",
                tr("RAM khả dụng") to "${data.freeRamMb} MB",
                tr("Mức pin") to if (data.batteryLevel in 0..100) "${data.batteryLevel}%" else tr("Không đọc được"),
                tr("Trạng thái sạc") to if (data.isCharging) tr("Đang sạc") else tr("Đang dùng pin"),
            ),
        )
    }
}

@Composable
private fun InfoSection(
    title: String,
    icon: ImageVector,
    rows: List<Pair<String, String>>,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        shape = MaterialTheme.shapes.large,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 8.dp),
            ) {
                ExpressiveIconBadge(
                    icon = icon,
                    container = MaterialTheme.colorScheme.primaryContainer,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    size = 40.dp,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            rows.forEachIndexed { index, (label, value) ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = expressiveGroupShape(index, rows.size),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f),
                ) {
                    InfoRow(label, value)
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            modifier = Modifier.weight(0.45f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            modifier = Modifier.weight(0.55f),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End,
        )
    }
}

private fun buildReport(data: DeviceSnapshot): String = buildString {
    appendLine("Nyshix Diagnostics")
    appendLine(tr("Nhà sản xuất: ${data.manufacturer}"))
    appendLine("Model: ${data.model}")
    appendLine(tr("Thương hiệu: ${data.brand}"))
    appendLine("Board: ${data.board}")
    appendLine("ABI: ${data.supportedAbis}")
    appendLine("Android: ${data.androidVersion} (SDK ${data.sdkInt})")
    appendLine(tr("Bản vá bảo mật: ${data.securityPatch}"))
    appendLine("SELinux: ${data.selinuxStatus}")
    appendLine("Root: ${if (data.isRooted) "Có binary su" else "Không thấy binary su"}")
    appendLine("RAM: ${data.freeRamMb}/${data.totalRamMb} MB")
    appendLine("Pin: ${data.batteryLevel}% (${if (data.isCharging) "đang sạc" else "dùng pin"})")
}
