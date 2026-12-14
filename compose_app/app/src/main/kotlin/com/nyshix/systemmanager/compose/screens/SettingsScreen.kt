package com.nyshix.systemmanager.compose.screens

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nyshix.app.core.AppLanguage
import com.nyshix.app.core.ThemeModeSetting
import com.nyshix.app.core.UpdateChecker
import com.nyshix.app.services.StubInstaller
import com.nyshix.systemmanager.compose.ui.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.nyshix.systemmanager.compose.i18n.tr

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: SettingsViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var showLicenses by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var stubVersion by remember { mutableStateOf(StubInstaller.installedVersion(context)) }
    var stubMessage by remember { mutableStateOf<String?>(null) }
    var stubBusy by remember { mutableStateOf(false) }
    val currentVersion = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty().ifBlank { "1.0" }
    }
    var updateBusy by remember { mutableStateOf(false) }
    var updateMessage by remember { mutableStateOf<String?>(null) }
    var updateUrl by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SettingsGroup(title = tr("Giao diện & Material You")) {
            LanguageRow(
                language = settings.language,
                onSelect = viewModel::setLanguage,
            )
            Spacer(Modifier.size(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Outlined.Palette,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(16.dp))
                Text(tr("Chế độ giao diện"), style = MaterialTheme.typography.bodyLarge)
            }
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                val modes = listOf(
                    ThemeModeSetting.LIGHT,
                    ThemeModeSetting.SYSTEM,
                    ThemeModeSetting.DARK,
                )
                modes.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = settings.themeMode == mode,
                        onClick = { viewModel.setThemeMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = modes.size,
                        ),
                        label = {
                            Text(
                                when (mode) {
                                    ThemeModeSetting.LIGHT -> tr("Sáng")
                                    ThemeModeSetting.SYSTEM -> tr("Hệ thống")
                                    ThemeModeSetting.DARK -> tr("Tối")
                                },
                            )
                        },
                    )
                }
            }
            Spacer(Modifier.size(12.dp))
            SwitchRow(
                icon = Icons.Outlined.ColorLens,
                title = tr("Màu động Material 3"),
                subtitle = tr("Đồng bộ bảng màu theo hình nền thiết bị"),
                checked = settings.dynamicColor,
                onCheckedChange = viewModel::setDynamicColor,
            )
        }

        SettingsGroup(title = tr("Khởi động & Vòng đời")) {
            SwitchRow(
                icon = Icons.Outlined.PowerSettingsNew,
                title = tr("Tự khởi chạy khi mở máy"),
                subtitle = tr("Khởi động daemon nền sau khi thiết bị khởi động lại"),
                checked = settings.autoStartOnBoot,
                onCheckedChange = viewModel::setAutoStartOnBoot,
            )
            SwitchRow(
                icon = Icons.Outlined.Visibility,
                title = tr("Giám sát Server (Watchdog)"),
                subtitle = tr("Theo dõi trạng thái tiến trình và Binder định kỳ"),
                checked = settings.watchdogEnabled,
                onCheckedChange = viewModel::setWatchdogEnabled,
            )
        }

        SettingsGroup(title = tr("Bảo mật & An toàn")) {
            SwitchRow(
                icon = Icons.Outlined.Security,
                title = tr("Xác nhận lệnh nguy hiểm"),
                subtitle = tr("Hỏi lại trước khi chạy lệnh có nguy cơ thay đổi hệ thống"),
                checked = settings.confirmDangerousCommands,
                onCheckedChange = viewModel::setConfirmDangerousCommands,
            )
        }

        SettingsGroup(title = tr("Gói phụ (cho app khác)")) {
            InfoRow(
                icon = Icons.Outlined.Extension,
                title = "Shevery Stub",
                subtitle = stubVersion?.let { tr("Đã cài (phiên bản $it)") } ?: tr("Chưa cài"),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            ) {
                Button(
                    onClick = {
                        stubBusy = true
                        stubMessage = null
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                StubInstaller.install(context)
                            }
                            stubBusy = false
                            when (result) {
                                is StubInstaller.Outcome.Installed -> {
                                    stubMessage = result.message
                                }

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
                                                .setDataAndType(
                                                    uri,
                                                    "application/vnd.android.package-archive",
                                                )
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
                ) {
                    if (stubBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(tr("Đang cài…"))
                    } else {
                        Text(tr("Tải & cài gói phụ"))
                    }
                }
            }
            stubMessage?.let { message ->
                Text(
                    text = message,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        SettingsGroup(title = tr("Thông tin Nyshix")) {
            InfoRow(
                icon = Icons.Outlined.Info,
                title = "Nyshix System Manager",
                subtitle = tr("Phiên bản $currentVersion • Rust Core + Compose M3"),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        val url = updateUrl
                        if (url != null) {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                            return@clickable
                        }
                        if (updateBusy) return@clickable
                        updateBusy = true
                        updateMessage = null
                        scope.launch {
                            val latest = withContext(Dispatchers.IO) { UpdateChecker.latest() }
                            val newer = latest != null &&
                                UpdateChecker.isNewer(latest.version, currentVersion)
                            updateBusy = false
                            updateMessage = when {
                                latest == null ->
                                    tr("Không kiểm tra được. Xem lại kết nối mạng.")
                                newer -> tr("Có bản ${latest.version}. Chạm để tải.")
                                else -> tr("Bạn đang dùng bản mới nhất.")
                            }
                            if (newer) {
                                updateUrl = latest.apkUrl.ifBlank { latest.pageUrl }
                            }
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Outlined.SystemUpdate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(tr("Kiểm tra cập nhật"), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        updateMessage ?: tr("Chạm để tìm bản mới trên GitHub"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (updateBusy) {
                    Spacer(Modifier.width(8.dp))
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                }
            }
            InfoRow(
                icon = Icons.Outlined.Code,
                title = tr("Kiến trúc"),
                subtitle = "Rust Systems Daemon + Tokio + Binder IPC + Material 3",
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showLicenses = true }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Outlined.Description,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(16.dp))
                Text(
                    tr("Giấy phép mã nguồn mở"),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Icon(
                    Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (showLicenses) {
        LicensesDialog(onDismiss = { showLicenses = false })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LanguageRow(
    language: AppLanguage,
    onSelect: (AppLanguage) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Outlined.Language,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(16.dp))
        Text(tr("Ngôn ngữ hiển thị"), style = MaterialTheme.typography.bodyLarge)
    }
    SingleChoiceSegmentedButtonRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        val options = listOf(AppLanguage.VIETNAMESE, AppLanguage.ENGLISH)
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = language == option,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(
                    index = index,
                    count = options.size,
                ),
                label = {
                    // A language name is always written in that language.
                    Text(if (option == AppLanguage.VIETNAMESE) "Tiếng Việt" else "English")
                },
            )
        }
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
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
                .padding(vertical = 8.dp),
        ) {
            Text(
                title,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            content()
        }
    }
}

@Composable
private fun SwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun InfoRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LicensesDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Giấy phép mã nguồn mở")) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    tr("Nyshix sử dụng các thành phần mã nguồn mở sau:"),
                    style = MaterialTheme.typography.bodySmall,
                )
                LicenseLine("AndroidX / Jetpack Compose", "Apache License 2.0")
                LicenseLine("Kotlin & Kotlin Coroutines", "Apache License 2.0")
                LicenseLine("Shizuku API & Provider", "Apache License 2.0")
                LicenseLine("Gson", "Apache License 2.0")
                LicenseLine("BouncyCastle", "MIT License")
                LicenseLine("Rust crates (Tokio, serde, …)", "MIT / Apache License 2.0")
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(tr("Đóng")) }
        },
    )
}

@Composable
private fun LicenseLine(name: String, license: String) {
    Column {
        Text(name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Text(
            license,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
