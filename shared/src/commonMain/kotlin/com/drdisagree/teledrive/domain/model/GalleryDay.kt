package com.drdisagree.teledrive.domain.model

data class GalleryDay(
    val dayStartMillis: Long,
    val count: Int,
    /** The pinned section above the timeline; [dayStartMillis] is meaningless for it. */
    val isPinned: Boolean = false
)
