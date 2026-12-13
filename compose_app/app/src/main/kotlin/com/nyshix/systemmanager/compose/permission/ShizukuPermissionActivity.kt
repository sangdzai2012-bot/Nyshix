package com.nyshix.systemmanager.compose.permission

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import com.nyshix.systemmanager.compose.theme.NyshixTheme
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuApiConstants
import com.nyshix.systemmanager.compose.i18n.tr

/**
 * Material 3 permission prompt for the embedded Shizuku server.
 *
 * The server starts this activity for `<manager>.intent.action.REQUEST_PERMISSION` when a
 * client calls `Shizuku.requestPermission()`. The answer goes back through the official
 * API (`dispatchPermissionConfirmationResult`), so the server updates its client record,
 * the config file and the mirrored runtime permission exactly as Shizuku does.
 */
class ShizukuPermissionActivity : ComponentActivity() {
    companion object {
        private const val TAG = "NyshixShizukuPerm"
    }

    private var uid = -1
    private var pid = -1
    private var requestCode = 0

    /** Set as soon as an answer leaves this activity, so onDestroy never answers twice. */
    private var answered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        uid = intent.getIntExtra("uid", -1)
        pid = intent.getIntExtra("pid", -1)
        requestCode = intent.getIntExtra("requestCode", 0)
        if (uid < 0 || pid < 0) {
            finish()
            return
        }

        val info = applicationInfoOf(intent) ?: infoForUid(uid)
        Log.i(TAG, "request uid=$uid pid=$pid code=$requestCode pkg=${info?.packageName}")

        setContent {
            NyshixTheme {
                PermissionPrompt(
                    info = info,
                    onAllow = { dispatch(allowed = true, onetime = false) },
                    onAllowOnce = { dispatch(allowed = true, onetime = true) },
                    onDeny = { dispatch(allowed = false, onetime = false) },
                )
            }
        }
    }

    private fun applicationInfoOf(intent: Intent): ApplicationInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra("applicationInfo", ApplicationInfo::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra("applicationInfo")
        }

    /** Fallback when the server did not send the ApplicationInfo: look the uid up. */
    private fun infoForUid(uid: Int): ApplicationInfo? = runCatching {
        packageManager.getPackagesForUid(uid)?.firstOrNull()
            ?.let { packageManager.getApplicationInfo(it, 0) }
    }.getOrNull()

    /** Sends exactly one answer, then closes the prompt. */
    private fun dispatch(allowed: Boolean, onetime: Boolean) {
        if (answered || uid < 0 || pid < 0) return
        answered = true
        try {
            val data = Bundle()
            data.putBoolean(ShizukuApiConstants.REQUEST_PERMISSION_REPLY_ALLOWED, allowed)
            data.putBoolean(ShizukuApiConstants.REQUEST_PERMISSION_REPLY_IS_ONETIME, onetime)
            Shizuku.dispatchPermissionConfirmationResult(uid, pid, requestCode, data)
            Log.i(TAG, "answer uid=$uid allowed=$allowed onetime=$onetime")
        } catch (t: Throwable) {
            Log.w(TAG, "dispatch failed: ${t.message}")
        }
        finish()
    }

    /**
     * The prompt can end without a button press (task removed, process cleanup). Answer
     * "deny" then, so the client's `requestPermission()` callback never waits forever.
     */
    override fun onDestroy() {
        if (!answered && uid >= 0 && pid >= 0) {
            try {
                val data = Bundle()
                data.putBoolean(ShizukuApiConstants.REQUEST_PERMISSION_REPLY_ALLOWED, false)
                data.putBoolean(ShizukuApiConstants.REQUEST_PERMISSION_REPLY_IS_ONETIME, false)
                Shizuku.dispatchPermissionConfirmationResult(uid, pid, requestCode, data)
                Log.i(TAG, "answer uid=$uid allowed=false onetime=false (destroyed)")
            } catch (t: Throwable) {
                Log.w(TAG, "dispatch on destroy failed: ${t.message}")
            }
            answered = true
        }
        super.onDestroy()
    }
}

/**
 * Dialog shaped like the Android permission prompt: app icon on top, a centered question
 * with the app name in bold, then three full-width tonal buttons.
 */
@Composable
private fun PermissionPrompt(
    info: ApplicationInfo?,
    onAllow: () -> Unit,
    onAllowOnce: () -> Unit,
    onDeny: () -> Unit,
) {
    val context = LocalContext.current
    val packageName = info?.packageName ?: "unknown"
    val label = info?.let {
        runCatching { context.packageManager.getApplicationLabel(it).toString() }.getOrNull()
    } ?: packageName
    val icon = runCatching {
        val drawable = info?.let { context.packageManager.getApplicationIcon(it) }
            ?: ContextCompat.getDrawable(context, android.R.drawable.sym_def_app_icon)
        drawable?.toBitmap(144, 144)?.asImageBitmap()
    }.getOrNull()

    BasicAlertDialog(
        onDismissRequest = onDeny,
        properties = DialogProperties(dismissOnClickOutside = true),
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (icon != null) {
                    Image(
                        bitmap = icon,
                        contentDescription = null,
                        modifier = Modifier.size(40.dp),
                    )
                    Spacer(Modifier.height(16.dp))
                }

                Text(
                    text = buildAnnotatedString {
                        append(tr("Cho phép "))
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(label) }
                        append(tr(" dùng quyền hệ thống?"))
                    },
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = tr("Qua server Shizuku của Nyshix, ứng dụng này đọc và sửa được dữ liệu ") +
                        tr("hệ thống trên máy."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))

                PromptAction(tr("Luôn cho phép"), onAllow)
                Spacer(Modifier.height(8.dp))
                PromptAction(tr("Chỉ lần này"), onAllowOnce)
                Spacer(Modifier.height(8.dp))
                PromptAction(tr("Từ chối"), onDeny)
            }
        }
    }
}

@Composable
private fun PromptAction(text: String, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp),
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
