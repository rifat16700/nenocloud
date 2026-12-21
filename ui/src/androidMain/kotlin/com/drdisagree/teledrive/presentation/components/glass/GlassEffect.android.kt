package com.drdisagree.teledrive.presentation.components.glass

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeRenderEffect

// Android 8+ (minSdk 26) uses RenderEffect blur + AGSL on API 33+, GPU RenderEffect on API 31-32,
// and downsampled frost + SheetGlass PixelCopy blur on Android 10-11 (API 29-30) & 26-28.
internal actual val liquidGlassSupported: Boolean = true

internal actual val liveRenderEffectBlurSupported: Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

internal actual fun liquidGlassEffect(spec: GlassEffectSpec): RenderEffect? = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> lensEffect(spec)
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> frostEffectApi31(spec)
    else -> null
}

internal actual fun glassBlurEffect(sigma: Float): RenderEffect? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && sigma > 0.25f) {
        blur(sigma).asComposeRenderEffect()
    } else {
        null
    }

internal actual fun glassHighlightBrush(
    width: Float,
    height: Float,
    cornerRadius: Float,
    color: Color
): Brush? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || width <= 1f || height <= 1f) {
        return null
    }
    val shader = RuntimeShader(HIGHLIGHT_AGSL).apply {
        setFloatUniform("size", width, height)
        setFloatUniform("radius", cornerRadius)
        setFloatUniform("color", color.red * color.alpha, color.green * color.alpha, color.blue * color.alpha, color.alpha)
        setFloatUniform("angle", Math.toRadians(GlassTuning.HIGHLIGHT_ANGLE_DEG).toFloat())
        setFloatUniform("falloff", GlassTuning.HIGHLIGHT_FALLOFF)
    }
    return ShaderBrush(shader)
}

@RequiresApi(Build.VERSION_CODES.S)
private fun frostEffectApi31(spec: GlassEffectSpec): RenderEffect {
    val colorMatrix = ColorMatrix().apply { setSaturation(spec.saturation) }
    val colorFilter = ColorMatrixColorFilter(colorMatrix)
    return if (spec.blurSigma > 0.25f) {
        android.graphics.RenderEffect.createBlurEffect(
            blurRadiusFromSigma(spec.blurSigma),
            blurRadiusFromSigma(spec.blurSigma),
            android.graphics.RenderEffect.createColorFilterEffect(colorFilter),
            Shader.TileMode.CLAMP
        )
    } else {
        android.graphics.RenderEffect.createColorFilterEffect(colorFilter)
    }.asComposeRenderEffect()
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun lensEffect(spec: GlassEffectSpec): RenderEffect {
    val colorMatrix = ColorMatrix().apply { setSaturation(spec.saturation) }
    val colorFilter = ColorMatrixColorFilter(colorMatrix)
    val frost = if (spec.blurSigma > 0.25f) {
        val r = blurRadiusFromSigma(spec.blurSigma)
        android.graphics.RenderEffect.createBlurEffect(
            r,
            r,
            android.graphics.RenderEffect.createColorFilterEffect(colorFilter),
            Shader.TileMode.CLAMP
        )
    } else {
        android.graphics.RenderEffect.createColorFilterEffect(colorFilter)
    }
    if (spec.refractIntensity <= 0.01f || spec.refractionHeight <= 0.5f) {
        return frost.asComposeRenderEffect()
    }
    val shader = RuntimeShader(LIQUID_GLASS_SHADER).apply {
        setFloatUniform("size", spec.halfWidth * 2f, spec.halfHeight * 2f)
        setFloatUniform("radius", spec.cornerRadius)
        setFloatUniform("refractionHeight", spec.refractionHeight)
        setFloatUniform("refractionAmount", -spec.refractionAmount * spec.refractIntensity)
        setFloatUniform("depthEffect", spec.depthEffect)
        setFloatUniform("chromaticAberration", spec.chromaticAberration * spec.refractIntensity)
    }
    return android.graphics.RenderEffect.createChainEffect(
        android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"),
        frost
    ).asComposeRenderEffect()
}

private fun blurRadiusFromSigma(sigma: Float): Float =
    ((sigma - 0.5f) / 0.57735f).coerceAtLeast(0.5f)

@RequiresApi(Build.VERSION_CODES.S)
private fun blur(sigma: Float): android.graphics.RenderEffect {
    val radius = blurRadiusFromSigma(sigma)
    return android.graphics.RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
}
