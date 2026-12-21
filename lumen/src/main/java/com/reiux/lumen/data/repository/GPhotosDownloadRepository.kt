package com.reiux.lumen.data.repository

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.drdisagree.teledrive.core.files.FileNameUtils
import com.drdisagree.teledrive.presentation.copy.CopyDirection
import com.drdisagree.teledrive.presentation.copy.CopyHistoryUi
import com.drdisagree.teledrive.presentation.copy.CopyItemUi
import com.drdisagree.teledrive.presentation.copy.CopyRunUi
import com.drdisagree.teledrive.presentation.copy.CopyStage
import com.drdisagree.teledrive.presentation.copy.GPhotosCopyUiState
import com.reiux.lumen.LumenDownloadTracker
import com.reiux.lumen.data.model.GoogleAccount
import com.reiux.lumen.data.network.GooglePhotosWebAlbum
import com.reiux.lumen.data.network.GooglePhotosWebClient
import com.reiux.lumen.data.network.GooglePhotosWebItem
import com.reiux.lumen.service.GPhotosDownloadService
import com.reiux.lumen.util.LumenLogger
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Thrown when one download is cancelled from the status window. */
private class DownloadItemCancelled : Exception("Item cancelled")

/**
 * Saves G-photos media to the device (Pictures/Movies/DCIM -> "The Cloud") and keeps the
 * pending batch on disk.
 *
 * The work runs in its own scope, not a screen's: a download keeps going while the app is in
 * the background ([GPhotosDownloadService] holds the process) and, if the process is killed,
 * the remaining items resume on the next app start instead of disappearing. Progress is
 * published as [GPhotosCopyUiState] so the home card and copy status window are reused.
 */
class GPhotosDownloadRepository(
    private val context: Context,
    private val webClient: GooglePhotosWebClient,
    private val accountRepository: AccountRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = File(context.filesDir, "gphotos_downloads/queue.json")

    private val _state = MutableStateFlow(GPhotosCopyUiState())
    val state: StateFlow<GPhotosCopyUiState> = _state.asStateFlow()

    data class DownloadPlan(
        val url: String,
        val name: String,
        val mime: String,
        val timestampMs: Long?
    )

    private class PendingItem(
        val item: GooglePhotosWebItem,
        var done: Boolean = false
    )

    private class Batch(
        val accountEmail: String,
        val album: GooglePhotosWebAlbum?,
        val folder: String?,
        val items: MutableList<PendingItem>
    )

    private var batch: Batch? = null

    @Volatile private var running = false
    @Volatile private var paused = false
    private val cancelledItems = ConcurrentHashMap.newKeySet<String>()

    // ---------------------------------------------------------------------------------------
    // Controls
    // ---------------------------------------------------------------------------------------

    /** Resumes a batch interrupted by the process being killed. Called once at app start. */
    fun resumePending() {
        if (running) return
        val saved = load() ?: return
        if (saved.items.isNotEmpty() && saved.items.all { it.done }) {
            store.delete()
            return
        }
        if (saved.items.isEmpty() && saved.album == null) {
            store.delete()
            return
        }
        val account = accountRepository.accounts.value
            .firstOrNull { it.email.equals(saved.accountEmail, ignoreCase = true) }
        if (account == null) {
            LumenLogger.w(TAG) { "Dropping pending downloads: account ${saved.accountEmail} is gone" }
            store.delete()
            return
        }
        batch = saved
        LumenLogger.i(TAG) { "Resuming interrupted G-photos downloads" }
        publishRun(saved)
        LumenDownloadTracker.start(saved.items.count { !it.done })
        startService()
        running = true
        scope.launch { runBatch(account) }
    }

    fun start(
        account: GoogleAccount,
        items: List<GooglePhotosWebItem>,
        album: GooglePhotosWebAlbum?,
        folder: String? = null
    ) {
        if (items.isEmpty()) return
        if (!beginBatch(
                Batch(
                    accountEmail = account.email,
                    album = album,
                    folder = folder,
                    items = items.map { PendingItem(it) }.toMutableList()
                ),
                account
            )
        ) {
            toast("A G-photos download is already running")
        }
    }

    /** Downloads a whole album; the items are loaded (paged) before saving. */
    fun startAlbum(account: GoogleAccount, album: GooglePhotosWebAlbum) {
        if (!beginBatch(
                Batch(
                    accountEmail = account.email,
                    album = album,
                    folder = sanitizeFolderName(album.title),
                    items = mutableListOf()
                ),
                account
            )
        ) {
            toast("A G-photos download is already running")
        }
    }

    private fun beginBatch(newBatch: Batch, account: GoogleAccount): Boolean {
        if (running) return false
        batch = newBatch
        paused = false
        cancelledItems.clear()
        persist()
        publishRun(newBatch)
        LumenDownloadTracker.start(newBatch.items.size)
        startService()
        running = true
        scope.launch { runBatch(account) }
        return true
    }

    fun togglePause() {
        if (!running) return
        paused = !paused
        _state.update { it.copy(run = it.run?.copy(paused = paused)) }
    }

    fun cancel() {
        LumenDownloadTracker.requestCancel()
    }

    fun cancelItem(key: String) {
        cancelledItems.add(key)
        updateItem(key) { row ->
            row.copy(
                downloadStage = if (row.downloadStage.isTerminal) row.downloadStage else CopyStage.CANCELLED,
                downloadSpeed = 0L
            )
        }
    }

    /** Re-runs only the failed items of the last batch. */
    fun retryFailed(): Boolean {
        if (running) return false
        val failed = _state.value.run?.items?.filter { it.isFailed }?.map { it.key }?.toSet().orEmpty()
        if (failed.isEmpty()) return false
        val previous = batch ?: return false
        val account = accountRepository.accounts.value
            .firstOrNull { it.email.equals(previous.accountEmail, ignoreCase = true) }
            ?: return false
        val retryItems = previous.items
            .filter { it.item.mediaKey in failed }
            .map { PendingItem(it.item) }
        if (retryItems.isEmpty()) return false
        batch = Batch(previous.accountEmail, previous.album, previous.folder, retryItems.toMutableList())
        paused = false
        cancelledItems.clear()
        persist()
        publishRun(batch!!)
        LumenDownloadTracker.start(retryItems.size)
        startService()
        running = true
        scope.launch { runBatch(account) }
        return true
    }

    fun dismissRun() {
        if (running) return
        _state.update { it.copy(run = null) }
        batch = null
        store.delete()
    }

    // ---------------------------------------------------------------------------------------

    suspend fun resolveDownload(
        account: GoogleAccount,
        item: GooglePhotosWebItem,
        album: GooglePhotosWebAlbum?
    ): DownloadPlan {
        val details = webClient.getItemDetails(account, item.mediaKey, album?.mediaKey, album?.authKey)
        val downloadUrl = details?.downloadOriginalUrl
            ?: details?.downloadUrl
            ?: if (item.isVideo) item.streamVideoFallbackUrl() else "${item.thumbUrl}=d"
        val defaultExt = if (item.isVideo) "mp4" else "jpg"
        val stamp = details?.timestampMs?.takeIf { it > 0L }
            ?: item.creationTimestampMs.takeIf { it > 0L }
            ?: item.timestampMs.takeIf { it > 0L }
        val fileName = details?.fileName?.takeIf { it.isNotBlank() }
            ?: stamp?.let {
                "GPhotos_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(it))}.$defaultExt"
            }
            ?: "GPhotos_${item.mediaKey.takeLast(8)}.$defaultExt"
        val mime = if (item.isVideo) "video/mp4" else "image/jpeg"
        return DownloadPlan(downloadUrl, fileName, mime, stamp)
    }

    private suspend fun runBatch(account: GoogleAccount) {
        val current = batch ?: return
        try {
            // An album batch may still have to be expanded after a restart.
            if (current.items.isEmpty() && current.album != null) {
                loadAlbumItems(account, current)
            }
            for (pending in current.items) {
                if (pending.done) continue
                if (LumenDownloadTracker.isCancelRequested()) break
                val key = pending.item.mediaKey
                if (cancelledItems.contains(key)) continue
                try {
                    saveItemToDevice(account, pending)
                    pending.done = true
                    updateItem(key) {
                        it.copy(
                            downloadStage = CopyStage.COMPLETED,
                            uploadStage = CopyStage.COMPLETED,
                            downloadSpeed = 0L
                        )
                    }
                    LumenDownloadTracker.itemFinished()
                    persist()
                } catch (e: DownloadItemCancelled) {
                    updateItem(key) { it.copy(downloadStage = CopyStage.CANCELLED) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    updateItem(key) {
                        it.copy(
                            downloadStage = CopyStage.FAILED,
                            downloadSpeed = 0L,
                            error = e.message ?: "Download failed"
                        )
                    }
                }
            }
        } finally {
            withContext(NonCancellable) {
                running = false
                paused = false
                LumenDownloadTracker.finish()
                store.delete()
                finalizeRun()
            }
        }
    }

    private suspend fun loadAlbumItems(account: GoogleAccount, current: Batch) {
        val album = current.album ?: return
        val loaded = mutableListOf<GooglePhotosWebItem>()
        var pageId: String? = null
        val seenPages = mutableSetOf<String>()
        do {
            val page = webClient.getAlbumItems(account, album.mediaKey, pageId, album.authKey)
            loaded += page.items
            pageId = page.nextPageId?.takeIf { seenPages.add(it) }
        } while (pageId != null)
        current.items += loaded.map { PendingItem(it) }
        _state.update { state ->
            state.copy(
                run = state.run?.copy(
                    items = current.items.map { pending ->
                        CopyItemUi(
                            key = pending.item.mediaKey,
                            name = fallbackName(pending.item),
                            isVideo = pending.item.isVideo
                        )
                    }
                )
            )
        }
        LumenDownloadTracker.start(loaded.size)
        persist()
    }

    private suspend fun saveItemToDevice(account: GoogleAccount, pending: PendingItem) {
        val key = pending.item.mediaKey
        val album = batch?.album
        val plan = resolveDownload(account, pending.item, album)
        LumenDownloadTracker.setCurrent(plan.name)
        updateItem(key) { it.copy(name = plan.name, downloadStage = CopyStage.DOWNLOADING) }
        saveToDownloadsOrPictures(account, key, plan, pending.item.isVideo, batch?.folder)
    }

    private suspend fun saveToDownloadsOrPictures(
        account: GoogleAccount,
        key: String,
        plan: DownloadPlan,
        isVideo: Boolean,
        folder: String?
    ) = withContext(Dispatchers.IO) {
        val ctx = context
        val relativeDir = when {
            folder != null -> "${Environment.DIRECTORY_DCIM}/The Cloud/$folder"
            isVideo -> "${Environment.DIRECTORY_MOVIES}/The Cloud"
            else -> "${Environment.DIRECTORY_PICTURES}/The Cloud"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (isVideo) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, plan.name)
                put(MediaStore.MediaColumns.MIME_TYPE, plan.mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
                plan.timestampMs?.let { stamp ->
                    put(MediaStore.MediaColumns.DATE_TAKEN, stamp)
                    put(MediaStore.MediaColumns.DATE_ADDED, stamp / 1000)
                    put(MediaStore.MediaColumns.DATE_MODIFIED, stamp / 1000)
                }
            }
            val uri = ctx.contentResolver.insert(collection, values)
                ?: throw IllegalStateException("MediaStore insert failed")
            try {
                ctx.contentResolver.openOutputStream(uri)?.use { out ->
                    webClient.openAuthenticatedDownload(account, plan.url) { input, _, length, headerName ->
                        headerName?.takeIf { it.isNotBlank() }?.let { name ->
                            if (name != plan.name) {
                                ctx.contentResolver.update(
                                    uri,
                                    ContentValues().apply {
                                        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                                    },
                                    null,
                                    null
                                )
                            }
                        }
                        copyWithProgress(key, input, out, length)
                    }
                } ?: throw IllegalStateException("Cannot open MediaStore output stream")
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                ctx.contentResolver.update(uri, values, null, null)
            } catch (t: Throwable) {
                ctx.contentResolver.delete(uri, null, null)
                throw t
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(
                    if (folder != null) {
                        Environment.DIRECTORY_DCIM
                    } else if (isVideo) {
                        Environment.DIRECTORY_MOVIES
                    } else {
                        Environment.DIRECTORY_PICTURES
                    }
                ),
                if (folder != null) "The Cloud/$folder" else "The Cloud"
            ).apply { mkdirs() }
            var target: File? = null
            webClient.openAuthenticatedDownload(account, plan.url) { input, _, length, headerName ->
                val name = FileNameUtils.sanitize(
                    headerName?.takeIf { it.isNotBlank() } ?: plan.name
                )
                val file = File(dir, FileNameUtils.uniqueName(name) { File(dir, it).exists() })
                target = file
                FileOutputStream(file).use { out -> copyWithProgress(key, input, out, length) }
                plan.timestampMs?.let { file.setLastModified(it) }
            }
            if (LumenDownloadTracker.isCancelRequested() || cancelledItems.contains(key)) {
                target?.delete()
                if (!LumenDownloadTracker.isCancelRequested()) throw DownloadItemCancelled()
            }
        }
    }

    /**
     * Streams the download while updating the status row. Runs on an IO thread inside the
     * stream callback, so a pause blocks this thread instead of a coroutine.
     */
    private fun copyWithProgress(
        key: String,
        input: InputStream,
        out: OutputStream,
        length: Long
    ) {
        val buffer = ByteArray(64 * 1024)
        var windowStart = System.currentTimeMillis()
        var windowBytes = 0L
        while (!LumenDownloadTracker.isCancelRequested() && !cancelledItems.contains(key)) {
            if (paused) {
                updateItem(key) {
                    if (it.downloadStage == CopyStage.DOWNLOADING) {
                        it.copy(downloadStage = CopyStage.PAUSED, downloadSpeed = 0L)
                    } else {
                        it
                    }
                }
                Thread.sleep(PAUSE_MS)
                continue
            }
            updateItem(key) {
                if (it.downloadStage == CopyStage.PAUSED) {
                    it.copy(downloadStage = CopyStage.DOWNLOADING)
                } else {
                    it
                }
            }
            val read = input.read(buffer)
            if (read <= 0) break
            out.write(buffer, 0, read)
            LumenDownloadTracker.addBytes(read.toLong())
            windowBytes += read
            val now = System.currentTimeMillis()
            if (now - windowStart >= 250L) {
                val speed = if (now > windowStart) windowBytes * 1000L / (now - windowStart) else 0L
                updateItem(key) {
                    it.copy(
                        downloadedBytes = it.downloadedBytes + windowBytes,
                        downloadTotal = length.takeIf { len -> len > 0L } ?: it.downloadTotal,
                        downloadSpeed = speed
                    )
                }
                windowStart = now
                windowBytes = 0L
            }
        }
        if (cancelledItems.contains(key)) throw DownloadItemCancelled()
        if (LumenDownloadTracker.isCancelRequested()) {
            throw CancellationException("Download cancelled")
        }
    }

    // ---------------------------------------------------------------------------------------
    // State
    // ---------------------------------------------------------------------------------------

    private fun publishRun(b: Batch) {
        _state.update {
            it.copy(
                run = CopyRunUi(
                    id = System.currentTimeMillis(),
                    active = true,
                    direction = CopyDirection.TO_DEVICE,
                    destination = b.folder ?: "Device gallery",
                    startedAt = System.currentTimeMillis(),
                    items = b.items.map { pending ->
                        CopyItemUi(
                            key = pending.item.mediaKey,
                            name = fallbackName(pending.item),
                            isVideo = pending.item.isVideo,
                            downloadStage = if (pending.done) CopyStage.COMPLETED else CopyStage.QUEUED,
                            uploadStage = if (pending.done) CopyStage.COMPLETED else CopyStage.QUEUED
                        )
                    }
                )
            )
        }
    }

    private fun finalizeRun() {
        val finishedAt = System.currentTimeMillis()
        _state.update { state ->
            val run = state.run ?: return@update state
            val finished = run.copy(
                active = false,
                paused = false,
                finishedAt = finishedAt
            )
            state.copy(
                run = finished,
                history = (
                        listOf(
                            CopyHistoryUi(
                                finishedAt = finishedAt,
                                total = finished.total,
                                completed = finished.completed,
                                skipped = finished.skipped,
                                failed = finished.failed,
                                destination = finished.destination
                            )
                        ) + state.history
                        ).take(MAX_HISTORY)
            )
        }
    }

    private fun updateItem(key: String, transform: (CopyItemUi) -> CopyItemUi) {
        _state.update { state ->
            val run = state.run ?: return@update state
            if (run.items.none { it.key == key }) return@update state
            state.copy(
                run = run.copy(items = run.items.map { row ->
                    if (row.key == key) transform(row) else row
                })
            )
        }
    }

    private fun fallbackName(item: GooglePhotosWebItem): String {
        val stamp = item.creationTimestampMs.takeIf { it > 0L } ?: item.timestampMs
        val ext = if (item.isVideo) "mp4" else "jpg"
        if (stamp <= 0L) return "GPhotos_${item.mediaKey.takeLast(8)}.$ext"
        return "GPhotos_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(stamp))}.$ext"
    }

    // ---------------------------------------------------------------------------------------
    // Persistence
    // ---------------------------------------------------------------------------------------

    @Synchronized
    private fun persist() {
        val current = batch ?: return
        runCatching {
            store.parentFile?.mkdirs()
            val json = JSONObject().apply {
                put("accountEmail", current.accountEmail)
                put("album", current.album?.let(::albumToJson) ?: JSONObject.NULL)
                put("folder", current.folder ?: JSONObject.NULL)
                put("items", JSONArray().apply {
                    current.items.forEach { pending ->
                        put(JSONObject().apply {
                            put("item", itemToJson(pending.item))
                            put("done", pending.done)
                        })
                    }
                })
            }
            val tmp = File(store.parentFile, "${store.name}.tmp")
            tmp.writeText(json.toString())
            if (!tmp.renameTo(store)) {
                store.delete()
                tmp.renameTo(store)
            }
        }
    }

    private fun load(): Batch? = runCatching {
        if (!store.isFile) return null
        val json = JSONObject(store.readText())
        val itemsArr = json.getJSONArray("items")
        val items = MutableList(itemsArr.length()) { index ->
            val row = itemsArr.getJSONObject(index)
            PendingItem(itemFromJson(row.getJSONObject("item")), row.optBoolean("done"))
        }
        Batch(
            accountEmail = json.getString("accountEmail"),
            album = json.optJSONObject("album")?.let(::albumFromJson),
            folder = json.optStringOrNull("folder"),
            items = items
        )
    }.getOrNull()

    private fun itemToJson(item: GooglePhotosWebItem): JSONObject = JSONObject().apply {
        put("mediaKey", item.mediaKey)
        put("dedupKey", item.dedupKey)
        put("thumbUrl", item.thumbUrl)
        put("width", item.width)
        put("height", item.height)
        put("timestampMs", item.timestampMs)
        put("creationTimestampMs", item.creationTimestampMs)
        put("durationMs", item.durationMs ?: JSONObject.NULL)
        put("isFavorite", item.isFavorite)
        put("isArchived", item.isArchived)
        put("isLivePhoto", item.isLivePhoto)
        put("geoLocationName", item.geoLocationName ?: JSONObject.NULL)
        put("descriptionShort", item.descriptionShort ?: JSONObject.NULL)
        put("isOwned", item.isOwned)
    }

    private fun itemFromJson(json: JSONObject): GooglePhotosWebItem = GooglePhotosWebItem(
        mediaKey = json.getString("mediaKey"),
        dedupKey = json.optString("dedupKey"),
        thumbUrl = json.optString("thumbUrl"),
        width = json.optInt("width"),
        height = json.optInt("height"),
        timestampMs = json.optLong("timestampMs"),
        creationTimestampMs = json.optLong("creationTimestampMs"),
        durationMs = if (json.isNull("durationMs")) null else json.optLong("durationMs"),
        isFavorite = json.optBoolean("isFavorite"),
        isArchived = json.optBoolean("isArchived"),
        isLivePhoto = json.optBoolean("isLivePhoto"),
        geoLocationName = json.optStringOrNull("geoLocationName"),
        descriptionShort = json.optStringOrNull("descriptionShort"),
        isOwned = json.optBoolean("isOwned", true)
    )

    private fun albumToJson(album: GooglePhotosWebAlbum): JSONObject = JSONObject().apply {
        put("mediaKey", album.mediaKey)
        put("title", album.title)
        put("thumbUrl", album.thumbUrl)
        put("itemCount", album.itemCount)
        put("isShared", album.isShared)
        put("authKey", album.authKey ?: JSONObject.NULL)
    }

    private fun albumFromJson(json: JSONObject): GooglePhotosWebAlbum = GooglePhotosWebAlbum(
        mediaKey = json.getString("mediaKey"),
        title = json.optString("title"),
        thumbUrl = json.optString("thumbUrl"),
        itemCount = json.optInt("itemCount"),
        isShared = json.optBoolean("isShared"),
        authKey = json.optStringOrNull("authKey")
    )

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }

    private fun sanitizeFolderName(name: String): String =
        FileNameUtils.sanitize(name).ifBlank { "G-photos album" }

    private fun startService() {
        runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, GPhotosDownloadService::class.java)
            )
        }
    }

    private fun toast(message: String) {
        Handler(Looper.getMainLooper()).post {
            runCatching { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
        }
    }

    private companion object {
        const val TAG = "GPhotosDownload"
        const val PAUSE_MS = 250L
        const val MAX_HISTORY = 20
    }
}
