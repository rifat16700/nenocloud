package com.drdisagree.teledrive.presentation.navigation

import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.album_not_in_folder
import com.drdisagree.teledrive.presentation.channels.ChannelsScreen
import com.drdisagree.teledrive.presentation.collection.CollectionScreen
import com.drdisagree.teledrive.presentation.copy.CopyDirection
import com.drdisagree.teledrive.presentation.copy.CopyStatusScreen
import com.drdisagree.teledrive.presentation.files.FilesScreen
import com.drdisagree.teledrive.presentation.gallery.GalleryScreen
import com.drdisagree.teledrive.presentation.gallery.PersonProfileScreen
import com.drdisagree.teledrive.presentation.gallery.ARCHIVED_ALBUM_ID
import com.drdisagree.teledrive.presentation.gallery.FAVORITES_ALBUM_ID
import com.drdisagree.teledrive.presentation.gallery.HIDDEN_ALBUM_ID
import com.drdisagree.teledrive.presentation.gallery.OFFLINE_ALBUM_ID
import com.drdisagree.teledrive.presentation.gallery.TRANSFERS_ALBUM_ID
import com.drdisagree.teledrive.presentation.gallery.TRASH_ALBUM_ID
import com.drdisagree.teledrive.presentation.home.HomeScreen
import com.drdisagree.teledrive.presentation.navigateTopLevel
import com.drdisagree.teledrive.presentation.platform.LocalPlatformScreens
import com.drdisagree.teledrive.presentation.navigation.NavigationTransitions.isPeerSwitch
import com.drdisagree.teledrive.presentation.navigation.NavigationTransitions.movesForward
import com.drdisagree.teledrive.presentation.note.NoteEditorScreen
import com.drdisagree.teledrive.presentation.onboarding.OnboardingScreen
import com.drdisagree.teledrive.presentation.search.SearchScreen
import com.drdisagree.teledrive.presentation.proxy.ProxyScreen
import com.drdisagree.teledrive.presentation.settings.ExclusionsScreen
import com.drdisagree.teledrive.presentation.settings.SettingsScreen
import com.drdisagree.teledrive.presentation.settings.SettingsSectionScreen
import com.drdisagree.teledrive.presentation.settings.SettingsSectionType
import com.drdisagree.teledrive.presentation.transfers.TransfersScreen
import com.drdisagree.teledrive.presentation.trash.TrashScreen

@Composable
fun AppNavHost(
    navController: NavHostController,
    startDestination: Route,
    tabSwitch: TabSwitch,
    modifier: Modifier = Modifier,
    verticalTabMotion: Boolean = false,
    onSwitchToGPhotos: (() -> Unit)? = null
) {
    val currentEntry by navController.currentBackStackEntryAsState()
    LaunchedEffect(currentEntry) { tabSwitch.end() }
    NavHost(
        navController = navController,
        startDestination = startDestination,
        modifier = modifier,
        enterTransition = {
            val tab = tabSwitch.forward
            when {
                tab != null -> tabEnterFor(verticalTabMotion, tab)
                isPeerSwitch() -> tabEnterFor(verticalTabMotion, movesForward())
                else -> NavigationTransitions.sharedAxisEnter(forward = true)
            }
        },
        exitTransition = {
            val tab = tabSwitch.forward
            when {
                tab != null -> tabExitFor(verticalTabMotion, tab)
                isPeerSwitch() -> tabExitFor(verticalTabMotion, movesForward())
                else -> NavigationTransitions.sharedAxisExit(forward = true)
            }
        },
        popEnterTransition = {
            val tab = tabSwitch.forward
            when {
                tab != null -> tabEnterFor(verticalTabMotion, tab)
                isPeerSwitch() -> tabEnterFor(verticalTabMotion, movesForward())
                else -> NavigationTransitions.sharedAxisEnter(forward = false)
            }
        },
        popExitTransition = {
            val tab = tabSwitch.forward
            when {
                tab != null -> tabExitFor(verticalTabMotion, tab)
                isPeerSwitch() -> tabExitFor(verticalTabMotion, movesForward())
                else -> NavigationTransitions.sharedAxisExit(forward = false)
            }
        }
    ) {
        composable<Route.Onboarding> {
            OnboardingScreen(
                onOpenProxy = { navController.navigateOnce(Route.Proxy) },
                onSwitchToGPhotos = onSwitchToGPhotos,
                onFinished = {
                    navController.navigateOnce(Route.Home) {
                        popUpTo(Route.Onboarding) { inclusive = true }
                    }
                }
            )
        }
        composable<Route.Home> {
            UnderBottomBar {
                HomeScreen(
                    onOpenFile = { id, sequence ->
                        navController.navigateOnce(sequence.routeFor(id))
                    },
                    onOpenFolder = { navController.navigateOnce(Route.Files(it)) },
                    onOpenTransfers = { navController.navigateOnce(Route.Transfers) },
                    onOpenTrash = { navController.navigateOnce(Route.Trash) },
                    onOpenChannels = { navController.navigateOnce(Route.Channels) },
                    onOpenCollection = { navController.navigateOnce(Route.Collection(it.name)) },
                    onOpenAllFiles = {
                        navigateTopLevel(
                            navController,
                            tabSwitch,
                            TopLevelDestination.HOME.ordinal,
                            TopLevelDestination.FILES
                        )
                    },
                    onOpenCategory = { navController.navigateOnce(Route.Search(it.name)) },
                    onOpenBackupSettings = {
                        navController.navigateOnce(
                            Route.SettingsSection(SettingsSectionType.BACKUP.name)
                        )
                    },
                    onOpenCopyStatus = { direction ->
                        navController.navigateOnce(Route.CopyStatus(direction.name))
                    }
                )
            }
        }
        composable<Route.Files> { entry ->
            UnderBottomBar {
                val filesRoute = entry.toRoute<Route.Files>()
                val isRoot = filesRoute.folderId == null
                FilesScreen(
                    focusFileId = filesRoute.focusFileId,
                    onOpenFolder = { navController.navigateOnce(Route.Files(it)) },
                    onOpenCrumb = { folderId ->
                        val route = Route.Files(folderId)
                        if (!navController.popBackStack(route, inclusive = false)) {
                            navController.navigateOnce(route)
                        }
                    },
                    onOpenFile = { id, sequence ->
                        navController.navigateOnce(sequence.routeFor(id))
                    },
                    onOpenSearch = { navController.navigateOnce(Route.Search(folderId = filesRoute.folderId)) },
                    onNewNote = { folderId ->
                        navController.navigateOnce(Route.NoteEditor(folderId = folderId))
                    },
                    onEditNote = { fileId, title ->
                        navController.navigateOnce(
                            Route.NoteEditor(fileId = fileId, title = title)
                        )
                    },
                    onBack = if (isRoot) null else ({ navController.popBackStackOnce() }),
                    onReplaceFolder = { survivorId ->
                        navController.navigate(Route.Files(survivorId)) {
                            popUpTo(filesRoute) { inclusive = true }
                        }
                    }
                )
            }
        }
        composable<Route.Drive> { entry ->
            UnderBottomBar {
                val driveRoute = entry.toRoute<Route.Drive>()
                val isRoot = driveRoute.folderId == null
                FilesScreen(
                    focusFileId = driveRoute.focusFileId,
                    onOpenFolder = { navController.navigateOnce(Route.Drive(it)) },
                    onOpenCrumb = { folderId ->
                        val route = Route.Drive(folderId)
                        if (!navController.popBackStack(route, inclusive = false)) {
                            navController.navigateOnce(route)
                        }
                    },
                    onOpenFile = { id, sequence ->
                        navController.navigateOnce(sequence.routeFor(id))
                    },
                    onOpenSearch = { navController.navigateOnce(Route.Search(folderId = driveRoute.folderId)) },
                    onNewNote = { folderId ->
                        navController.navigateOnce(Route.NoteEditor(folderId = folderId))
                    },
                    onEditNote = { fileId, title ->
                        navController.navigateOnce(
                            Route.NoteEditor(fileId = fileId, title = title)
                        )
                    },
                    onBack = if (isRoot) null else ({ navController.popBackStackOnce() }),
                    onReplaceFolder = { survivorId ->
                        navController.navigate(Route.Drive(survivorId)) {
                            popUpTo(driveRoute) { inclusive = true }
                        }
                    }
                )
            }
        }
        composable<Route.Gallery> {
            UnderBottomBar {
                val unfiledAlbumName = stringResource(Res.string.album_not_in_folder)
                GalleryScreen(
                    onOpenFile = { id, sequence ->
                        navController.navigateOnce(sequence.routeFor(id))
                    },
                    onOpenAlbum = { album ->
                        when (album.folderId) {
                            FAVORITES_ALBUM_ID -> navController.navigateOnce(
                                Route.GalleryAlbum(null, album.name ?: "Favorites", favorites = true)
                            )

                            OFFLINE_ALBUM_ID -> navController.navigateOnce(
                                Route.GalleryAlbum(null, album.name ?: "Offline files", collection = "AVAILABLE_OFFLINE")
                            )

                            ARCHIVED_ALBUM_ID -> navController.navigateOnce(
                                Route.GalleryAlbum(null, album.name ?: "Archive", collection = "ARCHIVED")
                            )

                            HIDDEN_ALBUM_ID -> navController.navigateOnce(
                                Route.GalleryAlbum(null, album.name ?: "Hidden", collection = "HIDDEN")
                            )

                            TRANSFERS_ALBUM_ID -> navController.navigateOnce(Route.Transfers)

                            TRASH_ALBUM_ID -> navController.navigateOnce(Route.Trash)

                            else -> navController.navigateOnce(
                                Route.GalleryAlbum(album.folderId, album.name ?: unfiledAlbumName)
                            )
                        }
                    },
                    onOpenFolder = { folderId, fileId ->
                        navController.navigateOnce(Route.Files(folderId, fileId))
                    },
                    onOpenPersonProfile = { faceId ->
                        navController.navigateOnce(Route.PersonProfile(faceId))
                    }
                )
            }
        }
        composable<Route.PersonProfile> { entry ->
            val route = entry.toRoute<Route.PersonProfile>()
            PersonProfileScreen(
                faceId = route.faceId,
                onOpenFile = { id, sequence ->
                    navController.navigateOnce(sequence.routeFor(id))
                },
                onOpenClientDrive = { folderId ->
                    navController.navigateOnce(Route.Drive(folderId))
                },
                onBack = { navController.popBackStackOnce() }
            )
        }
        composable<Route.GalleryAlbum> {
            UnderBottomBar {
                GalleryScreen(
                    onOpenFile = { id, sequence ->
                        navController.navigateOnce(sequence.routeFor(id))
                    },
                    onOpenFolder = { folderId, fileId ->
                        navController.navigateOnce(Route.Files(folderId, fileId))
                    },
                    onBack = { navController.popBackStackOnce() }
                )
            }
        }
        composable<Route.Preview>(
            enterTransition = { NavigationTransitions.previewEnter() },
            exitTransition = { NavigationTransitions.fadeThroughExit() },
            popEnterTransition = { NavigationTransitions.fadeThroughEnter() },
            popExitTransition = { NavigationTransitions.previewExit() }
        ) {
            LocalPlatformScreens.current.Preview(
                onBack = { navController.popBackStackOnce() },
                onEditNote = { fileId, title ->
                    navController.navigateOnce(
                        Route.NoteEditor(fileId = fileId, title = title)
                    )
                }
            )
        }
        composable<Route.Transfers> {
            TransfersScreen(onBack = { navController.popBackStackOnce() })
        }
        composable<Route.CopyStatus> { entry ->
            val route = entry.toRoute<Route.CopyStatus>()
            CopyStatusScreen(
                direction = runCatching { CopyDirection.valueOf(route.direction) }
                    .getOrDefault(CopyDirection.TO_TELEDRIVE),
                onBack = { navController.popBackStackOnce() }
            )
        }
        composable<Route.Search> {
            SearchScreen(
                onBack = { navController.popBackStackOnce() },
                onOpenFile = { id, sequence ->
                    navController.navigateOnce(sequence.routeFor(id))
                },
                onOpenFolder = { folderId, fileId ->
                    navController.navigateOnce(Route.Files(folderId, fileId))
                },
                onEditNote = { fileId, title ->
                    navController.navigateOnce(Route.NoteEditor(fileId = fileId, title = title))
                }
            )
        }
        composable<Route.Collection> {
            CollectionScreen(
                onBack = { navController.popBackStackOnce() },
                onOpenFile = { id, sequence ->
                    navController.navigateOnce(sequence.routeFor(id))
                },
                onOpenFolder = { navController.navigateOnce(Route.Files(it)) },
                onOpenMediaMode = { type ->
                    val title = type.name.lowercase().replace('_', ' ')
                        .replaceFirstChar { it.uppercase() }
                    navController.navigateOnce(
                        Route.GalleryAlbum(folderId = null, title = title, collection = type.name)
                    )
                }
            )
        }
        composable<Route.NoteEditor> {
            NoteEditorScreen(onBack = { navController.popBackStackOnce() })
        }
        composable<Route.Channels> {
            ChannelsScreen(onBack = { navController.popBackStackOnce() })
        }
        composable<Route.Trash> {
            TrashScreen(onBack = { navController.popBackStackOnce() })
        }
        composable<Route.Settings> {
            UnderBottomBar {
                SettingsScreen(
                    onBack = null,
                    onOpenSection = { section ->
                        navController.navigateOnce(Route.SettingsSection(section.name))
                    }
                )
            }
        }
        composable<Route.SettingsSection> { entry ->
            val route = entry.toRoute<Route.SettingsSection>()
            val section = SettingsSectionType.entries
                .firstOrNull { it.name == route.section }
                ?: SettingsSectionType.ACCOUNT
            SettingsSectionScreen(
                section = section,
                onOpenChannels = { navController.navigateOnce(Route.Channels) },
                onBack = { navController.popBackStackOnce() },
                onOpenExclusions = { navController.navigateOnce(Route.Exclusions) },
                onOpenProxy = { navController.navigateOnce(Route.Proxy) },
                onLoggedOut = {
                    navController.navigateOnce(Route.Onboarding) {
                        popUpTo(0) { inclusive = true }
                    }
                }
            )
        }
        composable<Route.Exclusions> {
            ExclusionsScreen(onBack = { navController.popBackStackOnce() })
        }
        composable<Route.Proxy> {
            ProxyScreen(onBack = { navController.popBackStackOnce() })
        }
    }
}

private fun tabEnterFor(vertical: Boolean, forward: Boolean) =
    if (vertical) NavigationTransitions.tabEnterVertical(forward)
    else NavigationTransitions.tabEnter(forward)

private fun tabExitFor(vertical: Boolean, forward: Boolean) =
    if (vertical) NavigationTransitions.tabExitVertical(forward)
    else NavigationTransitions.tabExit(forward)

/** Read per screen, so an outgoing screen's padding stays steady while it animates away. */
@Composable
private fun UnderBottomBar(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalBottomBarInset provides LocalBottomBarHeight.current,
        content = content
    )
}
