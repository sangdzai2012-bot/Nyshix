package com.nyshix.systemmanager.compose.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nyshix.app.core.ShellRepository
import com.nyshix.systemmanager.compose.ui.ServerViewModel
import com.nyshix.systemmanager.compose.ui.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.nyshix.systemmanager.compose.i18n.tr

private data class ShellLog(
    val text: String,
    val isInput: Boolean,
    val isError: Boolean = false,
)

private val QUICK_COMMANDS = listOf(
    "id",
    "pm list packages -3",
    "getprop ro.build.version.release",
    "dumpsys battery",
    "wm size",
    "uptime",
)

@Composable
fun ShellScreen(
    settingsViewModel: SettingsViewModel,
    serverViewModel: ServerViewModel,
    snackbarHostState: SnackbarHostState,
) {
    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
    val status by serverViewModel.status.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val listState = rememberLazyListState()

    val logs = remember { mutableStateListOf<ShellLog>() }
    var input by rememberSaveable { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var pendingDanger by remember { mutableStateOf<String?>(null) }

    fun submit(raw: String, confirmed: Boolean = false) {
        val command = raw.trim()
        if (command.isEmpty() || running) return
        logs.add(ShellLog("$ $command", isInput = true))
        input = ""
        running = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                ShellRepository.execute(
                    context,
                    command,
                    confirmed = confirmed || !settings.confirmDangerousCommands,
                )
            }
            running = false
            if (result.blocked) {
                pendingDanger = command
                return@launch
            }
            val output = when {
                result.exitCode != 0 && result.stderr.isNotBlank() -> result.stderr
                result.stdout.isNotBlank() -> result.stdout
                else -> tr("(Tiến trình kết thúc với mã thoát ${result.exitCode})")
            }
            logs.add(
                ShellLog(
                    output,
                    isInput = false,
                    isError = result.exitCode != 0,
                ),
            )
        }
    }

    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) listState.animateScrollToItem(logs.lastIndex)
    }

    Column(Modifier.fillMaxSize()) {
        if (!status.isRunning) {
            Surface(color = MaterialTheme.colorScheme.tertiaryContainer) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Outlined.Info,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        tr("Server chưa khởi động — lệnh đang chạy ở quyền ứng dụng thường."),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(
                onClick = {
                    val text = logs.joinToString("\n") { it.text }
                    clipboard.setText(AnnotatedString(text))
                    scope.launch {
                        snackbarHostState.showSnackbar(tr("Đã sao chép nội dung console"))
                    }
                },
            ) {
                Text(tr("Sao chép"))
            }
            TextButton(
                onClick = { logs.clear() },
                enabled = logs.isNotEmpty(),
            ) {
                Text(tr("Xóa log"))
            }
        }

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(QUICK_COMMANDS) { command ->
                AssistChip(
                    onClick = { submit(command) },
                    label = {
                        Text(
                            command,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                        )
                    },
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color(0xFF121318)),
        ) {
            if (logs.isEmpty()) {
                Text(
                    tr("Nhập lệnh shell hoặc chọn gợi ý phía trên để chạy"),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(14.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.54f),
                )
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(logs) { log ->
                        if (log.isInput) {
                            Text(
                                log.text,
                                color = Color(0xFF81C784),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        } else {
                            SelectionContainer {
                                Text(
                                    log.text,
                                    color = if (log.isError) Color(0xFFE57373) else Color(0xFFE2E2E6),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                }
            }
        }

        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(tr("Nhập lệnh shell...")) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.extraLarge,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submit(input) }),
                )
                Spacer(Modifier.width(8.dp))
                FilledIconButton(
                    onClick = { submit(input) },
                    enabled = !running,
                ) {
                    if (running) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = tr("Chạy lệnh"))
                    }
                }
            }
        }
    }

    pendingDanger?.let { command ->
        AlertDialog(
            onDismissRequest = { pendingDanger = null },
            title = { Text(tr("Lệnh nguy hiểm")) },
            text = {
                Text(
                    tr("Lệnh này có thể xóa dữ liệu hoặc khởi động lại vào chế độ đặc biệt:\n\n$command"),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDanger = null
                        if (logs.isNotEmpty() && logs.last().isInput) {
                            logs.removeAt(logs.lastIndex)
                        }
                        submit(command, confirmed = true)
                    },
                ) {
                    Text(tr("Vẫn chạy"))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingDanger = null
                        logs.add(ShellLog(tr("(Đã hủy lệnh nguy hiểm)"), isInput = false))
                    },
                ) {
                    Text(tr("Hủy"))
                }
            },
        )
    }
}
