package com.drdisagree.teledrive.presentation.components.glass

import androidx.compose.ui.unit.dp

internal object GlassTuning {
    val BLUR_RADIUS = 8.dp
    const val SATURATION = 1.5f
    const val REFRACT_INTENSITY = 1.0f
    val REFRACTION_HEIGHT = 24.dp
    val REFRACTION_AMOUNT = 24.dp
    const val HIGHLIGHT_ANGLE_DEG = 45.0
    const val HIGHLIGHT_FALLOFF = 1.0f
    const val NOISE_ALPHA = 10f / 255f // ~4% fine glass grain

    fun downsample(density: Float): Float = (density * DOWNSAMPLE_PER_DENSITY).coerceIn(1f, MAX_DOWNSAMPLE)

    fun downsampleForBlur(density: Float, blurPx: Float): Float {
        if (blurPx <= 1f) return 1f
        val maxScale = (density * 0.9f).coerceIn(1f, 2.2f)
        val fraction = (blurPx / 32f).coerceIn(0f, 1f)
        return 1f + (maxScale - 1f) * fraction
    }

    fun blurSigma(radius: Float): Float = if (radius <= 0.5f) 0f else radius * 0.57735f + 0.5f

    private const val DOWNSAMPLE_PER_DENSITY = 1.4f
    private const val MAX_DOWNSAMPLE = 3.5f
}
