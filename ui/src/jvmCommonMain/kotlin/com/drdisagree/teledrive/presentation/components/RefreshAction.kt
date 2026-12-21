package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.presentation.platform.LocalPlatformCapabilities
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_refresh
import org.jetbrains.compose.resources.stringResource

@Composable
fun RefreshAction(refreshing: Boolean, onRefresh: () -> Unit) {
    if (LocalPlatformCapabilities.current.supportsPullToRefresh) return
    IconButton(onClick = onRefresh, enabled = !refreshing) {
        if (refreshing) {
            Box(contentAlignment = Alignment.Center) {
                LiquidGlassProgressBar(modifier = Modifier.width(20.dp), height = 3.dp)
            }
        } else {
            Icon(
                Icons.Filled.Refresh,
                contentDescription = stringResource(Res.string.common_refresh)
            )
        }
    }
}
