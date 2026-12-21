package com.drdisagree.teledrive.domain.model

sealed interface GalleryEntry {

    /** Header of the pinned section that sits above the timeline. */
    data object PinnedHeader : GalleryEntry

    data class Day(val dayStartMillis: Long) : GalleryEntry

    data class Item(val file: DriveFile) : GalleryEntry
}
