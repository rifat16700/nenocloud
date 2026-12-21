package com.drdisagree.teledrive.presentation.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.BlurCircular
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Height
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Opacity
import androidx.compose.material.icons.outlined.OpenWith
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VisibilityOff
import com.drdisagree.teledrive.presentation.components.glass.GlassAlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.model.AppTheme
import com.drdisagree.teledrive.domain.model.LauncherIcon
import com.drdisagree.teledrive.domain.model.ThemeColor
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.presentation.LauncherIconController
import com.drdisagree.teledrive.presentation.common.UiText
import com.drdisagree.teledrive.presentation.components.ChoiceDialog
import com.drdisagree.teledrive.presentation.components.colorOsSpringPress
import com.drdisagree.teledrive.presentation.components.glass.liquidGlassSupported
import com.drdisagree.teledrive.presentation.platform.LocalLauncherIconOptions
import com.drdisagree.teledrive.presentation.theme.ColorOsStyle
import com.drdisagree.teledrive.presentation.theme.seedColor
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_cancel
import com.drdisagree.teledrive.resources.common_save
import com.drdisagree.teledrive.resources.launcher_icon_labels
import com.drdisagree.teledrive.resources.settings_coloros_mode
import com.drdisagree.teledrive.resources.settings_coloros_mode_summary
import com.drdisagree.teledrive.resources.settings_custom_app_name
import com.drdisagree.teledrive.resources.settings_custom_app_name_default
import com.drdisagree.teledrive.resources.settings_customize_effects
import com.drdisagree.teledrive.resources.settings_customize_look
import com.drdisagree.teledrive.resources.settings_glass_blur
import com.drdisagree.teledrive.resources.settings_glass_intensity
import com.drdisagree.teledrive.resources.settings_group_content
import com.drdisagree.teledrive.resources.settings_link_previews
import com.drdisagree.teledrive.resources.settings_link_previews_subtitle
import com.drdisagree.teledrive.resources.settings_overscroll_stretch
import com.drdisagree.teledrive.resources.settings_overscroll_stretch_summary
import com.drdisagree.teledrive.resources.settings_pure_black
import com.drdisagree.teledrive.resources.settings_pure_black_summary
import com.drdisagree.teledrive.resources.settings_recent_files
import com.drdisagree.teledrive.resources.settings_recent_files_subtitle
import com.drdisagree.teledrive.resources.settings_archived_shortcut
import com.drdisagree.teledrive.resources.settings_hidden_shortcut
import com.drdisagree.teledrive.resources.settings_shows_archived_collection_home
import com.drdisagree.teledrive.resources.settings_shows_hidden_collection_home
import com.drdisagree.teledrive.resources.settings_stretch_effect
import com.drdisagree.teledrive.resources.settings_stretch_effect_summary
import com.drdisagree.teledrive.resources.settings_theme
import com.drdisagree.teledrive.resources.settings_workspace_bar_height
import com.drdisagree.teledrive.resources.settings_workspace_bar_width
import com.drdisagree.teledrive.resources.theme_dark
import com.drdisagree.teledrive.resources.theme_labels
import com.drdisagree.teledrive.resources.theme_light
import com.drdisagree.teledrive.resources.theme_system
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource

/**
 * Streamlined Appearance & Effects customization shared universally across TeleDrive & Lumen.
 */
@Composable
fun RedesignedAppearanceSection(
    state: SettingsUiState,
    viewModel: SettingsViewModel
) {
    val prefs = state.preferences
    val iconOptions = LocalLauncherIconOptions.current
    val iconLabels = LauncherIcon.entries.zip(stringArrayResource(Res.array.launcher_icon_labels)).toMap()
    var showThemeDialog by remember { mutableStateOf(false) }
    var showCustomNameDialog by remember { mutableStateOf(false) }

    if (showThemeDialog) {
        ChoiceDialog(
            title = stringResource(Res.string.settings_theme),
            options = AppTheme.entries.zip(stringArrayResource(Res.array.theme_labels)),
            selected = prefs.theme,
            onSelect = { choice ->
                showThemeDialog = false
                viewModel.update { it.copy(theme = choice) }
            },
            onDismiss = { showThemeDialog = false }
        )
    }

    if (showCustomNameDialog) {
        CustomAppNameDialog(
            currentName = prefs.customAppName,
            onSave = { name ->
                showCustomNameDialog = false
                viewModel.update { it.copy(customAppName = name.trim()) }
            },
            onDismiss = { showCustomNameDialog = false }
        )
    }

    SettingsGroup(stringResource(Res.string.settings_customize_look)) {
        add {
            SettingsClickRow(
                 icon = Icons.Outlined.Palette,
                title = stringResource(Res.string.settings_theme),
                subtitle = when (prefs.theme) {
                    AppTheme.LIGHT -> stringResource(Res.string.theme_light)
                    AppTheme.DARK -> stringResource(Res.string.theme_dark)
                    AppTheme.SYSTEM -> stringResource(Res.string.theme_system)
                },
                onClick = { showThemeDialog = true }
            )
        }
        add {
            SettingsSwitchRow(
                 icon = Icons.Outlined.DarkMode,
                title = stringResource(Res.string.settings_pure_black),
                subtitle = stringResource(Res.string.settings_pure_black_summary),
                checked = prefs.pureBlack,
                enabled = prefs.theme != AppTheme.LIGHT,
                onChange = { value -> viewModel.update { it.copy(pureBlack = value) } }
            )
        }
        add {
            UniversalThemeColorRow(
                selected = prefs.themeColor ?: ThemeColor.AUTO,
                onSelect = { choice -> viewModel.update { it.copy(themeColor = choice) } }
            )
        }
        add {
            SettingsClickRow(
                 icon = Icons.Outlined.Badge,
                title = stringResource(Res.string.settings_custom_app_name),
                subtitle = prefs.customAppName.trim().ifEmpty {
                    stringResource(Res.string.settings_custom_app_name_default)
                },
                onClick = { showCustomNameDialog = true }
            )
        }
        if (iconOptions != null) {
            add {
                LauncherIconPicker(
                    options = iconOptions,
                    labels = iconLabels,
                    selected = prefs.launcherIcon,
                    onSelect = { icon ->
                        viewModel.update { it.copy(launcherIcon = icon) }
                        LauncherIconController.apply(icon)
                        viewModel.notify(
                            UiText.Plain("App icon switched to ${iconLabels[icon] ?: icon.name}. Launcher may take a moment to refresh.")
                        )
                    }
                )
            }
        }
    }

    SettingsGroup(stringResource(Res.string.settings_customize_effects)) {
        add {
            SettingsSwitchRow(
                 icon = Icons.Outlined.BlurOn,
                title = stringResource(Res.string.settings_coloros_mode),
                subtitle = stringResource(Res.string.settings_coloros_mode_summary),
                checked = prefs.liquidGlass,
                onChange = { value ->
                    viewModel.update { it.copy(liquidGlass = value, colorOsMode = value) }
                }
            )
        }
        add(visible = prefs.liquidGlass) {
            SettingsSliderRow(
                 icon = Icons.Outlined.Opacity,
                title = stringResource(Res.string.settings_glass_intensity),
                value = prefs.glassIntensityPercent,
                range = 0..100,
                discrete = false,
                valueLabel = { "$it%" },
                onChange = { value -> viewModel.update { it.copy(glassIntensityPercent = value) } }
            )
        }
        add(visible = liquidGlassSupported && prefs.liquidGlass) {
            SettingsSliderRow(
                 icon = Icons.Outlined.BlurCircular,
                title = stringResource(Res.string.settings_glass_blur),
                value = prefs.glassBlurPercent,
                range = 0..100,
                discrete = false,
                valueLabel = { "$it%" },
                onChange = { value -> viewModel.update { it.copy(glassBlurPercent = value) } }
            )
        }
        add {
            SettingsSwitchRow(
                 icon = Icons.Outlined.OpenWith,
                title = stringResource(Res.string.settings_stretch_effect),
                subtitle = stringResource(Res.string.settings_stretch_effect_summary),
                checked = prefs.stretchEffect,
                onChange = { value -> viewModel.update { it.copy(stretchEffect = value) } }
            )
        }
        add {
            SettingsSwitchRow(
                 icon = Icons.Outlined.SwapVert,
                title = stringResource(Res.string.settings_overscroll_stretch),
                subtitle = stringResource(Res.string.settings_overscroll_stretch_summary),
                checked = prefs.overscrollStretch,
                onChange = { value -> viewModel.update { it.copy(overscrollStretch = value) } }
            )
        }
        add {
            SettingsSliderRow(
                 icon = Icons.Outlined.Straighten,
                title = stringResource(Res.string.settings_workspace_bar_width),
                value = prefs.workspaceBarWidthPercent,
                range = 34..68,
                discrete = false,
                valueLabel = { "$it%" },
                onChange = { value -> viewModel.update { it.copy(workspaceBarWidthPercent = value) } }
            )
        }
        add {
            SettingsSliderRow(
                 icon = Icons.Outlined.Height,
                title = stringResource(Res.string.settings_workspace_bar_height),
                value = prefs.workspaceBarHeightDp,
                range = 32..56,
                discrete = false,
                valueLabel = { "${it}dp" },
                onChange = { value -> viewModel.update { it.copy(workspaceBarHeightDp = value) } }
            )
        }
        add {
            UiScaleDpiSliderRow(
                percent = prefs.uiScalePercent,
                onChange = { value -> viewModel.update { it.copy(uiScalePercent = value.coerceIn(70, 120)) } }
            )
        }
    }

    SettingsGroup(stringResource(Res.string.settings_group_content)) {
        add {
            SettingsSwitchRow(
                 icon = Icons.Outlined.Link,
                title = stringResource(Res.string.settings_link_previews),
                subtitle = stringResource(Res.string.settings_link_previews_subtitle),
                checked = prefs.linkPreviews,
                onChange = { value -> viewModel.update { it.copy(linkPreviews = value) } }
            )
        }
        add {
            SettingsSwitchRow(
                 icon = Icons.Outlined.History,
                title = stringResource(Res.string.settings_recent_files),
                subtitle = stringResource(Res.string.settings_recent_files_subtitle),
                checked = prefs.showRecentFiles,
                onChange = { value -> viewModel.update { it.copy(showRecentFiles = value) } }
            )
        }
        add {
            SettingsSwitchRow(
                 icon = Icons.Outlined.VisibilityOff,
                title = stringResource(Res.string.settings_hidden_shortcut),
                subtitle = stringResource(Res.string.settings_shows_hidden_collection_home),
                checked = prefs.showHiddenFiles,
                onChange = { value -> viewModel.update { it.copy(showHiddenFiles = value) } }
            )
        }
        add {
            SettingsSwitchRow(
                 icon = Icons.Outlined.Archive,
                title = stringResource(Res.string.settings_archived_shortcut),
                subtitle = stringResource(Res.string.settings_shows_archived_collection_home),
                checked = prefs.showArchivedFiles,
                onChange = { value -> viewModel.update { it.copy(showArchivedFiles = value) } }
            )
        }
    }
}

@Composable
private fun UniversalThemeColorRow(
    selected: ThemeColor,
    onSelect: (ThemeColor) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            Text(
                text = "Universal accent color",
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                text = if (selected == ThemeColor.AUTO) {
                    "Auto (Material Wallpaper) • applied to TeleDrive & G-photos"
                } else {
                    "${selected.name.lowercase().replaceFirstChar { it.uppercase() }} • applied to TeleDrive & G-photos"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(ThemeColor.entries) { color ->
                val isSelected = color == selected
                val isAuto = color == ThemeColor.AUTO
                Surface(
                    shape = CircleShape,
                    color = Color.Transparent,
                    border = BorderStroke(
                        width = if (isSelected) 2.5.dp else 1.dp,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                        }
                    ),
                    modifier = Modifier
                        .size(42.dp)
                        .colorOsSpringPress(0.90f)
                        .clip(CircleShape)
                        .clickable(role = Role.RadioButton) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(color)
                        }
                ) {
                    Box(
                        modifier = Modifier
                            .padding(if (isSelected) 4.dp else 2.dp)
                            .clip(CircleShape)
                            .background(
                                brush = if (isAuto) {
                                    Brush.sweepGradient(
                                        listOf(
                                            Color(0xFF4285F4),
                                            Color(0xFF34A853),
                                            Color(0xFFFBBC05),
                                            Color(0xFFEA4335),
                                            Color(0xFF4285F4)
                                        )
                                    )
                                } else {
                                    Brush.linearGradient(listOf(color.seedColor, color.seedColor.copy(alpha = 0.85f)))
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = if (isAuto) Icons.Rounded.AutoAwesome else Icons.Rounded.Check,
                                contentDescription = color.name,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        } else if (isAuto) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = "Auto Wallpaper",
                                tint = Color.White.copy(alpha = 0.9f),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomAppNameDialog(
    currentName: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember(currentName) { mutableStateOf(currentName) }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(Res.string.settings_custom_app_name),
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Leave blank to use \"The Cloud\". Applied across app header and workspaces.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = draft,
                    onValueChange = { if (it.length <= 28) draft = it },
                    singleLine = true,
                    placeholder = { Text("The Cloud") },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(draft) }) {
                Text(stringResource(Res.string.common_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.common_cancel))
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UiScaleDpiSliderRow(
    percent: Int,
    onChange: (Int) -> Unit
) {
    val presets = remember {
        listOf(
            75 to "75% Small",
            85 to "85% Compact",
            95 to "95% Cozy",
            100 to "100% Default",
            110 to "110% Large"
        )
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingsSliderRow(
             icon = Icons.Outlined.Tune,
            title = "App DPI & UI scale",
            value = percent,
            range = 70..120,
            discrete = false,
            valueLabel = { "$it%" },
            onChange = onChange
        )
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            presets.forEach { (value, label) ->
                val active = percent == value
                Surface(
                    onClick = { onChange(value) },
                    shape = RoundedCornerShape(50),
                    color = if (active) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        ColorOsStyle.subtleCardColor(MaterialTheme.colorScheme.surfaceContainerLow)
                    },
                    border = ColorOsStyle.glassBorder(emphasized = active),
                    modifier = Modifier.colorOsSpringPress(0.94f)
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}
