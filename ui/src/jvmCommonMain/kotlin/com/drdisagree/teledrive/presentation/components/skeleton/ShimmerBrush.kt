package com.drdisagree.teledrive.presentation.components.skeleton

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.drdisagree.teledrive.presentation.theme.ColorOsStyle
import com.drdisagree.teledrive.presentation.theme.LocalPureBlack

@Composable
fun rememberShimmerBrush(): Brush {
    val amoled = LocalPureBlack.current && ColorOsStyle.isDark()
    val base = if (amoled) Color(0xFF0A0A0E) else MaterialTheme.colorScheme.surfaceContainerHigh
    val highlight = if (amoled) Color(0xFF1A1A22) else MaterialTheme.colorScheme.surfaceContainerHighest
    val transition = rememberInfiniteTransition(label = "shimmer")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(SWEEP_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmerProgress"
    )
    val start = -BAND_PX + progress * (SWEEP_DISTANCE_PX + BAND_PX)
    return Brush.linearGradient(
        colors = listOf(base, highlight, base),
        start = Offset(start, start),
        end = Offset(start + BAND_PX, start + BAND_PX)
    )
}

private const val SWEEP_MS = 1_200
private const val BAND_PX = 400f
private const val SWEEP_DISTANCE_PX = 1_600f
