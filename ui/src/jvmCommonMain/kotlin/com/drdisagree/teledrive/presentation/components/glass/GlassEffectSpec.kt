package com.drdisagree.teledrive.presentation.components.glass

internal data class GlassEffectSpec(
    val centerX: Float,
    val centerY: Float,
    val halfWidth: Float,
    val halfHeight: Float,
    val cornerRadius: Float,
    val thickness: Float,
    val tintRed: Float,
    val tintGreen: Float,
    val tintBlue: Float,
    val tintAlpha: Float,
    val blurSigma: Float,
    val saturation: Float,
    val refractIntensity: Float = GlassTuning.REFRACT_INTENSITY,
    val refractionHeight: Float = thickness,
    val refractionAmount: Float = thickness,
    val depthEffect: Float = 1f,
    val chromaticAberration: Float = 1f
)
