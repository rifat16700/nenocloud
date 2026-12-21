package com.drdisagree.teledrive.presentation.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.model.ThemeColor

@Immutable
data class FlowCustomization(
    val livingFlow: Boolean = true,
    val stretchEffect: Boolean = true,
    val overscrollStretch: Boolean = true,
    val pureBlack: Boolean = false,
    val liquidGlass: Boolean = true,
    val themeColor: ThemeColor? = ThemeColor.AUTO,
    val customAppName: String = "",
    val customAppIconUri: String = "",
    val workspaceBarWidthPercent: Int = 52,
    val workspaceBarHeightDp: Int = 40,
    val glassIntensityPercent: Int = 75,
    val glassBlurPercent: Int = 65,
    val uiScalePercent: Int = 100
) {
    fun resolvedAppName(defaultName: String = "The Cloud"): String =
        customAppName.trim().ifEmpty { defaultName }
}

val LocalColorOsMode = compositionLocalOf { true }
val LocalStretchEffect = compositionLocalOf { true }
val LocalOverscrollStretch = compositionLocalOf { true }
val LocalPureBlack = compositionLocalOf { false }
val LocalFlowCustomization = compositionLocalOf { FlowCustomization() }

/**
 * Uniform Liquid Glass-inspired frosted card/sheet tokens across TeleDrive and G-photos.
 * Every surface reads the same [liquidGlass], [glassIntensityPercent], and [glassBlurPercent] sliders.
 */
object ColorOsStyle {

    @Composable
    @ReadOnlyComposable
    fun isDark(): Boolean = MaterialTheme.colorScheme.surface.luminance() < 0.5f

    @Composable
    @ReadOnlyComposable
    fun glassIntensity(): Float {
        if (!LocalColorOsMode.current) return 0f
        return (LocalFlowCustomization.current.glassIntensityPercent / 100f).coerceIn(0f, 1f)
    }

    @Composable
    @ReadOnlyComposable
    fun glassBlurFraction(): Float {
        if (!LocalColorOsMode.current) return 0f
        return (LocalFlowCustomization.current.glassBlurPercent / 100f).coerceIn(0f, 1f)
    }

    @Composable
    @ReadOnlyComposable
    fun glassBlurDp(): Dp = (24f * glassBlurFraction()).dp

    @Composable
    @ReadOnlyComposable
    fun cardContainerColor(defaultColor: Color = MaterialTheme.colorScheme.surfaceContainer): Color {
        val pureBlack = LocalPureBlack.current
        val dark = isDark()
        if (!LocalColorOsMode.current) {
            return if (pureBlack && dark) Color(0xFF0A0B0F) else defaultColor
        }
        val t = glassIntensity()
        return when {
            pureBlack && dark -> Color(0xFF0A0A0D).copy(alpha = (0.94f - 0.52f * t).coerceIn(0.38f, 0.96f))
            dark -> blendColor(Color(0xFF141519), defaultColor, 0.25f)
                .copy(alpha = (0.90f - 0.48f * t).coerceIn(0.38f, 0.94f))
            else -> Color(0xFFF6F7FA).copy(alpha = (0.94f - 0.36f * t).coerceIn(0.56f, 0.96f))
        }
    }

    @Composable
    @ReadOnlyComposable
    fun subtleCardColor(defaultColor: Color = MaterialTheme.colorScheme.surfaceContainerLow): Color {
        val pureBlack = LocalPureBlack.current
        val dark = isDark()
        if (!LocalColorOsMode.current) {
            return if (pureBlack && dark) Color(0xFF06070A) else defaultColor
        }
        val t = glassIntensity()
        val base = if (pureBlack && dark) Color(0xFF07080B) else if (dark) Color(0xFF101115) else Color(0xFFF2F2F4)
        val alpha = if (dark) (0.88f - 0.44f * t) else (0.92f - 0.36f * t)
        return base.copy(alpha = alpha.coerceIn(0.36f, 0.95f))
    }

    @Composable
    @ReadOnlyComposable
    fun sheetContainerColor(defaultColor: Color = MaterialTheme.colorScheme.surfaceContainerLow): Color {
        val pureBlack = LocalPureBlack.current
        val dark = isDark()
        if (!LocalColorOsMode.current) {
            return if (pureBlack && dark) Color(0xFF09090D) else defaultColor
        }
        val t = glassIntensity()
        return when {
            pureBlack && dark -> Color(0xFF000000).copy(alpha = (0.90f - 0.25f * t).coerceIn(0.62f, 0.92f))
            dark -> Color(0xFF000000).copy(alpha = (0.86f - 0.28f * t).coerceIn(0.54f, 0.88f))
            else -> Color(0xFFFFFFFF).copy(alpha = (0.95f - 0.20f * t).coerceIn(0.72f, 0.96f))
        }
    }

    @Composable
    @ReadOnlyComposable
    fun glassBorder(emphasized: Boolean = false): BorderStroke? {
        val dark = isDark()
        val enabled = LocalColorOsMode.current
        if (!enabled && !(LocalPureBlack.current && dark)) return null
        val t = glassIntensity().coerceAtLeast(if (enabled) 0.25f else 0.12f)
        // Crisp white rim (#3DFFFFFF dark / #1F000000 subtle light, brighter top sheen)
        val topAlpha = when {
            enabled && dark -> (0.20f + 0.18f * t) * (if (emphasized) 1.25f else 1f)
            enabled -> (0.60f + 0.28f * t) * (if (emphasized) 1.08f else 1f)
            else -> 0.10f
        }.coerceAtMost(0.95f)
        val bottomAlpha = when {
            enabled && dark -> (0.08f + 0.12f * t) * (if (emphasized) 1.2f else 1f)
            enabled -> (0.16f + 0.14f * t) * (if (emphasized) 1.2f else 1f)
            else -> 0.04f
        }.coerceAtMost(0.45f)

        val topColor = if (dark || !enabled) Color.White.copy(alpha = topAlpha) else Color.White.copy(alpha = topAlpha)
        val bottomColor = if (dark) Color.White.copy(alpha = bottomAlpha) else Color.Black.copy(alpha = bottomAlpha * 0.45f)
        return BorderStroke(
            width = if (emphasized) 1.dp else 0.75.dp,
            brush = Brush.verticalGradient(listOf(topColor, bottomColor))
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
}
