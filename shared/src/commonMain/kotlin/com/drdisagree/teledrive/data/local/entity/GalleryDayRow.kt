package com.drdisagree.teledrive.data.local.entity

data class GalleryDayRow(
    /** Null for the pinned section, which has no date. */
    val day: String?,
    val count: Int
)
