package com.drdisagree.teledrive.domain.model

enum class NavBarStyle {
    CLASSIC,
    GLASSY,
    JELLY
}

enum class TabGlowMode {
    OFF,
    TABS,
    ACCENT,
    WHITE
}

enum class CardGlassStyle {
    PLAIN,
    MINIMAL,
    FROSTED,
    LIT_RIM,
    DUAL_LIGHT
}

enum class SheetGlassStyle {
    GLASS,
    AMOLED,
    MIST
}

object NavBarDefaults {
    val STYLE = NavBarStyle.GLASSY
    const val SIZE_PERCENT = 100
    const val SPACING_DP = 12
    const val TRANSPARENCY_PERCENT = 72
    const val BLUR_DP = 10
    const val LENS_SIZE_PERCENT = 100
    const val LENS_ZOOM_PERCENT = 112
    const val LENS_REFRACTION_DP = 16
    const val LENS_FROST_PERCENT = 6
    const val TAB_MOTION = true
    const val BAR_STRETCH = true
    val TAB_GLOW = TabGlowMode.TABS
    const val SHOW_LABELS = true
    const val FIXED_ON_SCROLL = true
}
