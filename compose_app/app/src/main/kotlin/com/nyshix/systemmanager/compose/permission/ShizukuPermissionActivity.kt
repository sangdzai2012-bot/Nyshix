package com.nyshix.systemmanager.compose.permission

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.nyshix.app.core.SettingsRepository
import com.nyshix.app.core.ThemeModeSetting
import com.nyshix.app.native_bridge.NyshixNative
import com.nyshix.app.services.NyshixShizuku
import com.nyshix.systemmanager.compose.i18n.Strings
import com.nyshix.systemmanager.compose.i18n.tr
import com.nyshix.systemmanager.compose.theme.NyshixTheme
import com.nyshix.systemmanager.compose.ui.AppIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuApiConstants

/**
 * Material 3 Expressive permission prompt for the embedded Shizuku server.
 *
 * The prompt card is rendered directly inside this translucent Activity instead of
 * wrapping a second `Dialog` window, which fixes blank/dropped popups on Android 12+
 * and OEM skins. It also waits briefly for the Shizuku Binder when cold-started so
 * tapping Allow/Deny never fails silently.
 */
class ShizukuPermissionActivity : ComponentActivity() {
    companion object {
        private const val TAG = "NyshixShizukuPerm"
        private const val BINDER_WAIT_MS = 3_000L
    }

    private var uid = -1
    private var pid = -1
    private var requestCode = 0
    private var appLabel: String = "unknown"
    private var appPackageName: String = "unknown"

    /** Set as soon as a final answer leaves this activity, so onDestroy never answers twice. */
    @Volatile
    private var answered = false

    private var binderAvailable by mutableStateOf(false)
    private var dispatching by mutableStateOf(false)
    private var errorText by mutableStateOf<String?>(null)

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        binderAvailable = true
        errorText = null
    }
    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        binderAvailable = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.setBackgroundDrawable(ColorDrawable(AndroidColor.TRANSPARENT))

        val settings = runCatching { SettingsRepository(applicationContext).load() }.getOrNull()
        if (settings != null) {
            Strings.language = settings.language
        }

        NyshixShizuku.init(applicationContext)
        binderAvailable = NyshixShizuku.isAvailable
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
        }

        uid = intent.getIntExtra("uid", -1)
        pid = intent.getIntExtra("pid", -1)
        requestCode = intent.getIntExtra("requestCode", 0)
        if (uid < 0 || pid < 0) {
            Log.w(TAG, "invalid extras uid=$uid pid=$pid")
            finish()
            return
        }

        val info = applicationInfoOf(intent) ?: infoForUid(uid)
        appPackageName = info?.packageName ?: packageManager.getPackagesForUid(uid)?.firstOrNull() ?: "uid:$uid"
        appLabel = info?.let {
            runCatching { packageManager.getApplicationLabel(it).toString() }.getOrNull()
        }?.takeIf { it.isNotBlank() } ?: appPackageName
        Log.i(TAG, "request uid=$uid pid=$pid code=$requestCode pkg=$appPackageName binder=$binderAvailable")

        setContent {
            val systemDark = isSystemInDarkTheme()
            val dark = when (settings?.themeMode) {
                ThemeModeSetting.LIGHT -> false
                ThemeModeSetting.DARK -> true
                else -> systemDark
            }
            NyshixTheme(
                darkTheme = dark,
                dynamicColor = settings?.dynamicColor ?: true,
            ) {
                BackHandler(enabled = !dispatching) {
                    submit(allowed = false, onetime = false)
                }
                PermissionPromptOverlay(
                    label = appLabel,
                    packageName = appPackageName,
                    uid = uid,
                    busy = dispatching,
                    binderReady = binderAvailable,
                    errorText = errorText,
                    onAllow = { submit(allowed = true, onetime = false) },
                    onAllowOnce = { submit(allowed = true, onetime = true) },
                    onDeny = { submit(allowed = false, onetime = false) },
                    onClose = { finish() },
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

    /**
     * Waits briefly for the Shizuku Binder on cold start, dispatches the decision to the
     * embedded server, mirrors persistent choices into the Rust store, and closes cleanly.
     */
    private fun submit(allowed: Boolean, onetime: Boolean) {
        if (answered || dispatching || uid < 0 || pid < 0) return
        dispatching = true
        errorText = null

        lifecycleScope.launch {
            val ready = waitForBinder()
            if (!ready) {
                dispatching = false
                errorText = tr("Chưa kết nối được tới server Shizuku. Hãy mở Nyshix và kiểm tra Server.")
                Log.w(TAG, "binder unavailable after wait for uid=$uid")
                return@launch
            }

            val ok = withContext(Dispatchers.IO) {
                dispatchNow(allowed, onetime)
            }
            if (ok) {
                if (!onetime) {
                    mirrorToNativeStore(allowed)
                }
                finish()
            } else {
                dispatching = false
                errorText = tr("Không gửi được phản hồi quyền tới server. Vui lòng thử lại.")
            }
        }
    }

    private suspend fun waitForBinder(): Boolean {
        if (NyshixShizuku.isAvailable) return true
        val deadline = System.currentTimeMillis() + BINDER_WAIT_MS
        while (System.currentTimeMillis() < deadline) {
            if (NyshixShizuku.isAvailable) {
                binderAvailable = true
                return true
            }
            delay(100)
        }
        return NyshixShizuku.isAvailable
    }

    private fun dispatchNow(allowed: Boolean, onetime: Boolean): Boolean {
        if (answered || uid < 0 || pid < 0) return true
        return try {
            val data = Bundle().apply {
                putBoolean(ShizukuApiConstants.REQUEST_PERMISSION_REPLY_ALLOWED, allowed)
                putBoolean(ShizukuApiConstants.REQUEST_PERMISSION_REPLY_IS_ONETIME, onetime)
            }
            Shizuku.dispatchPermissionConfirmationResult(uid, pid, requestCode, data)
            answered = true
            Log.i(TAG, "answer uid=$uid allowed=$allowed onetime=$onetime")
            true
        } catch (t: Throwable) {
            Log.w(TAG, "dispatch failed: ${t.message}")
            false
        }
    }

    private fun mirrorToNativeStore(allowed: Boolean) {
        runCatching {
            NyshixNative.init(applicationContext.filesDir.absolutePath)
            if (allowed) {
                NyshixNative.grantPermission(uid, appPackageName, appLabel, false)
            } else {
                NyshixNative.denyPermission(uid, appPackageName, appLabel)
            }
        }
    }

    /**
     * When the activity is actually finishing without a button press (home, task removed,
     * system cleanup), answer "deny" so the client's callback never hangs forever. Guarding
     * with [isFinishing] prevents configuration changes from sending a premature deny.
     */
    override fun onDestroy() {
        runCatching {
            Shizuku.removeBinderReceivedListener(binderReceivedListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
        }
        if (!answered && isFinishing && uid >= 0 && pid >= 0) {
            dispatchNow(allowed = false, onetime = false)
        }
        super.onDestroy()
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PermissionPromptOverlay(
    label: String,
    packageName: String,
    uid: Int,
    busy: Boolean,
    binderReady: Boolean,
    errorText: String?,
    onAllow: () -> Unit,
    onAllowOnce: () -> Unit,
    onDeny: () -> Unit,
    onClose: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val enterProgress = remember { Animatable(0f) }
    val scrimAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch { scrimAlpha.animateTo(1f, animationSpec = tween(180)) }
        launch {
            enterProgress.animateTo(
                1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        }
    }

    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.48f * scrimAlpha.value))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = !busy,
                onClick = onDeny,
            )
            .safeDrawingPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 400.dp)
                .graphicsLayer {
                    val p = enterProgress.value
                    alpha = p.coerceIn(0f, 1f)
                    val s = 0.90f + 0.10f * p
                    scaleX = s
                    scaleY = s
                }
                // Consume taps inside the card so they never trigger the scrim dismiss.
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = RoundedCornerShape(32.dp),
            color = cs.surfaceContainerHigh,
            tonalElevation = 6.dp,
            shadowElevation = 12.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = cs.surfaceContainerHighest,
                    modifier = Modifier.size(64.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        AppIcon(
                            name = label,
                            size = 48.dp,
                            packageName = packageName.takeIf { it.contains('.') },
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))

                Text(
                    text = buildAnnotatedString {
                        append(tr("Cho phép "))
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = cs.onSurface)) {
                            append(label)
                        }
                        append(tr(" dùng quyền hệ thống?"))
                    },
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                )

                Spacer(Modifier.height(10.dp))

                Surface(
                    color = cs.secondaryContainer.copy(alpha = 0.65f),
                    shape = CircleShape,
                ) {
                    Text(
                        text = "$packageName • UID $uid",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSecondaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(Modifier.height(12.dp))

                Text(
                    text = tr("Qua server Shizuku của Nyshix, ứng dụng này đọc và sửa được dữ liệu ") +
                        tr("hệ thống trên máy."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                if (!binderReady && errorText == null) {
                    Spacer(Modifier.height(14.dp))
                    Surface(
                        color = cs.tertiaryContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(
                            text = tr("Đang chờ kết nối với server Shizuku…"),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onTertiaryContainer,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                errorText?.let { message ->
                    Spacer(Modifier.height(14.dp))
                    Surface(
                        color = cs.errorContainer,
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                tint = cs.onErrorContainer,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onErrorContainer,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(24.dp))

                if (busy) {
                    LoadingIndicator(modifier = Modifier.size(44.dp))
                    Spacer(Modifier.height(8.dp))
                } else {
                    // Material 3 Expressive connected button stack: large outer corners, tight inner corners.
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        PromptPrimaryAction(
                            text = tr("Luôn cho phép"),
                            icon = Icons.Outlined.CheckCircle,
                            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 8.dp, bottomEnd = 8.dp),
                            onClick = onAllow,
                        )
                        PromptTonalAction(
                            text = tr("Chỉ lần này"),
                            icon = Icons.Outlined.Schedule,
                            shape = RoundedCornerShape(8.dp),
                            onClick = onAllowOnce,
                        )
                        PromptDenyAction(
                            text = if (errorText != null) tr("Đóng") else tr("Từ chối"),
                            icon = Icons.Outlined.Block,
                            shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 24.dp, bottomEnd = 24.dp),
                            onClick = if (errorText != null) onClose else onDeny,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PromptPrimaryAction(
    text: String,
    icon: ImageVector,
    shape: Shape,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        shape = shape,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun PromptTonalAction(
    text: String,
    icon: ImageVector,
    shape: Shape,
    onClick: () -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        shape = shape,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun PromptDenyAction(
    text: String,
    icon: ImageVector,
    shape: Shape,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    FilledTonalButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        shape = shape,
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = cs.errorContainer.copy(alpha = 0.85f),
            contentColor = cs.onErrorContainer,
        ),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
