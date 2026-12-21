package com.reiux.lumen.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.presentation.components.LiquidGlassProgressBar

/**
 * The app's Liquid Glass progress bar, fitted into the inline loading slots of the
 * G-photos screens so every loading state looks the same.
 */
@Composable
fun ExpressiveLoadingIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    LiquidGlassProgressBar(
        modifier = modifier.width(size.coerceAtLeast(24.dp)),
        color = color,
        height = if (size <= 20.dp) 2.dp else 4.dp
    )
}

@Composable
fun ExpressiveContainedLoadingIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    indicatorColor: Color = MaterialTheme.colorScheme.primary,
) {
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        LiquidGlassProgressBar(
            modifier = Modifier.width((size * 0.7f).coerceAtLeast(24.dp)),
            color = indicatorColor,
            trackColor = containerColor,
            height = 3.dp
        )
    }
}

@Composable
fun ExpressiveLoadingBox(
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        ExpressiveLoadingIndicator(size = size, color = color)
    }
}
