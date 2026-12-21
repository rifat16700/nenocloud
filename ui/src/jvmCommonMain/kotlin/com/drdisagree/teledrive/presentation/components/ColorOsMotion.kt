package com.drdisagree.teledrive.presentation.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.presentation.theme.LocalColorOsMode
import com.drdisagree.teledrive.presentation.theme.LocalStretchEffect
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.tanh

/** Fluid 120Hz easing & interactive rubber-stretch physics helpers. */
object ColorOsMotion {
    val FluidDecelerate = CubicBezierEasing(0.18f, 0.92f, 0.24f, 1.0f)
    val FluidAccelerate = CubicBezierEasing(0.35f, 0f, 0.85f, 0.18f)

    fun <T> fluidSpring(
        dampingRatio: Float = 0.72f,
        stiffness: Float = 400f
    ) = spring<T>(dampingRatio = dampingRatio, stiffness = stiffness)
}

/**
 * Interactive rubber-band element physics inspired by Fluid Motion & Stretch:
 * - Soft press squish on finger down
 * - Finger-following micro-pull & directional stretch as you nudge the element
 * - Bouncy 120Hz spring wobble rebound on release
 * - Never consumes pointer events so clicks, switches, and scrollables remain instant.
 */
fun Modifier.colorOsSpringPress(
    pressedScale: Float = 0.968f,
    enabled: Boolean = true,
    pullStrength: Float = 1f
): Modifier = composed {
    val stretchEnabled = enabled && LocalStretchEffect.current
    val flowEnabled = enabled && LocalColorOsMode.current
    if (!stretchEnabled && !flowEnabled) return@composed this

    val scope = rememberCoroutineScope()
    val maxPullPx = with(LocalDensity.current) { (11.dp * pullStrength).toPx() }
    var pressed by remember { mutableStateOf(false) }
    var dragRatioX by remember { mutableFloatStateOf(0f) }
    var dragRatioY by remember { mutableFloatStateOf(0f) }

    val tx = remember { Animatable(0f) }
    val ty = remember { Animatable(0f) }

    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = 0.48f,
            stiffness = 460f
        ),
        label = "fluidPressScale"
    )

    val stretchX by animateFloatAsState(
        targetValue = 1f + abs(dragRatioX) * 0.055f - abs(dragRatioY) * 0.022f,
        animationSpec = spring(dampingRatio = 0.44f, stiffness = 420f),
        label = "fluidStretchX"
    )
    val stretchY by animateFloatAsState(
        targetValue = 1f + abs(dragRatioY) * 0.055f - abs(dragRatioX) * 0.022f,
        animationSpec = spring(dampingRatio = 0.44f, stiffness = 420f),
        label = "fluidStretchY"
    )

    this
        .pointerInput(enabled, stretchEnabled, maxPullPx) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                pressed = true
                val startPos = down.position

                while (true) {
                    val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                    val active = event.changes.firstOrNull { it.id == down.id }
                    if (active == null || !active.pressed) break
                    if (stretchEnabled) {
                        val dx = active.position.x - startPos.x
                        val dy = active.position.y - startPos.y
                        val targetX = maxPullPx * tanh(dx / (maxPullPx * 2.8f))
                        val targetY = (maxPullPx * 0.72f) * tanh(dy / (maxPullPx * 3.2f))
                        dragRatioX = (targetX / maxPullPx).coerceIn(-1f, 1f)
                        dragRatioY = (targetY / maxPullPx).coerceIn(-1f, 1f)
                        scope.launch {
                            tx.snapTo(targetX)
                            ty.snapTo(targetY)
                        }
                    }
                }

                pressed = false
                dragRatioX = 0f
                dragRatioY = 0f
                val reboundSpec = spring<Float>(dampingRatio = 0.42f, stiffness = 420f)
                scope.launch {
                    launch { tx.animateTo(0f, reboundSpec) }
                    launch { ty.animateTo(0f, reboundSpec) }
                }
            }
        }
        .graphicsLayer {
            val finalScaleX = scale * (if (stretchEnabled) stretchX else 1f)
            val finalScaleY = scale * (if (stretchEnabled) stretchY else 1f)
            if (finalScaleX != 1f) scaleX = finalScaleX
            if (finalScaleY != 1f) scaleY = finalScaleY
            if (tx.value != 0f) translationX = tx.value
            if (ty.value != 0f) translationY = ty.value
        }
}

@Composable
fun SelectionCheckBadge(
    visible: Boolean,
    contentDescription: String,
    size: Dp = 20.dp,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = scaleIn(spring(dampingRatio = 0.56f, stiffness = Spring.StiffnessMedium)) + fadeIn(),
        exit = scaleOut() + fadeOut(),
        modifier = modifier
    ) {
        Icon(
            imageVector = Icons.Filled.CheckCircle,
            contentDescription = contentDescription,
            modifier = Modifier.size(size),
            tint = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
expect fun ProvideColorOsStretchOverscroll(
    enabled: Boolean,
    content: @Composable () -> Unit
)
