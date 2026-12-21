package com.reiux.lumen.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.res.stringResource
import com.drdisagree.teledrive.presentation.components.glass.FloatingGlassNavBar
import com.drdisagree.teledrive.presentation.components.glass.FloatingNavItem
import com.drdisagree.teledrive.presentation.components.glass.GlassBackdrop
import com.drdisagree.teledrive.presentation.theme.ColorOsStyle
import com.reiux.lumen.R
import com.reiux.lumen.util.LumenLogger

enum class NavDestination(
    val title: String,
    @StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    BACKUP("Backup", R.string.nav_backup, Icons.Rounded.CloudUpload, Icons.Outlined.CloudUpload),
    FOLDERS("Folders", R.string.nav_folders, Icons.Rounded.FolderCopy, Icons.Outlined.FolderCopy),
    GALLERY("Gallery", R.string.nav_gallery, Icons.Rounded.PhotoLibrary, Icons.Outlined.PhotoLibrary),
    SETTINGS("Settings", R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings);

    val icon: ImageVector get() = selectedIcon
}

@Composable
fun ExpressiveNavBar(
    selectedDestination: NavDestination,
    onDestinationSelected: (NavDestination) -> Unit,
    backdrop: GlassBackdrop? = null,
    modifier: Modifier = Modifier
) {
    val entries = NavDestination.entries
    val navItems = entries.map {
        FloatingNavItem(
            label = stringResource(it.labelRes),
            selectedIcon = it.selectedIcon,
            unselectedIcon = it.unselectedIcon
        )
    }
    FloatingGlassNavBar(
        items = navItems,
        selectedIndex = entries.indexOf(selectedDestination).coerceAtLeast(0),
        onSelectIndex = { index ->
            val dest = entries[index]
            LumenLogger.i("NavBar", "Selected tab: ${dest.title}")
            onDestinationSelected(dest)
        },
        backdrop = backdrop,
        modifier = modifier
    )
}

@Composable
fun ExpressiveNavRail(
    selectedDestination: NavDestination,
    onDestinationSelected: (NavDestination) -> Unit,
    modifier: Modifier = Modifier
) {
    NavigationRail(
        modifier = modifier,
        containerColor = ColorOsStyle.cardContainerColor(MaterialTheme.colorScheme.surfaceContainer),
        windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical)
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            NavDestination.entries.forEach { destination ->
                val selected = destination == selectedDestination
                val label = stringResource(destination.labelRes)
                val hapticClick = rememberHapticClick(HapticFeedbackType.TextHandleMove) {
                    onDestinationSelected(destination)
                }

                NavigationRailItem(
                    selected = selected,
                    alwaysShowLabel = false,
                    icon = {
                        Icon(
                            imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                            contentDescription = label
                        )
                    },
                    label = {
                        Text(
                            text = label,
                            style = if (selected) {
                                MaterialTheme.typography.labelMediumEmphasized
                            } else {
                                MaterialTheme.typography.labelMedium
                            }
                        )
                    },
                    colors = NavigationRailItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        selectedTextColor = MaterialTheme.colorScheme.onSurface,
                        indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    onClick = hapticClick
                )
            }
        }
    }
}
