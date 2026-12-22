package com.nyshix.systemmanager.compose.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val GROUP_OUTER_RADIUS = 24.dp
private val GROUP_INNER_RADIUS = 6.dp

/**
 * Material 3 Expressive segmented group shape:
 * outer corners stay generously rounded (24dp) while inner seam corners tighten (6dp).
 */
fun expressiveGroupShape(index: Int, count: Int): Shape = when {
    count <= 1 -> RoundedCornerShape(GROUP_OUTER_RADIUS)
    index == 0 -> RoundedCornerShape(
        topStart = GROUP_OUTER_RADIUS,
        topEnd = GROUP_OUTER_RADIUS,
        bottomStart = GROUP_INNER_RADIUS,
        bottomEnd = GROUP_INNER_RADIUS,
    )
    index == count - 1 -> RoundedCornerShape(
        topStart = GROUP_INNER_RADIUS,
        topEnd = GROUP_INNER_RADIUS,
        bottomStart = GROUP_OUTER_RADIUS,
        bottomEnd = GROUP_OUTER_RADIUS,
    )
    else -> RoundedCornerShape(GROUP_INNER_RADIUS)
}

/** Small expressive section heading rendered above a grouped list. */
@Composable
fun ExpressiveGroupHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    Column(modifier = modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Tinted squircle icon container matching the Material 3 Expressive settings palette. */
@Composable
fun ExpressiveIconBadge(
    icon: ImageVector,
    container: Color,
    tint: Color,
    size: Dp = 40.dp,
    cornerRadius: Dp = 14.dp,
) {
    Surface(
        modifier = Modifier.size(size),
        shape = RoundedCornerShape(cornerRadius),
        color = container,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(size * 0.52f),
            )
        }
    }
}
