package com.drdisagree.teledrive.presentation.components.glass

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.presentation.theme.LocalColorOsMode
import com.drdisagree.teledrive.presentation.theme.LocalFlowCustomization
import com.drdisagree.teledrive.presentation.theme.LocalPureBlack

/**
 * Unified Liquid Glass parameters across navigation bars, tab pills, toolbars,
 * menus, cards, and Live Island surfaces.
 *
 * Uses crisp low-blur saturated lens optics (`8..24dp` blur, `1.5x` saturation,
 * `#66000000` / `#D9F2F2F4` frosted tints, 4% grain, and 45-degree specular rim highlight).
 */
object GlassStyles {

    @Composable
    @ReadOnlyComposable
    private fun intensity(): Float {
        if (!LocalColorOsMode.current) return 0f
        return (LocalFlowCustomization.current.glassIntensityPercent / 100f).coerceIn(0f, 1f)
    }

    @Composable
    @ReadOnlyComposable
    private fun blurFraction(): Float {
        if (!LocalColorOsMode.current) return 0f
        return (LocalFlowCustomization.current.glassBlurPercent / 100f).coerceIn(0f, 1f)
    }

    @Composable
    @ReadOnlyComposable
    fun bar(cornerRadius: Dp?, color: Color): GlassStyle {
        val enabled = LocalColorOsMode.current
        val pureBlack = LocalPureBlack.current
        val dark = isDark()
        val t = intensity()
        val b = blurFraction()

        if (!enabled) {
            val base = if (pureBlack && dark) Color(0xFF000000) else color
            return GlassStyle(
                cornerRadius = cornerRadius,
                tint = base.copy(alpha = 0.94f),
                fallbackTint = base.copy(alpha = 0.96f),
                rimTopWidth = 0.5.dp,
                rimBottomWidth = 0.4.dp,
                rimTopColor = if (dark) Color(0x18FFFFFF) else Color(0x14000000),
                rimBottomColor = if (dark) Color(0x0AFFFFFF) else Color(0x0A000000),
                shadowColor = Color(0x18000000),
                shadowRadius = 4.dp,
                shadowOffsetY = 1.dp,
                blurRadius = 0.dp,
                refractIntensity = 0f,
                highlightColor = Color.Transparent,
                grainEnabled = false
            )
        }

        // At 0% slider -> 0dp blur; default 65% -> ~11.7dp (crisp 8..12dp); 100% -> 20dp
        val blur = if (b <= 0.005f) 0.dp else (b * 20f).dp
        val refract = if (b <= 0.005f) 0.45f + 0.55f * t else (0.55f + 0.60f * t)
        return if (dark) {
            // Night bar glass tint: #66000000 (0.40 alpha at default t=0.75)
            val tintAlpha = (0.64f - 0.32f * t).coerceIn(0.24f, 0.72f)
            val fallbackAlpha = (0.86f - 0.20f * t).coerceIn(0.62f, 0.92f)
            GlassStyle(
                cornerRadius = cornerRadius,
                tint = Color.Black.copy(alpha = tintAlpha),
                fallbackTint = Color(0xFF09090B).copy(alpha = fallbackAlpha),
                rimTopWidth = 1.dp,
                rimBottomWidth = 0.5.dp,
                rimTopColor = Color.White.copy(alpha = 0.42f + 0.24f * t),
                rimBottomColor = Color.White.copy(alpha = 0.16f + 0.10f * t),
                shadowColor = Color(0x36000000),
                shadowRadius = 10.dp,
                shadowOffsetY = 2.dp,
                blurRadius = blur,
                refractIntensity = refract,
                highlightColor = Color.White.copy(alpha = (0.34f + 0.22f * t).coerceIn(0.25f, 0.62f)),
                grainEnabled = true
            )
        } else {
            // Light bar glass tint: #D9F2F2F4 modulated by intensity slider
            val tintAlpha = (0.88f - 0.44f * t).coerceIn(0.32f, 0.90f)
            val fallbackAlpha = (0.94f - 0.18f * t).coerceIn(0.72f, 0.96f)
            GlassStyle(
                cornerRadius = cornerRadius,
                tint = Color(0xFFF2F2F4).copy(alpha = tintAlpha),
                fallbackTint = Color(0xFFF2F2F4).copy(alpha = fallbackAlpha),
                rimTopWidth = 1.dp,
                rimBottomWidth = 0.5.dp,
                rimTopColor = Color.White.copy(alpha = 0.85f),
                rimBottomColor = Color.White.copy(alpha = 0.38f),
                shadowColor = Color(0x1D141C2B),
                shadowRadius = 10.dp,
                shadowOffsetY = 3.dp,
                blurRadius = blur,
                refractIntensity = refract,
                highlightColor = Color.White.copy(alpha = (0.50f + 0.28f * t).coerceIn(0.40f, 0.85f)),
                grainEnabled = true
            )
        }
    }

    @Composable
    @ReadOnlyComposable
    fun indicator(color: Color): GlassStyle {
        val enabled = LocalColorOsMode.current
        val dark = isDark()
        val t = intensity()
        val b = blurFraction()
        if (!enabled) {
            return bar(null, color).copy(
                tint = color.copy(alpha = if (dark) 0.88f else 0.92f),
                fallbackTint = color.copy(alpha = 0.92f),
                shadowColor = Color.Transparent
            )
        }
        // Selected pill: #24FFFFFF (14% white) in dark, #14000000 (8% dark) in light + subtle accent blend
        val selectedPill = if (dark) {
            blendColor(Color.White, color, 0.22f).copy(alpha = (0.28f - 0.14f * t).coerceIn(0.12f, 0.34f))
        } else {
            blendColor(Color.Black, color, 0.28f).copy(alpha = (0.20f - 0.08f * t).coerceIn(0.08f, 0.24f))
        }
        return GlassStyle(
            cornerRadius = null,
            tint = selectedPill,
            fallbackTint = selectedPill.copy(alpha = (selectedPill.alpha + 0.18f).coerceAtMost(0.48f)),
            rimTopWidth = 1.dp,
            rimBottomWidth = 0.5.dp,
            rimTopColor = Color.White.copy(alpha = if (dark) 0.50f else 0.85f),
            rimBottomColor = Color.White.copy(alpha = 0.24f),
            shadowColor = Color.Transparent,
            shadowRadius = 0.dp,
            shadowOffsetY = 0.dp,
            blurRadius = if (b <= 0.005f) 0.dp else (b * 12f).dp,
            refractIntensity = 0.65f + 0.55f * t,
            highlightColor = Color.White.copy(alpha = if (dark) 0.45f else 0.72f),
            grainEnabled = true
        )
    }

    @Composable
    @ReadOnlyComposable
    fun toolbarButton(): GlassStyle {
        val base = bar(null, MaterialTheme.colorScheme.surfaceContainer)
        val b = blurFraction()
        return base.copy(
            blurRadius = if (b <= 0.005f) 0.dp else (b * 18f).dp,
            shadowRadius = if (LocalColorOsMode.current) 6.dp else 0.dp,
            shadowOffsetY = if (LocalColorOsMode.current) 1.dp else 0.dp
        )
    }

    @Composable
    @ReadOnlyComposable
    fun menu(cornerRadius: Dp): GlassStyle {
        val b = blurFraction()
        val dark = isDark()
        return toolbarButton().copy(
            cornerRadius = cornerRadius,
            blurRadius = if (b <= 0.005f) 0.dp else (b * 28f).dp,
            tint = if (dark) Color.Black.copy(alpha = 0.62f) else Color(0xFFD6FFFFFF),
            sheenAlpha = if (dark) 0.10f else 0.28f
        )
    }

    private fun blendColor(a: Color, b: Color, ratio: Float): Color {
        val inv = 1f - ratio
        return Color(
            red = a.red * inv + b.red * ratio,
            green = a.green * inv + b.green * ratio,
            blue = a.blue * inv + b.blue * ratio,
            alpha = a.alpha * inv + b.alpha * ratio
        )
    }

    @Composable
    @ReadOnlyComposable
    private fun isDark(): Boolean = MaterialTheme.colorScheme.surface.luminance() < 0.5f
}
