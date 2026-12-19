@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.nyshix.systemmanager.compose.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

data class NavItem(
    val title: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
)

/**
 * Floating toolbar navigation in the style of Shevery's
 * `ExpressiveFloatingNavigationBar`: one pill slides under the selected tab and its
 * label expands in place.
 *
 * The pill is drawn by the box that holds every button, so its position always comes
 * from the same measured space as the buttons. Drawing it inside one button's canvas
 * made it lag behind, or stay under the first tab.
 */
@Composable
fun ExpressiveNavigationBar(
    items: List<NavItem>,
    selectedIndex: Int,
    onItemSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isKeyboardVisible = WindowInsets.ime.asPaddingValues().calculateBottomPadding() > 0.dp
    AnimatedVisibility(
        visible = !isKeyboardVisible,
        modifier = modifier,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                .padding(bottom = 16.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            val buttonBounds = remember { mutableStateMapOf<Int, Rect>() }
            // Bounds are relative to the button row, which starts at the pill box origin.
            val target = buttonBounds[selectedIndex]

            val pillX by animateFloatAsState(
                targetValue = target?.left ?: 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessLow,
                ),
                label = "pillX",
            )
            val pillWidth by animateFloatAsState(
                targetValue = target?.width ?: 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessLow,
                ),
                label = "pillWidth",
            )
            val pillHeight = target?.height ?: 0f
            val pillColor = MaterialTheme.colorScheme.primary

            HorizontalFloatingToolbar(
                expanded = true,
                // Fixed width: the bar keeps the same size on every tab, only the
                // unselected tabs share the space that the selected label does not use.
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(
                    toolbarContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    toolbarContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            ) {
                CompositionLocalProvider(LocalRippleConfiguration provides null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .drawBehind {
                            if (pillWidth > 0f && pillHeight > 0f) {
                                drawRoundRect(
                                    color = pillColor,
                                    topLeft = Offset(pillX, 0f),
                                    size = Size(pillWidth, pillHeight),
                                    cornerRadius = CornerRadius(pillHeight / 2f),
                                )
                            }
                        },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            items.forEachIndexed { index, item ->
                                val selected = index == selectedIndex

                                ToggleButton(
                                    checked = selected,
                                    onCheckedChange = { if (!selected) onItemSelected(index) },
                                    modifier = Modifier
                                        .then(if (selected) Modifier else Modifier.weight(1f))
                                        .height(56.dp)
                                        .semantics {
                                            this.selected = selected
                                            role = Role.Tab
                                        }
                                        .onGloballyPositioned { coords ->
                                            val rect = coords.boundsInParent()
                                            // Ignore unchanged bounds: every write re-reads
                                            // the pill state and recomposes the toolbar.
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
                                    shapes = ToggleButtonShapes(
                                        shape = CircleShape,
                                        pressedShape = CircleShape,
                                        checkedShape = CircleShape,
                                    ),
                                    // Small horizontal padding keeps all five tabs inside a phone screen,
                                    // so the row never squeezes the icons.
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                    ) {
                                        Icon(
                                            if (selected) item.selectedIcon else item.icon,
                                            contentDescription = item.title,
                                            modifier = Modifier.requiredSize(24.dp),
                                        )
                                        AnimatedVisibility(
                                            visible = selected,
                                            enter = expandHorizontally(
                                                animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                            ),
                                            exit = shrinkHorizontally(
                                                animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                            ),
                                        ) {
                                            Text(
                                                text = item.title,
                                                modifier = Modifier.padding(
                                                    start = ButtonDefaults.IconSpacing,
                                                ),
                                                style = MaterialTheme.typography.titleSmall.copy(
                                                    fontWeight = FontWeight.Bold,
                                                ),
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
    }
}
