package com.drdisagree.teledrive.presentation.components.glass

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.presentation.theme.ColorOsStyle
import com.drdisagree.teledrive.presentation.theme.LocalColorOsMode

@Composable
fun GlassDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val backdrop = LocalGlassMenuBackdrop.current
    val glassEnabled = LocalColorOsMode.current

    if (!glassEnabled) {
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismissRequest,
            modifier = modifier,
            offset = offset,
            shape = RoundedCornerShape(MENU_CORNER),
            containerColor = ColorOsStyle.sheetContainerColor(MaterialTheme.colorScheme.surfaceContainerHigh),
            border = ColorOsStyle.glassBorder(emphasized = false),
            content = content
        )
        return
    }

    if (backdrop != null && liveRenderEffectBlurSupported) {
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismissRequest,
            modifier = modifier.liquidGlass(backdrop, GlassStyles.menu(MENU_CORNER)),
            offset = DpOffset(offset.x, offset.y + MENU_GAP),
            shape = RoundedCornerShape(MENU_CORNER),
            containerColor = Color.Transparent,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            content = content
        )
        return
    }

    // Android 10-11 (API 26-30) or screens/dialogs without an in-window GlassBackdrop:
    // Use SheetGlass (PixelCopy + RenderEffect/box blur + 4% grain + sheen + 1dp hairline rim).
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        offset = DpOffset(offset.x, offset.y + MENU_GAP),
        shape = RoundedCornerShape(MENU_CORNER),
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        GlassModalCard(
            cornerRadius = MENU_CORNER,
            showSheen = true
        ) {
            Column(modifier = Modifier.padding(vertical = 4.dp), content = content)
        }
    }
}

private val MENU_CORNER = 16.dp
private val MENU_GAP = 6.dp
