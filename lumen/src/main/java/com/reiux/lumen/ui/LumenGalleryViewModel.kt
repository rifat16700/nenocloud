package com.reiux.lumen.ui

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil3.ImageLoader
import com.reiux.lumen.LumenDownloadTracker
import com.reiux.lumen.LumenEngine
import com.reiux.lumen.data.model.GoogleAccount
import com.reiux.lumen.data.network.GPhotosVideoQuality
import com.reiux.lumen.data.network.GooglePhotosItemDetails
import com.reiux.lumen.data.network.GooglePhotosQuota
import com.reiux.lumen.data.network.GooglePhotosWebAlbum
import com.reiux.lumen.data.network.GooglePhotosWebClient
import com.reiux.lumen.data.network.GooglePhotosWebItem
import com.reiux.lumen.data.network.WebLibrarySource
import com.reiux.lumen.data.network.WebSessionAuthRequiredException
import com.reiux.lumen.util.AuthFailureException
import com.reiux.lumen.util.LumenLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import okio.Buffer
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.drdisagree.teledrive.core.files.FileNameUtils

enum class GPhotosGalleryTab(val label: String) {
    ALL("All"),
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    ALBUMS("Albums")
}

/** Thumbnail resolution used by the G-photos grid. */
enum class GPhotosThumbnailQuality(val label: String, val thumbPx: Int) {
    LOW("Low", 240),
    MEDIUM("Medium", 480),
    HIGH("High", 720);

    companion object {
        const val PREFS_NAME = "lumen_gphotos_gallery_prefs"
        private const val KEY = "thumbnail_quality"

        fun read(prefs: SharedPreferences): GPhotosThumbnailQuality {
            val raw = prefs.getString(KEY, null) ?: return HIGH
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: HIGH
        }

        fun write(prefs: SharedPreferences, quality: GPhotosThumbnailQuality) {
            prefs.edit().putString(KEY, quality.name).apply()
        }
    }
}

enum class GPhotosExploreSection(val label: String, val searchQuery: String? = null) {
    LIBRARY("Library"),
    FAVORITES("Favorites"),
    RECENT("Recently added"),
    ARCHIVE("Archive"),
    TRASH("Trash"),
    SCREENSHOTS("Screenshots", "Screenshots"),
    SELFIES("Selfies", "Selfies"),
    DOCUMENTS("Documents", "Documents"),
    NATURE("Nature", "Nature"),
    FOOD("Food", "Food")
}

data class GPhotosGalleryUiState(
    val tab: GPhotosGalleryTab = GPhotosGalleryTab.ALL,
    val explore: GPhotosExploreSection = GPhotosExploreSection.LIBRARY,
    val searchQuery: String = "",
    val submittedQuery: String? = null,
    val searchOpen: Boolean = false,
    val activeAlbum: GooglePhotosWebAlbum? = null,
    val rawItems: List<GooglePhotosWebItem> = emptyList(),
    val albums: List<GooglePhotosWebAlbum> = emptyList(),
    val loadingAlbumsForPicker: Boolean = false,
    val nextPageId: String? = null,
    val albumsNextPageId: String? = null,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val refreshing: Boolean = false,
    val needsWebAuthEmail: String? = null,
    val error: String? = null,
    val gridColumns: Int = 3,
    val selection: Set<String> = emptySet(),
    val quota: GooglePhotosQuota? = null,
    val showQuotaDialog: Boolean = false,
    val viewerIndex: Int? = null,
    val itemDetails: GooglePhotosItemDetails? = null,
    val loadingDetails: Boolean = false,
    val busyActionMessage: String? = null,
    val preferredVideoQuality: GPhotosVideoQuality = GPhotosVideoQuality.AUTO,
    val thumbnailQuality: GPhotosThumbnailQuality = GPhotosThumbnailQuality.HIGH
) {
    val visibleItems: List<GooglePhotosWebItem>
        get() = when (tab) {
            GPhotosGalleryTab.PHOTOS -> rawItems.filter { !it.isVideo }
            GPhotosGalleryTab.VIDEOS -> rawItems.filter { it.isVideo }
            else -> rawItems
        }

    val isAlbumDrilldown: Boolean get() = activeAlbum != null
    val selectionMode: Boolean get() = selection.isNotEmpty()
    val inTrash: Boolean
        get() = explore == GPhotosExploreSection.TRASH &&
            activeAlbum == null &&
            submittedQuery == null
}

class LumenGalleryViewModel(application: Application) : AndroidViewModel(application) {
    private val engine = LumenEngine.get(application)
    private val accountRepo = engine.accountRepository
    val webClient: GooglePhotosWebClient = engine.photosWebClient
    private val galleryPrefs: SharedPreferences =
        application.getSharedPreferences("lumen_gphotos_gallery_prefs", Context.MODE_PRIVATE)
    private val galleryPrefsListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            _uiState.update {
                it.copy(
                    thumbnailQuality = GPhotosThumbnailQuality.read(galleryPrefs),
                    preferredVideoQuality = GPhotosVideoQuality.fromLabel(
                        galleryPrefs.getString("preferred_video_quality", null)
                    )
                )
            }
        }

    val accounts: StateFlow<List<GoogleAccount>> = accountRepo.accounts
    val selectedAccount: StateFlow<GoogleAccount?> = accountRepo.selectedAccount
        .stateIn(viewModelScope, SharingStarted.Eagerly, accountRepo.selectedAccount.value)

    private val _uiState = MutableStateFlow(
        GPhotosGalleryUiState(
            preferredVideoQuality = GPhotosVideoQuality.fromLabel(
                galleryPrefs.getString("preferred_video_quality", null)
            ),
            thumbnailQuality = GPhotosThumbnailQuality.read(galleryPrefs)
        )
    )
    val uiState: StateFlow<GPhotosGalleryUiState> = _uiState.asStateFlow()

    val authenticatedImageLoader: ImageLoader get() = engine.gphotosImageLoader

    private val unregisterCacheHook = engine.registerCacheClearHook { clearLocalCaches() }
    private var rangeBase: Set<String>? = null
    private var prefetchJob: Job? = null

    override fun onCleared() {
        galleryPrefs.unregisterOnSharedPreferenceChangeListener(galleryPrefsListener)
        unregisterCacheHook()
        super.onCleared()
    }

    fun setPreferredVideoQuality(qualityLabel: String) {
        val chosen = GPhotosVideoQuality.fromLabel(qualityLabel)
        galleryPrefs.edit().putString("preferred_video_quality", chosen.label).apply()
        _uiState.update { it.copy(preferredVideoQuality = chosen) }
    }

    fun setThumbnailQuality(quality: GPhotosThumbnailQuality) {
        GPhotosThumbnailQuality.write(galleryPrefs, quality)
        _uiState.update { it.copy(thumbnailQuality = quality) }
    }

    fun fastVideoUrlsFor(item: GooglePhotosWebItem): List<String> =
        webClient.getCachedVideoStreamUrls(
            selectedAccount.value?.email,
            item,
            _uiState.value.preferredVideoQuality
        )

    suspend fun resolveFallbackVideoUrls(item: GooglePhotosWebItem): List<String> {
        val account = selectedAccount.value ?: accountRepo.accounts.value.firstOrNull()
            ?: return emptyList()
        return runCatching {
            webClient.prefetchVideoUrls(
                account = account,
                item = item,
                quality = _uiState.value.preferredVideoQuality
            )
        }.getOrDefault(emptyList())
    }

    private fun prefetchViewerVideos(index: Int) {
        val account = selectedAccount.value ?: return
        val items = _uiState.value.visibleItems
        val targets = listOfNotNull(
            items.getOrNull(index),
            items.getOrNull(index + 1),
            items.getOrNull(index - 1)
        ).filter { it.isVideo }
        if (targets.isEmpty()) return
        val quality = _uiState.value.preferredVideoQuality
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch {
            targets.forEach { target ->
                runCatching { webClient.prefetchVideoUrls(account, target, quality) }
            }
        }
    }

    fun clearLocalCaches() {
        runCatching { authenticatedImageLoader.memoryCache?.clear() }
        runCatching {
            File(getApplication<Application>().cacheDir, "lumen_gphotos_fetcher_cache").deleteRecursively()
        }
        webClient.clearCachedSessions()
    }

    private var loadJob: Job? = null
    private var loadMoreJob: Job? = null
    private var loadGeneration = 0
    private var lastLoadedKey: String? = null

    init {
        galleryPrefs.registerOnSharedPreferenceChangeListener(galleryPrefsListener)
        viewModelScope.launch {
            accountRepo.selectedAccount
                .distinctUntilChangedBy { it?.email }
                .collectLatest { acc ->
                    if (acc == null) {
                        _uiState.update {
                            GPhotosGalleryUiState(
                                loading = false,
                                needsWebAuthEmail = null,
                                error = null,
                                preferredVideoQuality = it.preferredVideoQuality,
                                thumbnailQuality = it.thumbnailQuality
                            )
                        }
                        lastLoadedKey = null
                    } else if (lastLoadedKey != acc.email) {
                        lastLoadedKey = acc.email
                        _uiState.update {
                            it.copy(
                                activeAlbum = null,
                                rawItems = emptyList(),
                                albums = emptyList(),
                                nextPageId = null,
                                albumsNextPageId = null,
                                selection = emptySet(),
                                viewerIndex = null,
                                itemDetails = null,
                                quota = null
                            )
                        }
                        viewModelScope.launch {
                            webClient.warmupConnection(acc)
                        }
                        reload(forceRefresh = false)
                    }
                }
        }
    }

    fun selectAccount(email: String) {
        accountRepo.selectAccount(email)
    }

    fun setTab(tab: GPhotosGalleryTab) {
        if (_uiState.value.tab == tab && _uiState.value.activeAlbum == null) return
        _uiState.update {
            it.copy(
                tab = tab,
                activeAlbum = null,
                selection = emptySet()
            )
        }
        when (tab) {
            GPhotosGalleryTab.ALBUMS -> if (_uiState.value.albums.isEmpty()) loadAlbums(refresh = false)
            else -> if (_uiState.value.rawItems.isEmpty()) reload(forceRefresh = false)
        }
    }

    fun selectExplore(section: GPhotosExploreSection) {
        loadGeneration++
        loadMoreJob?.cancel()
        _uiState.update {
            it.copy(
                explore = section,
                submittedQuery = section.searchQuery,
                searchQuery = section.searchQuery.orEmpty(),
                searchOpen = if (section.searchQuery != null) it.searchOpen else false,
                activeAlbum = null,
                tab = if (it.tab == GPhotosGalleryTab.ALBUMS) GPhotosGalleryTab.ALL else it.tab,
                rawItems = emptyList(),
                nextPageId = null,
                selection = emptySet(),
                viewerIndex = null,
                itemDetails = null,
                loadingDetails = false,
                busyActionMessage = null,
                error = null
            )
        }
        reload(forceRefresh = false)
    }

    fun toggleSearchBar(open: Boolean) {
        _uiState.update {
            it.copy(
                searchOpen = open,
                searchQuery = if (!open) "" else it.searchQuery
            )
        }
        if (!open && _uiState.value.submittedQuery != null) {
            _uiState.update {
                it.copy(
                    submittedQuery = null,
                    explore = GPhotosExploreSection.LIBRARY,
                    rawItems = emptyList(),
                    nextPageId = null
                )
            }
            reload(forceRefresh = false)
        }
    }

    fun updateSearchInput(value: String) {
        _uiState.update { it.copy(searchQuery = value) }
    }

    fun submitSearch(queryOverride: String? = null) {
        val q = (queryOverride ?: _uiState.value.searchQuery).trim()
        if (q.isBlank()) {
            selectExplore(GPhotosExploreSection.LIBRARY)
            return
        }
        _uiState.update {
            it.copy(
                searchQuery = q,
                submittedQuery = q,
                tab = if (it.tab == GPhotosGalleryTab.ALBUMS) GPhotosGalleryTab.ALL else it.tab,
                activeAlbum = null,
                rawItems = emptyList(),
                nextPageId = null,
                selection = emptySet(),
                error = null
            )
        }
        reload(forceRefresh = true)
    }

    fun openAlbum(album: GooglePhotosWebAlbum) {
        _uiState.update {
            it.copy(
                activeAlbum = album,
                tab = GPhotosGalleryTab.ALL,
                rawItems = emptyList(),
                nextPageId = null,
                selection = emptySet(),
                error = null
            )
        }
        reload(forceRefresh = true)
    }

    fun closeAlbum() {
        if (_uiState.value.activeAlbum == null) return
        _uiState.update {
            it.copy(
                activeAlbum = null,
                tab = GPhotosGalleryTab.ALBUMS,
                rawItems = emptyList(),
                nextPageId = null,
                selection = emptySet()
            )
        }
        if (_uiState.value.albums.isEmpty()) {
            loadAlbums(refresh = false)
        }
    }

    fun zoomIn() {
        _uiState.update { it.copy(gridColumns = (it.gridColumns - 1).coerceAtLeast(2)) }
    }

    fun zoomOut() {
        _uiState.update { it.copy(gridColumns = (it.gridColumns + 1).coerceAtMost(5)) }
    }

    fun setGridColumns(cols: Int) {
        _uiState.update { it.copy(gridColumns = cols.coerceIn(2, 5)) }
    }

    fun onWebCookiesCaptured(email: String, cookiesByUrl: Map<String, String>) {
        webClient.importWebViewCookies(email, cookiesByUrl)
        _uiState.update { it.copy(needsWebAuthEmail = null, error = null) }
        reload(forceRefresh = true)
    }

    fun reconnectWebSession() {
        val account = selectedAccount.value ?: return
        webClient.invalidateSession(account.email, clearCookiesToo = true)
        _uiState.update { it.copy(needsWebAuthEmail = account.email, error = null) }
    }

    fun dismissWebAuthPrompt() {
        _uiState.update { it.copy(needsWebAuthEmail = null) }
    }

    fun reload(forceRefresh: Boolean = true) {
        val state = _uiState.value
        if (state.tab == GPhotosGalleryTab.ALBUMS && state.activeAlbum == null) {
            loadAlbums(refresh = forceRefresh)
            return
        }
        val account = selectedAccount.value ?: return
        loadGeneration++
        loadMoreJob?.cancel()
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    loading = it.rawItems.isEmpty() || !forceRefresh,
                    refreshing = forceRefresh && it.rawItems.isNotEmpty(),
                    error = null,
                    needsWebAuthEmail = null
                )
            }
            runCatching {
                fetchPage(account, state, pageId = null)
            }.onSuccess { page ->
                _uiState.update { cur ->
                    val items = page.items.distinctBy { it.mediaKey }
                    cur.copy(
                        rawItems = items,
                        viewerIndex = cur.viewerIndex?.takeIf { it in items.indices },
                        itemDetails = null,
                        nextPageId = page.nextPageId,
                        loading = false,
                        refreshing = false,
                        error = null,
                        needsWebAuthEmail = null
                    )
                }
            }.onFailure { err ->
                LumenLogger.w("GPhotosGallery") { "Load failed: ${err.message}" }
                handleLoadError(account.email, err, isMore = false)
            }
        }
    }

    fun loadMore() {
        val state = _uiState.value
        val account = selectedAccount.value ?: return
        if (state.tab == GPhotosGalleryTab.ALBUMS && state.activeAlbum == null) {
            val nextAlbumPage = state.albumsNextPageId ?: return
            if (state.loadingMore) return
            val generation = loadGeneration
            loadMoreJob?.cancel()
            loadMoreJob = viewModelScope.launch {
                _uiState.update { it.copy(loadingMore = true) }
                runCatching { webClient.getAlbums(account, nextAlbumPage) }
                    .onSuccess { page ->
                        if (generation != loadGeneration) {
                            _uiState.update { it.copy(loadingMore = false) }
                            return@onSuccess
                        }
                        _uiState.update {
                            val existing = it.albums.mapTo(HashSet()) { a -> a.mediaKey }
                            it.copy(
                                albums = it.albums + page.albums.filter { a -> a.mediaKey !in existing },
                                albumsNextPageId = page.nextPageId,
                                loadingMore = false
                            )
                        }
                    }
                    .onFailure { _uiState.update { it.copy(loadingMore = false) } }
            }
            return
        }
        val next = state.nextPageId ?: return
        if (state.loading || state.loadingMore) return
        val generation = loadGeneration
        loadMoreJob?.cancel()
        loadMoreJob = viewModelScope.launch {
            _uiState.update { it.copy(loadingMore = true) }
            runCatching { fetchPage(account, state, pageId = next) }
                .onSuccess { page ->
                    if (generation != loadGeneration) {
                        _uiState.update { it.copy(loadingMore = false) }
                        return@onSuccess
                    }
                    _uiState.update { cur ->
                        val existing = cur.rawItems.mapTo(HashSet()) { it.mediaKey }
                        cur.copy(
                            rawItems = cur.rawItems + page.items.filter { it.mediaKey !in existing },
                            nextPageId = page.nextPageId,
                            loadingMore = false
                        )
                    }
                }
                .onFailure { err ->
                    LumenLogger.w("GPhotosGallery") { "LoadMore failed: ${err.message}" }
                    _uiState.update { it.copy(loadingMore = false) }
                }
        }
    }

    private fun loadAlbums(refresh: Boolean) {
        val account = selectedAccount.value ?: return
        val generation = ++loadGeneration
        loadMoreJob?.cancel()
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    loading = it.albums.isEmpty() || !refresh,
                    refreshing = refresh && it.albums.isNotEmpty(),
                    error = null,
                    needsWebAuthEmail = null
                )
            }
            runCatching { webClient.getAlbums(account, pageId = null) }
                .onSuccess { page ->
                    if (generation != loadGeneration) return@onSuccess
                    _uiState.update {
                        it.copy(
                            albums = page.albums.distinctBy { a -> a.mediaKey },
                            albumsNextPageId = page.nextPageId,
                            loading = false,
                            refreshing = false,
                            error = null,
                            needsWebAuthEmail = null
                        )
                    }
                }
                .onFailure { err ->
                    handleLoadError(account.email, err, isMore = false)
                }
        }
    }

    private suspend fun fetchPage(
        account: GoogleAccount,
        state: GPhotosGalleryUiState,
        pageId: String?
    ) = when {
        state.activeAlbum != null -> webClient.getAlbumItems(
            account = account,
            albumMediaKey = state.activeAlbum.mediaKey,
            pageId = pageId,
            authKey = state.activeAlbum.authKey
        )
        !state.submittedQuery.isNullOrBlank() -> webClient.searchMedia(account, state.submittedQuery, pageId)
        state.explore == GPhotosExploreSection.FAVORITES -> webClient.getFavorites(account, pageId)
        state.explore == GPhotosExploreSection.RECENT -> webClient.getRecentlyAdded(account, pageId)
        state.explore == GPhotosExploreSection.ARCHIVE ->
            webClient.getLibraryTimeline(account, pageId, source = WebLibrarySource.ARCHIVE)
        state.explore == GPhotosExploreSection.TRASH -> webClient.getTrash(account, pageId)
        else -> webClient.getLibraryTimeline(account, pageId, source = WebLibrarySource.LIBRARY)
    }

    private fun handleLoadError(email: String, err: Throwable, isMore: Boolean) {
        if (err is WebSessionAuthRequiredException) {
            _uiState.update {
                it.copy(
                    loading = false,
                    loadingMore = false,
                    refreshing = false,
                    needsWebAuthEmail = email,
                    error = null
                )
            }
        } else if (!isMore) {
            _uiState.update {
                it.copy(
                    loading = false,
                    loadingMore = false,
                    refreshing = false,
                    error = err.message ?: "Failed to load Google Photos"
                )
            }
        }
    }

    // --- Selection & Actions ---
    fun toggleSelection(mediaKey: String) {
        _uiState.update { state ->
            val next = if (mediaKey in state.selection) {
                state.selection - mediaKey
            } else {
                state.selection + mediaKey
            }
            state.copy(selection = next)
        }
    }

    fun selectAllVisible() {
        _uiState.update { state ->
            state.copy(selection = state.visibleItems.mapTo(LinkedHashSet()) { it.mediaKey })
        }
    }

    fun clearSelection() {
        rangeBase = null
        _uiState.update { it.copy(selection = emptySet()) }
    }

    fun selectRange(mediaKeys: List<String>) {
        _uiState.update { it.copy(selection = mediaKeys.toSet()) }
    }

    fun startRangeSelection() {
        rangeBase = _uiState.value.selection
    }

    fun extendRangeSelection(mediaKeys: List<String>) {
        val base = rangeBase ?: return
        _uiState.update { it.copy(selection = base + mediaKeys) }
    }

    fun endRangeSelection() {
        rangeBase = null
    }

    fun ensureAlbumsLoaded(forceRefresh: Boolean = false) {
        val account = selectedAccount.value ?: return
        if (!forceRefresh && _uiState.value.albums.isNotEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(loadingAlbumsForPicker = true) }
            runCatching { webClient.getAlbums(account, pageId = null) }
                .onSuccess { page ->
                    page.albums.forEach { a ->
                        engine.settingsRepository.saveAlbumMediaKey(account.email, a.title, a.mediaKey)
                    }
                    _uiState.update {
                        it.copy(
                            albums = page.albums,
                            albumsNextPageId = page.nextPageId,
                            loadingAlbumsForPicker = false
                        )
                    }
                }
                .onFailure {
                    _uiState.update { it.copy(loadingAlbumsForPicker = false) }
                }
        }
    }

    private suspend fun <T> withBearerToken(
        account: GoogleAccount,
        block: suspend (String) -> T
    ): T {
        val token = engine.authClient.getBearerToken(account)
        return try {
            block(token)
        } catch (e: AuthFailureException) {
            if (e.kind == com.reiux.lumen.data.model.AuthFailureKind.TOKEN_EXPIRED) {
                engine.authClient.invalidateCache(account.email)
                val fresh = engine.authClient.getBearerToken(account)
                block(fresh)
            } else throw e
        }
    }

    fun addItemsToAlbum(items: List<GooglePhotosWebItem>, album: GooglePhotosWebAlbum) {
        val account = selectedAccount.value ?: return
        val keys = items.map { it.mediaKey }.distinct()
        if (keys.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(busyActionMessage = "Adding to \"${album.title}\"...") }
            runCatching {
                for (chunk in keys.chunked(200)) {
                    withBearerToken(account) { token ->
                        engine.photosClient.addMediaToAlbum(token, album.mediaKey, chunk)
                    }
                }
            }.onSuccess {
                _uiState.update { cur ->
                    val updatedAlbums = cur.albums.map {
                        if (it.mediaKey == album.mediaKey) it.copy(itemCount = it.itemCount + keys.size) else it
                    }
                    cur.copy(albums = updatedAlbums, selection = emptySet(), busyActionMessage = null)
                }
                showToast("Added ${keys.size} item(s) to \"${album.title}\"")
            }.onFailure { err ->
                _uiState.update { it.copy(busyActionMessage = null) }
                showToast("Failed adding to album: ${err.message}")
            }
        }
    }

    fun createAlbumAndAddItems(items: List<GooglePhotosWebItem>, title: String) {
        val account = selectedAccount.value ?: return
        val cleanTitle = title.trim()
        val keys = items.map { it.mediaKey }.distinct()
        if (cleanTitle.isBlank() || keys.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(busyActionMessage = "Creating \"$cleanTitle\"...") }
            runCatching {
                val createdKey = withBearerToken(account) { token ->
                    engine.photosClient.createAlbum(token, cleanTitle, initialMediaKey = keys.first())
                }
                val rest = keys.drop(1)
                for (chunk in rest.chunked(200)) {
                    withBearerToken(account) { token ->
                        engine.photosClient.addMediaToAlbum(token, createdKey, chunk)
                    }
                }
                engine.settingsRepository.saveAlbumMediaKey(account.email, cleanTitle, createdKey)
                GooglePhotosWebAlbum(
                    mediaKey = createdKey,
                    title = cleanTitle,
                    thumbUrl = items.first().thumbUrl,
                    itemCount = keys.size,
                    isShared = false
                )
            }.onSuccess { newAlbum ->
                _uiState.update { cur ->
                    cur.copy(
                        albums = listOf(newAlbum) + cur.albums,
                        selection = emptySet(),
                        busyActionMessage = null
                    )
                }
                showToast("Created \"$cleanTitle\" with ${keys.size} item(s)")
            }.onFailure { err ->
                _uiState.update { it.copy(busyActionMessage = null) }
                showToast("Failed creating album: ${err.message}")
            }
        }
    }

    fun openViewer(index: Int) {
        val safeIndex = index.takeIf { it in _uiState.value.visibleItems.indices } ?: return
        _uiState.update { it.copy(viewerIndex = safeIndex, itemDetails = null) }
        prefetchViewerVideos(safeIndex)
    }

    fun setViewerIndex(index: Int) {
        val safeIndex = index.takeIf { it in _uiState.value.visibleItems.indices } ?: return
        _uiState.update { it.copy(viewerIndex = safeIndex, itemDetails = null) }
        prefetchViewerVideos(safeIndex)
    }

    fun closeViewer() {
        _uiState.update { it.copy(viewerIndex = null, itemDetails = null, loadingDetails = false) }
    }

    fun loadDetailsFor(item: GooglePhotosWebItem) {
        val account = selectedAccount.value ?: return
        val album = _uiState.value.activeAlbum
        viewModelScope.launch {
            _uiState.update { it.copy(loadingDetails = true) }
            var details = runCatching {
                webClient.getItemDetails(account, item.mediaKey, album?.mediaKey, album?.authKey)
            }.getOrNull()
            // The metadata RPC often has no file name; the download response does.
            if (details != null && details.fileName.isNullOrBlank()) {
                val url = details.downloadUrl ?: details.downloadOriginalUrl
                val fetched = url?.let { webClient.fetchOriginalFileName(account, it) }
                if (!fetched.isNullOrBlank()) details = details.copy(fileName = fetched)
            }
            _uiState.update { it.copy(itemDetails = details, loadingDetails = false) }
        }
    }

    fun clearDetails() {
        _uiState.update { it.copy(itemDetails = null, loadingDetails = false) }
    }

    fun setItemDescription(item: GooglePhotosWebItem, description: String) {
        val account = selectedAccount.value ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(busyActionMessage = "Updating caption...") }
            runCatching { webClient.setDescription(account, item.dedupKey, description) }
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            itemDetails = it.itemDetails?.copy(description = description.ifBlank { null }),
                            busyActionMessage = null
                        )
                    }
                    showToast("Caption updated")
                }
                .onFailure {
                    _uiState.update { it.copy(busyActionMessage = null) }
                    showToast("Couldn't update caption: ${it.message}")
                }
        }
    }

    fun setItemTimestamp(item: GooglePhotosWebItem, timestampMs: Long) {
        val account = selectedAccount.value ?: return
        val timezoneOffset = _uiState.value.itemDetails?.timezoneOffsetSeconds
            ?: (java.util.TimeZone.getDefault().getOffset(timestampMs) / 1000)
        viewModelScope.launch {
            _uiState.update { it.copy(busyActionMessage = "Updating date...") }
            runCatching { webClient.setItemTimestamp(account, item.dedupKey, timestampMs, timezoneOffset) }
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            itemDetails = it.itemDetails?.copy(timestampMs = timestampMs),
                            busyActionMessage = null
                        )
                    }
                    showToast("Date updated")
                }
                .onFailure {
                    _uiState.update { it.copy(busyActionMessage = null) }
                    showToast("Couldn't update date: ${it.message}")
                }
        }
    }

    fun removeItemLocation(item: GooglePhotosWebItem) {
        val account = selectedAccount.value ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(busyActionMessage = "Removing location...") }
            runCatching { webClient.deleteGeoData(account, listOf(item.dedupKey)) }
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            itemDetails = it.itemDetails?.copy(locationName = null, latitude = null, longitude = null),
                            busyActionMessage = null
                        )
                    }
                    showToast("Location removed")
                }
                .onFailure {
                    _uiState.update { it.copy(busyActionMessage = null) }
                    showToast("Couldn't remove location: ${it.message}")
                }
        }
    }

    fun setItemLocation(item: GooglePhotosWebItem, latitude: Double, longitude: Double, placeName: String) {
        val account = selectedAccount.value ?: return
        val center = listOf((latitude * 1e7).toInt(), (longitude * 1e7).toInt())
        val deltaLat = (0.01 * 1e7).toInt()
        val deltaLng = (0.01 * 1e7).toInt()
        viewModelScope.launch {
            _uiState.update { it.copy(busyActionMessage = "Updating location...") }
            runCatching {
                webClient.setGeoData(
                    account = account,
                    dedupKeys = listOf(item.dedupKey),
                    centerPoint = center,
                    visiblePoint1 = listOf(center[0] - deltaLat, center[1] - deltaLng),
                    visiblePoint2 = listOf(center[0] + deltaLat, center[1] + deltaLng),
                    scale = 100,
                    googlePlaceId = ""
                )
            }
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            itemDetails = it.itemDetails?.copy(
                                locationName = placeName,
                                latitude = latitude,
                                longitude = longitude
                            ),
                            busyActionMessage = null
                        )
                    }
                    showToast("Location updated")
                }
                .onFailure {
                    _uiState.update { it.copy(busyActionMessage = null) }
                    showToast("Couldn't update location: ${it.message}")
                }
        }
    }

    fun openQuotaDialog() {
        val account = selectedAccount.value ?: return
        _uiState.update { it.copy(showQuotaDialog = true) }
        viewModelScope.launch {
            val quota = runCatching { webClient.getStorageQuota(account) }.getOrNull()
            _uiState.update { it.copy(quota = quota) }
        }
    }

    fun closeQuotaDialog() {
        _uiState.update { it.copy(showQuotaDialog = false) }
    }

    fun toggleFavorite(items: List<GooglePhotosWebItem>) {
        val account = selectedAccount.value ?: return
        if (items.isEmpty()) return
        val targetFav = items.any { !it.isFavorite }
        val keys = items.map { it.dedupKey }
        val mediaKeys = items.mapTo(HashSet()) { it.mediaKey }
        viewModelScope.launch {
            runCatching { webClient.setFavorite(account, keys, targetFav) }
                .onSuccess {
                    _uiState.update { state ->
                        state.copy(
                            rawItems = state.rawItems.map {
                                if (it.mediaKey in mediaKeys) it.copy(isFavorite = targetFav) else it
                            },
                            selection = emptySet()
                        )
                    }
                    showToast(if (targetFav) "Added to favorites" else "Removed from favorites")
                }
                .onFailure { showToast("Favorite update failed: ${it.message}") }
        }
    }

    fun toggleArchive(items: List<GooglePhotosWebItem>, archived: Boolean) {
        val account = selectedAccount.value ?: return
        if (items.isEmpty()) return
        val keys = items.map { it.dedupKey }
        val mediaKeys = items.mapTo(HashSet()) { it.mediaKey }
        viewModelScope.launch {
            runCatching { webClient.setArchive(account, keys, archived) }
                .onSuccess {
                    _uiState.update { state ->
                        val updated = if (state.explore == GPhotosExploreSection.LIBRARY && archived) {
                            state.rawItems.filterNot { it.mediaKey in mediaKeys }
                        } else if (state.explore == GPhotosExploreSection.ARCHIVE && !archived) {
                            state.rawItems.filterNot { it.mediaKey in mediaKeys }
                        } else {
                            state.rawItems.map {
                                if (it.mediaKey in mediaKeys) it.copy(isArchived = archived) else it
                            }
                        }
                        state.copy(rawItems = updated, selection = emptySet())
                    }
                    showToast(if (archived) "Moved to archive" else "Unarchived")
                }
                .onFailure { showToast("Archive failed: ${it.message}") }
        }
    }

    fun moveToTrash(items: List<GooglePhotosWebItem>) {
        val account = selectedAccount.value ?: return
        if (items.isEmpty()) return
        val keys = items.map { it.dedupKey }
        val mediaKeys = items.mapTo(HashSet()) { it.mediaKey }
        viewModelScope.launch {
            runCatching { webClient.moveToTrash(account, keys) }
                .onSuccess {
                    _uiState.update { state ->
                        state.copy(
                            rawItems = state.rawItems.filterNot { it.mediaKey in mediaKeys },
                            selection = emptySet(),
                            viewerIndex = null
                        )
                    }
                    showToast("Moved ${items.size} item(s) to trash")
                }
                .onFailure { showToast("Trash failed: ${it.message}") }
        }
    }

    fun restoreFromTrash(items: List<GooglePhotosWebItem>) {
        val account = selectedAccount.value ?: return
        if (items.isEmpty()) return
        val keys = items.map { it.dedupKey }
        val mediaKeys = items.mapTo(HashSet()) { it.mediaKey }
        viewModelScope.launch {
            runCatching { webClient.restoreFromTrash(account, keys) }
                .onSuccess {
                    _uiState.update { state ->
                        val updatedRaw = state.rawItems.filterNot { it.mediaKey in mediaKeys }
                        state.copy(
                            rawItems = updatedRaw,
                            selection = emptySet(),
                            viewerIndex = null,
                            itemDetails = null
                        )
                    }
                    showToast("Restored ${items.size} item(s)")
                }
                .onFailure { showToast("Restore failed: ${it.message}") }
        }
    }

    fun permanentlyDeleteFromTrash(items: List<GooglePhotosWebItem>) {
        val account = selectedAccount.value ?: return
        if (items.isEmpty()) return
        val keys = items.map { it.dedupKey }
        val mediaKeys = items.mapTo(HashSet()) { it.mediaKey }
        viewModelScope.launch {
            _uiState.update { it.copy(busyActionMessage = "Deleting permanently...") }
            runCatching { webClient.permanentlyDeleteFromTrash(account, keys) }
                .onSuccess {
                    _uiState.update { state ->
                        val updatedRaw = state.rawItems.filterNot { it.mediaKey in mediaKeys }
                        state.copy(
                            rawItems = updatedRaw,
                            selection = emptySet(),
                            viewerIndex = null,
                            itemDetails = null,
                            busyActionMessage = null
                        )
                    }
                    showToast("Permanently deleted ${items.size} item(s)")
                }
                .onFailure { err ->
                    _uiState.update { it.copy(busyActionMessage = null) }
                    showToast("Delete failed: ${err.message}")
                }
        }
    }

    fun downloadOrShareItem(item: GooglePhotosWebItem, shareAfter: Boolean) =
        downloadOrShareItems(listOf(item), shareAfter)

    /**
     * Saves or shares one or more G-photos items. Works the same for a single item and for
     * a multi-selection from the gallery overflow menu: every item is resolved to its own
     * download URL, saved items go to MediaStore, shared items are cached and handed to the
     * system chooser in one ACTION_SEND_MULTIPLE intent.
     */
    fun downloadOrShareItems(items: List<GooglePhotosWebItem>, shareAfter: Boolean) {
        if (items.isEmpty()) return
        val account = selectedAccount.value ?: return
        val count = items.size
        val app = getApplication<Application>()
        if (!shareAfter) {
            // Downloads are owned by the engine so they survive leaving the app and
            // resume after the process is killed.
            LumenEngine.get(app).downloadRepository.start(
                account = account,
                items = items,
                album = _uiState.value.activeAlbum
            )
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    busyActionMessage = if (count == 1) {
                        "Preparing copy to share..."
                    } else {
                        "Preparing $count items to share..."
                    }
                )
            }
            try {
                shareItems(account, items)
            } finally {
                _uiState.update { it.copy(busyActionMessage = null) }
            }
        }
    }

    private suspend fun shareItems(account: GoogleAccount, items: List<GooglePhotosWebItem>) {
        val ctx = getApplication<Application>()
        val result = runCatching {
            val uris = ArrayList<Uri>(items.size)
            val mimes = mutableSetOf<String>()
            for (item in items) {
                val (file, mime) = prepareShareCopy(account, item)
                mimes += mime
                uris += FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            }
            // Mixed photo/video selections need a wildcard type to keep every item shareable.
            uris to if (mimes.size == 1) mimes.first() else "*/*"
        }
        result.onSuccess { (uris, mime) ->
            val intent = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    type = mime
                    putExtra(Intent.EXTRA_STREAM, uris.first())
                }
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = mime
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                }
            }
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            val chooser = Intent.createChooser(intent, "Share from G-photos").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(chooser)
        }.onFailure { err ->
            showToast("Action failed: ${err.message}")
        }
    }

    /**
     * Downloads every item of [album] into a device folder named after the album
     * (`DCIM/The Cloud/<album title>`), keeping photos and videos together.
     */
    fun saveAlbumToDevice(album: GooglePhotosWebAlbum) {
        val account = selectedAccount.value ?: return
        LumenEngine.get(getApplication()).downloadRepository.startAlbum(account, album)
    }

    private suspend fun prepareShareCopy(
        account: GoogleAccount,
        item: GooglePhotosWebItem
    ): Pair<File, String> {
        val plan = LumenEngine.get(getApplication()).downloadRepository
            .resolveDownload(account, item, _uiState.value.activeAlbum)
        val shareDir = File(getApplication<Application>().cacheDir, "shared_gphotos").apply { mkdirs() }
        val target = webClient.openAuthenticatedDownload(account, plan.url) { input, _, _, headerName ->
            val name = FileNameUtils.sanitize(
                headerName?.takeIf { it.isNotBlank() } ?: plan.name
            )
            val file = File(shareDir, FileNameUtils.uniqueName(name) { File(shareDir, it).exists() })
            FileOutputStream(file).use { out -> input.copyTo(out) }
            plan.timestampMs?.let { file.setLastModified(it) }
            file
        }
        return target to plan.mime
    }

    private fun showToast(message: String) {
        viewModelScope.launch(Dispatchers.Main) {
            Toast.makeText(getApplication(), message, Toast.LENGTH_SHORT).show()
        }
    }
}
