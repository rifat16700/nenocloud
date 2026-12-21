package com.drdisagree.teledrive.presentation.components.glass

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect

internal expect val liquidGlassSupported: Boolean

internal expect val liveRenderEffectBlurSupported: Boolean

internal expect fun liquidGlassEffect(spec: GlassEffectSpec): RenderEffect?

internal expect fun glassBlurEffect(sigma: Float): RenderEffect?

internal expect fun glassHighlightBrush(
    width: Float,
    height: Float,
    cornerRadius: Float,
    color: Color
): Brush?
