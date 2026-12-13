package com.nyshix.systemmanager.compose.ui

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.util.Base64
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Decoded launcher icons, shared by every list. Decoding or rasterising an icon
 * costs a few milliseconds, which is too slow for the main thread, so each icon
 * is loaded once off the main thread and kept here.
 */
private val decodedIcons = object : LruCache<String, ImageBitmap>(96) {}

private fun drawableBitmap(drawable: Drawable, size: Int = 128): Bitmap =
    Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bitmap ->
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
    }

private suspend fun loadIcon(
    key: String,
    packageManager: PackageManager,
    base64Icon: String?,
    packageName: String?,
): ImageBitmap? = withContext(Dispatchers.Default) {
    decodedIcons.get(key) ?: runCatching {
        val bitmap = when {
            !base64Icon.isNullOrEmpty() -> {
                val bytes = Base64.decode(base64Icon, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }

            !packageName.isNullOrEmpty() ->
                drawableBitmap(packageManager.getApplicationIcon(packageName))

            else -> null
        }
        bitmap?.asImageBitmap()
    }.getOrNull()?.also { decodedIcons.put(key, it) }
}

/**
 * Launcher icon of an app, with a letter fallback. Pass [base64Icon] when the
 * platform already sent the picture, or [packageName] to load it from the
 * package manager in the background.
 */
@Composable
fun AppIcon(
    base64Icon: String? = null,
    name: String,
    size: Dp = 40.dp,
    packageName: String? = null,
) {
    val packageManager = LocalContext.current.packageManager
    val cacheKey = base64Icon
        ?.takeIf { it.isNotEmpty() }
        ?.let { "base64:$it" }
        ?: packageName?.takeIf { it.isNotEmpty() }?.let { "package:$it" }

    val image by produceState(
        initialValue = cacheKey?.let { decodedIcons.get(it) },
        key1 = cacheKey,
    ) {
        if (value == null && cacheKey != null) {
            value = loadIcon(cacheKey, packageManager, base64Icon, packageName)
        }
    }

    val bitmap = image
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(size * 0.25f)),
            contentScale = ContentScale.Crop,
        )
    } else {
        Surface(
            modifier = Modifier.size(size),
            shape = RoundedCornerShape(size * 0.25f),
            color = MaterialTheme.colorScheme.secondaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    name.firstOrNull()?.uppercase() ?: "?",
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}
