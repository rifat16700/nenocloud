package com.drdisagree.teledrive.presentation.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * True #000000 AMOLED palette for OLED displays (including Realme 14 Pro+ 1.5K OLED).
 * Keeps elevated containers ultra-deep so pixels stay off while preserving hierarchy.
 */
fun ColorScheme.toPureBlack(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceBright = Color(0xFF0E0E12),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF050507),
    surfaceContainer = Color(0xFF09090D),
    surfaceContainerHigh = Color(0xFF101016),
    surfaceContainerHighest = Color(0xFF17171F),
    outlineVariant = lerp(outlineVariant, Color.White, 0.08f).copy(alpha = 0.36f)
)
