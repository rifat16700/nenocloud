package com.drdisagree.teledrive.presentation.collection

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.clickable
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.draw.clip
import androidx.paging.compose.LazyPagingItems
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.DriveFolder
import com.drdisagree.teledrive.domain.model.FileCategory
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.FilterChip
import androidx.compose.material3.TopAppBar
import com.drdisagree.teledrive.presentation.components.FolderGlyph
import com.drdisagree.teledrive.presentation.components.IconTooltip
import com.drdisagree.teledrive.presentation.components.glass.SlidingGlassSegmentBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.drdisagree.teledrive.presentation.components.FileGridItem
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.drdisagree.teledrive.presentation.common.AppBackHandler
import com.drdisagree.teledrive.presentation.common.isInitialLoad
import com.drdisagree.teledrive.presentation.components.CollectionShortcuts
import com.drdisagree.teledrive.presentation.components.ConfirmDialog
import com.drdisagree.teledrive.presentation.components.EmptyState
import com.drdisagree.teledrive.presentation.components.FileListItem
import com.drdisagree.teledrive.presentation.components.FolderRow
import com.drdisagree.teledrive.presentation.components.SortMenu
import com.drdisagree.teledrive.presentation.components.VerticalScrollbar
import com.drdisagree.teledrive.presentation.components.glass.GlassScaffold
import com.drdisagree.teledrive.presentation.components.glass.GlassToolbarItem
import com.drdisagree.teledrive.presentation.components.glass.GlassToolbarTitle
import com.drdisagree.teledrive.presentation.components.keyboardCollection
import com.drdisagree.teledrive.presentation.components.keyboardCollectionItem
import com.drdisagree.teledrive.presentation.components.liftedTopAppBarColors
import com.drdisagree.teledrive.presentation.components.rememberDragSelect
import com.drdisagree.teledrive.presentation.components.rememberKeyboardCollection
import com.drdisagree.teledrive.presentation.components.rememberToolbarLift
import com.drdisagree.teledrive.presentation.components.skeleton.CollectionSkeleton
import com.drdisagree.teledrive.presentation.preview.PreviewSequence
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.collection_empty_title
import com.drdisagree.teledrive.resources.collection_offline_download_missing
import com.drdisagree.teledrive.resources.collection_remove_from
import com.drdisagree.teledrive.resources.common_back
import com.drdisagree.teledrive.resources.common_clear_selection
import com.drdisagree.teledrive.resources.common_confirm_trash_count_title
import com.drdisagree.teledrive.resources.common_deselect_all
import com.drdisagree.teledrive.resources.common_move_trash
import com.drdisagree.teledrive.resources.common_restore_trash_emptied
import com.drdisagree.teledrive.resources.common_select_all
import com.drdisagree.teledrive.resources.common_selection_count
import com.drdisagree.teledrive.resources.files_sort
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionScreen(
    onBack: () -> Unit,
    onOpenFile: (String, PreviewSequence) -> Unit,
    onOpenFolder: (String) -> Unit,
    onOpenMediaMode: (CollectionType) -> Unit,
    viewModel: CollectionViewModel = koinViewModel()
) {
    val files = viewModel.files.collectAsLazyPagingItems()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val folderSelection by viewModel.folderSelection.collectAsStateWithLifecycle()
    val selectionMode = selection.isNotEmpty() || folderSelection.isNotEmpty()
    val selectionCount = selection.size + folderSelection.size
    val allSelected by viewModel.allSelected.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val missingCount by viewModel.missingCount.collectAsStateWithLifecycle()
    val sort by viewModel.sort.collectAsStateWithLifecycle()
    val previewSequence by viewModel.previewSequence.collectAsStateWithLifecycle()
    val offline = viewModel.type == CollectionType.AVAILABLE_OFFLINE
    var mediaMode by remember { mutableStateOf(false) }
    var mediaFilter by remember { mutableStateOf(CollectionMediaFilter.ALL) }
    var confirmTrash by remember { mutableStateOf(false) }

    AppBackHandler(enabled = selectionMode) { viewModel.clearSelection() }

    if (confirmTrash) {
        ConfirmDialog(
            title = stringResource(Res.string.common_confirm_trash_count_title, selectionCount),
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

    val listState = rememberLazyListState()
    val lifted by rememberToolbarLift(listState)

    GlassScaffold(
        topBar = {
            TopAppBar(
                colors = liftedTopAppBarColors(lifted),
                title = {
                    GlassToolbarTitle {
                        Text(
                            text = if (selectionMode) {
                                stringResource(Res.string.common_selection_count, selectionCount)
                            } else {
                                stringResource(viewModel.type.titleRes)
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    GlassToolbarItem {
                        val backLabel = if (selectionMode) {
                            stringResource(Res.string.common_clear_selection)
                        } else {
                            stringResource(Res.string.common_back)
                        }
                        IconTooltip(label = backLabel) {
                            IconButton(
                                onClick = { if (selectionMode) viewModel.clearSelection() else onBack() }
                            ) {
                                Icon(
                                    imageVector = if (selectionMode) {
                                        Icons.Filled.Close
                                    } else {
                                        Icons.AutoMirrored.Filled.ArrowBack
                                    },
                                    contentDescription = backLabel
                                )
                            }
                        }
                    }
                },
                actions = {
                    if (!selectionMode) {
                        GlassToolbarItem {
                            val viewLabel = if (mediaMode) "List view" else "Media view"
                            IconTooltip(label = viewLabel) {
                                IconButton(onClick = { onOpenMediaMode(viewModel.type) }) {
                                    Icon(
                                        imageVector = if (mediaMode) Icons.Filled.Description else Icons.Filled.Image,
                                        contentDescription = viewLabel
                                    )
                                }
                            }
                        }
                    }
                    if (!selectionMode) {
                        GlassToolbarItem {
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
                                    current = sort.first,
                                    direction = sort.second,
                                    onDismiss = { showSortMenu = false },
                                    onSelect = { field, direction ->
                                        showSortMenu = false
                                        viewModel.setSort(field, direction)
                                    }
                                )
                            }
                        }
                    }
                    if (selectionMode || missingCount > 0) {
                        GlassToolbarItem {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AnimatedVisibility(
                                    visible = !selectionMode && missingCount > 0,
                                    enter = fadeIn() + scaleIn(),
                                    exit = fadeOut() + scaleOut()
                                ) {
                                    val downloadLabel = stringResource(
                                        Res.string.collection_offline_download_missing
                                    )
                                    IconTooltip(label = downloadLabel) {
                                        IconButton(onClick = viewModel::downloadMissing) {
                                            Icon(
                                                Icons.Filled.CloudDownload,
                                                contentDescription = downloadLabel
                                            )
                                        }
                                    }
                                }
                                if (selectionMode) {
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
                                    val removeLabel = stringResource(
                                        Res.string.collection_remove_from,
                                        stringResource(viewModel.type.titleRes)
                                    )
                                    IconTooltip(label = removeLabel) {
                                        IconButton(onClick = viewModel::removeFromCollection) {
                                            Icon(
                                                Icons.Filled.RemoveCircleOutline,
                                                contentDescription = removeLabel
                                            )
                                        }
                                    }
                                    val trashLabel = stringResource(Res.string.common_move_trash)
                                    IconTooltip(label = trashLabel) {
                                        IconButton(onClick = { confirmTrash = true }) {
                                            Icon(
                                                Icons.Filled.Delete,
                                                contentDescription = trashLabel
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (files.isInitialLoad) {
            CollectionSkeleton(
                columns = 1,
                contentPadding = PaddingValues(
                    start = 8.dp,
                    end = 8.dp,
                    top = 8.dp + padding.calculateTopPadding(),
                    bottom = 8.dp + padding.calculateBottomPadding()
                )
            )
            return@GlassScaffold
        }
        if (files.itemCount == 0 && folders.isEmpty()) {
            EmptyState(
                icon = viewModel.type.icon,
                title = stringResource(
                    Res.string.collection_empty_title,
                    stringResource(viewModel.type.titleRes).lowercase()
                ),
                description = stringResource(viewModel.type.emptyMessageRes),
                modifier = Modifier.padding(padding)
            )
            return@GlassScaffold
        }
        if (mediaMode) {
            CollectionMediaGrid(
                files = files,
                folders = folders,
                selection = selection,
                filter = mediaFilter,
                onFilter = { mediaFilter = it },
                onOpenFile = { file -> onOpenFile(file.id, previewSequence) },
                onOpenFolder = onOpenFolder,
                onToggleFile = viewModel::toggleSelection,
                contentPadding = PaddingValues(
                    start = 8.dp,
                    end = 8.dp,
                    top = 8.dp + padding.calculateTopPadding(),
                    bottom = 8.dp + padding.calculateBottomPadding()
                )
            )
            return@GlassScaffold
        }
        val dragSelect = rememberDragSelect(
            listState = listState,
            onStart = viewModel::startRangeSelection,
            onRange = { range ->
                val folderIds = mutableListOf<String>()
                val fileIds = mutableListOf<String>()
                for (index in range) {
                    if (index < folders.size) {
                        folderIds += folders[index].id
                    } else {
                        val fileIndex = index - folders.size
                        if (fileIndex < files.itemCount) {
                            files.peek(fileIndex)?.let { fileIds += it.id }
                        }
                    }
                }
                viewModel.extendRangeSelection(fileIds, folderIds)
            },
            onEnd = viewModel::endRangeSelection
        )
        val keyboard = rememberKeyboardCollection(listState)
        val toggleAt: (Int) -> Unit = { index ->
            if (index < folders.size) {
                viewModel.toggleFolderSelection(folders[index].id)
            } else {
                files.peek(index - folders.size)?.let { viewModel.toggleSelection(it.id) }
            }
        }
        val shortcuts = CollectionShortcuts(
            onToggleSelect = toggleAt,
            onSelectAll = viewModel::selectAll,
            onDelete = { index ->
                if (!selectionMode) toggleAt(index)
                confirmTrash = true
            },
            onBack = onBack,
            onClear = if (selectionMode) viewModel::clearSelection else null
        )
        Box {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .keyboardCollection(keyboard, folders.size + files.itemCount, shortcuts)
                    .then(dragSelect),
                contentPadding = PaddingValues(
                    start = 8.dp,
                    end = 8.dp,
                    top = 8.dp + padding.calculateTopPadding(),
                    bottom = 8.dp + padding.calculateBottomPadding()
                )
            ) {
                itemsIndexed(folders, key = { _, it -> "folder-${it.id}" }) { index, folder ->
                    FolderRow(
                        folder = folder,
                        selected = folder.id in folderSelection,
                        showFavorite = viewModel.type != CollectionType.FAVORITES,
                        showAvailableOffline = !offline,
                        onClick = {
                            if (selectionMode) viewModel.toggleFolderSelection(folder.id)
                            else onOpenFolder(folder.id)
                        },
                        onLongClick = { viewModel.toggleFolderSelection(folder.id) },
                        modifier = Modifier
                            .keyboardCollectionItem(keyboard, index)
                            .animateItem()
                    )
                }
                items(
                    count = files.itemCount,
                    key = files.itemKey { it.id }
                ) { index ->
                    val file = files[index] ?: return@items
                    FileListItem(
                        file = file,
                        selected = file.id in selection,
                        selectionMode = selectionMode,
                        onClick = {
                            if (selectionMode) viewModel.toggleSelection(file.id)
                            else onOpenFile(file.id, previewSequence)
                        },
                        onLongClick = { viewModel.toggleSelection(file.id) },
                        showFavorite = viewModel.type != CollectionType.FAVORITES,
                        showAvailableOffline = !offline,
                        status = if (offline) {
                            {
                                OfflineFileStatus(
                                    onDevice = file.hasLocalCopy,
                                    downloading = file.id in downloads,
                                    progress = downloads[file.id]
                                )
                            }
                        } else {
                            null
                        },
                        modifier = Modifier
                            .keyboardCollectionItem(keyboard, folders.size + index)
                            .animateItem()
                    )
                }
            }
            VerticalScrollbar(listState, PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding()))
        }
    }
}

enum class CollectionMediaFilter(val label: String) {
    ALL("All"),
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    ALBUMS("Albums")
}

/** Media-only grid view for a collection, mirroring the gallery layout. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CollectionMediaGrid(
    files: LazyPagingItems<DriveFile>,
    folders: List<DriveFolder>,
    selection: Set<String>,
    filter: CollectionMediaFilter,
    onFilter: (CollectionMediaFilter) -> Unit,
    onOpenFile: (DriveFile) -> Unit,
    onOpenFolder: (String) -> Unit,
    onToggleFile: (String) -> Unit,
    contentPadding: PaddingValues
) {
    Column(modifier = Modifier.fillMaxSize()) {
        val entries = CollectionMediaFilter.entries.filter {
            it != CollectionMediaFilter.ALBUMS || folders.isNotEmpty()
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = contentPadding.calculateTopPadding(), bottom = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                entries.forEach { entry ->
                    FilterChip(
                        selected = filter == entry,
                        onClick = { onFilter(entry) },
                        label = { Text(entry.label) }
                    )
                }
            }
        }
        if (filter == CollectionMediaFilter.ALBUMS) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = contentPadding,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(count = folders.size) { index ->
                    val folder = folders[index]
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable { onOpenFolder(folder.id) }
                            .padding(8.dp)
                    ) {
                        FolderGlyph(icon = folder.icon)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = folder.name,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        } else {
            val media = (0 until files.itemCount)
                .mapNotNull { files.peek(it) }
                .filter { file ->
                    when (filter) {
                        CollectionMediaFilter.ALL ->
                            file.category == FileCategory.IMAGE || file.category == FileCategory.VIDEO
                        CollectionMediaFilter.PHOTOS -> file.category == FileCategory.IMAGE
                        CollectionMediaFilter.VIDEOS -> file.category == FileCategory.VIDEO
                        CollectionMediaFilter.ALBUMS -> false
                    }
                }
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = contentPadding,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(count = media.size, key = { media[it].id }) { index ->
                    val file = media[index]
                    FileGridItem(
                        file = file,
                        selected = file.id in selection,
                        checked = file.id in selection,
                        compact = true,
                        onClick = {
                            if (selection.isNotEmpty()) onToggleFile(file.id) else onOpenFile(file)
                        },
                        onLongClick = { onToggleFile(file.id) }
                    )
                }
            }
        }
    }
}
