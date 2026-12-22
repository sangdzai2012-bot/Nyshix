package com.nyshix.systemmanager.compose.ui

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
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
import androidx.compose.runtime.remember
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
 * Byte-bounded cache of decoded launcher icons shared across lists (max 4 MB).
 * Avoids storing duplicate Base64 PNG strings and lets Android reclaim bitmaps under pressure.
 */
private const val ICON_CACHE_MAX_BYTES = 4 * 1024 * 1024
private const val ICON_RASTER_PX = 96

private val decodedIcons = object : LruCache<String, ImageBitmap>(ICON_CACHE_MAX_BYTES) {
    override fun sizeOf(key: String, value: ImageBitmap): Int =
        value.width * value.height * 4
}

/** Evict cached icons when Android signals memory pressure. */
fun trimIconCache() {
    decodedIcons.evictAll()
}

private fun drawableBitmap(drawable: Drawable, size: Int = ICON_RASTER_PX): Bitmap {
    if (drawable is BitmapDrawable) {
        val raw = drawable.bitmap
        if (raw != null && raw.width <= size && raw.height <= size) {
            return raw
        }
    }
    return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bitmap ->
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
    }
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
 * Launcher icon of an app, with a letter fallback. Pass [packageName] to load it from the
 * package manager in the background, or [base64Icon] if already encoded.
 */
@Composable
fun AppIcon(
    base64Icon: String? = null,
    name: String,
    size: Dp = 40.dp,
    packageName: String? = null,
) {
    val packageManager = LocalContext.current.packageManager
    val cacheKey = remember(packageName, base64Icon) {
        when {
            !packageName.isNullOrEmpty() -> "package:$packageName"
            !base64Icon.isNullOrEmpty() -> "base64:${base64Icon.hashCode()}:${base64Icon.length}"
            else -> null
        }
    }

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
