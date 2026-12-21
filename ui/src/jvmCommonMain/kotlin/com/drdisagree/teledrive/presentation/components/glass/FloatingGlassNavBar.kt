package com.drdisagree.teledrive.presentation.components.glass

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drdisagree.teledrive.presentation.components.colorOsSpringPress
import com.drdisagree.teledrive.presentation.theme.ColorOsStyle
import com.drdisagree.teledrive.presentation.theme.LocalColorOsMode
import kotlin.math.abs

@Immutable
data class FloatingNavItem(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private data class NavSlotRect(val left: Dp, val width: Dp)

/**
 * Floating pill navigation bar shared across TeleDrive and Lumen.
 * Features equal-width slots (zero label truncation), uniform Liquid Glass refraction,
 * and a spring-physics sliding glass lens capsule on every tab switch.
 */
@Composable
fun FloatingGlassNavBar(
    items: List<FloatingNavItem>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    backdrop: GlassBackdrop? = null,
    modifier: Modifier = Modifier,
    tabAccentColors: List<Color> = emptyList()
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val liquidGlass = LocalColorOsMode.current
    val slotRects = remember(items.size) { mutableStateMapOf<Int, NavSlotRect>() }

    val barHeight = 62.dp
    val barPadding = 6.dp
    val pillHeight = 50.dp
    val pillSpec = spring<Dp>(dampingRatio = 0.68f, stiffness = 460f)

    var trackWidthPx by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var dragCenterPx by remember { mutableFloatStateOf(0f) }

    val selectedSlot = slotRects[selectedIndex]
    val dragLeftDp = if (isDragging && selectedSlot != null && trackWidthPx > 0f) {
        val halfW = selectedSlot.width / 2f
        val maxLeft = (with(density) { trackWidthPx.toDp() } - selectedSlot.width).coerceAtLeast(0.dp)
        (with(density) { dragCenterPx.toDp() } - halfW).coerceIn(0.dp, maxLeft)
    } else {
        null
    }
    val pillX by animateDpAsState(
        targetValue = dragLeftDp ?: selectedSlot?.left ?: 0.dp,
        animationSpec = if (isDragging) snap() else pillSpec,
        label = "pillX"
    )
    val pillWidth by animateDpAsState(
        targetValue = selectedSlot?.width ?: 0.dp,
        animationSpec = pillSpec,
        label = "pillWidth"
    )
    val travelDelta = if (selectedSlot != null) abs(pillX.value - selectedSlot.left.value) else 0f

    val glowColor = tabAccentColors.getOrElse(selectedIndex) { MaterialTheme.colorScheme.primary }
    val animatedGlow by animateColorAsState(glowColor, label = "navGlow")

    val glassModifier = modifier
        .windowInsetsPadding(WindowInsets.navigationBars)
        .padding(horizontal = 16.dp, vertical = 10.dp)
        .fillMaxWidth()
        .colorOsSpringPress(0.985f, pullStrength = 1.1f)
        .height(barHeight)
        .let { m ->
            if (backdrop != null && liquidGlass) {
                m.liquidGlass(backdrop, GlassStyles.bar(null, MaterialTheme.colorScheme.surfaceContainer))
            } else {
                m
            }
        }
        .drawBehind {
            if (liquidGlass && selectedSlot != null) {
                val cx = with(density) { (pillX + pillWidth / 2 + barPadding).toPx() }
                val cy = size.height * 0.5f
                val r = size.height * 0.85f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            animatedGlow.copy(alpha = 0.24f),
                            animatedGlow.copy(alpha = 0.08f),
                            Color.Transparent
                        ),
                        center = Offset(cx, cy),
                        radius = r
                    ),
                    radius = r,
                    center = Offset(cx, cy)
                )
            }
        }

    GlassBarContainer(backdrop = backdrop, modifier = glassModifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = barPadding)
                .onSizeChanged { trackWidthPx = it.width.toFloat() }
                .glideTabSelection(
                    itemCount = items.size,
                    trackWidthPx = trackWidthPx,
                    selectedIndex = selectedIndex,
                    onSelectIndex = { idx ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelectIndex(idx)
                    },
                    onDragState = { dragging, cx ->
                        isDragging = dragging
                        dragCenterPx = cx
                    }
                ),
            contentAlignment = Alignment.CenterStart
        ) {
            if (selectedSlot != null && pillWidth > 0.dp) {
                val travelProgress = (travelDelta / 48f).coerceIn(0f, 1f)
                val lensScale by animateFloatAsState(
                    targetValue = when {
                        isDragging -> 1.18f
                        travelDelta > 2f -> 1.08f
                        else -> 1f
                    },
                    animationSpec = spring(dampingRatio = 0.58f, stiffness = 500f),
                    label = "lensScale"
                )
                val indicatorTint = if (liquidGlass) {
                    MaterialTheme.colorScheme.primary.copy(
                        alpha = if (isDragging) 0.22f else if (ColorOsStyle.isDark()) 0.24f else 0.16f
                    )
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                }
                val lensStretch = if (isDragging) 4.dp else (travelDelta * 0.42f).dp
                val dragOffsetShift = if (isDragging) 2.dp else (travelProgress * 3f).dp
                Box(
                    modifier = Modifier
                        .offset(x = pillX - dragOffsetShift)
                        .width(pillWidth + lensStretch)
                        .height(pillHeight)
                        .graphicsLayer {
                            scaleX = lensScale
                            scaleY = lensScale
                        }
                        .clip(CircleShape)
                        .then(
                            if (backdrop != null && liquidGlass) {
                                Modifier.liquidGlass(backdrop, GlassStyles.indicator(indicatorTint))
                            } else {
                                Modifier.background(indicatorTint, CircleShape)
                            }
                        )
                        .then(
                            if (isDragging) {
                                Modifier.border(
                                    BorderStroke(1.2.dp, Color.White.copy(alpha = 0.58f)),
                                    CircleShape
                                )
                            } else {
                                Modifier
                            }
                        )
                )
            }

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEachIndexed { index, item ->
                    val selected = index == selectedIndex
                    val contentColor by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        label = "navTint_$index"
                    )
                    val iconScale by animateFloatAsState(
                        targetValue = if (selected) 1.12f else 0.96f,
                        animationSpec = spring(dampingRatio = 0.56f, stiffness = 500f),
                        label = "navIconScale_$index"
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .height(pillHeight)
                            .clip(CircleShape)
                            .onGloballyPositioned { coords ->
                                val left = with(density) { coords.positionInParent().x.toDp() }
                                val width = with(density) { coords.size.width.toDp() }
                                if (slotRects[index]?.left != left || slotRects[index]?.width != width) {
                                    slotRects[index] = NavSlotRect(left, width)
                                }
                            }
                            .colorOsSpringPress(0.92f, pullStrength = 1.4f)
                            .selectable(
                                selected = selected,
                                role = Role.Tab,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectIndex(index)
                            }
                            .padding(horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        CompositionLocalProvider(LocalContentColor provides contentColor) {
                            Icon(
                                imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                contentDescription = item.label,
                                modifier = Modifier
                                    .size(21.dp)
                                    .graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                    }
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = item.label,
                                fontSize = 11.sp,
                                lineHeight = 13.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Clip
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Reusable Liquid Glass segmented pill bar with the same sliding lens animation
 * used across Gallery filter pills, Top workspace switcher, and secondary tabs.
 */
@Composable
fun SlidingGlassSegmentBar(
    labels: List<String>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
    backdrop: GlassBackdrop? = LocalGlassBackdrop.current
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val liquidGlass = LocalColorOsMode.current
    val slotRects = remember(labels.size) { mutableStateMapOf<Int, NavSlotRect>() }
    val pillSpec = spring<Dp>(dampingRatio = 0.68f, stiffness = 480f)
    val selectedSlot = slotRects[selectedIndex]
    val pillX by animateDpAsState(targetValue = selectedSlot?.left ?: 0.dp, animationSpec = pillSpec, label = "segX")
    val pillWidth by animateDpAsState(targetValue = selectedSlot?.width ?: 0.dp, animationSpec = pillSpec, label = "segW")
    val travelDelta = if (selectedSlot != null) abs(pillX.value - selectedSlot.left.value) else 0f

    val containerColor = ColorOsStyle.cardContainerColor(MaterialTheme.colorScheme.surfaceContainer)
    val barModifier = modifier
        .colorOsSpringPress(0.985f)
        .clip(CircleShape)
        .let { m ->
            if (backdrop != null && liquidGlass) {
                m.liquidGlass(backdrop, GlassStyles.bar(null, MaterialTheme.colorScheme.surfaceContainer))
            } else {
                m
            }
        }

    Surface(
        modifier = barModifier,
        shape = CircleShape,
        color = if (backdrop != null && liquidGlass) Color.Transparent else containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = ColorOsStyle.glassBorder(emphasized = liquidGlass)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (selectedSlot != null && pillWidth > 0.dp) {
                val lensScale by animateFloatAsState(
                    targetValue = if (travelDelta > 2f) 1.06f else 1f,
                    animationSpec = spring(dampingRatio = 0.62f, stiffness = 520f),
                    label = "segScale"
                )
                val indicatorTint = MaterialTheme.colorScheme.primaryContainer.copy(
                    alpha = if (liquidGlass) 0.72f else 0.95f
                )
                Box(
                    modifier = Modifier
                        .offset(x = pillX)
                        .width(pillWidth + (travelDelta * 0.35f).dp)
                        .height(36.dp)
                        .graphicsLayer {
                            scaleX = lensScale
                            scaleY = lensScale
                        }
                        .clip(CircleShape)
                        .then(
                            if (backdrop != null && liquidGlass) {
                                Modifier.liquidGlass(backdrop, GlassStyles.indicator(indicatorTint))
                            } else {
                                Modifier.background(indicatorTint, CircleShape)
                            }
                        )
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                labels.forEachIndexed { index, label ->
                    val selected = index == selectedIndex
                    val textColor by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        label = "segText_$index"
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .clip(CircleShape)
                            .onGloballyPositioned { coords ->
                                val left = with(density) { coords.positionInParent().x.toDp() }
                                val width = with(density) { coords.size.width.toDp() }
                                if (slotRects[index]?.left != left || slotRects[index]?.width != width) {
                                    slotRects[index] = NavSlotRect(left, width)
                                }
                            }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Tab
                            ) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectIndex(index)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = textColor,
                            style = if (labels.size >= 5) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Modifier.glideTabSelection(
    itemCount: Int,
    trackWidthPx: Float,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    onDragState: (Boolean, Float) -> Unit
): Modifier {
    val currentCount by rememberUpdatedState(itemCount)
    val currentWidth by rememberUpdatedState(trackWidthPx)
    val currentSelected by rememberUpdatedState(selectedIndex)
    val currentOnSelect by rememberUpdatedState(onSelectIndex)
    val currentOnDragState by rememberUpdatedState(onDragState)

    return pointerInput(itemCount) {
        var lastHovered = -1
        fun indexFor(x: Float): Int {
            val w = currentWidth.coerceAtLeast(1f)
            val count = currentCount.coerceAtLeast(1)
            return ((x.coerceIn(0f, w - 0.01f) / w) * count).toInt().coerceIn(0, count - 1)
        }
        detectHorizontalDragGestures(
            onDragStart = { startOffset ->
                val x = startOffset.x.coerceIn(0f, currentWidth.coerceAtLeast(1f))
                currentOnDragState(true, x)
                val idx = indexFor(x)
                lastHovered = idx
                if (idx != currentSelected) {
                    currentOnSelect(idx)
                }
            },
            onHorizontalDrag = { change, _ ->
                change.consume()
                val x = change.position.x.coerceIn(0f, currentWidth.coerceAtLeast(1f))
                currentOnDragState(true, x)
                val idx = indexFor(x)
                if (idx != lastHovered) {
                    lastHovered = idx
                    if (idx != currentSelected) {
                        currentOnSelect(idx)
                    }
                }
            },
            onDragEnd = {
                lastHovered = -1
                currentOnDragState(false, 0f)
            },
            onDragCancel = {
                lastHovered = -1
                currentOnDragState(false, 0f)
            }
        )
    }
}

@Composable
private fun GlassBarContainer(
    backdrop: GlassBackdrop?,
    modifier: Modifier,
    content: @Composable () -> Unit
) {
    val liquidGlass = LocalColorOsMode.current
    if (backdrop == null || !liquidGlass) {
        Surface(
            modifier = modifier,
            shape = CircleShape,
            color = ColorOsStyle.cardContainerColor(MaterialTheme.colorScheme.surfaceContainer),
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = ColorOsStyle.glassBorder(emphasized = liquidGlass),
            shadowElevation = if (liquidGlass) 8.dp else 4.dp,
            content = content
        )
        return
    }
    Box(modifier = modifier) { content() }
}
