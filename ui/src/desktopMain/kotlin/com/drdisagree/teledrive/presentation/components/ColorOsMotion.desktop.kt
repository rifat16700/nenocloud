package com.drdisagree.teledrive.presentation.components

import androidx.compose.runtime.Composable

@Composable
actual fun ProvideColorOsStretchOverscroll(
    enabled: Boolean,
    content: @Composable () -> Unit
) = content()
