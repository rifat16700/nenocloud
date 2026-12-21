package com.drdisagree.teledrive.presentation.components.glass

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
data class GlassStyle(
    val cornerRadius: Dp?,
    val tint: Color,
    val fallbackTint: Color = tint.copy(alpha = (tint.alpha + 0.36f).coerceIn(0.68f, 0.94f)),
    val rimTopWidth: Dp = 1.dp,
    val rimBottomWidth: Dp = 0.5.dp,
    val rimTopColor: Color = Color(0x80FFFFFF),
    val rimBottomColor: Color = Color(0x2EFFFFFF),
    val shadowColor: Color = Color(0x30000000),
    val shadowRadius: Dp = 10.dp,
    val shadowOffsetY: Dp = 2.dp,
    val blurRadius: Dp = GlassTuning.BLUR_RADIUS,
    val refractIntensity: Float = GlassTuning.REFRACT_INTENSITY,
    val highlightColor: Color = Color(0x80FFFFFF),
    val grainEnabled: Boolean = true,
    val sheenAlpha: Float = 0.0f
)
