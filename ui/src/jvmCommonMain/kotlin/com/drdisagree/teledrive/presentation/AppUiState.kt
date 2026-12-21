package com.drdisagree.teledrive.presentation

import com.drdisagree.teledrive.domain.model.AppTheme
import com.drdisagree.teledrive.domain.model.ThemeColor

data class AppUiState(
    val loading: Boolean = true,
    val onboardingComplete: Boolean = false,
    val theme: AppTheme = AppTheme.SYSTEM,
    val themeColor: ThemeColor? = ThemeColor.AUTO,
    val pureBlack: Boolean = false,
    val liquidGlass: Boolean = true,
    val colorOsMode: Boolean = true,
    val stretchEffect: Boolean = true,
    val overscrollStretch: Boolean = true,
    val customAppName: String = "",
    val workspaceBarWidthPercent: Int = 52,
    val workspaceBarHeightDp: Int = 40,
    val glassIntensityPercent: Int = 75,
    val glassBlurPercent: Int = 65,
    val uiScalePercent: Int = 100,
    val updateCheckEnabled: Boolean = true,
    val lastUpdateCheckAt: Long = 0L,
    val skippedUpdateVersion: String = "",
    val locked: Boolean = false
)
