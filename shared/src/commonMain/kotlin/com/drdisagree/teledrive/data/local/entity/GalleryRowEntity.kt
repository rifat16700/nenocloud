package com.drdisagree.teledrive.data.local.entity

import androidx.room.Embedded

data class GalleryRowEntity(
    val isHeader: Int,
    /** Null for the pinned section header and its media. */
    val day: String?,
    @Embedded val file: FileEntity?
)
