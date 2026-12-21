package com.drdisagree.teledrive.presentation.components.glass

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asComposeShader
import org.jetbrains.skia.ColorFilter
import org.jetbrains.skia.ColorMatrix
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder

private val lensRuntimeEffect: RuntimeEffect? by lazy {
    runCatching { RuntimeEffect.makeForShader(LIQUID_GLASS_SHADER) }.getOrNull()
}

private val highlightRuntimeEffect: RuntimeEffect? by lazy {
    runCatching { RuntimeEffect.makeForShader(HIGHLIGHT_AGSL) }.getOrNull()
}

internal actual val liquidGlassSupported: Boolean = true

internal actual val liveRenderEffectBlurSupported: Boolean = true

internal actual fun liquidGlassEffect(spec: GlassEffectSpec): RenderEffect? {
    val inputFilter = if (spec.blurSigma > 0.25f) blur(spec.blurSigma) else null
    val saturated = ImageFilter.makeColorFilter(
        ColorFilter.makeMatrix(saturationMatrix(spec.saturation)),
        inputFilter,
        null
    )
    if (spec.refractIntensity <= 0.01f || spec.refractionHeight <= 0.5f) {
        return saturated.asComposeRenderEffect()
    }
    val effect = lensRuntimeEffect ?: return saturated.asComposeRenderEffect()
    val builder = RuntimeShaderBuilder(effect).apply {
        uniform("size", spec.halfWidth * 2f, spec.halfHeight * 2f)
        uniform("radius", spec.cornerRadius)
        uniform("refractionHeight", spec.refractionHeight)
        uniform("refractionAmount", -spec.refractionAmount * spec.refractIntensity)
        uniform("depthEffect", spec.depthEffect)
        uniform("chromaticAberration", spec.chromaticAberration * spec.refractIntensity)
    }
    return ImageFilter.makeRuntimeShader(builder, "content", saturated).asComposeRenderEffect()
}

internal actual fun glassBlurEffect(sigma: Float): RenderEffect? =
    if (sigma > 0.25f) blur(sigma).asComposeRenderEffect() else null

internal actual fun glassHighlightBrush(
    width: Float,
    height: Float,
    cornerRadius: Float,
    color: Color
): Brush? {
    val effect = highlightRuntimeEffect ?: return null
    if (width <= 1f || height <= 1f) return null
    val builder = RuntimeShaderBuilder(effect).apply {
        uniform("size", width, height)
        uniform("radius", cornerRadius)
        uniform("color", color.red * color.alpha, color.green * color.alpha, color.blue * color.alpha, color.alpha)
        uniform("angle", Math.toRadians(GlassTuning.HIGHLIGHT_ANGLE_DEG).toFloat())
        uniform("falloff", GlassTuning.HIGHLIGHT_FALLOFF)
    }
    return ShaderBrush(builder.makeShader().asComposeShader())
}

private fun blur(sigma: Float): ImageFilter =
    ImageFilter.makeBlur(sigma, sigma, FilterTileMode.CLAMP, null, null)

private fun saturationMatrix(saturation: Float): ColorMatrix {
    val inverse = 1f - saturation
    val r = 0.213f * inverse
    val g = 0.715f * inverse
    val b = 0.072f * inverse
    return ColorMatrix(
        r + saturation, g, b, 0f, 0f,
        r, g + saturation, b, 0f, 0f,
        r, g, b + saturation, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    )
}
