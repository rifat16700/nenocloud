package com.drdisagree.teledrive.presentation.transfer

import android.content.Context
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.files.FileNameUtils
import com.drdisagree.teledrive.core.files.Hashing
import com.drdisagree.teledrive.core.transfer.TransferScheduler
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.presentation.copy.CopyHistoryUi
import com.drdisagree.teledrive.presentation.copy.CopyItemUi
import com.drdisagree.teledrive.presentation.copy.CopyRunUi
import com.drdisagree.teledrive.presentation.copy.CopyStage
import com.drdisagree.teledrive.presentation.copy.GPhotosCopyUiState
import com.reiux.lumen.data.model.GoogleAccount
import com.reiux.lumen.data.network.GooglePhotosWebAlbum
import com.reiux.lumen.data.network.GooglePhotosWebClient
import com.reiux.lumen.data.network.GooglePhotosWebItem
import com.reiux.lumen.data.repository.AccountRepository
import com.reiux.lumen.util.LumenLogger
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the G-photos UI asked to copy: a selection, or a whole album (items empty). */
data class GPhotosCopyRequest(
    val items: List<GooglePhotosWebItem>,
    val album: GooglePhotosWebAlbum?
)

/**
 * Keeps one engine per process so a copy keeps running (and stays visible) when the activity is
 * recreated.
 */
object GPhotosCopyHolder {
    @Volatile
    private var engine: GPhotosCopyEngine? = null

    fun get(
        context: Context,
        webClient: GooglePhotosWebClient,
        accountRepository: AccountRepository,
        fileRepository: FileRepository,
        transferRepository: TransferRepository,
        transferScheduler: TransferScheduler,
        settingsRepository: SettingsRepository
    ): GPhotosCopyEngine = engine ?: GPhotosCopyEngine(
        context = context.applicationContext,
        webClient = webClient,
        accountRepository = accountRepository,
        fileRepository = fileRepository,
        transferRepository = transferRepository,
        transferScheduler = transferScheduler,
        settingsRepository = settingsRepository
    ).also { engine = it }

    fun current(): GPhotosCopyEngine? = engine
}

/** Thrown when one item is cancelled; it must not cancel the whole copy. */
private class CopyItemCancelled : Exception("Item cancelled")

/**
 * Copies G-photos media into TeleDrive:
 *
 * 1. download the original (photo or video) from G-photos into a hidden cache folder,
 * 2. import it into TeleDrive and queue the Telegram upload through the transfer queue,
 * 3. delete the temp file once the upload finishes.
 *
 * Downloads and uploads overlap (a capacity-1 channel). The run is snapshotted to disk after
 * every transition, so a process that dies mid-copy comes back as a paused, resumable run instead
 * of disappearing. While a run is active, [GPhotosCopyService] keeps the process in the
 * foreground so the copy survives leaving the app.
 */
class GPhotosCopyEngine(
    context: Context,
    private val webClient: GooglePhotosWebClient,
    private val accountRepository: AccountRepository,
    private val fileRepository: FileRepository,
    private val transferRepository: TransferRepository,
    private val transferScheduler: TransferScheduler,
    private val settingsRepository: SettingsRepository
) {
    private val context: Context = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(GPhotosCopyUiState())
    val state: StateFlow<GPhotosCopyUiState> = _state.asStateFlow()

    private val store = GPhotosCopyStore(File(context.filesDir, "$ROOT_DIR/run.json"))

    private var job: Job? = null
    private var ctx: RunContext? = null

    @Volatile private var paused = false
    @Volatile private var cancelled = false
    private val cancelledItems = ConcurrentHashMap.newKeySet<String>()
    private val itemTransferIds = ConcurrentHashMap<String, String>()

    /** Everything the run needs beyond the UI state, kept together so it can be snapshotted. */
    private class RunContext(
        val id: Long,
        val startedAt: Long,
        val destinationId: String?,
        val destinationName: String?,
        val album: GooglePhotosWebAlbum?,
        val folderCreated: Boolean,
        val runDir: File,
        val sourceItems: LinkedHashMap<String, GooglePhotosWebItem>
    ) {
        val localPaths = ConcurrentHashMap<String, String>()
        val fileIds = ConcurrentHashMap<String, String>()
    }

    val isRunning: Boolean get() = job?.isActive == true

    init {
        restore()
    }

    // ---------------------------------------------------------------------------------------
    // Public controls
    // ---------------------------------------------------------------------------------------

    fun start(
        request: GPhotosCopyRequest,
        targetFolderId: String?,
        targetFolderName: String?
    ): Boolean {
        if (isRunning) return false
        if (request.items.isEmpty() && request.album == null) return false
        val account = accountRepository.selectedAccount.value ?: return false
        resetControl()
        val runId = System.currentTimeMillis()
        job = scope.launch {
            try {
                runFresh(account, request, targetFolderId, targetFolderName, runId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LumenLogger.w(TAG) { "G-photos copy failed: ${e.message}" }
                markRemainingFailed(e.message ?: "Copy failed")
            } finally {
                finishRun()
            }
        }
        return true
    }

    /** Continues a run that was interrupted by the app being killed. */
    fun resume(): Boolean {
        if (isRunning) return false
        val run = _state.value.run ?: return false
        if (!run.resumable) return false
        val account = accountRepository.selectedAccount.value ?: return false
        val c = ctx ?: return false
        resetControl()
        _state.update {
            it.copy(run = run.copy(active = true, paused = false, resumable = false))
        }
        _state.value.run?.items
            ?.filter { it.downloadStage == CopyStage.PAUSED || it.uploadStage == CopyStage.PAUSED }
            ?.forEach { row ->
                updateItem(row.key) {
                    it.copy(
                        downloadStage = if (it.downloadStage == CopyStage.PAUSED) CopyStage.QUEUED else it.downloadStage,
                        uploadStage = if (it.uploadStage == CopyStage.PAUSED) CopyStage.QUEUED else it.uploadStage
                    )
                }
            }
        job = scope.launch {
            try {
                resumeRun(account)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LumenLogger.w(TAG) { "G-photos copy resume failed: ${e.message}" }
                markRemainingFailed(e.message ?: "Copy failed")
            } finally {
                finishRun()
            }
        }
        return true
    }

    /** Starts a fresh run with only the failed items of the last run. */
    fun retryFailed(): Boolean {
        if (isRunning) return false
        val run = _state.value.run ?: return false
        val c = ctx ?: return false
        val account = accountRepository.selectedAccount.value ?: return false
        val retryItems = run.items
            .filter { it.isFailed }
            .mapNotNull { c.sourceItems[it.key] }
        if (retryItems.isEmpty()) return false
        _state.update { it.copy(run = null) }
        store.clear()
        resetControl()
        val runId = System.currentTimeMillis()
        job = scope.launch {
            try {
                runFresh(
                    account,
                    GPhotosCopyRequest(retryItems, c.album),
                    c.destinationId,
                    c.destinationName,
                    runId
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                markRemainingFailed(e.message ?: "Copy failed")
            } finally {
                finishRun()
            }
        }
        return true
    }

    fun togglePause() {
        if (!isRunning) return
        paused = !paused
        _state.update { it.copy(run = it.run?.copy(paused = paused)) }
        scope.launch { persist() }
    }

    /** Sets the pause state instead of flipping it, for callers that share the control. */
    fun setPaused(value: Boolean) {
        if (!isRunning || paused == value) return
        togglePause()
    }

    fun cancel() {
        if (!isRunning) return
        cancelled = true
        val ids = itemTransferIds.values.toList()
        itemTransferIds.clear()
        scope.launch {
            ids.forEach { id -> runCatching { transferRepository.cancel(id) } }
            persist()
        }
        job?.cancel()
    }

    fun cancelItem(key: String) {
        cancelledItems.add(key)
        itemTransferIds.remove(key)?.let { id ->
            scope.launch { runCatching { transferRepository.cancel(id) } }
        }
        updateItem(key) { row ->
            row.copy(
                downloadStage = if (row.downloadStage.isTerminal) row.downloadStage else CopyStage.CANCELLED,
                uploadStage = if (row.uploadStage.isTerminal) row.uploadStage else CopyStage.CANCELLED,
                downloadSpeed = 0L,
                uploadSpeed = 0L
            )
        }
        persist()
    }

    /** Hides the finished summary and forgets the run. Ignored while a copy is running. */
    fun dismissRun() {
        if (isRunning) return
        _state.update { it.copy(run = null) }
        ctx = null
        store.clear()
    }

    // ---------------------------------------------------------------------------------------
    // Fresh run
    // ---------------------------------------------------------------------------------------

    private suspend fun runFresh(
        account: GoogleAccount,
        request: GPhotosCopyRequest,
        targetFolderId: String?,
        targetFolderName: String?,
        runId: Long
    ) {
        pruneStaleRuns()

        val items = if (request.items.isNotEmpty()) {
            request.items
        } else {
            request.album?.let { loadAlbumItems(account, it) } ?: emptyList()
        }
        if (items.isEmpty()) return

        val album = request.album
        val wholeAlbum = request.items.isEmpty()
        val destinationId = if (wholeAlbum && album != null) {
            ensureAlbumFolder(targetFolderId, album.title) ?: targetFolderId
        } else {
            targetFolderId
        }
        val destinationName = when {
            album == null -> targetFolderName
            !wholeAlbum -> targetFolderName
            targetFolderName == null -> album.title
            else -> "$targetFolderName / ${album.title}"
        }

        val dir = File(File(context.filesDir, ROOT_DIR), runId.toString()).apply { mkdirs() }
        com.reiux.lumen.util.TransferLabel.active = "Copying"
        val sourceItems = LinkedHashMap<String, GooglePhotosWebItem>()
        items.forEach { sourceItems[it.mediaKey] = it }
        ctx = RunContext(
            id = runId,
            startedAt = System.currentTimeMillis(),
            destinationId = destinationId,
            destinationName = destinationName,
            album = album,
            folderCreated = wholeAlbum && album != null,
            runDir = dir,
            sourceItems = sourceItems
        )

        _state.update {
            it.copy(
                run = CopyRunUi(
                    id = runId,
                    active = true,
                    destination = destinationName,
                    folderCount = if (wholeAlbum && album != null) 1 else 0,
                    startedAt = System.currentTimeMillis(),
                    items = items.map { item ->
                        CopyItemUi(
                            key = item.mediaKey,
                            name = fallbackName(item),
                            isVideo = item.isVideo
                        )
                    }
                )
            )
        }
        persist()

        // Capacity one keeps the next download running while the current item uploads.
        val channel = Channel<Pair<GooglePhotosWebItem, File>>(capacity = 1)
        coroutineScope {
            val downloader = launch {
                try {
                    for (item in items) {
                        if (cancelled) break
                        try {
                            awaitAllowed(item.mediaKey)
                            val file = downloadWithRetry(account, item, album, dir, destinationId)
                            if (file != null) {
                                channel.send(item to file)
                            } else {
                                updateItem(item.mediaKey) {
                                    if (it.isFinished) {
                                        it
                                    } else {
                                        it.copy(
                                            downloadStage = CopyStage.FAILED,
                                            error = "Download failed"
                                        )
                                    }
                                }
                                persist()
                            }
                        } catch (_: CopyItemCancelled) {
                            updateItem(item.mediaKey) {
                                it.copy(
                                    downloadStage = if (it.downloadStage.isTerminal) {
                                        it.downloadStage
                                    } else {
                                        CopyStage.CANCELLED
                                    }
                                )
                            }
                            persist()
                        }
                    }
                } finally {
                    channel.close()
                }
            }
            for ((item, file) in channel) {
                try {
                    awaitAllowed(item.mediaKey)
                    uploadWithRetry(item, file, destinationId)
                } catch (_: CopyItemCancelled) {
                    file.delete()
                    updateItem(item.mediaKey) {
                        it.copy(
                            uploadStage = if (it.uploadStage.isTerminal) {
                                it.uploadStage
                            } else {
                                CopyStage.CANCELLED
                            },
                            uploadSpeed = 0L
                        )
                    }
                    persist()
                }
            }
            downloader.join()
        }
    }

    /**
     * Downloads with the 'keep copying until it finishes' setting: a failed item is queued
     * again with a growing delay until it succeeds, the user cancels it, or the setting is
     * turned off.
     */
    private suspend fun downloadWithRetry(
        account: GoogleAccount,
        item: GooglePhotosWebItem,
        album: GooglePhotosWebAlbum?,
        dir: File,
        destinationId: String?
    ): File? {
        var attempt = 0
        while (true) {
            if (cancelled || cancelledItems.contains(item.mediaKey)) return null
            val file = download(account, item, album, dir, destinationId)
            if (file != null) return file
            val row = _state.value.run?.items?.firstOrNull { it.key == item.mediaKey }
            if (row?.downloadStage != CopyStage.FAILED ||
                cancelled ||
                cancelledItems.contains(item.mediaKey) ||
                !retryUntilDone()
            ) {
                return null
            }
            attempt++
            updateItem(item.mediaKey) {
                it.copy(downloadStage = CopyStage.QUEUED, error = "Retrying ($attempt)…")
            }
            persist()
            delay(retryDelayMs(attempt))
        }
    }

    /** The upload half of [downloadWithRetry]. */
    private suspend fun uploadWithRetry(
        item: GooglePhotosWebItem,
        file: File,
        destinationId: String?
    ) {
        var attempt = 0
        while (true) {
            if (cancelled || cancelledItems.contains(item.mediaKey)) return
            upload(item, file, destinationId)
            val row = _state.value.run?.items?.firstOrNull { it.key == item.mediaKey }
            if (row?.uploadStage != CopyStage.FAILED ||
                cancelled ||
                cancelledItems.contains(item.mediaKey) ||
                !retryUntilDone() ||
                !file.exists()
            ) {
                return
            }
            attempt++
            updateItem(item.mediaKey) {
                it.copy(uploadStage = CopyStage.QUEUED, error = "Retrying ($attempt)…")
            }
            persist()
            delay(retryDelayMs(attempt))
        }
    }

    private suspend fun retryUntilDone(): Boolean =
        settingsRepository.preferences.first().copyRetryUntilDone

    /** Re-queues a restored upload that failed, while the retry setting is on. */
    private suspend fun awaitQueuedUploadWithRetry(
        item: GooglePhotosWebItem,
        fileId: String
    ): UploadOutcome {
        var attempt = 0
        while (true) {
            val outcome = awaitTransfer(item, fileId)
            if (outcome !is UploadOutcome.Failed || cancelled || !retryUntilDone()) return outcome
            attempt++
            if (transferRepository.enqueueUpload(fileId) is AppResult.Failure) return outcome
            updateItem(item.mediaKey) {
                it.copy(uploadStage = CopyStage.QUEUED, error = "Retrying ($attempt)…")
            }
            persist()
            delay(retryDelayMs(attempt))
        }
    }

    private fun retryDelayMs(attempt: Int): Long =
        (RETRY_BASE_MS shl (attempt - 1).coerceIn(0, 4)).coerceAtMost(RETRY_MAX_MS)

    // ---------------------------------------------------------------------------------------
    // Resume
    // ---------------------------------------------------------------------------------------

    private suspend fun resumeRun(account: GoogleAccount) {
        val c = ctx ?: return
        c.runDir.mkdirs()

        // Drop leftovers of the killed process that no pending item still needs.
        val referenced = c.localPaths.values.mapNotNull { runCatching { File(it).canonicalPath }.getOrNull() }.toSet()
        c.runDir.listFiles()?.forEach { file ->
            val path = runCatching { file.canonicalPath }.getOrNull()
            if (file.isFile && path !in referenced) runCatching { file.delete() }
        }

        for ((key, item) in c.sourceItems) {
            if (cancelled) break
            val row = _state.value.run?.items?.firstOrNull { it.key == key } ?: continue
            if (row.isFinished) continue
            try {
                awaitAllowed(key)

                // The upload may have continued in WorkManager while the app was dead.
                val fileId = c.fileIds[key]
                if (fileId != null) {
                    when (val outcome = awaitQueuedUploadWithRetry(item, fileId)) {
                        UploadOutcome.Completed -> {
                            c.localPaths.remove(key)?.let { runCatching { File(it).delete() } }
                            updateItem(key) {
                                it.copy(uploadStage = CopyStage.COMPLETED, uploadSpeed = 0L)
                            }
                        }

                        UploadOutcome.Cancelled -> updateItem(key) {
                            it.copy(uploadStage = CopyStage.CANCELLED, uploadSpeed = 0L)
                        }

                        is UploadOutcome.Failed -> updateItem(key) {
                            it.copy(
                                uploadStage = CopyStage.FAILED,
                                uploadSpeed = 0L,
                                error = outcome.message
                            )
                        }
                    }
                    persist()
                    continue
                }

                var local = c.localPaths[key]?.let(::File)?.takeIf { it.isFile }
                if (local == null) {
                    local = downloadWithRetry(account, item, c.album, c.runDir, c.destinationId)
                    if (local == null) {
                        persist()
                        continue
                    }
                }
                awaitAllowed(key)
                uploadWithRetry(item, local, c.destinationId)
                persist()
            } catch (_: CopyItemCancelled) {
                updateItem(key) {
                    it.copy(
                        downloadStage = if (it.downloadStage.isTerminal) it.downloadStage else CopyStage.CANCELLED,
                        uploadStage = if (it.uploadStage.isTerminal) it.uploadStage else CopyStage.CANCELLED
                    )
                }
                persist()
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Google Photos side
    // ---------------------------------------------------------------------------------------

    private suspend fun loadAlbumItems(
        account: GoogleAccount,
        album: GooglePhotosWebAlbum
    ): List<GooglePhotosWebItem> {
        val result = mutableListOf<GooglePhotosWebItem>()
        var pageId: String? = null
        var guard = 0
        do {
            val page = webClient.getAlbumItems(account, album.mediaKey, pageId, album.authKey)
            result += page.items
            pageId = page.nextPageId
        } while (pageId != null && guard++ < MAX_ALBUM_PAGES)
        return result
    }

    private suspend fun ensureAlbumFolder(parentId: String?, albumName: String): String? {
        val name = FileNameUtils.sanitize(albumName).ifBlank { "Album" }
        val existing = fileRepository
            .observeFolders(parentId, showHidden = true, showArchived = true)
            .first()
            .firstOrNull { it.name.equals(name, ignoreCase = true) }
        if (existing != null) return existing.id
        return when (val created = fileRepository.createFolder(parentId, name)) {
            is AppResult.Success -> created.value.id
            is AppResult.Failure -> null
        }
    }

    /** Where an already-stored copy of a file was found. */
    private sealed interface Existing {
        data object InDestination : Existing
        data class Elsewhere(val fileId: String) : Existing
    }

    private suspend fun findExisting(
        name: String,
        sizeBytes: Long,
        contentHash: String?,
        destinationId: String?
    ): Existing? {
        val matches = fileRepository.findTransferMatches(name, sizeBytes, contentHash)
        if (matches.any { it.folderId == destinationId }) return Existing.InDestination
        val elsewhere = matches.firstOrNull() ?: return null
        return Existing.Elsewhere(elsewhere.id)
    }

    /** Copies a stored file into the destination through TeleDrive's own copy feature. */
    private suspend fun copyExisting(
        item: GooglePhotosWebItem,
        sourceId: String,
        destinationId: String?
    ): Boolean = when (val copied = fileRepository.copyFiles(listOf(sourceId), destinationId)) {
        is AppResult.Success -> {
            updateItem(item.mediaKey) {
                it.copy(
                    downloadStage = CopyStage.SKIPPED,
                    uploadStage = CopyStage.COMPLETED,
                    uploadSpeed = 0L,
                    error = null
                )
            }
            true
        }

        is AppResult.Failure -> {
            LumenLogger.w(TAG) { "Server-side copy failed: ${copied.error}" }
            updateItem(item.mediaKey) { it.copy(error = copied.error.toString()) }
            false
        }
    }

    private fun markSkipped(item: GooglePhotosWebItem) {
        updateItem(item.mediaKey) {
            it.copy(
                downloadStage = CopyStage.SKIPPED,
                uploadStage = CopyStage.SKIPPED,
                uploadSpeed = 0L,
                error = null
            )
        }
    }

    /** G-photos has no name for every item; a date-based name reads and sorts better than a key tail. */
    private fun fallbackName(item: GooglePhotosWebItem): String {
        val stamp = item.creationTimestampMs.takeIf { it > 0L } ?: item.timestampMs
        val ext = if (item.isVideo) "mp4" else "jpg"
        if (stamp <= 0L) return "GPhotos_${item.mediaKey.takeLast(8)}.$ext"
        val formatted = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(stamp))
        return "GPhotos_$formatted.$ext"
    }

    // ---------------------------------------------------------------------------------------
    // Download
    // ---------------------------------------------------------------------------------------

    private suspend fun download(
        account: GoogleAccount,
        item: GooglePhotosWebItem,
        album: GooglePhotosWebAlbum?,
        dir: File,
        destinationId: String?
    ): File? {
        updateItem(item.mediaKey) { it.copy(downloadStage = CopyStage.DOWNLOADING) }
        var target: File? = null
        try {
            val details = webClient.getItemDetails(
                account = account,
                mediaKey = item.mediaKey,
                albumMediaKey = album?.mediaKey,
                authKey = album?.authKey
            )

            // The original name and size are known before any bytes move: if the drive already
            // holds this file, skip it or copy it server-side instead of downloading it.
            val detailsName = details?.fileName
                ?.takeIf { it.isNotBlank() }
                ?.let(FileNameUtils::sanitize)
            val detailsSize = details?.sizeBytes?.takeIf { it > 0L }
            if (detailsName != null && detailsSize != null) {
                when (val existing = findExisting(detailsName, detailsSize, null, destinationId)) {
                    Existing.InDestination -> {
                        markSkipped(item)
                        persist()
                        return null
                    }

                    is Existing.Elsewhere -> if (copyExisting(item, existing.fileId, destinationId)) {
                        persist()
                        return null
                    }

                    null -> Unit
                }
            }

            val url = details?.downloadOriginalUrl
                ?: details?.downloadUrl
                ?: if (item.isVideo) {
                    item.streamVideoFallbackUrl()
                } else {
                    item.thumbUrl.takeIf { it.isNotBlank() }?.let { "$it=d" }.orEmpty()
                }
            if (url.isBlank()) throw IllegalStateException("No download URL")

            val file = webClient.openAuthenticatedDownload(account, url) { input, _, length, headerName ->
                // The response's Content-Disposition carries the original name; the
                // metadata RPC does not always have one.
                val rawName = detailsName
                    ?: headerName?.takeIf { it.isNotBlank() }?.let(FileNameUtils::sanitize)
                    ?: fallbackName(item)
                val targetFile = File(
                    dir,
                    FileNameUtils.uniqueName(rawName) { File(dir, it).exists() }
                )
                target = targetFile
                updateItem(item.mediaKey) { it.copy(name = targetFile.name) }

                FileOutputStream(targetFile).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    var total = 0L
                    var windowStart = System.currentTimeMillis()
                    var windowBytes = 0L
                    var lastUpdate = 0L
                    while (true) {
                        awaitStreamAllowed(item.mediaKey)
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        total += read
                        windowBytes += read
                        val now = System.currentTimeMillis()
                        if (now - lastUpdate >= PROGRESS_INTERVAL_MS) {
                            val speed = if (now > windowStart) {
                                windowBytes * 1000L / (now - windowStart)
                            } else {
                                0L
                            }
                            updateItem(item.mediaKey) {
                                it.copy(
                                    downloadedBytes = total,
                                    downloadTotal = length.takeIf { len -> len > 0L } ?: total,
                                    downloadSpeed = speed
                                )
                            }
                            lastUpdate = now
                            windowStart = now
                            windowBytes = 0L
                        }
                    }
                    updateItem(item.mediaKey) {
                        it.copy(
                            downloadStage = CopyStage.COMPLETED,
                            downloadedBytes = total,
                            downloadTotal = total,
                            downloadSpeed = 0L
                        )
                    }
                }
                targetFile
            }

            val stamp = details?.timestampMs?.takeIf { it > 0L }
                ?: item.creationTimestampMs.takeIf { it > 0L }
                ?: item.timestampMs.takeIf { it > 0L }
            if (stamp != null) file.setLastModified(stamp)
            ctx?.localPaths?.put(item.mediaKey, file.absolutePath)
            persist()
            return file
        } catch (e: CopyItemCancelled) {
            target?.delete()
            updateItem(item.mediaKey) {
                it.copy(
                    downloadStage = if (it.downloadStage.isTerminal) {
                        it.downloadStage
                    } else {
                        CopyStage.CANCELLED
                    },
                    downloadSpeed = 0L
                )
            }
            persist()
            return null
        } catch (e: CancellationException) {
            target?.delete()
            throw e
        } catch (e: Exception) {
            target?.delete()
            updateItem(item.mediaKey) {
                it.copy(
                    downloadStage = if (it.downloadStage.isTerminal) {
                        it.downloadStage
                    } else {
                        CopyStage.FAILED
                    },
                    downloadSpeed = 0L,
                    error = e.message ?: "Download failed"
                )
            }
            persist()
            return null
        }
    }

    // ---------------------------------------------------------------------------------------
    // Upload
    // ---------------------------------------------------------------------------------------

    private suspend fun upload(
        item: GooglePhotosWebItem,
        file: File,
        folderId: String?
    ) {
        updateItem(item.mediaKey) { it.copy(uploadStage = CopyStage.UPLOADING) }
        try {
            // Authoritative duplicate check once the bytes are local: the content hash can't
            // collide, so a match here is the same file.
            val hash = Hashing.sha256(file)
            when (val existing = findExisting(file.name, file.length(), hash, folderId)) {
                Existing.InDestination -> {
                    file.delete()
                    updateItem(item.mediaKey) {
                        it.copy(
                            uploadStage = CopyStage.SKIPPED,
                            uploadedBytes = it.uploadTotal,
                            uploadSpeed = 0L
                        )
                    }
                    persist()
                    return
                }

                is Existing.Elsewhere -> if (copyExisting(item, existing.fileId, folderId)) {
                    file.delete()
                    persist()
                    return
                }

                null -> Unit
            }

            when (val imported = fileRepository.importLocalFile(
                localPath = file.absolutePath,
                folderId = folderId,
                displayName = file.name
            )) {
                is AppResult.Success -> {
                    val fileId = imported.value.id
                    when (transferRepository.enqueueUpload(fileId)) {
                        is AppResult.Success -> {
                            ctx?.fileIds?.put(item.mediaKey, fileId)
                            persist()
                            when (val outcome = awaitTransfer(item, fileId)) {
                                UploadOutcome.Completed -> {
                                    file.delete()
                                    ctx?.localPaths?.remove(item.mediaKey)
                                    updateItem(item.mediaKey) {
                                        it.copy(uploadStage = CopyStage.COMPLETED, uploadSpeed = 0L)
                                    }
                                }

                                UploadOutcome.Cancelled -> {
                                    file.delete()
                                    updateItem(item.mediaKey) {
                                        it.copy(uploadStage = CopyStage.CANCELLED, uploadSpeed = 0L)
                                    }
                                }

                                is UploadOutcome.Failed -> updateItem(item.mediaKey) {
                                    it.copy(
                                        uploadStage = CopyStage.FAILED,
                                        uploadSpeed = 0L,
                                        error = outcome.message
                                    )
                                }
                            }
                            persist()
                        }

                        is AppResult.Failure -> updateItem(item.mediaKey) {
                            it.copy(uploadStage = CopyStage.FAILED, error = "Could not queue upload")
                        }
                    }
                }

                is AppResult.Failure -> updateItem(item.mediaKey) {
                    it.copy(uploadStage = CopyStage.FAILED, error = imported.error.toString())
                }
            }
        } catch (e: CopyItemCancelled) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            updateItem(item.mediaKey) {
                it.copy(uploadStage = CopyStage.FAILED, error = e.message ?: "Upload failed")
            }
        }
    }

    private sealed interface UploadOutcome {
        data object Completed : UploadOutcome
        data object Cancelled : UploadOutcome
        data class Failed(val message: String?) : UploadOutcome
    }

    /**
     * Follows the queued transfer until it reaches a terminal state. A transfer that stops
     * moving (Telegram throttling, dead worker chain, ...) gets the worker nudged, then forced,
     * then re-queued once, then failed - it must never freeze the whole copy.
     */
    private suspend fun awaitTransfer(
        item: GooglePhotosWebItem,
        fileId: String
    ): UploadOutcome {
        val startedAt = System.currentTimeMillis()
        var lastBytes = -1L
        var lastProgressAt = startedAt
        var retried = false
        var ignoredTaskId: String? = null
        var sawTask = false
        var kicks = 0
        var requeues = 0
        var healing = false
        while (true) {
            if (cancelled || cancelledItems.contains(item.mediaKey)) {
                itemTransferIds.remove(item.mediaKey)?.let { id ->
                    runCatching { transferRepository.cancel(id) }
                }
                return UploadOutcome.Cancelled
            }

            val task = transferRepository.latestForFile(fileId)
            if (task != null && task.id != ignoredTaskId) {
                sawTask = true
                itemTransferIds[item.mediaKey] = task.id
                val wantPaused = paused
                updateItem(item.mediaKey) { row ->
                    row.copy(
                        uploadStage = when {
                            wantPaused && row.uploadStage == CopyStage.UPLOADING -> CopyStage.PAUSED
                            !wantPaused && row.uploadStage == CopyStage.PAUSED -> CopyStage.UPLOADING
                            else -> row.uploadStage
                        },
                        uploadedBytes = task.transferredBytes,
                        uploadTotal = task.sizeBytes.takeIf { it > 0L } ?: row.uploadTotal,
                        uploadSpeed = task.speedBytesPerSecond,
                        uploadState = task.state.name
                    )
                }
                if (wantPaused && task.state != TransferState.PAUSED) {
                    runCatching { transferRepository.pause(task.id) }
                }
                if (!wantPaused && task.state == TransferState.PAUSED) {
                    runCatching { transferRepository.resume(task.id) }
                    runCatching { transferScheduler.kick(allowMetered()) }
                }

                when (task.state) {
                    TransferState.COMPLETED -> {
                        itemTransferIds.remove(item.mediaKey)
                        return UploadOutcome.Completed
                    }

                    TransferState.FAILED -> {
                        itemTransferIds.remove(item.mediaKey)
                        return UploadOutcome.Failed(task.errorMessage ?: "Upload failed")
                    }

                    TransferState.CANCELLED -> {
                        itemTransferIds.remove(item.mediaKey)
                        // A forced worker restart cancels the running transfer; that is our
                        // own doing, so queue it again instead of failing the item.
                        if (healing && !cancelled && requeues < MAX_HEAL_REQUEUES) {
                            healing = false
                            requeues++
                            LumenLogger.w(TAG) {
                                "Upload ${task.id} was cancelled by the restart, re-queueing"
                            }
                            if (transferRepository.enqueueUpload(fileId) is AppResult.Failure) {
                                return UploadOutcome.Failed("Could not re-queue upload")
                            }
                            lastBytes = -1L
                            lastProgressAt = System.currentTimeMillis()
                            kicks = 0
                        } else {
                            return UploadOutcome.Cancelled
                        }
                    }

                    else -> Unit
                }

                val now = System.currentTimeMillis()
                if (task.transferredBytes > lastBytes) {
                    lastBytes = task.transferredBytes
                    lastProgressAt = now
                    kicks = 0
                } else if (!wantPaused) {
                    // A queued row that nothing claims means the transfer worker chain is dead
                    // or waiting on a constraint. Nudge it, then keep forcing a fresh worker.
                    val idle = now - lastProgressAt
                    if (idle > NUDGE_KICK_AFTER_MS) {
                        val wanted = 1 + ((idle - NUDGE_KICK_AFTER_MS) / KICK_INTERVAL_MS).toInt()
                        if (wanted > kicks) {
                            kicks = wanted
                            if (kicks == 1) {
                                LumenLogger.w(TAG) {
                                    "Upload ${task.id} idle, nudging the transfer worker"
                                }
                                runCatching { transferScheduler.kick(allowMetered()) }
                            } else {
                                healing = true
                                LumenLogger.w(TAG) {
                                    "Upload ${task.id} still idle, restarting the transfer worker"
                                }
                                runCatching { transferScheduler.rekick(allowMetered()) }
                            }
                        }
                    }

                    val limit = if (task.state == TransferState.RUNNING) {
                        STALL_RUNNING_TIMEOUT_MS
                    } else {
                        STALL_QUEUED_TIMEOUT_MS
                    }
                    if (idle > limit) {
                        if (!retried) {
                            retried = true
                            kicks = 0
                            healing = false
                            lastProgressAt = now
                            lastBytes = -1L
                            LumenLogger.w(TAG) {
                                "Upload ${task.id} made no progress, re-queueing"
                            }
                            runCatching { transferRepository.cancel(task.id) }
                            ignoredTaskId = task.id
                            itemTransferIds.remove(item.mediaKey)
                            updateItem(item.mediaKey) {
                                it.copy(
                                    uploadStage = CopyStage.QUEUED,
                                    uploadedBytes = 0L,
                                    uploadSpeed = 0L
                                )
                            }
                            if (transferRepository.enqueueUpload(fileId) is AppResult.Failure) {
                                return UploadOutcome.Failed("Could not re-queue upload")
                            }
                            runCatching { transferScheduler.kick(allowMetered()) }
                        } else {
                            LumenLogger.w(TAG) { "Upload ${task.id} stalled again, giving up" }
                            runCatching { transferRepository.cancel(task.id) }
                            return UploadOutcome.Failed(
                                if (task.state == TransferState.QUEUED) {
                                    "Upload stuck in queue - check your network and transfer settings"
                                } else {
                                    "Upload stalled"
                                }
                            )
                        }
                    }
                }
            } else if (!sawTask && System.currentTimeMillis() - startedAt > FIRST_TASK_TIMEOUT_MS) {
                return UploadOutcome.Failed("Upload did not start")
            }
            delay(UPLOAD_POLL_MS)
        }
    }

    private suspend fun allowMetered(): Boolean =
        settingsRepository.preferences.first().allowMeteredTransfers

    // ---------------------------------------------------------------------------------------
    // Pause / cancel gates
    // ---------------------------------------------------------------------------------------

    /** Suspends before a download or upload step while the run is paused. */
    private suspend fun awaitAllowed(key: String) {
        while (!cancelled && !cancelledItems.contains(key) && paused) {
            delay(PAUSE_POLL_MS)
        }
        if (cancelled || cancelledItems.contains(key)) throw CopyItemCancelled()
    }

    /**
     * The stream callback is not a suspend lambda, so a pause blocks this IO thread instead of
     * delaying the coroutine.
     */
    private fun awaitStreamAllowed(key: String) {
        while (!cancelled && !cancelledItems.contains(key) && paused) {
            updateItem(key) {
                if (it.downloadStage == CopyStage.DOWNLOADING) {
                    it.copy(downloadStage = CopyStage.PAUSED, downloadSpeed = 0L)
                } else {
                    it
                }
            }
            Thread.sleep(PAUSE_POLL_MS)
        }
        updateItem(key) {
            if (it.downloadStage == CopyStage.PAUSED) {
                it.copy(downloadStage = CopyStage.DOWNLOADING)
            } else {
                it
            }
        }
        if (cancelled || cancelledItems.contains(key)) throw CopyItemCancelled()
    }

    // ---------------------------------------------------------------------------------------
    // Persistence
    // ---------------------------------------------------------------------------------------

    @Synchronized
    private fun persist() {
        val run = _state.value.run ?: return
        val c = ctx ?: return
        val snapshot = PersistedCopyRun(
            id = run.id,
            startedAt = run.startedAt,
            destinationId = c.destinationId,
            destinationName = c.destinationName,
            album = c.album,
            folderCreated = c.folderCreated,
            runDir = c.runDir.absolutePath,
            items = run.items.mapNotNull { row ->
                val item = c.sourceItems[row.key] ?: return@mapNotNull null
                PersistedCopyItem(
                    item = item,
                    name = row.name,
                    localPath = c.localPaths[row.key],
                    fileId = c.fileIds[row.key],
                    downloadStage = row.downloadStage,
                    uploadStage = row.uploadStage,
                    downloadedBytes = row.downloadedBytes,
                    downloadTotal = row.downloadTotal,
                    uploadedBytes = row.uploadedBytes,
                    uploadTotal = row.uploadTotal,
                    error = row.error
                )
            }
        )
        store.save(snapshot)
    }

    private fun restore() {
        val saved = store.load() ?: return
        if (saved.items.isEmpty()) return
        val sourceItems = LinkedHashMap<String, GooglePhotosWebItem>()
        saved.items.forEach { sourceItems[it.item.mediaKey] = it.item }
        val c = RunContext(
            id = saved.id,
            startedAt = saved.startedAt,
            destinationId = saved.destinationId,
            destinationName = saved.destinationName,
            album = saved.album,
            folderCreated = saved.folderCreated,
            runDir = File(saved.runDir),
            sourceItems = sourceItems
        )
        saved.items.forEach { row ->
            row.localPath?.let { c.localPaths[row.item.mediaKey] = it }
            row.fileId?.let { c.fileIds[row.item.mediaKey] = it }
        }
        ctx = c

        val items = saved.items.map { row ->
            CopyItemUi(
                key = row.item.mediaKey,
                name = row.name,
                isVideo = row.item.isVideo,
                downloadStage = when {
                    row.downloadStage.isTerminal -> row.downloadStage
                    row.downloadStage == CopyStage.COMPLETED -> CopyStage.COMPLETED
                    row.uploadStage.isTerminal -> CopyStage.COMPLETED
                    else -> CopyStage.PAUSED
                },
                downloadedBytes = row.downloadedBytes,
                downloadTotal = row.downloadTotal,
                uploadStage = if (row.uploadStage.isTerminal) row.uploadStage else CopyStage.PAUSED,
                uploadedBytes = row.uploadedBytes,
                uploadTotal = row.uploadTotal,
                uploadState = if (row.uploadStage.isTerminal) null else "RESTORED",
                error = row.error
            )
        }
        val resumable = items.any { !it.isFinished }
        _state.value = GPhotosCopyUiState(
            run = CopyRunUi(
                id = saved.id,
                active = false,
                paused = resumable,
                resumable = resumable,
                destination = saved.destinationName,
                folderCount = if (saved.folderCreated) 1 else 0,
                startedAt = saved.startedAt,
                finishedAt = if (resumable) null else System.currentTimeMillis(),
                items = items
            )
        )
    }

    private suspend fun finishRun() {
        withContext(NonCancellable) {
            com.reiux.lumen.util.TransferLabel.active = null
            itemTransferIds.values.toList().forEach { id ->
                runCatching { transferRepository.cancel(id) }
            }
            itemTransferIds.clear()
            cleanupRunDir()
            val finishedAt = System.currentTimeMillis()
            _state.update { state ->
                val run = state.run ?: return@update state
                val finalItems = run.items.map { row ->
                    row.copy(
                        downloadStage = if (row.downloadStage.isTerminal ||
                            row.downloadStage == CopyStage.COMPLETED
                        ) {
                            row.downloadStage
                        } else {
                            CopyStage.CANCELLED
                        },
                        uploadStage = if (row.uploadStage.isTerminal) {
                            row.uploadStage
                        } else {
                            CopyStage.CANCELLED
                        },
                        downloadSpeed = 0L,
                        uploadSpeed = 0L
                    )
                }
                val finished = run.copy(
                    active = false,
                    paused = false,
                    resumable = false,
                    finishedAt = finishedAt,
                    items = finalItems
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
            paused = false
            cancelled = false
            cancelledItems.clear()
            persist()
        }
    }

    /**
     * Deletes the run folder. Failed uploads keep their source file so the transfer can be
     * retried; such a folder is pruned later as stale.
     */
    private fun cleanupRunDir() {
        val c = ctx ?: return
        val keepForRetry = _state.value.run?.items?.any {
            it.uploadStage == CopyStage.FAILED
        } == true
        if (keepForRetry) {
            LumenLogger.w(TAG) { "Keeping ${c.runDir} so failed uploads can be retried" }
        } else {
            c.runDir.deleteRecursively()
        }
    }

    /** Removes run folders left behind by a process that was killed mid-copy. */
    private fun pruneStaleRuns() {
        val root = File(context.filesDir, ROOT_DIR)
        val cutoff = System.currentTimeMillis() - STALE_RUN_MS
        root.listFiles()?.forEach { child ->
            if (child.isDirectory && child.lastModified() < cutoff) {
                runCatching { child.deleteRecursively() }
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // State helpers
    // ---------------------------------------------------------------------------------------

    private fun resetControl() {
        paused = false
        cancelled = false
        cancelledItems.clear()
        itemTransferIds.clear()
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

    private fun markRemainingFailed(message: String) {
        _state.update { state ->
            val run = state.run ?: return@update state
            state.copy(
                run = run.copy(items = run.items.map { row ->
                    if (row.isFinished) {
                        row
                    } else {
                        row.copy(
                            downloadStage = if (row.downloadStage.isTerminal) {
                                row.downloadStage
                            } else {
                                CopyStage.FAILED
                            },
                            uploadStage = if (row.uploadStage.isTerminal) {
                                row.uploadStage
                            } else {
                                CopyStage.FAILED
                            },
                            error = message
                        )
                    }
                })
            )
        }
    }

    private companion object {
        const val TAG = "GPhotosCopy"
        const val ROOT_DIR = ".gphotos_copy"
        const val BUFFER_SIZE = 64 * 1024
        const val PROGRESS_INTERVAL_MS = 250L
        const val UPLOAD_POLL_MS = 500L
        const val PAUSE_POLL_MS = 250L
        const val MAX_ALBUM_PAGES = 500
        const val MAX_HISTORY = 20
        const val FIRST_TASK_TIMEOUT_MS = 60_000L
        const val NUDGE_KICK_AFTER_MS = 20_000L
        const val KICK_INTERVAL_MS = 45_000L
        const val MAX_HEAL_REQUEUES = 2
        const val STALL_RUNNING_TIMEOUT_MS = 300_000L
        const val STALL_QUEUED_TIMEOUT_MS = 180_000L
        const val STALE_RUN_MS = 24 * 60 * 60 * 1000L
        const val RETRY_BASE_MS = 5_000L
        const val RETRY_MAX_MS = 60_000L
    }
}
