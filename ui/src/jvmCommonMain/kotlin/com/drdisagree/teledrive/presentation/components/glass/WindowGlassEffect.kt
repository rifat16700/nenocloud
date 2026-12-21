package com.drdisagree.teledrive.presentation.components.glass

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * SheetGlass-style frosted backdrop for Dialogs, ModalBottomSheets, Popups, and overlay cards.
 * Uses PixelCopy + RenderEffect (API 31+) or fast 3-pass box blur (Android 8-11 / API 26-30) on Android,
 * aligning the blurred backdrop to screen coordinates so dragging sheets keeps the background pinned.
 */
@Composable
expect fun WindowGlassBackdrop(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 28.dp,
    topCornersOnly: Boolean = false,
    showSheen: Boolean = true,
    tintOverride: Color = Color.Unspecified
)

@Composable
fun GlassModalCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 28.dp,
    topCornersOnly: Boolean = false,
    showSheen: Boolean = true,
    tintOverride: Color = Color.Unspecified,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    content: @Composable BoxScope.() -> Unit
) {
    val shape: Shape = if (topCornersOnly) {
        RoundedCornerShape(topStart = cornerRadius, topEnd = cornerRadius)
    } else {
        RoundedCornerShape(cornerRadius)
    }
    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Box(modifier = modifier.clip(shape)) {
            WindowGlassBackdrop(
                modifier = Modifier.matchParentSize(),
                cornerRadius = cornerRadius,
                topCornersOnly = topCornersOnly,
                showSheen = showSheen,
                tintOverride = tintOverride
            )
            content()
        }
    }
}
