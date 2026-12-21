package com.reiux.lumen.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import com.drdisagree.teledrive.presentation.theme.ColorOsShapes
import com.drdisagree.teledrive.presentation.theme.LocalColorOsMode
import com.drdisagree.teledrive.presentation.theme.LocalFlowCustomization
import com.drdisagree.teledrive.presentation.theme.LocalPureBlack
import com.drdisagree.teledrive.presentation.theme.resolveUniversalColorScheme
import com.drdisagree.teledrive.presentation.theme.toPureBlack
import com.reiux.lumen.util.SystemFontProvider

@Composable
fun LumenTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    colorPreset: String = "Dynamic",
    content: @Composable () -> Unit
) {
    val pureBlack = LocalPureBlack.current
    val flowCustom = LocalFlowCustomization.current
    val flowMode = flowCustom.livingFlow
    val useUniversalPicker = colorPreset.equals("Dynamic", ignoreCase = true) || flowCustom.themeColor != null
    val colorScheme = if (useUniversalPicker) {
        resolveUniversalColorScheme(
            darkTheme = darkTheme,
            themeColor = flowCustom.themeColor,
            pureBlack = pureBlack
        )
    } else {
        val selectedPreset = BasePresets.find { it.name.equals(colorPreset, ignoreCase = true) } ?: BasePresets[0]
        val presetScheme = if (darkTheme) selectedPreset.darkScheme else selectedPreset.lightScheme
        if (darkTheme && pureBlack) presetScheme.toPureBlack() else presetScheme
    }

    val dynamicFont = remember {
        SystemFontProvider.getGoogleSansFamily() ?: FontFamily.Default
    }
    val titleFont = remember(dynamicFont) {
        SystemFontProvider.getGoogleSansRoundedFamily() ?: dynamicFont
    }
    val typography = remember(dynamicFont, titleFont) {
        createLumenTypography(bodyFontFamily = dynamicFont, titleFontFamily = titleFont)
    }

    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        shapes = if (flowMode) ColorOsShapes else LumenShapes,
        typography = typography,
        content = content
    )
}
