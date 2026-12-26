package com.drdisagree.teledrive.presentation.gallery

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonColors
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.drdisagree.teledrive.core.media.FacePerson
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.MediaAlbum
import com.drdisagree.teledrive.domain.model.ViewMode
import com.drdisagree.teledrive.presentation.common.AppBackHandler
import com.drdisagree.teledrive.presentation.common.CollectSnackbarMessages
import com.drdisagree.teledrive.presentation.common.DayBucket
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.common.add
import com.drdisagree.teledrive.presentation.common.isInitialLoad
import com.drdisagree.teledrive.presentation.common.rememberPosition
import com.drdisagree.teledrive.presentation.copy.LocalGPhotosUpload
import com.drdisagree.teledrive.presentation.copy.UploadToGPhotosRequest
import com.drdisagree.teledrive.presentation.components.ActionMenu
import com.drdisagree.teledrive.presentation.components.BottomBarSnackbarHost
import com.drdisagree.teledrive.presentation.components.CollectionShortcuts
import com.drdisagree.teledrive.presentation.components.ConfirmDialog
import com.drdisagree.teledrive.presentation.components.EmptyState
import com.drdisagree.teledrive.presentation.components.FastScroller
import com.drdisagree.teledrive.presentation.components.FastScrollerGutter
import com.drdisagree.teledrive.presentation.components.FileGridItem
import com.drdisagree.teledrive.presentation.components.FileInfoSheet
import com.drdisagree.teledrive.presentation.components.IconTooltip
import com.drdisagree.teledrive.presentation.components.FileListItem
import com.drdisagree.teledrive.presentation.components.FolderInfoSheet
import com.drdisagree.teledrive.presentation.components.GALLERY_SORT_FIELDS
import com.drdisagree.teledrive.presentation.components.LazyIndexLocator
import com.drdisagree.teledrive.presentation.components.LineModel
import com.drdisagree.teledrive.presentation.components.MenuAction
import com.drdisagree.teledrive.presentation.components.PointerMenu
import com.drdisagree.teledrive.presentation.components.RefreshAction
import com.drdisagree.teledrive.presentation.components.RefreshableContent
import com.drdisagree.teledrive.presentation.components.RenameDialog
import com.drdisagree.teledrive.presentation.components.SortMenu
import com.drdisagree.teledrive.presentation.components.VerticalScrollbar
import com.drdisagree.teledrive.presentation.components.glass.GlassAlertDialog
import com.drdisagree.teledrive.presentation.components.glass.GlassBackdrop
import com.drdisagree.teledrive.presentation.components.glass.GlassScaffold
import com.drdisagree.teledrive.presentation.components.glass.GlassStyles
import com.drdisagree.teledrive.presentation.components.glass.GlassToolbarItem
import com.drdisagree.teledrive.presentation.components.glass.GlassToolbarTitle
import com.drdisagree.teledrive.presentation.components.glass.LocalGlassBackdrop
import com.drdisagree.teledrive.presentation.components.glass.SlidingGlassSegmentBar
import com.drdisagree.teledrive.presentation.components.glass.liquidGlass
import com.drdisagree.teledrive.presentation.components.keyboardCollection
import com.drdisagree.teledrive.presentation.components.keyboardCollectionItem
import com.drdisagree.teledrive.presentation.components.liftedTopAppBarColors
import com.drdisagree.teledrive.presentation.components.pinchZoom
import com.drdisagree.teledrive.presentation.components.pointerBackground
import com.drdisagree.teledrive.presentation.components.pointerSelection
import com.drdisagree.teledrive.presentation.components.rememberDragSelect
import com.drdisagree.teledrive.presentation.components.rememberKeyboardCollection
import com.drdisagree.teledrive.presentation.components.rememberPointerItems
import com.drdisagree.teledrive.presentation.components.rememberToolbarLift
import com.drdisagree.teledrive.presentation.components.skeleton.CollectionSkeleton
import com.drdisagree.teledrive.presentation.components.skeleton.GridItemSkeleton
import com.drdisagree.teledrive.presentation.components.skeleton.ListItemSkeleton
import com.drdisagree.teledrive.presentation.components.skeleton.rememberShimmerBrush
import com.drdisagree.teledrive.presentation.files.FolderPickerHost
import com.drdisagree.teledrive.presentation.navigation.LocalBottomBarInset
import com.drdisagree.teledrive.presentation.platform.LocalPlatformCapabilities
import com.drdisagree.teledrive.presentation.preview.PreviewSequence
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_actions
import com.drdisagree.teledrive.resources.common_add_favorites
import com.drdisagree.teledrive.resources.common_back
import com.drdisagree.teledrive.resources.common_clear_selection
import com.drdisagree.teledrive.resources.common_confirm_trash_count_title
import com.drdisagree.teledrive.resources.common_deselect_all
import com.drdisagree.teledrive.resources.common_download
import com.drdisagree.teledrive.resources.common_make_available_offline
import com.drdisagree.teledrive.resources.common_move_trash
import com.drdisagree.teledrive.resources.common_organize
import com.drdisagree.teledrive.resources.common_pin
import com.drdisagree.teledrive.resources.common_remove_from_offline
import com.drdisagree.teledrive.resources.common_rename
import com.drdisagree.teledrive.resources.common_rename_file
import com.drdisagree.teledrive.resources.common_restore_trash_emptied
import com.drdisagree.teledrive.resources.common_select_all
import com.drdisagree.teledrive.resources.common_selection_count
import com.drdisagree.teledrive.resources.common_storage_actions
import com.drdisagree.teledrive.resources.common_unpin
import com.drdisagree.teledrive.resources.common_upload
import com.drdisagree.teledrive.resources.date_days_ago
import com.drdisagree.teledrive.resources.date_today
import com.drdisagree.teledrive.resources.date_yesterday
import com.drdisagree.teledrive.resources.files_archive
import com.drdisagree.teledrive.resources.files_hide
import com.drdisagree.teledrive.resources.files_move_here
import com.drdisagree.teledrive.resources.files_move_to
import com.drdisagree.teledrive.resources.files_rename_folder
import com.drdisagree.teledrive.resources.files_sort
import com.drdisagree.teledrive.resources.gallery_albums_appear_organise_media
import com.drdisagree.teledrive.resources.gallery_no_albums
import com.drdisagree.teledrive.resources.gallery_no_media
import com.drdisagree.teledrive.resources.gallery_photos_videos_appear_here
import com.drdisagree.teledrive.resources.gallery_pinned
import com.drdisagree.teledrive.resources.gallery_title
import com.drdisagree.teledrive.resources.info_details
import com.drdisagree.teledrive.resources.nav_gallery
import com.drdisagree.teledrive.resources.preview_remove_favorites
import com.drdisagree.teledrive.resources.search_open_folder
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
private fun DayHeaderRow(dayStartMillis: Long, modifier: Modifier = Modifier) {
    Text(
        text = when (val bucket = Formatters.dayBucket(dayStartMillis)) {
            DayBucket.Today -> stringResource(Res.string.date_today)
            DayBucket.Yesterday -> stringResource(Res.string.date_yesterday)
            is DayBucket.DaysAgo -> stringResource(Res.string.date_days_ago, bucket.days)
            is DayBucket.Absolute -> bucket.text
        },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .semantics { heading() }
            .padding(start = 4.dp, top = 12.dp, bottom = 4.dp)
    )
}

@Composable
private fun PinnedHeaderRow(modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .semantics { heading() }
            .padding(start = 4.dp, top = 12.dp, bottom = 4.dp)
    ) {
        Icon(
            imageVector = Icons.Filled.PushPin,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = stringResource(Res.string.gallery_pinned),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun GalleryTabSelector(
    selected: GalleryTab,
    onSelect: (GalleryTab) -> Unit
) {
    val entries = GalleryTab.entries
    val labels = entries.map { stringResource(it.labelRes) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        SlidingGlassSegmentBar(
            labels = labels,
            selectedIndex = entries.indexOf(selected).coerceAtLeast(0),
            onSelectIndex = { idx -> onSelect(entries[idx]) }
        )
    }
}

@Composable
private fun AlbumGrid(
    albums: List<MediaAlbum>,
    columns: Int,
    topPadding: Dp,
    bottomPadding: Dp,
    onOpenAlbum: (MediaAlbum) -> Unit,
    onAlbumMenu: (MediaAlbum, Offset) -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit
) {
    if (albums.isEmpty()) {
        EmptyState(
            icon = Icons.Outlined.PhotoLibrary,
            title = stringResource(Res.string.gallery_no_albums),
            description = stringResource(Res.string.gallery_albums_appear_organise_media),
            modifier = Modifier.padding(top = topPadding)
        )
        return
    }
    val gridState = rememberLazyGridState()
    val keyboard = rememberKeyboardCollection(gridState, columns)
    val pointer = LocalPlatformCapabilities.current.usesPointerSelection
    var highlighted by remember { mutableStateOf<String?>(null) }
    val albumPositions = remember { mutableStateMapOf<String, Offset>() }
    Box {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(columns),
            modifier = Modifier
                .fillMaxSize()
                .keyboardCollection(keyboard, albums.size)
                .pinchZoom(onZoomIn = onZoomIn, onZoomOut = onZoomOut)
                .pointerBackground(
                    enabled = pointer,
                    onClick = { highlighted = null },
                    onContextMenu = {},
                    onBack = null
                ),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = 12.dp + topPadding,
                bottom = 12.dp + bottomPadding
            ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            itemsIndexed(
                albums,
                key = { _, album -> album.folderId ?: UNFILED_ALBUM_KEY }
            ) { index, album ->
                val key = album.folderId ?: UNFILED_ALBUM_KEY
                AlbumCard(
                    album = album,
                    onClick = { onOpenAlbum(album) },
                    selected = pointer && highlighted == key,
                    onLongClick = if (album.folderId != null) ({
                        highlighted = key
                        onAlbumMenu(album, albumPositions[key] ?: Offset.Zero)
                    }) else null,
                    modifier = Modifier
                        .onGloballyPositioned { albumPositions[key] = it.positionInRoot() }
                        .pointerSelection(
                            enabled = pointer,
                            onClick = { highlighted = key },
                            onOpen = {
                                highlighted = null
                                onOpenAlbum(album)
                            },
                            onDrag = {},
                            onContextMenu = { at ->
                                if (album.folderId != null) {
                                    highlighted = key
                                    onAlbumMenu(album, at)
                                }
                            }
                        )
                        .keyboardCollectionItem(keyboard, index)
                        .animateItem()
                )
            }
        }
        VerticalScrollbar(gridState, PaddingValues(top = topPadding, bottom = bottomPadding))
    }
}

private const val UNFILED_ALBUM_KEY = "__unfiled__"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    onOpenFile: (String, PreviewSequence) -> Unit,
    onOpenAlbum: (MediaAlbum) -> Unit = {},
    onOpenFolder: (String, String) -> Unit = { _, _ -> },
    onBack: (() -> Unit)? = null,
    viewModel: GalleryViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val media = viewModel.pagedMedia.collectAsLazyPagingItems()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    var confirmTrash by remember { mutableStateOf(false) }
    var showSelectionOverflow by remember { mutableStateOf(false) }
    var showMovePicker by remember { mutableStateOf(false) }
    var profileTarget by remember { mutableStateOf<FacePerson?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val renameTarget by viewModel.renameTarget.collectAsStateWithLifecycle()

    profileTarget?.let { person ->
        PersonProfileDialog(
            person = person,
            onSave = { updated ->
                profileTarget = null
                viewModel.savePersonProfile(updated)
            },
            onDismiss = { profileTarget = null }
        )
    }

    CollectSnackbarMessages(viewModel.messages, snackbarHostState)

    if (showMovePicker) {
        FolderPickerHost(
            title = stringResource(Res.string.files_move_to),
            confirmLabel = stringResource(Res.string.files_move_here),
            loadChildren = viewModel::childFolders,
            createFolder = viewModel::createFolderIn,
            onConfirm = { target ->
                showMovePicker = false
                viewModel.moveSelected(target)
            },
            onDismiss = { showMovePicker = false }
        )
    }

    if (confirmTrash) {
        ConfirmDialog(
            title = stringResource(
                Res.string.common_confirm_trash_count_title,
                state.selection.size
            ),
            message = stringResource(Res.string.common_restore_trash_emptied),
            confirmLabel = stringResource(Res.string.common_move_trash),
            destructive = true,
            onConfirm = {
                confirmTrash = false
                viewModel.trashSelected()
            },
            onDismiss = { confirmTrash = false }
        )
    }

    renameTarget?.let { file ->
        RenameDialog(
            title = stringResource(Res.string.common_rename_file),
            initialValue = file.name,
            confirmLabel = stringResource(Res.string.common_rename),
            onConfirm = viewModel::confirmRename,
            onDismiss = viewModel::dismissRename
        )
    }

    AppBackHandler(enabled = state.selectionMode) { viewModel.clearSelection() }

    val mediaListState = rememberSaveable(state.tab, saver = LazyListState.Saver) {
        LazyListState()
    }
    val allSelected by viewModel.allSelected.collectAsStateWithLifecycle()
    val previewSequence by viewModel.previewSequence.collectAsStateWithLifecycle()
    val mediaGridState = rememberSaveable(state.tab, saver = LazyGridState.Saver) {
        LazyGridState()
    }
    val scrolled = if (state.viewMode == ViewMode.LIST) mediaListState else mediaGridState
    if (state.viewMode == ViewMode.LIST) {
        mediaListState.rememberPosition(viewModel.listPosition, media.itemCount)
    } else {
        mediaGridState.rememberPosition(viewModel.listPosition, media.itemCount)
    }
    val lifted by rememberToolbarLift(scrolled)
    val gphotosUpload = LocalGPhotosUpload.current
    val selectionActions = if (state.selectionMode) {
        val storage = buildList {
            if (state.capabilities.canDownload) {
                add(
                    MenuAction(
                        label = stringResource(Res.string.common_download),
                        icon = Icons.Filled.Download
                    ) { viewModel.downloadSelected() }
                )
            }
            if (gphotosUpload != null) {
                add(
                    MenuAction(
                        label = "Copy to G-photos",
                        icon = Icons.Filled.CloudUpload
                    ) {
                        gphotosUpload.onRequestUpload(
                            UploadToGPhotosRequest(fileIds = state.selection.toList())
                        )
                    }
                )
            }
            if (state.capabilities.canUpload) {
                add(
                    MenuAction(
                        label = stringResource(Res.string.common_upload),
                        icon = Icons.Filled.Upload
                    ) { viewModel.uploadSelected() }
                )
            }
        }
        val organize = buildList {
            add(
                MenuAction(
                    label = stringResource(
                        if (state.allSelectedFavorite) {
                            Res.string.preview_remove_favorites
                        } else {
                            Res.string.common_add_favorites
                        }
                    ),
                    icon = if (state.allSelectedFavorite) {
                        Icons.Filled.Star
                    } else {
                        Icons.Filled.StarOutline
                    }
                ) { viewModel.favoriteSelected(!state.allSelectedFavorite) }
            )
            add(
                MenuAction(
                    label = stringResource(
                        if (state.allSelectedPinned) {
                            Res.string.common_unpin
                        } else {
                            Res.string.common_pin
                        }
                    ),
                    icon = Icons.Filled.PushPin
                ) { viewModel.pinSelected(!state.allSelectedPinned) }
            )
            add(
                MenuAction(
                    label = stringResource(
                        if (state.allSelectedAvailableOffline) {
                            Res.string.common_remove_from_offline
                        } else {
                            Res.string.common_make_available_offline
                        }
                    ),
                    icon = Icons.Filled.OfflinePin
                ) { viewModel.setSelectedAvailableOffline(!state.allSelectedAvailableOffline) }
            )
            add(
                MenuAction(
                    label = stringResource(Res.string.files_hide),
                    icon = Icons.Filled.VisibilityOff
                ) { viewModel.hideSelected(true) }
            )
            add(
                MenuAction(
                    label = stringResource(Res.string.files_archive),
                    icon = Icons.Filled.Archive
                ) { viewModel.archiveSelected(true) }
            )
        }
        val actions = buildList {
            if (state.selection.size == 1) {
                add(
                    MenuAction(
                        label = stringResource(Res.string.common_rename),
                        icon = Icons.Filled.DriveFileRenameOutline
                    ) { viewModel.requestRenameSelected() }
                )
            }
            add(
                MenuAction(
                    label = stringResource(Res.string.files_move_to),
                    icon = Icons.AutoMirrored.Filled.DriveFileMove
                ) { showMovePicker = true }
            )
            if (storage.isNotEmpty()) {
                add(
                    MenuAction(
                        label = stringResource(Res.string.common_storage_actions),
                        icon = Icons.Filled.Storage,
                        children = storage
                    )
                )
            }
            add(
                MenuAction(
                    label = stringResource(Res.string.common_organize),
                    icon = Icons.Filled.Tune,
                    children = organize
                )
            )
            val containingFolder = state.capabilities.soleFolderId
            val selectedId = state.selection.singleOrNull()
            if (containingFolder != null && selectedId != null) {
                add(
                    MenuAction(
                        label = stringResource(Res.string.search_open_folder),
                        icon = Icons.Filled.FolderOpen
                    ) {
                        viewModel.clearSelection()
                        onOpenFolder(containingFolder, selectedId)
                    }
                )
            }
            if (state.selection.size == 1) {
                add(
                    MenuAction(
                        label = stringResource(Res.string.info_details),
                        icon = Icons.Outlined.Info
                    ) { viewModel.showInfoForSelection() }
                )
            }
            add(
                MenuAction(
                    label = stringResource(Res.string.common_move_trash),
                    icon = Icons.Filled.DeleteOutline
                ) { confirmTrash = true }
            )
        }
        actions
    } else {
        emptyList()
    }
    val pointer = LocalPlatformCapabilities.current.usesPointerSelection
    val clickSelected by viewModel.clickSelection.collectAsStateWithLifecycle()
    val plainClick = pointer && clickSelected
    var contextMenuAt by remember { mutableStateOf<Offset?>(null) }
    var screenOrigin by remember { mutableStateOf(Offset.Zero) }
    var contextCreatedSelection by remember { mutableStateOf(false) }
    var albumMenuAt by remember { mutableStateOf<Offset?>(null) }
    var albumTrashId by remember { mutableStateOf<String?>(null) }
    val albumFolder by viewModel.albumFolder.collectAsStateWithLifecycle()
    val albumRename by viewModel.albumRename.collectAsStateWithLifecycle()
    val albumInfo by viewModel.albumInfo.collectAsStateWithLifecycle()
    val albumActions = albumFolder?.let { folder ->
        val storage = listOfNotNull(
            MenuAction(
                label = stringResource(Res.string.common_download),
                icon = Icons.Filled.Download
            ) { viewModel.downloadAlbum(folder.id) },
            gphotosUpload?.let { uploader ->
                MenuAction(
                    label = "Copy album to G-photos",
                    icon = Icons.Filled.CloudUpload
                ) {
                    uploader.onRequestUpload(
                        UploadToGPhotosRequest(folderId = folder.id, folderName = folder.name)
                    )
                }
            }
        )
        val organize = listOf(
            MenuAction(
                label = stringResource(
                    if (folder.isFavorite) {
                        Res.string.preview_remove_favorites
                    } else {
                        Res.string.common_add_favorites
                    }
                ),
                icon = if (folder.isFavorite) Icons.Filled.Star else Icons.Filled.StarOutline
            ) { viewModel.setAlbumFavorite(folder.id, !folder.isFavorite) },
            MenuAction(
                label = stringResource(
                    if (folder.isPinned) {
                        Res.string.common_unpin
                    } else {
                        Res.string.common_pin
                    }
                ),
                icon = Icons.Filled.PushPin
            ) { viewModel.setAlbumPinned(folder.id, !folder.isPinned) },
            MenuAction(
                label = stringResource(
                    if (folder.isAvailableOffline) {
                        Res.string.common_remove_from_offline
                    } else {
                        Res.string.common_make_available_offline
                    }
                ),
                icon = Icons.Filled.OfflinePin
            ) { viewModel.setAlbumAvailableOffline(folder.id, !folder.isAvailableOffline) },
            MenuAction(
                label = stringResource(Res.string.files_hide),
                icon = Icons.Filled.VisibilityOff
            ) { viewModel.setAlbumHidden(folder.id, true) },
            MenuAction(
                label = stringResource(Res.string.files_archive),
                icon = Icons.Filled.Archive
            ) { viewModel.setAlbumArchived(folder.id, true) }
        )
        listOf(
            MenuAction(
                label = stringResource(Res.string.common_rename),
                icon = Icons.Filled.DriveFileRenameOutline
            ) { viewModel.requestAlbumRename(folder) },
            MenuAction(
                label = stringResource(Res.string.common_storage_actions),
                icon = Icons.Filled.Storage,
                children = storage
            ),
            MenuAction(
                label = stringResource(Res.string.common_organize),
                icon = Icons.Filled.Tune,
                children = organize
            ),
            MenuAction(
                label = stringResource(Res.string.info_details),
                icon = Icons.Outlined.Info
            ) { viewModel.showAlbumInfo(folder) },
            MenuAction(
                label = stringResource(Res.string.common_move_trash),
                icon = Icons.Filled.DeleteOutline
            ) { albumTrashId = folder.id }
        )
    }.orEmpty()
    albumRename?.let { folder ->
        RenameDialog(
            title = stringResource(Res.string.files_rename_folder),
            initialValue = folder.name,
            confirmLabel = stringResource(Res.string.common_rename),
            onConfirm = viewModel::confirmAlbumRename,
            onDismiss = viewModel::dismissAlbumRename
        )
    }
    albumTrashId?.let { id ->
        ConfirmDialog(
            title = stringResource(Res.string.common_confirm_trash_count_title, 1),
            message = stringResource(Res.string.common_restore_trash_emptied),
            confirmLabel = stringResource(Res.string.common_move_trash),
            destructive = true,
            onConfirm = {
                albumTrashId = null
                viewModel.trashAlbum(id)
            },
            onDismiss = { albumTrashId = null }
        )
    }
    albumInfo?.let { folder ->
        FolderInfoSheet(folder = folder, onDismiss = viewModel::dismissAlbumInfo)
    }
    val infoTarget by viewModel.infoTarget.collectAsStateWithLifecycle()
    infoTarget?.let { target ->
        FileInfoSheet(
            file = target.file,
            folderPath = target.folderPath,
            onDismiss = viewModel::dismissInfo
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { screenOrigin = it.positionInRoot() }
    ) {
        PointerMenu(
            at = albumMenuAt?.minus(screenOrigin),
            actions = albumActions,
            onDismiss = {
                albumMenuAt = null
                viewModel.dismissAlbumMenu()
            }
        )
        PointerMenu(
            at = contextMenuAt?.minus(screenOrigin),
            actions = selectionActions,
            onDismiss = { acted ->
                contextMenuAt = null
                if (!acted && contextCreatedSelection) viewModel.clearSelection()
            }
        )
        var tabsVisible by remember { mutableStateOf(true) }
        val mediaScrolls by remember(scrolled) {
            derivedStateOf { scrolled.canScrollForward || scrolled.canScrollBackward }
        }
        LaunchedEffect(state.tab) { tabsVisible = true }
        LaunchedEffect(mediaScrolls) { if (!mediaScrolls) tabsVisible = true }
        val tabScrollConnection = remember {
            object : NestedScrollConnection {
                @Suppress("SameReturnValue")
                override fun onPreScroll(
                    available: Offset,
                    source: NestedScrollSource
                ): Offset {
                    if (!mediaScrolls) return Offset.Zero
                    when {
                        available.y < -TAB_SCROLL_THRESHOLD -> tabsVisible = false
                        available.y > TAB_SCROLL_THRESHOLD -> tabsVisible = true
                    }
                    return Offset.Zero
                }
            }
        }

        GlassScaffold(
            snackbarHost = {
                BottomBarSnackbarHost(
                    hostState = snackbarHostState,
                    applyInset = !state.selectionMode
                )
            },
            topBar = {
                    Column {
                    if (state.selectionMode && !plainClick) {
                        TopAppBar(
                            colors = liftedTopAppBarColors(lifted),
                            title = {
                                GlassToolbarTitle {
                                    Text(
                                        text = stringResource(
                                            Res.string.common_selection_count,
                                            state.selection.size
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            },
                            navigationIcon = {
                                GlassToolbarItem {
                                    IconTooltip(label = stringResource(Res.string.common_clear_selection)) {
                                        IconButton(onClick = viewModel::clearSelection) {
                                            Icon(
                                                Icons.Filled.Close,
                                                contentDescription = stringResource(Res.string.common_clear_selection)
                                            )
                                        }
                                    }
                                }
                            },
                            actions = {
                                GlassToolbarItem {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        val selectAllLabel = if (allSelected) {
                                            stringResource(Res.string.common_deselect_all)
                                        } else {
                                            stringResource(Res.string.common_select_all)
                                        }
                                        IconTooltip(label = selectAllLabel) {
                                            IconButton(
                                                onClick = {
                                                    if (allSelected) viewModel.clearSelection() else viewModel.selectAll()
                                                }
                                            ) {
                                                Icon(
                                                    imageVector = if (allSelected) {
                                                        Icons.Filled.Deselect
                                                    } else {
                                                        Icons.Filled.SelectAll
                                                    },
                                                    contentDescription = selectAllLabel
                                                )
                                            }
                                        }
                                        Box {
                                            IconTooltip(label = stringResource(Res.string.common_actions)) {
                                                IconButton(onClick = { showSelectionOverflow = true }) {
                                                    Icon(
                                                        Icons.Filled.MoreVert,
                                                        contentDescription = stringResource(Res.string.common_actions)
                                                    )
                                                }
                                            }
                                            ActionMenu(
                                                expanded = showSelectionOverflow,
                                                onDismissRequest = { showSelectionOverflow = false },
                                                actions = selectionActions
                                            )
                                        }
                                    }
                                }
                            }
                        )
                    } else {
                        TopAppBar(
                            colors = liftedTopAppBarColors(lifted),
                            title = {
                                GlassToolbarTitle {
                                    Text(state.albumTitle ?: stringResource(Res.string.gallery_title))
                                }
                            },
                            navigationIcon = {
                                onBack?.let {
                                    GlassToolbarItem {
                                        IconTooltip(label = stringResource(Res.string.common_back)) {
                                            IconButton(onClick = it) {
                                                Icon(
                                                    Icons.AutoMirrored.Filled.ArrowBack,
                                                    contentDescription = stringResource(Res.string.common_back)
                                                )
                                            }
                                        }
                                    }
                                }
                            },
                            actions = {
                                val showSort = true
                                val showRefresh = !LocalPlatformCapabilities.current.supportsPullToRefresh
                                if (showRefresh || showSort) {
                                    GlassToolbarItem {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            RefreshAction(refreshing = refreshing, onRefresh = viewModel::refresh)
                                            if (showSort) {
                                                var showSortMenu by remember { mutableStateOf(false) }
                                                Box {
                                                    IconTooltip(label = stringResource(Res.string.files_sort)) {
                                                        IconButton(onClick = { showSortMenu = true }) {
                                                            Icon(
                                                                Icons.AutoMirrored.Filled.Sort,
                                                                contentDescription = stringResource(Res.string.files_sort)
                                                            )
                                                        }
                                                    }
                                                    SortMenu(
                                                        expanded = showSortMenu,
                                                        current = state.sortField,
                                                        direction = state.sortDirection,
                                                        onDismiss = { showSortMenu = false },
                                                        onSelect = { field, direction ->
                                                            showSortMenu = false
                                                            viewModel.setSort(field, direction)
                                                        },
                                                        fields = GALLERY_SORT_FIELDS
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        )
                    }
                        if (!state.isAlbumView) {
                            AnimatedVisibility(
                                visible = tabsVisible,
                                enter = expandVertically() + fadeIn(),
                                exit = shrinkVertically() + fadeOut()
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    GalleryTabSelector(
                                        selected = state.tab,
                                        onSelect = viewModel::setTab
                                    )
                                    if (state.tab != GalleryTab.ALBUMS) {
                                        PeopleFilterStrip(
                                            people = state.people,
                                            selectedFaceId = state.selectedFaceId,
                                            scanningFaces = state.scanningFaces,
                                            onSelectFace = viewModel::selectFace,
                                            onRenameSelected = {
                                                profileTarget = state.people.firstOrNull {
                                                    it.id == state.selectedFaceId
                                                }
                                            },
                                            onScanFaces = viewModel::scanFacesNow
                                        )
                                    }
                                }
                            }
                        }
                    }
            }
        ) { padding ->
            val density = LocalDensity.current
            val contentTop = padding.calculateTopPadding()

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(tabScrollConnection)
            ) {
                AnimatedContent(
                    targetState = state.tab,
                    transitionSpec = {
                        val forward = GalleryTab.entries.indexOf(targetState) >= GalleryTab.entries.indexOf(initialState)
                        (slideInHorizontally(tween(260)) { w ->
                            val o = (w * 0.14f).toInt().coerceAtLeast(24)
                            if (forward) o else -o
                        } + scaleIn(initialScale = 0.965f, animationSpec = tween(260)) + fadeIn(tween(190)))
                            .togetherWith(
                                slideOutHorizontally(tween(180)) { w ->
                                    val o = (w * 0.12f).toInt().coerceAtLeast(20)
                                    if (forward) -o else o
                                } + scaleOut(targetScale = 0.965f, animationSpec = tween(180)) + fadeOut(tween(180))
                            )
                    },
                    label = "galleryTabContent"
                ) { activeTab ->
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (activeTab == GalleryTab.ALBUMS && !state.isAlbumView) {
                            if (!state.loaded) {
                                CollectionSkeleton(
                                    columns = state.albumGridSize,
                                    contentPadding = PaddingValues(
                                        start = 12.dp,
                                        end = 12.dp,
                                        top = 12.dp + contentTop,
                                        bottom = 12.dp + padding.calculateBottomPadding() +
                                                LocalBottomBarInset.current
                                    ),
                                    horizontalSpacing = 10.dp,
                                    verticalSpacing = 10.dp,
                                    item = { brush -> AlbumCardSkeleton(brush) }
                                )
                                return@Box
                            }
                            AlbumGrid(
                                albums = state.albums,
                                columns = state.albumGridSize,
                                topPadding = contentTop,
                                bottomPadding = padding.calculateBottomPadding() + LocalBottomBarInset.current,
                                onOpenAlbum = onOpenAlbum,
                                onAlbumMenu = { album, at ->
                                    album.folderId?.let { id ->
                                        viewModel.openAlbumMenu(id)
                                        albumMenuAt = at
                                    }
                                },
                                onZoomIn = viewModel::zoomAlbumsIn,
                                onZoomOut = viewModel::zoomAlbumsOut
                            )
                            return@Box
                        }

                val mediaIdAt: (Int) -> String? = { index ->
                    (media.peek(index) as? GalleryListItem.Media)?.file?.id
                }
                val listDragSelect = rememberDragSelect(
                    listState = mediaListState,
                    onStart = viewModel::startRangeSelection,
                    onRange = { range ->
                        viewModel.extendRangeSelection(range.mapNotNull(mediaIdAt))
                    },
                    onEnd = viewModel::endRangeSelection
                )
                val gridDragSelect = rememberDragSelect(
                    gridState = mediaGridState,
                    onStart = viewModel::startRangeSelection,
                    onRange = { range ->
                        viewModel.extendRangeSelection(range.mapNotNull(mediaIdAt))
                    },
                    onEnd = viewModel::endRangeSelection
                )
                val locator = remember { LazyIndexLocator() }
                val clickSelection by viewModel.clickSelection.collectAsStateWithLifecycle()
                val pointerItems = rememberPointerItems(
                    resetKey = state.tab,
                    selectionActive = state.selectionMode,
                    itemCount = media.itemCount,
                    clickSelection = clickSelection,
                    isSelected = { index -> mediaIdAt(index) in state.selection },
                    selectOnly = { index, byClick ->
                        mediaIdAt(index)?.let { viewModel.selectOnly(it, byClick) }
                    },
                    toggle = { index -> mediaIdAt(index)?.let(viewModel::toggleSelection) },
                    selectRange = { range -> viewModel.selectRange(range.mapNotNull(mediaIdAt)) },
                    open = { index -> mediaIdAt(index)?.let { onOpenFile(it, previewSequence) } },
                    isSelectable = { index -> mediaIdAt(index) != null },
                    indexAt = { at ->
                        if (state.viewMode == ViewMode.LIST) {
                            locator.indexAt(mediaListState, at)
                        } else {
                            locator.indexAt(mediaGridState, at)
                        }
                    },
                    onContextMenu = { at, created ->
                        contextMenuAt = at
                        contextCreatedSelection = created
                    }
                )
                val pointerItem = pointerItems.item
                val ticks = !pointerItems.clickSelection
                val background = Modifier.pointerBackground(
                    enabled = pointer,
                    onClick = viewModel::clearSelection,
                    onContextMenu = {},
                    onBack = onBack
                )
                val days by viewModel.days.collectAsStateWithLifecycle()
                val lineModel = remember(days, state.viewMode, state.gridSize) {
                    days.takeIf { it.isNotEmpty() }?.let { list ->
                        LineModel.days(
                            list.map { it.count },
                            if (state.viewMode == ViewMode.LIST) 1 else state.gridSize
                        )
                    }
                }
                val dayStarts = remember(days) {
                    var next = 0
                    IntArray(days.size) { day -> next.also { next += days[day].count + 1 } }
                }
                val pinnedLabel = stringResource(Res.string.gallery_pinned)
                val dateLabel: (Int) -> String? = { index ->
                    var low = 0
                    var high = dayStarts.lastIndex
                    while (low < high) {
                        val mid = (low + high + 1) / 2
                        if (dayStarts[mid] <= index) low = mid else high = mid - 1
                    }
                    days.getOrNull(low)?.let {
                        if (it.isPinned) pinnedLabel else Formatters.date(it.dayStartMillis)
                    }
                }
                val isMedia: (Int) -> Boolean = { index ->
                    index < media.itemCount && media.peek(index) is GalleryListItem.Media
                }
                val listKeyboard = rememberKeyboardCollection(mediaListState, isItem = isMedia)
                val gridKeyboard = rememberKeyboardCollection(mediaGridState, state.gridSize, isMedia)
                val selectIfNone: (Int) -> Unit = { index ->
                    if (!state.selectionMode) mediaIdAt(index)?.let(viewModel::toggleSelection)
                }
                val shortcuts = CollectionShortcuts(
                    onToggleSelect = { index -> mediaIdAt(index)?.let(viewModel::toggleSelection) },
                    onSelectAll = viewModel::selectAll,
                    onDelete = { index ->
                        selectIfNone(index)
                        if (viewModel.hasSelection()) confirmTrash = true
                    },
                    onRename = { index -> mediaIdAt(index)?.let(viewModel::requestRename) },
                    onCut = { index ->
                        selectIfNone(index)
                        viewModel.cutSelected()
                    },
                    onBack = onBack,
                    onClear = if (state.selectionMode) viewModel::clearSelection else null
                )
                RefreshableContent(
                    isRefreshing = refreshing,
                    onRefresh = viewModel::refresh,
                    modifier = Modifier.fillMaxSize(),
                    indicatorPadding = PaddingValues(top = contentTop)
                ) {
                    when {
                        media.isInitialLoad || !state.loaded -> {
                            val list = state.viewMode == ViewMode.LIST
                            val edge = if (list) 8.dp else 12.dp
                            GallerySkeleton(
                                columns = state.gridSize,
                                list = list,
                                contentPadding = PaddingValues(
                                    start = edge,
                                    end = edge,
                                    top = edge + contentTop,
                                    bottom = edge + padding.calculateBottomPadding() +
                                            LocalBottomBarInset.current
                                )
                            )
                        }

                        media.itemCount == 0 -> EmptyState(
                            icon = Icons.Outlined.Photo,
                            title = stringResource(Res.string.gallery_no_media),
                            description = stringResource(Res.string.gallery_photos_videos_appear_here),
                            modifier = Modifier.padding(top = contentTop)
                        )

                        state.viewMode == ViewMode.LIST -> Box(Modifier.fillMaxSize()) {
                            LazyColumn(
                                state = mediaListState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .keyboardCollection(
                                        listKeyboard,
                                        media.itemCount,
                                        shortcuts,
                                        label = stringResource(Res.string.nav_gallery)
                                    )
                                    .pinchZoom(
                                        onZoomIn = viewModel::zoomIn,
                                        onZoomOut = viewModel::zoomOut
                                    )
                                    .then(if (pointer) locator.modifier else listDragSelect)
                                    .then(background),
                                contentPadding = PaddingValues(
                                    start = 8.dp,
                                    end = 8.dp,
                                    top = 8.dp + contentTop,
                                    bottom = 8.dp + padding.calculateBottomPadding() + LocalBottomBarInset.current
                                ).add(end = if (pointer) FastScrollerGutter - 8.dp else 0.dp)
                            ) {
                                items(
                                    count = media.itemCount,
                                    key = media.itemKey { it.key },
                                    contentType = { index ->
                                        when (media.peek(index)) {
                                            is GalleryListItem.DayHeader,
                                            is GalleryListItem.PinnedHeader -> 0

                                            else -> 1
                                        }
                                    }
                                ) { index ->
                                    when (val item = media[index]) {
                                        is GalleryListItem.DayHeader -> DayHeaderRow(
                                            dayStartMillis = item.dayStartMillis
                                        )

                                        is GalleryListItem.PinnedHeader -> PinnedHeaderRow()

                                        is GalleryListItem.Media -> {
                                            val file = item.file
                                            FileListItem(
                                                file = file,
                                                selected = file.id in state.selection,
                                                checked = file.id in state.selection && ticks,
                                                selectionMode = state.selectionMode,
                                                onClick = {
                                                    if (state.selectionMode && !pointer) {
                                                        viewModel.toggleSelection(file.id)
                                                    } else {
                                                        onOpenFile(file.id, previewSequence)
                                                    }
                                                },
                                                onLongClick = { viewModel.toggleSelection(file.id) },
                                                modifier = Modifier
                                                    .then(pointerItem(index))
                                                    .keyboardCollectionItem(listKeyboard, index)
                                            )
                                        }

                                        null -> ListItemSkeleton(rememberShimmerBrush())
                                    }
                                }
                            }
                            FastScroller(
                                state = mediaListState,
                                model = lineModel,
                                label = dateLabel,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(
                                        top = 8.dp + contentTop,
                                        bottom = padding.calculateBottomPadding() +
                                                LocalBottomBarInset.current + 8.dp
                                    )
                            )
                        }

                        else -> Box(Modifier.fillMaxSize()) {
                            LazyVerticalGrid(
                                state = mediaGridState,
                                columns = GridCells.Fixed(state.gridSize),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .keyboardCollection(
                                        gridKeyboard,
                                        media.itemCount,
                                        shortcuts,
                                        label = stringResource(Res.string.nav_gallery)
                                    )
                                    .pinchZoom(
                                        onZoomIn = viewModel::zoomIn,
                                        onZoomOut = viewModel::zoomOut
                                    )
                                    .then(if (pointer) locator.modifier else gridDragSelect)
                                    .then(background),
                                contentPadding = PaddingValues(
                                    start = 12.dp,
                                    end = 12.dp,
                                    top = 12.dp + contentTop,
                                    bottom = 12.dp + padding.calculateBottomPadding() + LocalBottomBarInset.current
                                ).add(end = if (pointer) FastScrollerGutter - 8.dp else 0.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(
                                    count = media.itemCount,
                                    key = media.itemKey { it.key },
                                    contentType = { index ->
                                        when (media.peek(index)) {
                                            is GalleryListItem.DayHeader,
                                            is GalleryListItem.PinnedHeader -> 0

                                            else -> 1
                                        }
                                    },
                                    span = { index ->
                                        when (media.peek(index)) {
                                            is GalleryListItem.DayHeader,
                                            is GalleryListItem.PinnedHeader ->
                                                GridItemSpan(maxLineSpan)

                                            else -> GridItemSpan(1)
                                        }
                                    }
                                ) { index ->
                                    when (val item = media[index]) {
                                        is GalleryListItem.DayHeader -> DayHeaderRow(
                                            dayStartMillis = item.dayStartMillis
                                        )

                                        is GalleryListItem.PinnedHeader -> PinnedHeaderRow()

                                        is GalleryListItem.Media -> {
                                            val file = item.file
                                            FileGridItem(
                                                file = file,
                                                selected = file.id in state.selection,
                                                checked = file.id in state.selection && ticks,
                                                compact = true,
                                                onClick = {
                                                    if (state.selectionMode && !pointer) {
                                                        viewModel.toggleSelection(file.id)
                                                    } else {
                                                        onOpenFile(file.id, previewSequence)
                                                    }
                                                },
                                                onLongClick = { viewModel.toggleSelection(file.id) },
                                                modifier = Modifier
                                                    .then(pointerItem(index))
                                                    .keyboardCollectionItem(gridKeyboard, index)
                                            )
                                        }

                                        null -> GridItemSkeleton(rememberShimmerBrush(), compact = true)
                                    }
                                }
                            }
                            FastScroller(
                                state = mediaGridState,
                                model = lineModel,
                                label = dateLabel,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(
                                        top = 8.dp + contentTop,
                                        bottom = padding.calculateBottomPadding() +
                                                LocalBottomBarInset.current + 8.dp
                                    )
                            )
                        }
                    }
                    }
                    }
                }
            }
        }
    }
}

private const val TAB_SCROLL_THRESHOLD = 6f

@Composable
private fun PeopleFilterStrip(
    people: List<FacePerson>,
    selectedFaceId: String?,
    scanningFaces: Boolean,
    onSelectFace: (String?) -> Unit,
    onRenameSelected: () -> Unit,
    onScanFaces: () -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        if (people.isNotEmpty()) {
            item(key = "face_all") {
                FilterChip(
                    selected = selectedFaceId == null,
                    onClick = { onSelectFace(null) },
                    label = { Text("All faces", maxLines = 1) }
                )
            }
            items(people, key = { it.id }) { person ->
                FilterChip(
                    selected = selectedFaceId == person.id,
                    onClick = { onSelectFace(person.id) },
                    label = { Text("${person.name} (${person.sampleCount})", maxLines = 1) }
                )
            }
            if (selectedFaceId != null) {
                item(key = "face_rename") {
                    FilterChip(
                        selected = false,
                        onClick = onRenameSelected,
                        leadingIcon = {
                            Icon(
                                Icons.Filled.DriveFileRenameOutline,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text("Profile", maxLines = 1) }
                    )
                }
            }
        }
        item(key = "face_scan") {
            FilterChip(
                selected = scanningFaces,
                onClick = { if (!scanningFaces) onScanFaces() },
                label = {
                    Text(
                        if (scanningFaces) "Scanning faces..." else "Scan faces",
                        maxLines = 1
                    )
                }
            )
        }
    }
}

@Composable
private fun PersonProfileDialog(
    person: FacePerson,
    onSave: (FacePerson) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember(person.id) { mutableStateOf(person.name) }
    var phone by remember(person.id) { mutableStateOf(person.phone) }
    var email by remember(person.id) { mutableStateOf(person.email) }
    var address by remember(person.id) { mutableStateOf(person.address) }
    var relationship by remember(person.id) { mutableStateOf(person.relationship) }
    var birthday by remember(person.id) { mutableStateOf(person.birthday) }
    var notes by remember(person.id) { mutableStateOf(person.notes) }

    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Person profile")
                Text(
                    text = "${person.id} · ${person.sampleCount} tagged item(s)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Mobile number") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email address") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("Address") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = relationship,
                    onValueChange = { relationship = it },
                    label = { Text("Relationship (Family, Friend, Work)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = birthday,
                    onValueChange = { birthday = it },
                    label = { Text("Birthday (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        person.copy(
                            name = name,
                            phone = phone,
                            email = email,
                            address = address,
                            relationship = relationship,
                            birthday = birthday,
                            notes = notes
                        )
                    )
                }
            ) {
                Text("Save profile")
            }
        }
    )
}
