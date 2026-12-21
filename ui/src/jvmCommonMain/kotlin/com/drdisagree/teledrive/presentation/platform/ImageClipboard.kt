package com.drdisagree.teledrive.presentation.platform

import androidx.compose.runtime.staticCompositionLocalOf

interface ImageClipboard {

    val confirmsCopy: Boolean

    suspend fun copy(path: String, mimeType: String): Boolean
}

val LocalImageClipboard = staticCompositionLocalOf<ImageClipboard> {
    object : ImageClipboard {
        override val confirmsCopy: Boolean = false
        override suspend fun copy(path: String, mimeType: String): Boolean = false
    }
}
