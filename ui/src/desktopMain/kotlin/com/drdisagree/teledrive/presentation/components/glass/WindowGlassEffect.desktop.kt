package com.drdisagree.teledrive.presentation.components.glass

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import com.drdisagree.teledrive.presentation.theme.ColorOsStyle
import com.drdisagree.teledrive.presentation.theme.LocalColorOsMode
import kotlin.math.min

@Composable
actual fun WindowGlassBackdrop(
    modifier: Modifier,
    cornerRadius: Dp,
    topCornersOnly: Boolean,
    showSheen: Boolean,
    tintOverride: Color
) {
    val enabled = LocalColorOsMode.current
    val dark = ColorOsStyle.isDark()
    val tint = if (tintOverride != Color.Unspecified) tintOverride else ColorOsStyle.sheetContainerColor()
    Canvas(modifier = modifier) {
        val c = min(cornerRadius.toPx(), size.minDimension / 2f)
        drawRoundRect(
            color = tint,
            cornerRadius = CornerRadius(c, if (topCornersOnly) 0f else c)
        )
        if (enabled && showSheen) {
            val sheenColor = if (dark) Color(0x1AFFFFFF) else Color(0x80FFFFFF)
            val sheenH = min(72f * density, size.height)
            drawRect(
                brush = Brush.verticalGradient(listOf(sheenColor, Color.Transparent), endY = sheenH),
                size = Size(size.width, sheenH)
            )
            drawRoundRect(
                color = if (dark) Color(0x3DFFFFFF) else Color(0x1F000000),
                cornerRadius = CornerRadius(c, c),
                style = Stroke(width = 1f)
            )
        }
    }
}
