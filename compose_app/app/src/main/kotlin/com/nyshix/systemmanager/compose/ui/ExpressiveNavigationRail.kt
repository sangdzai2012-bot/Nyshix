@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.nyshix.systemmanager.compose.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.VerticalFloatingToolbar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * Wide-screen twin of [ExpressiveNavigationBar]: the same floating toolbar and the same
 * sliding pill, stacked vertically so it fits a phone held in landscape.
 */
@Composable
fun ExpressiveNavigationRail(
    items: List<NavItem>,
    selectedIndex: Int,
    onItemSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.padding(start = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        val buttonBounds = remember { mutableStateMapOf<Int, Rect>() }
        val target = buttonBounds[selectedIndex]

        val pillY by animateFloatAsState(
            targetValue = target?.top ?: 0f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioLowBouncy,
                stiffness = Spring.StiffnessLow,
            ),
            label = "railPillY",
        )
        // Every button stretches to the widest label, so the pill keeps one height.
        val pillHeight = target?.height ?: 0f
        val pillWidth = target?.width ?: 0f
        val pillColor = MaterialTheme.colorScheme.primary

        VerticalFloatingToolbar(
            expanded = true,
            colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(
                toolbarContainerColor = MaterialTheme.colorScheme.primaryContainer,
                toolbarContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
        ) {
            CompositionLocalProvider(LocalRippleConfiguration provides null) {
                Box(
                    modifier = Modifier.drawBehind {
                        if (pillWidth > 0f && pillHeight > 0f) {
                            drawRoundRect(
                                color = pillColor,
                                topLeft = Offset(0f, pillY),
                                size = Size(pillWidth, pillHeight),
                                cornerRadius = CornerRadius(pillHeight / 2f),
                            )
                        }
                    },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        items.forEachIndexed { index, item ->
                            val selected = index == selectedIndex

                            ToggleButton(
                                checked = selected,
                                onCheckedChange = { if (!selected) onItemSelected(index) },
                                modifier = Modifier
                                    .width(74.dp)
                                    .height(56.dp)
                                    .semantics {
                                        this.selected = selected
                                        role = Role.Tab
                                    }
                                    .onGloballyPositioned { coords ->
                                        val rect = coords.boundsInParent()
                                        if (buttonBounds[index] != rect) {
                                            buttonBounds[index] = rect
                                        }
                                    },
                                colors = ToggleButtonDefaults.colors(
                                    checkedContainerColor = Color.Transparent,
                                    checkedContentColor = MaterialTheme.colorScheme.onPrimary,
                                    containerColor = Color.Transparent,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                                shapes = androidx.compose.material3.ToggleButtonShapes(
                                    shape = androidx.compose.foundation.shape.CircleShape,
                                    pressedShape = androidx.compose.foundation.shape.CircleShape,
                                    checkedShape = androidx.compose.foundation.shape.CircleShape,
                                ),
                                // The default padding leaves no room for the icon and the
                                // label in a 56dp button, so the label was clipped.
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(1.dp),
                                ) {
                                    Icon(
                                        if (selected) item.selectedIcon else item.icon,
                                        contentDescription = null,
                                        modifier = Modifier.requiredSize(24.dp),
                                    )
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        maxLines = 1,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
