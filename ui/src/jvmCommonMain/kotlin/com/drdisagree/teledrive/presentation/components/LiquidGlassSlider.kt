package com.drdisagree.teledrive.presentation.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.presentation.theme.ColorOsStyle
import kotlin.math.roundToInt

/**
 * ColorOS-style glowing line slider: a slim translucent track, a gradient
 * "shooting star" fill and a luminous comet head instead of a chunky thumb.
 */
@Composable
fun LiquidGlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    activeColor: Color = MaterialTheme.colorScheme.primary
) {
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-5f)
    val rawFraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    var isDragging by remember { mutableStateOf(false) }

    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnFinished by rememberUpdatedState(onValueChangeFinished)
    val latestRange by rememberUpdatedState(valueRange)
    val latestSteps by rememberUpdatedState(steps)

    val animatedFraction by animateFloatAsState(
        targetValue = rawFraction,
        animationSpec = if (isDragging) {
            spring(stiffness = Spring.StiffnessHigh, dampingRatio = Spring.DampingRatioNoBouncy)
        } else {
            spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.85f)
        },
        label = "glassSliderFrac"
    )
    val trackHeight by animateDpAsState(
        targetValue = if (isDragging) 4.dp else 3.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 460f),
        label = "glassTrackH"
    )

    val dark = ColorOsStyle.isDark()
    val trackBg = if (dark) Color.White.copy(alpha = 0.18f) else Color.Black.copy(alpha = 0.12f)
    val headColor = lerp(activeColor, Color.White, 0.72f)

    fun dispatchX(xPx: Float, widthPx: Float) {
        val f = (xPx / widthPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val snappedF = if (latestSteps > 0) {
            val intervals = (latestSteps + 1).toFloat()
            (f * intervals).roundToInt() / intervals
        } else {
            f
        }
        val mapped = latestRange.start + snappedF * (latestRange.endInclusive - latestRange.start)
        latestOnChange(mapped.coerceIn(latestRange.start, latestRange.endInclusive))
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .alpha(if (enabled) 1f else 0.42f)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(value, valueRange, steps)
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val widthPx = with(LocalDensity.current) { maxWidth.toPx() }

        Box(
            modifier = Modifier
                .matchParentSize()
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { offset ->
                        dispatchX(offset.x, widthPx)
                        latestOnFinished?.invoke()
                    }
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            dispatchX(offset.x, widthPx)
                        },
                        onDragEnd = {
                            isDragging = false
                            latestOnFinished?.invoke()
                        },
                        onDragCancel = {
                            isDragging = false
                            latestOnFinished?.invoke()
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            dispatchX(change.position.x, widthPx)
                        }
                    )
                }
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp)
            ) {
                val h = trackHeight.toPx()
                val cy = size.height / 2f
                val top = cy - h / 2f
                val corner = CornerRadius(h / 2f, h / 2f)

                drawRoundRect(
                    color = trackBg,
                    topLeft = Offset(0f, top),
                    size = Size(size.width, h),
                    cornerRadius = corner
                )

                val fillW = (size.width * animatedFraction).coerceIn(0f, size.width)
                if (fillW > 0.5f) {
                    drawComet(
                        startX = 0f,
                        endX = fillW,
                        centerY = cy,
                        thickness = h,
                        color = activeColor,
                        headColor = headColor,
                        glowStrength = if (isDragging) 0.60f else 0.38f
                    )
                }
            }
        }
    }
}

/**
 * ColorOS-style glowing progress line (determinate or indeterminate).
 * Matches [LiquidGlassSlider] everywhere across TeleDrive and G-photos.
 */
@Composable
fun LiquidGlassProgressBar(
    progress: (() -> Float)? = null,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = Color.Unspecified,
    height: Dp = 3.dp
) {
    val dark = ColorOsStyle.isDark()
    val resolvedTrack = if (trackColor != Color.Unspecified) {
        trackColor
    } else if (dark) {
        Color.White.copy(alpha = 0.16f)
    } else {
        Color.Black.copy(alpha = 0.11f)
    }
    val headColor = lerp(color, Color.White, 0.72f)
    val targetFraction = progress?.invoke()?.coerceIn(0f, 1f) ?: 0f
    val animatedProgress by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.9f),
        label = "glassProg"
    )
    val indeterminateShift = if (progress == null) {
        val transition = rememberInfiniteTransition(label = "glassIndet")
        val p by transition.animateFloat(
            initialValue = -0.35f,
            targetValue = 1.05f,
            animationSpec = infiniteRepeatable(tween(1150, easing = LinearEasing), RepeatMode.Restart),
            label = "glassIndetShift"
        )
        p
    } else {
        0f
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height + 8.dp)
    ) {
        val h = height.toPx()
        val cy = size.height / 2f
        val top = cy - h / 2f
        val corner = CornerRadius(h / 2f, h / 2f)

        drawRoundRect(
            color = resolvedTrack,
            topLeft = Offset(0f, top),
            size = Size(size.width, h),
            cornerRadius = corner
        )

        if (progress != null) {
            if (animatedProgress > 0.005f) {
                val fillW = (size.width * animatedProgress).coerceIn(0f, size.width)
                drawComet(
                    startX = 0f,
                    endX = fillW,
                    centerY = cy,
                    thickness = h,
                    color = color,
                    headColor = headColor,
                    glowStrength = 0.35f
                )
            }
        } else {
            val segW = (size.width * 0.38f).coerceAtLeast(h * 2f)
            val startX = (indeterminateShift * size.width).coerceIn(0f, (size.width - h).coerceAtLeast(0f))
            val endX = ((indeterminateShift + 0.38f) * size.width).coerceIn(0f, size.width)
            val drawW = (endX - startX).coerceAtMost(segW)
            if (drawW > 1f) {
                drawComet(
                    startX = startX,
                    endX = startX + drawW,
                    centerY = cy,
                    thickness = h,
                    color = color,
                    headColor = headColor,
                    glowStrength = 0.35f
                )
            }
        }
    }
}

/**
 * Slim gradient fill with a soft glow halo and a bright comet head.
 * Shared drawing primitive so sliders and progress bars always match.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawComet(
    startX: Float,
    endX: Float,
    centerY: Float,
    thickness: Float,
    color: Color,
    headColor: Color,
    glowStrength: Float
) {
    val length = (endX - startX).coerceAtLeast(0.5f)
    val glowRadius = thickness * 4.2f

    // Wide soft halo hugging the whole trail, strongest near the head.
    drawRoundRect(
        brush = Brush.horizontalGradient(
            0f to Color.Transparent,
            0.55f to color.copy(alpha = glowStrength * 0.22f),
            1f to color.copy(alpha = glowStrength * 0.55f),
            startX = startX,
            endX = endX
        ),
        topLeft = Offset(startX, centerY - thickness * 1.5f),
        size = Size(length, thickness * 3f),
        cornerRadius = CornerRadius(thickness * 1.5f, thickness * 1.5f)
    )

    // Comet head glow: radial bloom that fades to nothing.
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                headColor.copy(alpha = (glowStrength + 0.30f).coerceAtMost(0.9f)),
                color.copy(alpha = glowStrength * 0.45f),
                Color.Transparent
            ),
            center = Offset(endX, centerY),
            radius = glowRadius
        ),
        radius = glowRadius,
        center = Offset(endX, centerY)
    )

    // Gradient trail: dim tail -> saturated body -> bright head.
    drawRoundRect(
        brush = Brush.horizontalGradient(
            0f to color.copy(alpha = 0.45f),
            0.55f to color,
            1f to headColor,
            startX = startX,
            endX = endX
        ),
        topLeft = Offset(startX, centerY - thickness / 2f),
        size = Size(length, thickness),
        cornerRadius = CornerRadius(thickness / 2f, thickness / 2f)
    )

    // White-hot core at the head.
    drawCircle(
        color = Color.White.copy(alpha = 0.9f),
        radius = (thickness * 0.62f).coerceAtLeast(1f),
        center = Offset(endX, centerY)
    )
}
