package com.drdisagree.teledrive.presentation.copy

import androidx.compose.runtime.staticCompositionLocalOf

/** What the TeleDrive UI asked to send to G-photos: a selection, or a whole album folder. */
data class UploadToGPhotosRequest(
    val fileIds: List<String> = emptyList(),
    val folderId: String? = null,
    val folderName: String? = null
)

/**
 * The TeleDrive -> G-photos bridge. [status] is the very same controller type as the other copy
 * direction, so both runs share one status card and details window.
 */
class GPhotosUploadController(
    val onRequestUpload: (UploadToGPhotosRequest) -> Unit,
    val status: GPhotosCopyController
)

val LocalGPhotosUpload = staticCompositionLocalOf<GPhotosUploadController?> { null }
