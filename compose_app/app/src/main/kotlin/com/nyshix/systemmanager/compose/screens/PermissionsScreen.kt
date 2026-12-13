package com.nyshix.systemmanager.compose.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nyshix.app.core.AppEntry
import com.nyshix.systemmanager.compose.ui.AppIcon
import com.nyshix.systemmanager.compose.ui.PermissionFilter
import com.nyshix.systemmanager.compose.ui.PermissionsViewModel
import kotlinx.coroutines.launch
import com.nyshix.systemmanager.compose.i18n.tr

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionsScreen(
    snackbarHostState: SnackbarHostState,
    viewModel: PermissionsViewModel = viewModel(),
    isVisible: Boolean = true,
) {
    val requested by viewModel.requested.collectAsStateWithLifecycle()
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    // The startup preload already fills the list. Refresh it when the tab becomes
    // visible, but keep showing the cached rows while the scan runs in the background
    // so the screen never drops back to an empty state.
    LaunchedEffect(isVisible) {
        if (isVisible) viewModel.loadRequested(force = true)
    }

    var selected by remember { mutableStateOf<AppEntry?>(null) }
    var refreshing by remember { mutableStateOf(false) }

    val authorized = requested.count { it.status == "authorized" }
    val pending = requested.count { it.status == "pending" }
    val denied = requested.count { it.status == "denied" }

    val filtered = remember(requested, query, filter) {
        val needle = query.trim().lowercase()
        requested.filter { app ->
            val matchesQuery = needle.isEmpty() ||
                app.appName.lowercase().contains(needle) ||
                app.packageName.lowercase().contains(needle)
            val matchesFilter = when (filter) {
                null -> true
                PermissionFilter.AUTHORIZED -> app.status == "authorized"
                PermissionFilter.PENDING -> app.status == "pending"
                PermissionFilter.DENIED -> app.status == "denied"
            }
            matchesQuery && matchesFilter
        }
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = viewModel::setQuery,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
            placeholder = { Text(tr("Tìm theo tên hoặc package...")) },
            leadingIcon = {
                Icon(Icons.Outlined.Search, contentDescription = null)
            },
            singleLine = true,
            shape = CircleShape,
        )

        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = filter == null,
                onClick = { viewModel.setFilter(null) },
                label = { Text(tr("Tất cả (${requested.size})")) },
            )
            FilterChip(
                selected = filter == PermissionFilter.AUTHORIZED,
                onClick = { viewModel.setFilter(PermissionFilter.AUTHORIZED) },
                label = { Text(tr("Đã cấp ($authorized)")) },
            )
            FilterChip(
                selected = filter == PermissionFilter.PENDING,
                onClick = { viewModel.setFilter(PermissionFilter.PENDING) },
                label = { Text(tr("Chờ duyệt ($pending)")) },
            )
            FilterChip(
                selected = filter == PermissionFilter.DENIED,
                onClick = { viewModel.setFilter(PermissionFilter.DENIED) },
                label = { Text(tr("Từ chối ($denied)")) },
            )
        }

        HorizontalDivider()

        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                refreshing = true
                scope.launch {
                    viewModel.refreshRequestedNow()
                    refreshing = false
                }
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            when {
                loading && requested.isEmpty() -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }

                filtered.isEmpty() -> EmptyPermissions(
                    hasApps = requested.isNotEmpty(),
                )

                else -> LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(filtered, key = { "${it.uid}:${it.packageName}" }) { app ->
                        PermissionRow(app = app, onClick = { selected = app })
                    }
                }
            }
        }
    }

    selected?.let { app ->
        PermissionSheet(
            app = app,
            viewModel = viewModel,
            onDismiss = { selected = null },
            onMessage = { message ->
                scope.launch { snackbarHostState.showSnackbar(message) }
            },
        )
    }
}

@Composable
private fun EmptyPermissions(hasApps: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.Outlined.VerifiedUser,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            if (hasApps) tr("Không tìm thấy ứng dụng phù hợp")
            else tr("Chưa có ứng dụng nào yêu cầu quyền"),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PermissionRow(app: AppEntry, onClick: () -> Unit) {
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
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(base64Icon = app.icon, name = app.appName, size = 40.dp)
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
                    app.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            StatusChip(app.status)
        }
    }
}

@Composable
private fun StatusChip(status: String) {
    val cs = MaterialTheme.colorScheme
    val label: String
    val background: androidx.compose.ui.graphics.Color
    val foreground: androidx.compose.ui.graphics.Color
    when (status) {
        "authorized" -> {
            label = tr("Đã cấp")
            background = cs.primaryContainer
            foreground = cs.onPrimaryContainer
        }
        "pending" -> {
            label = tr("Chờ duyệt")
            background = cs.tertiaryContainer
            foreground = cs.onTertiaryContainer
        }
        "denied" -> {
            label = tr("Từ chối")
            background = cs.errorContainer
            foreground = cs.onErrorContainer
        }
        "revoked" -> {
            label = tr("Đã thu hồi")
            background = cs.surfaceContainerHighest
            foreground = cs.onSurfaceVariant
        }
        else -> {
            label = tr("Chưa cấp")
            background = cs.surfaceContainerHigh
            foreground = cs.onSurfaceVariant
        }
    }

    Surface(color = background, shape = CircleShape) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = foreground,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PermissionSheet(
    app: AppEntry,
    viewModel: PermissionsViewModel,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var busy by remember { mutableStateOf(false) }
    val revoke = app.status == "authorized"
    val cs = MaterialTheme.colorScheme

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(base64Icon = app.icon, name = app.appName, size = 48.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        app.appName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        app.packageName,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        tr("UID: ${app.uid} • Phiên bản: ${app.version}"),
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }

            Text(
                tr("Quyền Shizuku"),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                tr("Nyshix chạy server Shizuku ngay trong máy. Cấp quyền ở đây để ứng dụng dùng được API hệ thống qua Shizuku (cần bật Server trước)."),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )

            if (busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }

            val finish: (Boolean) -> Unit = { ok ->
                busy = false
                if (ok) onDismiss()
                onMessage(
                    if (ok) {
                        if (revoke) tr("Đã thu hồi quyền Shizuku") else tr("Đã cấp quyền Shizuku")
                    } else {
                        tr("Không thể cập nhật quyền. Kiểm tra server Shizuku rồi thử lại.")
                    },
                )
            }

            if (revoke) {
                OutlinedButton(
                    onClick = {
                        busy = true
                        viewModel.revoke(app, finish)
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = cs.error),
                    border = BorderStroke(1.dp, cs.error),
                ) {
                    Text(if (busy) tr("Đang thu hồi...") else tr("Thu hồi quyền"))
                }
            } else {
                Button(
                    onClick = {
                        busy = true
                        viewModel.grant(app, finish)
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (busy) tr("Đang cấp quyền...") else tr("Cấp quyền"))
                }
            }
        }
    }
}
