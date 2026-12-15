package com.nyshix.systemmanager.compose.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.os.Build
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nyshix.app.core.AppEntry
import com.nyshix.app.core.ShellRepository
import com.nyshix.systemmanager.compose.ui.AppIcon
import com.nyshix.systemmanager.compose.ui.PermissionsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.nyshix.systemmanager.compose.i18n.tr

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun AppManagerScreen(
    snackbarHostState: SnackbarHostState,
    viewModel: PermissionsViewModel = viewModel(),
) {
    val installed by viewModel.installed.collectAsStateWithLifecycle()
    val loadingApps by viewModel.loadingApps.collectAsStateWithLifecycle()
    val hasLoadedApps by viewModel.hasLoadedApps.collectAsStateWithLifecycle()
    val appsError by viewModel.appsError.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pullToRefreshState = rememberPullToRefreshState()

    var query by remember { mutableStateOf("") }
    var showSystemApps by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<AppEntry?>(null) }
    var confirmClear by remember { mutableStateOf<AppEntry?>(null) }
    var confirmUninstall by remember { mutableStateOf<AppEntry?>(null) }
    var refreshing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.loadInstalledNow()
    }

    fun refresh() {
        refreshing = true
        scope.launch {
            viewModel.loadInstalledNow(force = true)
            refreshing = false
        }
    }

    val apps = remember(installed, query, showSystemApps) {
        val needle = query.trim().lowercase()
        installed.filter { app ->
            if (!showSystemApps && app.isSystem) return@filter false
            needle.isEmpty() ||
                app.appName.lowercase().contains(needle) ||
                app.packageName.lowercase().contains(needle)
        }
    }

    fun runOperation(
        app: AppEntry,
        command: String,
        label: String,
        refreshApps: Boolean = false,
    ) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                ShellRepository.execute(context, command, confirmed = true)
            }
            val detail = if (result.exitCode != 0 && result.stderr.isNotBlank()) {
                ": ${result.stderr.trim().take(160)}"
            } else {
                ""
            }
            snackbarHostState.showSnackbar(
                if (result.exitCode == 0) {
                    tr("$label thành công")
                } else {
                    tr("$label thất bại (mã lỗi ${result.exitCode}$detail)")
                },
            )
            if (result.exitCode == 0 && refreshApps) {
                viewModel.loadInstalledNow(force = true)
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
            placeholder = { Text(tr("Tìm ứng dụng đã cài...")) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            singleLine = true,
            shape = CircleShape,
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                tr("${apps.size} ứng dụng"),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FilterChip(
                selected = showSystemApps,
                onClick = { showSystemApps = !showSystemApps },
                label = { Text(tr("Ứng dụng hệ thống")) },
            )
        }

        HorizontalDivider()

        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { refresh() },
            state = pullToRefreshState,
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(
                    state = pullToRefreshState,
                    isRefreshing = refreshing,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            when {
                loadingApps && !hasLoadedApps -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    LoadingIndicator(modifier = Modifier.size(44.dp))
                }

                apps.isEmpty() -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        if (appsError) {
                            tr("Không tải được danh sách ứng dụng")
                        } else {
                            tr("Không tìm thấy ứng dụng phù hợp")
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (appsError) {
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { refresh() }) { Text(tr("Thử lại")) }
                    }
                }

                else -> LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(apps, key = { "${it.uid}:${it.packageName}" }) { app ->
                        Card(
                            onClick = { selected = app },
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            ),
                            shape = MaterialTheme.shapes.medium,
                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AppIcon(
                                    name = app.appName,
                                    size = 40.dp,
                                    packageName = app.packageName,
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        app.appName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        "${app.packageName} • UID: ${app.uid}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Icon(
                                    Icons.Outlined.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    selected?.let { app ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(
                        name = app.appName,
                        size = 36.dp,
                        packageName = app.packageName,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            app.appName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            app.packageName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
            text = {
                Column {
                    DetailRow("Package Name", app.packageName)
                    DetailRow("UID", app.uid.toString())
                    DetailRow(tr("Phiên bản"), app.version)
                    DetailRow(
                        tr("Loại"),
                        if (app.isSystem) tr("Ứng dụng hệ thống") else tr("Ứng dụng người dùng"),
                    )
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(10.dp))
                    Text(
                        tr("Thao tác nâng cao (cần Shell/Root)"),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AssistChip(
                            onClick = {
                                selected = null
                                runOperation(
                                    app,
                                    "am force-stop ${app.packageName}",
                                    tr("Buộc dừng ${app.appName}"),
                                )
                            },
                            label = { Text(tr("Buộc dừng")) },
                            leadingIcon = {
                                Icon(Icons.Outlined.StopCircle, null, Modifier.size(16.dp))
                            },
                        )
                        AssistChip(
                            onClick = {
                                selected = null
                                runOperation(
                                    app,
                                    "pm disable-user --user 0 ${app.packageName}",
                                    tr("Đóng băng ${app.appName}"),
                                )
                            },
                            label = { Text(tr("Đóng băng")) },
                            leadingIcon = {
                                Icon(Icons.Outlined.Block, null, Modifier.size(16.dp))
                            },
                        )
                        AssistChip(
                            onClick = {
                                selected = null
                                runOperation(
                                    app,
                                    "pm enable ${app.packageName}",
                                    tr("Kích hoạt ${app.appName}"),
                                )
                            },
                            label = { Text(tr("Kích hoạt lại")) },
                            leadingIcon = {
                                Icon(Icons.Outlined.CheckCircle, null, Modifier.size(16.dp))
                            },
                        )
                        // `pm hide` needs Android 11 (API 30), so the chips appear only there.
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            AssistChip(
                                onClick = {
                                    selected = null
                                    runOperation(
                                        app,
                                        "pm hide ${app.packageName}",
                                        tr("Ẩn ${app.appName}"),
                                    )
                                },
                                label = { Text(tr("Ẩn ứng dụng")) },
                                leadingIcon = {
                                    Icon(Icons.Outlined.VisibilityOff, null, Modifier.size(16.dp))
                                },
                            )
                            AssistChip(
                                onClick = {
                                    selected = null
                                    runOperation(
                                        app,
                                        "pm unhide ${app.packageName}",
                                        tr("Bỏ ẩn ${app.appName}"),
                                    )
                                },
                                label = { Text(tr("Bỏ ẩn")) },
                                leadingIcon = {
                                    Icon(Icons.Outlined.Visibility, null, Modifier.size(16.dp))
                                },
                            )
                        }
                        AssistChip(
                            onClick = {
                                selected = null
                                confirmClear = app
                            },
                            label = { Text(tr("Xóa dữ liệu")) },
                            leadingIcon = {
                                Icon(Icons.Outlined.CleaningServices, null, Modifier.size(16.dp))
                            },
                        )
                        if (app.packageName != context.packageName) {
                            AssistChip(
                                onClick = {
                                    selected = null
                                    confirmUninstall = app
                                },
                                label = { Text(tr("Gỡ cài đặt")) },
                                leadingIcon = {
                                    Icon(Icons.Outlined.Delete, null, Modifier.size(16.dp))
                                },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selected = null }) { Text(tr("Đóng")) }
            },
        )
    }

    confirmUninstall?.let { app ->
        AlertDialog(
            onDismissRequest = { confirmUninstall = null },
            title = { Text(tr("Gỡ cài đặt ứng dụng")) },
            text = {
                Text(
                    tr("Ứng dụng ${app.appName} (${app.packageName}) sẽ bị gỡ khỏi thiết bị. ") +
                        tr("Thao tác này không thể hoàn tác."),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmUninstall = null
                        val command = if (app.isSystem) {
                            "pm uninstall --user 0 ${app.packageName}"
                        } else {
                            "pm uninstall ${app.packageName}"
                        }
                        runOperation(
                            app,
                            command,
                            tr("Gỡ cài đặt ${app.appName}"),
                            refreshApps = true,
                        )
                    },
                ) {
                    Text(tr("Gỡ cài đặt"), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmUninstall = null }) { Text(tr("Hủy")) }
            },
        )
    }

    confirmClear?.let { app ->
        AlertDialog(
            onDismissRequest = { confirmClear = null },
            title = { Text(tr("Xóa dữ liệu ứng dụng")) },
            text = {
                Text(
                    tr("Toàn bộ dữ liệu của ${app.appName} (${app.packageName}) sẽ bị xóa. ") +
                        tr("Thao tác này không thể hoàn tác."),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = null
                        runOperation(
                            app,
                            "pm clear ${app.packageName}",
                            tr("Xóa dữ liệu ${app.appName}"),
                        )
                    },
                ) {
                    Text(tr("Xóa"), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = null }) { Text(tr("Hủy")) }
            },
        )
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
