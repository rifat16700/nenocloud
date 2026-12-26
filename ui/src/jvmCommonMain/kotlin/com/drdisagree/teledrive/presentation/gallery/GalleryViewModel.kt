package com.drdisagree.teledrive.presentation.gallery

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.map
import com.drdisagree.teledrive.core.common.AppError
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.media.FacePerson
import com.drdisagree.teledrive.core.media.FaceRecognitionBridge
import com.drdisagree.teledrive.core.files.NaturalOrder
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.DriveFolder
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.GalleryDay
import com.drdisagree.teledrive.domain.model.GalleryEntry
import com.drdisagree.teledrive.domain.model.MediaAlbum
import com.drdisagree.teledrive.domain.model.SortDirection
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.SyncRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.domain.repository.TrashRepository
import com.drdisagree.teledrive.domain.usecase.MakeAvailableOfflineUseCase
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.common.ListPosition
import com.drdisagree.teledrive.presentation.common.folderPathOf
import com.drdisagree.teledrive.presentation.common.UiText
import com.drdisagree.teledrive.presentation.common.toUiText
import com.drdisagree.teledrive.presentation.components.GridZoomLevel
import com.drdisagree.teledrive.presentation.components.FileInfoTarget
import com.drdisagree.teledrive.presentation.components.MAX_GRID_COLUMNS
import com.drdisagree.teledrive.presentation.components.MIN_GRID_COLUMNS
import com.drdisagree.teledrive.presentation.components.SelectionCapabilities
import com.drdisagree.teledrive.presentation.components.zoomedIn
import com.drdisagree.teledrive.presentation.components.zoomedOut
import com.drdisagree.teledrive.presentation.files.CutItems
import com.drdisagree.teledrive.presentation.files.FileClipboard
import com.drdisagree.teledrive.presentation.collection.CollectionType
import com.drdisagree.teledrive.presentation.navigation.Route
import com.drdisagree.teledrive.presentation.preview.PreviewSequence
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.files_cut_count
import com.drdisagree.teledrive.resources.files_queued_for_download
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class GalleryViewModel(
    savedStateHandle: SavedStateHandle,
    private val fileRepository: FileRepository,
    private val trashRepository: TrashRepository,
    private val transferRepository: TransferRepository,
    private val settingsRepository: SettingsRepository,
    private val syncRepository: SyncRepository,
    private val makeAvailableOffline: MakeAvailableOfflineUseCase,
    private val clipboard: FileClipboard
) : ViewModel() {

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    private fun report(error: AppError) {
        _messages.tryEmit(error.toUiText())
    }

    private fun AppResult<*>.reportFailure() {
        if (this is AppResult.Failure) report(error)
    }

    private val route: Route.GalleryAlbum? = runCatching {
        savedStateHandle.toRoute<Route.GalleryAlbum>()
    }.getOrNull()

    private val albumFolderId: String? = route?.folderId
    private val isAlbumView: Boolean = route != null
    private val favorites: Boolean = route?.favorites == true
    private val collection: CollectionType? = route?.collection?.let { name ->
        CollectionType.entries.firstOrNull { it.name == name }
    }

    private val tab = MutableStateFlow(GalleryTab.ALL)
    private val selectedFaceId = MutableStateFlow<String?>(null)
    private val people = MutableStateFlow<List<FacePerson>>(emptyList())
    private val scanningFaces = MutableStateFlow(false)
    private val sort = settingsRepository.preferences
        .map { it.gallerySortField to it.gallerySortDirection }
        .distinctUntilChanged()

    val listPosition = ListPosition(savedStateHandle)

    private val selection = MutableStateFlow<Set<String>>(emptySet())
    private var rangeBase: Set<String>? = null
    private val _allSelected = MutableStateFlow(false)
    private val _clickSelection = MutableStateFlow(false)
    val clickSelection: StateFlow<Boolean> = _clickSelection.asStateFlow()
    val allSelected: StateFlow<Boolean> = _allSelected.asStateFlow()

    private val spec: Flow<FileQuerySpec> = combine(
        tab,
        sort,
        settingsRepository.preferences,
        selectedFaceId
    ) { currentTab, (field, direction), prefs, activeFaceId ->
        FileQuerySpec(
            folderId = albumFolderId,
            filterByFolder = isAlbumView && !favorites && collection == null,
            categories = if (collection != null) {
                listOf(FileCategory.IMAGE, FileCategory.VIDEO)
            } else {
                when (currentTab) {
                    GalleryTab.PHOTOS -> listOf(FileCategory.IMAGE)
                    GalleryTab.VIDEOS -> listOf(FileCategory.VIDEO)
                    else -> listOf(FileCategory.IMAGE, FileCategory.VIDEO)
                }
            },
            favoritesOnly = favorites || collection == CollectionType.FAVORITES,
            hiddenOnly = collection == CollectionType.HIDDEN,
            archivedOnly = collection == CollectionType.ARCHIVED,
            availableOfflineOnly = collection == CollectionType.AVAILABLE_OFFLINE,
            showHidden = collection == CollectionType.HIDDEN,
            showArchived = collection == CollectionType.ARCHIVED,
            sortField = field,
            sortDirection = direction,
            galleryNormalOnly = !isAlbumView && !favorites && collection == null &&
                prefs.galleryNormalFoldersOnly,
            faceId = activeFaceId
        )
    }.distinctUntilChanged()

    private val albums: Flow<List<MediaAlbum>> = combine(
        settingsRepository.preferences
            .map { it.showHiddenFiles to it.showArchivedFiles }
            .distinctUntilChanged(),
        sort
    ) { _, currentSort -> currentSort }
        .flatMapLatest { (field, direction) ->
            if (isAlbumView) {
                flowOf(emptyList())
            } else {
                fileRepository.observeAlbums(showHidden = false, showArchived = false)
                    .map { list -> sortAlbums(list, field, direction) }
            }
        }

    private fun sortAlbums(
        albums: List<MediaAlbum>,
        field: FileSortField,
        direction: SortDirection
    ): List<MediaAlbum> {
        fun List<MediaAlbum>.byField(): List<MediaAlbum> {
            val sorted = when (field) {
                FileSortField.NAME ->
                    sortedWith(compareBy { NaturalOrder.key(it.name.orEmpty()) })

                else -> sortedBy { it.latestAt }
            }
            return if (direction == SortDirection.DESCENDING) sorted.reversed() else sorted
        }
        // Pinned albums stay on top whichever direction is chosen.
        val (pinned, rest) = albums.partition { it.isPinned }
        return pinned.byField() + rest.byField()
    }

    /** The Favorites album shown first in the album grid, like the official app. */
    private val favoritesAlbum: Flow<MediaAlbum?> = if (isAlbumView) {
        flowOf(null)
    } else {
        fileRepository.observeFiles(
            FileQuerySpec(
                favoritesOnly = true,
                categories = listOf(FileCategory.IMAGE, FileCategory.VIDEO),
                showArchived = false,
                showHidden = false,
                sortField = FileSortField.DATE_TAKEN,
                sortDirection = SortDirection.DESCENDING
            )
        ).map { items ->
            val first = items.firstOrNull() ?: return@map null
            MediaAlbum(
                folderId = FAVORITES_ALBUM_ID,
                name = "Favorites",
                itemCount = items.size,
                coverFileId = first.id,
                latestAt = first.createdAt
            )
        }
    }

    private val albumsWithFavorites: Flow<List<MediaAlbum>> =
        combine(albums, favoritesAlbum) { list, favorite ->
            list + listOfNotNull(favorite) + listOf(
                MediaAlbum(OFFLINE_ALBUM_ID, "Offline files", -1, null, Long.MIN_VALUE),
                MediaAlbum(ARCHIVED_ALBUM_ID, "Archive", -1, null, Long.MIN_VALUE),
                MediaAlbum(HIDDEN_ALBUM_ID, "Hidden", -1, null, Long.MIN_VALUE),
                MediaAlbum(TRANSFERS_ALBUM_ID, "Transfer history", -1, null, Long.MIN_VALUE),
                MediaAlbum(TRASH_ALBUM_ID, "Trash", -1, null, Long.MIN_VALUE)
            )
        }

    val previewSequence: StateFlow<PreviewSequence> = combine(tab, sort) { current, (field, dir) ->
        PreviewSequence(
            folderId = albumFolderId,
            filterByFolder = isAlbumView && !favorites && collection == null,
            categories = if (collection != null) {
                listOf(FileCategory.IMAGE, FileCategory.VIDEO)
            } else {
                when (current) {
                    GalleryTab.PHOTOS -> listOf(FileCategory.IMAGE)
                    GalleryTab.VIDEOS -> listOf(FileCategory.VIDEO)
                    else -> listOf(FileCategory.IMAGE, FileCategory.VIDEO)
                }
            },
            favoritesOnly = favorites || collection == CollectionType.FAVORITES,
            hiddenOnly = collection == CollectionType.HIDDEN,
            archivedOnly = collection == CollectionType.ARCHIVED,
            availableOfflineOnly = collection == CollectionType.AVAILABLE_OFFLINE,
            sortField = field,
            sortDirection = dir
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PreviewSequence())

    val pagedMedia: Flow<PagingData<GalleryListItem>> = spec
        .flatMapLatest { current ->
            pagedItems(current)
        }
        .cachedIn(viewModelScope)

    private val selectionCapabilities: Flow<Pair<Set<String>, SelectionCapabilities>> = selection
        .flatMapLatest { ids ->
            flow {
                emit(ids to SelectionCapabilities.of(fileRepository.getFiles(ids.toList())))
            }
        }

    private val faceUiState = combine(people, selectedFaceId, scanningFaces) { list, active, scanning ->
        Triple(list, active, scanning)
    }

    init {
        refreshPeople()
    }

    val uiState: StateFlow<GalleryUiState> = combine(
        tab,
        sort,
        selectionCapabilities,
        settingsRepository.preferences
            .map { it.galleryGridSize to it.albumGridSize }
            .distinctUntilChanged(),
        combine(
            albumsWithFavorites,
            settingsRepository.preferences.map { it.galleryViewMode }.distinctUntilChanged(),
            faceUiState
        ) { albumList, mode, faceState -> Triple(albumList, mode, faceState) }
    ) { currentTab, (field, direction), selectionState, sizes, extras ->
        val (selected, capabilities) = selectionState
        val (albumList, mode, faceState) = extras
        val (peopleList, activeFaceId, isScanningFaces) = faceState
        val (gridSize, albumGridSize) = sizes
        GalleryUiState(
            tab = currentTab,
            albums = albumList,
            albumTitle = route?.title,
            viewMode = mode,
            isAlbumView = isAlbumView,
            gridSize = gridSize,
            albumGridSize = albumGridSize,
            sortField = field,
            sortDirection = direction,
            selection = selected,
            capabilities = capabilities,
            loaded = true,
            people = peopleList,
            selectedFaceId = activeFaceId,
            scanningFaces = isScanningFaces
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GalleryUiState())

    val days: StateFlow<List<GalleryDay>> = spec
        .flatMapLatest { current ->
            if (current.isDated()) fileRepository.galleryDays(current) else flowOf(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private fun FileQuerySpec.isDated(): Boolean =
        sortField == FileSortField.DATE_TAKEN || sortField == FileSortField.DATE_ADDED

    private fun pagedItems(spec: FileQuerySpec): Flow<PagingData<GalleryListItem>> {
        val scope = spec.categories.joinToString("+") { it.name }
        if (!spec.isDated()) {
            return fileRepository.pagedFiles(spec).map { data ->
                data.map<DriveFile, GalleryListItem> { GalleryListItem.Media(it, scope) }
            }
        }
        return fileRepository.pagedGallery(spec).map { data ->
            data.map { entry ->
                when (entry) {
                    GalleryEntry.PinnedHeader -> GalleryListItem.PinnedHeader(scope)
                    is GalleryEntry.Day -> GalleryListItem.DayHeader(entry.dayStartMillis, scope)
                    is GalleryEntry.Item -> GalleryListItem.Media(entry.file, scope)
                }
            }
        }
    }

    private fun timestampFor(file: DriveFile, sortField: FileSortField): Long =
        if (sortField == FileSortField.DATE_ADDED) file.addedAt else file.createdAt

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    fun refresh() {
        if (_refreshing.value) return
        _refreshing.update { true }
        refreshPeople()
        viewModelScope.launch {
            val startedAt = System.currentTimeMillis()
            syncRepository.fullResync()
            val elapsed = System.currentTimeMillis() - startedAt
            if (elapsed < MIN_REFRESH_VISIBLE_MS) delay((MIN_REFRESH_VISIBLE_MS - elapsed).milliseconds)
            _refreshing.update { false }
        }
    }

    fun selectFace(faceId: String?) {
        clearSelection()
        selectedFaceId.update { current ->
            if (faceId == null || current == faceId) null else faceId
        }
    }

    fun renameFace(faceId: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val renamed = withContext(Dispatchers.IO) {
                FaceRecognitionBridge.recognizer?.renamePerson(faceId, clean) == true
            }
            if (renamed) {
                refreshPeople()
                _messages.tryEmit(UiText.Plain("Renamed person to $clean"))
            }
        }
    }

    fun savePersonProfile(person: FacePerson) {
        val cleanName = person.name.trim().ifEmpty { person.id }
        val updated = person.copy(
            name = cleanName,
            phone = person.phone.trim(),
            email = person.email.trim(),
            address = person.address.trim(),
            relationship = person.relationship.trim(),
            birthday = person.birthday.trim(),
            notes = person.notes.trim()
        )
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                FaceRecognitionBridge.recognizer?.updatePersonProfile(updated) == true
            }
            if (saved) {
                refreshPeople()
                _messages.tryEmit(UiText.Plain("Saved profile for $cleanName"))
            }
        }
    }

    fun scanFacesNow() {
        if (scanningFaces.value) return
        scanningFaces.value = true
        viewModelScope.launch {
            val tagged = withContext(Dispatchers.IO) {
                runCatching { fileRepository.scanLocalMediaFaces() }.getOrDefault(0)
            }
            refreshPeople()
            scanningFaces.value = false
            _messages.tryEmit(
                UiText.Plain(
                    if (tagged > 0) "Face scan finished: tagged $tagged item(s)"
                    else "Face scan complete: no new faces found"
                )
            )
        }
    }

    private fun refreshPeople() {
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) {
                runCatching { FaceRecognitionBridge.recognizer?.listPeople().orEmpty() }
                    .getOrDefault(emptyList())
            }
            people.value = list
        }
    }

    fun setTab(value: GalleryTab) {
        clearSelection()
        tab.update { value }
    }

    fun setSort(field: FileSortField, direction: SortDirection) {
        viewModelScope.launch {
            settingsRepository.update {
                it.copy(gallerySortField = field, gallerySortDirection = direction)
            }
        }
    }

    fun zoomIn() = applyZoom(GridZoomLevel::zoomedIn)

    fun zoomOut() = applyZoom(GridZoomLevel::zoomedOut)

    fun zoomAlbumsIn() = stepAlbumColumns(-1)

    fun zoomAlbumsOut() = stepAlbumColumns(1)

    private fun stepAlbumColumns(step: Int) {
        viewModelScope.launch {
            settingsRepository.update { prefs ->
                prefs.copy(
                    albumGridSize = (prefs.albumGridSize + step)
                        .coerceIn(MIN_GRID_COLUMNS, MAX_GRID_COLUMNS)
                )
            }
        }
    }

    private fun applyZoom(transform: (GridZoomLevel) -> GridZoomLevel) {
        viewModelScope.launch {
            settingsRepository.update { prefs ->
                val next = transform(GridZoomLevel(prefs.galleryViewMode, prefs.galleryGridSize))
                prefs.copy(galleryViewMode = next.viewMode, galleryGridSize = next.gridSize)
            }
        }
    }

    fun toggleSelection(id: String) {
        _allSelected.update { false }
        _clickSelection.update { false }
        selection.update { if (id in it) it - id else it + id }
    }

    fun clearSelection() {
        _allSelected.update { false }
        selection.update { emptySet() }
    }

    fun hasSelection(): Boolean = selection.value.isNotEmpty()

    fun selectAll() {
        viewModelScope.launch {
            selection.update { fileRepository.fileIds(spec.first()).toSet() }
            _allSelected.update { true }
            _clickSelection.update { false }
        }
    }

    fun selectOnly(id: String, byClick: Boolean) {
        _allSelected.update { false }
        _clickSelection.update { byClick }
        selection.update { setOf(id) }
    }

    fun selectRange(ids: List<String>) {
        _allSelected.update { false }
        _clickSelection.update { false }
        selection.update { ids.toSet() }
    }

    fun startRangeSelection() {
        rangeBase = selection.value
    }

    fun extendRangeSelection(ids: List<String>) {
        val base = rangeBase ?: return
        _allSelected.update { false }
        _clickSelection.update { false }
        selection.update { base + ids }
    }

    fun endRangeSelection() {
        rangeBase = null
    }

    suspend fun childFolders(parentId: String?): List<DriveFolder> =
        fileRepository.observeFolders(parentId, showHidden = true, showArchived = true).first()

    suspend fun createFolderIn(parentId: String?, name: String): Boolean =
        when (val result = fileRepository.createFolder(parentId, name)) {
            is AppResult.Success -> true
            is AppResult.Failure -> {
                report(result.error)
                false
            }
        }

    fun moveSelected(targetFolderId: String?) {
        val ids = selection.value.toList()
        clearSelection()
        if (ids.isEmpty()) return
        viewModelScope.launch { fileRepository.moveFiles(ids, targetFolderId).reportFailure() }
    }

    fun cutSelected() {
        val ids = selection.value.toList()
        if (ids.isEmpty()) return
        clearSelection()
        clipboard.cut(CutItems(ids, emptyList()))
        _messages.tryEmit(UiText.Resource(Res.string.files_cut_count, ids.size))
    }

    fun trashSelected() {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch { trashRepository.moveFilesToTrash(ids).reportFailure() }
    }

    fun downloadSelected() {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch {
            ids.forEach { transferRepository.enqueueDownload(it).reportFailure() }
        }
    }

    fun uploadSelected() {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch {
            ids.forEach { transferRepository.enqueueUpload(it).reportFailure() }
        }
    }

    private val _renameTarget = MutableStateFlow<DriveFile?>(null)
    val renameTarget: StateFlow<DriveFile?> = _renameTarget.asStateFlow()

    fun requestRenameSelected() {
        requestRename(selection.value.singleOrNull() ?: return)
    }

    fun requestRename(id: String) {
        viewModelScope.launch { _renameTarget.value = fileRepository.getFile(id) }
    }

    private val _albumFolder = MutableStateFlow<DriveFolder?>(null)
    val albumFolder: StateFlow<DriveFolder?> = _albumFolder.asStateFlow()

    private val _albumRename = MutableStateFlow<DriveFolder?>(null)
    val albumRename: StateFlow<DriveFolder?> = _albumRename.asStateFlow()

    private val _albumInfo = MutableStateFlow<DriveFolder?>(null)
    val albumInfo: StateFlow<DriveFolder?> = _albumInfo.asStateFlow()

    private val _infoTarget = MutableStateFlow<FileInfoTarget?>(null)
    val infoTarget: StateFlow<FileInfoTarget?> = _infoTarget.asStateFlow()

    fun showInfoForSelection() {
        val id = selection.value.singleOrNull() ?: return
        viewModelScope.launch {
            val file = fileRepository.getFiles(listOf(id)).firstOrNull() ?: return@launch
            _infoTarget.value = FileInfoTarget(file, fileRepository.folderPathOf(file.folderId))
        }
        clearSelection()
    }

    fun dismissInfo() {
        _infoTarget.value = null
    }

    fun openAlbumMenu(folderId: String) {
        viewModelScope.launch { _albumFolder.value = fileRepository.getFolderWithCounts(folderId) }
    }

    fun dismissAlbumMenu() {
        _albumFolder.value = null
    }

    fun downloadAlbum(folderId: String) {
        viewModelScope.launch {
            val ids = fileRepository.fileIdsInTree(folderId)
            ids.forEach { transferRepository.enqueueDownload(it).reportFailure() }
            if (ids.isNotEmpty()) {
                _messages.tryEmit(UiText.Resource(Res.string.files_queued_for_download, ids.size))
            }
        }
    }

    fun setAlbumFavorite(folderId: String, favorite: Boolean) {
        viewModelScope.launch { fileRepository.setFolderFavorite(folderId, favorite) }
    }

    fun setAlbumPinned(folderId: String, pinned: Boolean) {
        viewModelScope.launch { fileRepository.setFolderPinned(folderId, pinned) }
    }

    fun setAlbumAvailableOffline(folderId: String, available: Boolean) {
        viewModelScope.launch {
            val queued = makeAvailableOffline(emptyList(), listOf(folderId), available)
            if (queued > 0) {
                _messages.tryEmit(UiText.Resource(Res.string.files_queued_for_download, queued))
            }
        }
    }

    fun setAlbumHidden(folderId: String, hidden: Boolean) {
        viewModelScope.launch { fileRepository.setFolderHidden(folderId, hidden) }
    }

    fun setAlbumArchived(folderId: String, archived: Boolean) {
        viewModelScope.launch { fileRepository.setFolderArchived(folderId, archived) }
    }

    fun requestAlbumRename(folder: DriveFolder) {
        _albumRename.value = folder
    }

    fun dismissAlbumRename() {
        _albumRename.value = null
    }

    fun confirmAlbumRename(newName: String) {
        val folder = _albumRename.value ?: return
        _albumRename.value = null
        viewModelScope.launch { fileRepository.renameFolder(folder.id, newName).reportFailure() }
    }

    fun trashAlbum(folderId: String) {
        viewModelScope.launch { trashRepository.moveFolderToTrash(folderId).reportFailure() }
    }

    fun showAlbumInfo(folder: DriveFolder) {
        _albumInfo.value = folder
    }

    fun dismissAlbumInfo() {
        _albumInfo.value = null
    }

    fun dismissRename() {
        _renameTarget.value = null
    }

    fun confirmRename(newName: String) {
        val target = _renameTarget.value ?: return
        _renameTarget.value = null
        clearSelection()
        viewModelScope.launch { fileRepository.renameFile(target.id, newName).reportFailure() }
    }

    fun favoriteSelected(favorite: Boolean) {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch { fileRepository.setFilesFavorite(ids, favorite) }
    }

    fun pinSelected(pinned: Boolean) {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch { fileRepository.setFilesPinned(ids, pinned) }
    }

    fun setSelectedAvailableOffline(available: Boolean) {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch {
            val queued = makeAvailableOffline(ids, available = available)
            if (queued > 0) {
                _messages.tryEmit(UiText.Resource(Res.string.files_queued_for_download, queued))
            }
        }
    }

    fun hideSelected(hidden: Boolean) {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch { fileRepository.setFilesHidden(ids, hidden) }
    }

    fun archiveSelected(archived: Boolean) {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch { fileRepository.setFilesArchived(ids, archived) }
    }

    companion object {
        private const val MIN_REFRESH_VISIBLE_MS = 700L
    }
}
