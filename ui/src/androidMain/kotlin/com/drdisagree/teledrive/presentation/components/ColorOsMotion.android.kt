package com.drdisagree.teledrive.presentation.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp

@Composable
actual fun ProvideColorOsStretchOverscroll(
    enabled: Boolean,
    content: @Composable () -> Unit
) {
    if (!enabled) {
        content()
        return
    }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val factory = remember(scope, density) {
        ColorOsStretchOverscrollFactory(scope = scope, density = density)
    }
    CompositionLocalProvider(LocalOverscrollFactory provides factory, content = content)
}

private class ColorOsStretchOverscrollFactory(
    private val scope: CoroutineScope,
    private val density: Float
) : OverscrollFactory {

    override fun createOverscrollEffect(): OverscrollEffect =
        ColorOsStretchOverscrollEffect(scope = scope, density = density)

    override fun equals(other: Any?): Boolean =
        other is ColorOsStretchOverscrollFactory &&
            scope === other.scope &&
            density == other.density

    override fun hashCode(): Int = 31 * scope.hashCode() + density.hashCode()
}

/**
 * ColorOS 17 elastic 120Hz stretch overscroll effect.
 * Updates drag stretch synchronously on the UI frame with zero per-move coroutine allocation,
 * and settles with a critically damped spring tuned for 120Hz OLED displays.
 */
private class ColorOsStretchOverscrollEffect(
    private val scope: CoroutineScope,
    density: Float
) : OverscrollEffect {

    private val maxDragPx = MAX_DRAG_DP * density
    private val resistancePx = RESISTANCE_DP * density
    private val maxTranslatePx = MAX_TRANSLATE_DP * density
    private var stretchX = 0f
    private var stretchY = 0f
    private var settleJob: Job? = null
    private val animX = Animatable(0f)
    private val animY = Animatable(0f)

    private val stretchNode = object : Modifier.Node(), DrawModifierNode {
        override fun ContentDrawScope.draw() {
            val ox = stretchX
            val oy = stretchY
            if (abs(ox) < EPSILON_PX && abs(oy) < EPSILON_PX) {
                drawContent()
                return
            }

            var sx = 1f
            var sy = 1f
            var tx = 0f
            var ty = 0f
            var pivotX = size.width * 0.5f
            var pivotY = size.height * 0.5f

            if (abs(oy) >= EPSILON_PX) {
                val ratio = 1f - exp(-abs(oy) / resistancePx)
                sy = 1f + MAX_STRETCH * ratio
                sx *= 1f - CROSS_COMPRESSION * ratio
                ty = (if (oy > 0f) 1f else -1f) * maxTranslatePx * ratio
                pivotY = if (oy > 0f) 0f else size.height
            }
            if (abs(ox) >= EPSILON_PX) {
                val ratio = 1f - exp(-abs(ox) / resistancePx)
                sx *= 1f + MAX_STRETCH * ratio
                sy *= 1f - CROSS_COMPRESSION * ratio
                tx = (if (ox > 0f) 1f else -1f) * maxTranslatePx * ratio
                pivotX = if (ox > 0f) 0f else size.width
            }

            translate(left = tx, top = ty) {
                scale(scaleX = sx, scaleY = sy, pivot = Offset(pivotX, pivotY)) {
                    this@draw.drawContent()
                }
            }
        }
    }

    override val node: DelegatableNode get() = stretchNode

    override val isInProgress: Boolean
        get() = abs(stretchX) >= EPSILON_PX ||
            abs(stretchY) >= EPSILON_PX ||
            settleJob?.isActive == true

    override fun applyToScroll(
        delta: Offset,
        source: NestedScrollSource,
        performScroll: (Offset) -> Offset
    ): Offset {
        if (source == NestedScrollSource.UserInput) {
            settleJob?.cancel()
            settleJob = null
        }

        val pullBackX = consumePullBackX(delta.x)
        val pullBackY = consumePullBackY(delta.y)
        val pullBack = Offset(pullBackX, pullBackY)

        val remainingForContent = delta - pullBack
        val consumedByContent = performScroll(remainingForContent)
        val unconsumed = remainingForContent - consumedByContent

        if (source == NestedScrollSource.UserInput &&
            (abs(unconsumed.x) > 0.01f || abs(unconsumed.y) > 0.01f)
        ) {
            if (abs(unconsumed.x) > 0.01f) {
                stretchX = (stretchX + unconsumed.x * DRAG_GAIN).coerceIn(-maxDragPx, maxDragPx)
            }
            if (abs(unconsumed.y) > 0.01f) {
                stretchY = (stretchY + unconsumed.y * DRAG_GAIN).coerceIn(-maxDragPx, maxDragPx)
            }
            stretchNode.invalidateDraw()
            return pullBack + consumedByContent + unconsumed
        }

        if (pullBack != Offset.Zero) {
            stretchNode.invalidateDraw()
        }
        return pullBack + consumedByContent
    }

    override suspend fun applyToFling(
        velocity: Velocity,
        performFling: suspend (Velocity) -> Velocity
    ) {
        if (abs(stretchX) >= EPSILON_PX || abs(stretchY) >= EPSILON_PX) {
            launchSettle(velocityX = 0f, velocityY = 0f)
            return
        }
        val consumed = performFling(velocity)
        val remaining = velocity - consumed
        val vx = if (abs(remaining.x) > FLING_MIN_VELOCITY) {
            (remaining.x * FLING_IMPULSE_SCALE).coerceIn(-MAX_IMPULSE_VEL, MAX_IMPULSE_VEL)
        } else 0f
        val vy = if (abs(remaining.y) > FLING_MIN_VELOCITY) {
            (remaining.y * FLING_IMPULSE_SCALE).coerceIn(-MAX_IMPULSE_VEL, MAX_IMPULSE_VEL)
        } else 0f
        if (abs(vx) >= 1f || abs(vy) >= 1f) {
            launchSettle(velocityX = vx, velocityY = vy)
        }
    }

    private fun consumePullBackX(delta: Float): Float {
        val current = stretchX
        if (abs(current) < EPSILON_PX) return 0f
        val pullingBack = (current > 0f && delta < 0f) || (current < 0f && delta > 0f)
        if (!pullingBack) return 0f

        val next = current + delta * DRAG_GAIN
        val clamped = if (current > 0f) next.coerceAtLeast(0f) else next.coerceAtMost(0f)
        stretchX = clamped
        return (clamped - current) / DRAG_GAIN
    }

    private fun consumePullBackY(delta: Float): Float {
        val current = stretchY
        if (abs(current) < EPSILON_PX) return 0f
        val pullingBack = (current > 0f && delta < 0f) || (current < 0f && delta > 0f)
        if (!pullingBack) return 0f

        val next = current + delta * DRAG_GAIN
        val clamped = if (current > 0f) next.coerceAtLeast(0f) else next.coerceAtMost(0f)
        stretchY = clamped
        return (clamped - current) / DRAG_GAIN
    }

    private fun launchSettle(velocityX: Float, velocityY: Float) {
        settleJob?.cancel()
        settleJob = scope.launch {
            val fastSpring = spring<Float>(dampingRatio = 0.68f, stiffness = 980f)
            coroutineScope {
                if (abs(stretchX) >= EPSILON_PX || abs(velocityX) >= 1f) {
                    launch {
                        animX.snapTo(stretchX)
                        animX.animateTo(
                            targetValue = 0f,
                            animationSpec = fastSpring,
                            initialVelocity = velocityX
                        ) {
                            stretchX = value
                            stretchNode.invalidateDraw()
                        }
                        stretchX = 0f
                        stretchNode.invalidateDraw()
                    }
                }
                if (abs(stretchY) >= EPSILON_PX || abs(velocityY) >= 1f) {
                    launch {
                        animY.snapTo(stretchY)
                        animY.animateTo(
                            targetValue = 0f,
                            animationSpec = fastSpring,
                            initialVelocity = velocityY
                        ) {
                            stretchY = value
                            stretchNode.invalidateDraw()
                        }
                        stretchY = 0f
                        stretchNode.invalidateDraw()
                    }
                }
            }
        }
    }

    private companion object {
        const val EPSILON_PX = 0.5f
        const val MAX_DRAG_DP = 170f
        const val RESISTANCE_DP = 88f
        const val MAX_TRANSLATE_DP = 15f
        const val DRAG_GAIN = 1.0f
        const val MAX_STRETCH = 0.082f
        const val CROSS_COMPRESSION = 0.015f
        const val FLING_MIN_VELOCITY = 95f
        const val FLING_IMPULSE_SCALE = 0.42f
        const val MAX_IMPULSE_VEL = 1800f
    }
}
