package com.drdisagree.teledrive.presentation.transfer

import android.content.Context
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.transfer.TransferScheduler
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.presentation.copy.CopyDirection
import com.drdisagree.teledrive.presentation.copy.CopyHistoryUi
import com.drdisagree.teledrive.presentation.copy.CopyItemUi
import com.drdisagree.teledrive.presentation.copy.CopyRunUi
import com.drdisagree.teledrive.presentation.copy.CopyStage
import com.drdisagree.teledrive.presentation.copy.GPhotosCopyUiState
import com.drdisagree.teledrive.presentation.copy.UploadToGPhotosRequest
import com.reiux.lumen.data.model.AlbumTargetMode
import com.reiux.lumen.data.model.GoogleAccount
import com.reiux.lumen.data.model.UploadStatus
import com.reiux.lumen.data.repository.AccountRepository
import com.reiux.lumen.data.repository.UploadRepository
import com.reiux.lumen.util.LumenLogger
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Keeps one bridge engine per process so a run survives activity recreation. */
object GPhotosUploadHolder {
    @Volatile
    private var engine: GPhotosUploadEngine? = null

    fun get(
        context: Context,
        accountRepository: AccountRepository,
        uploadRepository: UploadRepository,
        transferRepository: TransferRepository,
        fileRepository: FileRepository,
        transferScheduler: TransferScheduler,
        settingsRepository: SettingsRepository
    ): GPhotosUploadEngine = engine ?: GPhotosUploadEngine(
        context = context.applicationContext,
        accountRepository = accountRepository,
        uploadRepository = uploadRepository,
        transferRepository = transferRepository,
        fileRepository = fileRepository,
        transferScheduler = transferScheduler,
        settingsRepository = settingsRepository
    ).also { engine = it }

    fun current(): GPhotosUploadEngine? = engine
}

/**
 * Copies TeleDrive media the other way: into G-photos.
 *
 * A file that is not on this device yet is downloaded through the normal TeleDrive transfer
 * queue first, then handed to G-photos' own upload queue ([UploadRepository]) - which already
 * does hashing, duplicate checks, album creation, retries and the foreground service. The local
 * copy is deleted again once the upload finished, unless the file was already available offline.
 *
 * Progress is published as the same [GPhotosCopyUiState] the other direction uses, so the home
 * status card and its details window are shared.
 */
class GPhotosUploadEngine(
    context: Context,
    private val accountRepository: AccountRepository,
    private val uploadRepository: UploadRepository,
    private val transferRepository: TransferRepository,
    private val fileRepository: FileRepository,
    private val transferScheduler: TransferScheduler,
    private val settingsRepository: SettingsRepository
) {
    private val context: Context = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(GPhotosCopyUiState())
    val state: StateFlow<GPhotosCopyUiState> = _state.asStateFlow()

    private var job: Job? = null

    @Volatile private var paused = false
    @Volatile private var cancelled = false
    @Volatile private var pausedUploadQueue = false
    private val cancelledItems = ConcurrentHashMap.newKeySet<String>()
    private val uploadItemIds = ConcurrentHashMap<String, String>()
    /** Local copies by drive file id, kept across runs so a retry does not re-download. */
    private val knownLocal = ConcurrentHashMap<String, String>()
    private var lastAlbumKey: String? = null
    private var lastAlbumTitle: String? = null

    val isRunning: Boolean get() = job?.isActive == true

    fun start(request: UploadToGPhotosRequest, albumKey: String?, albumNickname: String?): Boolean {
        if (isRunning) return false
        if (request.fileIds.isEmpty() && request.folderId == null) return false
        val account = accountRepository.selectedAccount.value ?: return false
        paused = false
        cancelled = false
        cancelledItems.clear()
        uploadItemIds.clear()
        lastAlbumKey = albumKey
        lastAlbumTitle = albumNickname
        job = scope.launch {
            try {
                run(request, albumKey, albumNickname, account)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LumenLogger.w(TAG) { "Copy to G-photos failed: ${e.message}" }
                markRemainingFailed(e.message ?: "Copy failed")
            } finally {
                finish()
            }
        }
        return true
    }

    fun togglePause() {
        if (!isRunning) return
        paused = !paused
        _state.update { it.copy(run = it.run?.copy(paused = paused)) }
        if (paused) {
            uploadRepository.pauseQueue()
            pausedUploadQueue = true
        } else {
            accountRepository.selectedAccount.value?.let {
                uploadRepository.resumeQueue(it, storageSaver = false)
            }
            pausedUploadQueue = false
        }
    }

    fun cancel() {
        if (!isRunning) return
        cancelled = true
        uploadRepository.cancelItems(uploadItemIds.values.toSet())
        uploadItemIds.clear()
        job?.cancel()
    }

    fun cancelItem(key: String) {
        cancelledItems.add(key)
        uploadItemIds.remove(key)?.let { id ->
            uploadRepository.cancelItems(setOf(id))
        }
        updateItem(key) { row ->
            row.copy(
                downloadStage = if (row.downloadStage.isTerminal) row.downloadStage else CopyStage.CANCELLED,
                uploadStage = if (row.uploadStage.isTerminal) row.uploadStage else CopyStage.CANCELLED,
                downloadSpeed = 0L,
                uploadSpeed = 0L
            )
        }
    }

    fun retryFailed(): Boolean {
        if (isRunning) return false
        val run = _state.value.run ?: return false
        val failedIds = run.items.filter { it.isFailed }.map { it.key }
        if (failedIds.isEmpty()) return false
        _state.update { it.copy(run = null) }
        return start(UploadToGPhotosRequest(fileIds = failedIds), lastAlbumKey, lastAlbumTitle)
    }

    fun dismissRun() {
        if (isRunning) return
        _state.update { it.copy(run = null) }
    }

    // ---------------------------------------------------------------------------------------

    private suspend fun run(
        request: UploadToGPhotosRequest,
        albumKey: String?,
        albumNickname: String?,
        account: GoogleAccount
    ) {
        val files = resolveFiles(request)
        if (files.isEmpty()) return
        val startedAt = System.currentTimeMillis()
        _state.update {
            it.copy(
                run = CopyRunUi(
                    id = startedAt,
                    active = true,
                    direction = CopyDirection.TO_GPHOTOS,
                    destination = albumNickname ?: albumKey ?: "G-photos",
                    startedAt = startedAt,
                    items = files.map { file ->
                        CopyItemUi(
                            key = file.id,
                            name = file.name,
                            isVideo = file.category == FileCategory.VIDEO
                        )
                    }
                )
            )
        }

        // Enqueue as each file becomes local, then wait for the uploads at the end: the
        // G-photos upload workers can then run several files in parallel.
        val queued = mutableListOf<Pair<DriveFile, File>>()
        for (driveFile in files) {
            if (cancelled) break
            if (cancelledItems.contains(driveFile.id)) continue
            val local = try {
                prepareLocal(driveFile)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LumenLogger.w(TAG) { "Failed to prepare ${driveFile.name}: ${e.message}" }
                updateItem(driveFile.id) {
                    it.copy(downloadStage = CopyStage.FAILED, error = e.message)
                }
                null
            }
            if (local == null) continue
            uploadRepository.enqueueFiles(
                files = listOf(local),
                account = account,
                storageSaver = false,
                targetAlbumMode = if (albumKey != null) {
                    AlbumTargetMode.CUSTOM_NAME
                } else {
                    AlbumTargetMode.NONE
                },
                customAlbumName = albumKey,
                customAlbumNickname = albumNickname
            )
            uploadRepository.queue.value
                .firstOrNull { it.filePath == local.absolutePath }
                ?.let { queueItem ->
                    uploadItemIds[driveFile.id] = queueItem.id
                    updateItem(driveFile.id) {
                        it.copy(uploadStage = CopyStage.UPLOADING, uploadTotal = local.length())
                    }
                }
            queued += driveFile to local
        }

        for ((driveFile, local) in queued) {
            val uploaded = awaitUpload(driveFile.id, local, account)
            if (uploaded && knownLocal[driveFile.id] == local.absolutePath) {
                runCatching { local.delete() }
                knownLocal.remove(driveFile.id)
            }
        }
    }

    private suspend fun resolveFiles(request: UploadToGPhotosRequest): List<DriveFile> {
        val ids = if (request.folderId != null) {
            fileRepository.observeFiles(
                FileQuerySpec(folderId = request.folderId, filterByFolder = true)
            ).first().map { it.id }
        } else {
            request.fileIds
        }
        if (ids.isEmpty()) return emptyList()
        return fileRepository.filesByIds(ids)
            .filter { it.category == FileCategory.IMAGE || it.category == FileCategory.VIDEO }
    }

    /** Makes the file local, downloading it through the transfer queue when needed. */
    private suspend fun prepareLocal(driveFile: DriveFile): File? {
        knownLocal[driveFile.id]?.let(::File)?.takeIf { it.isFile }?.let { known ->
            markLocal(driveFile.id, known)
            return known
        }
        driveFile.localPath?.let(::File)?.takeIf { it.isFile }?.let { existing ->
            markLocal(driveFile.id, existing)
            return existing
        }
        updateItem(driveFile.id) { it.copy(downloadStage = CopyStage.DOWNLOADING) }
        var attempt = 0
        while (true) {
            if (transferRepository.enqueueDownload(driveFile.id) is AppResult.Failure) {
                if (attempt == 0) {
                    throw IllegalStateException("Could not queue the download of ${driveFile.name}")
                }
                return null
            }
            val local = awaitDownload(driveFile.id)
            if (local != null) {
                knownLocal[driveFile.id] = local.absolutePath
                return local
            }
            if (cancelled || cancelledItems.contains(driveFile.id) || !retryUntilDone()) return null
            attempt++
            updateItem(driveFile.id) {
                it.copy(downloadStage = CopyStage.QUEUED, error = "Retrying ($attempt)…")
            }
            delay(retryDelayMs(attempt))
        }
    }

    private fun markLocal(key: String, file: File) {
        updateItem(key) {
            it.copy(
                downloadStage = CopyStage.COMPLETED,
                downloadedBytes = file.length(),
                downloadTotal = file.length(),
                downloadSpeed = 0L
            )
        }
    }

    /** Waits for the queued TeleDrive download and returns the local path it produced. */
    private suspend fun awaitDownload(fileId: String): File? {
        val startedAt = System.currentTimeMillis()
        var lastProgressAt = startedAt
        var lastBytes = -1L
        var sawTask = false
        while (true) {
            if (cancelled || cancelledItems.contains(fileId)) return null
            val task = transferRepository.latestForFile(fileId)
            if (task != null) {
                sawTask = true
                val now = System.currentTimeMillis()
                if (task.transferredBytes > lastBytes) {
                    lastBytes = task.transferredBytes
                    lastProgressAt = now
                }
                updateItem(fileId) { row ->
                    row.copy(
                        downloadStage = when (task.state) {
                            TransferState.COMPLETED -> CopyStage.COMPLETED
                            TransferState.FAILED, TransferState.CANCELLED -> CopyStage.FAILED
                            TransferState.PAUSED -> CopyStage.PAUSED
                            else -> CopyStage.DOWNLOADING
                        },
                        downloadedBytes = task.transferredBytes,
                        downloadTotal = task.sizeBytes.takeIf { it > 0L } ?: row.downloadTotal,
                        downloadSpeed = task.speedBytesPerSecond
                    )
                }
                when (task.state) {
                    TransferState.COMPLETED -> {
                        // The file row is updated right after the transfer completes.
                        val deadline = System.currentTimeMillis() + LOCAL_PATH_GRACE_MS
                        while (System.currentTimeMillis() < deadline) {
                            val path = fileRepository.filesByIds(listOf(fileId))
                                .firstOrNull()
                                ?.localPath
                            if (path != null && File(path).isFile) return File(path)
                            delay(POLL_MS)
                        }
                        return null
                    }

                    TransferState.FAILED, TransferState.CANCELLED -> return null
                    else -> if (now - lastProgressAt > DOWNLOAD_STALL_MS) {
                        transferScheduler.kick(
                            settingsRepository.preferences.first().allowMeteredTransfers
                        )
                        lastProgressAt = now
                    }
                }
            } else if (!sawTask && System.currentTimeMillis() - startedAt > FIRST_TASK_TIMEOUT_MS) {
                return null
            }
            delay(POLL_MS)
        }
    }

    /** Waits for this file's entry in the G-photos upload queue to reach a terminal state. */
    private suspend fun awaitUpload(key: String, local: File, account: GoogleAccount): Boolean {
        var attempt = 0
        var albumAttempts = 0
        var lastBytes = -1L
        var lastProgressAt = System.currentTimeMillis()
        var lastHealAt = 0L
        while (true) {
            if (cancelled || cancelledItems.contains(key)) return false
            val item = uploadRepository.queue.value
                .firstOrNull { it.filePath == local.absolutePath }
            if (item != null) {
                updateItem(key) { row ->
                    row.copy(
                        uploadStage = when (item.status) {
                            UploadStatus.COMPLETED, UploadStatus.SKIPPED -> CopyStage.COMPLETED
                            UploadStatus.FAILED, UploadStatus.STOPPED -> CopyStage.FAILED
                            UploadStatus.QUEUED -> CopyStage.QUEUED
                            else -> CopyStage.UPLOADING
                        },
                        uploadedBytes = item.bytesUploaded,
                        uploadTotal = item.fileSize.takeIf { it > 0L } ?: row.uploadTotal,
                        uploadState = item.status.name,
                        error = item.error
                    )
                }
                val now = System.currentTimeMillis()
                if (item.bytesUploaded > lastBytes) {
                    lastBytes = item.bytesUploaded
                    lastProgressAt = now
                } else if (now - lastProgressAt > UPLOAD_HEAL_AFTER_MS &&
                    now - lastHealAt > UPLOAD_HEAL_AFTER_MS
                ) {
                    // Either the queue reports idle while the item stays claimed (its worker
                    // is gone), or a worker is hung on the item for far too long. Put the
                    // item back and make sure the queue runs.
                    val queueIdle = !uploadRepository.isUploading.value
                    val hungTooLong = now - lastProgressAt > UPLOAD_HARD_HEAL_AFTER_MS
                    if (queueIdle || hungTooLong) {
                        lastHealAt = now
                        LumenLogger.w(TAG) {
                            "Upload ${item.id} not moving (queueIdle=$queueIdle), restarting it"
                        }
                        uploadRepository.requeueItems(setOf(item.id))
                        uploadRepository.startQueue(account, storageSaver = false, useQuota = false)
                    }
                }
                when (item.status) {
                    UploadStatus.COMPLETED, UploadStatus.SKIPPED -> return true
                    UploadStatus.FAILED, UploadStatus.STOPPED -> {
                        val albumGone = item.error?.contains("Album not found") == true ||
                                item.error?.contains("album no longer exists", ignoreCase = true) == true ||
                                item.error?.contains("Failed to create album", ignoreCase = true) == true
                        if (albumGone && albumAttempts >= MAX_ALBUM_RETRIES) return false
                        if (cancelled ||
                            cancelledItems.contains(key) ||
                            !retryUntilDone()
                        ) {
                            return false
                        }
                        if (albumGone) albumAttempts++
                        attempt++
                        uploadRepository.retryFailedItems(setOf(item.id))
                        uploadRepository.startQueue(account, storageSaver = false, useQuota = false)
                        updateItem(key) {
                            it.copy(uploadStage = CopyStage.QUEUED, error = "Retrying ($attempt)…")
                        }
                        delay(retryDelayMs(attempt))
                        continue
                    }

                    else -> Unit
                }
            } else if (uploadItemIds[key] != null) {
                // Removed from the queue (cancelled from the card).
                return false
            }
            delay(POLL_MS)
        }
    }

    private suspend fun retryUntilDone(): Boolean =
        settingsRepository.preferences.first().copyRetryUntilDone

    private fun retryDelayMs(attempt: Int): Long =
        (RETRY_BASE_MS shl (attempt - 1).coerceIn(0, 4)).coerceAtMost(RETRY_MAX_MS)

    private suspend fun finish() {
        withContext(NonCancellable) {
            // Never leave the shared upload queue paused because of this copy.
            if (pausedUploadQueue) {
                pausedUploadQueue = false
                accountRepository.selectedAccount.value?.let {
                    runCatching { uploadRepository.resumeQueue(it, storageSaver = false) }
                }
            }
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
            uploadItemIds.clear()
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

    private companion object {
        const val TAG = "GPhotosUpload"
        const val POLL_MS = 500L
        const val FIRST_TASK_TIMEOUT_MS = 60_000L
        const val DOWNLOAD_STALL_MS = 120_000L
        const val LOCAL_PATH_GRACE_MS = 10_000L
        const val MAX_HISTORY = 20
        const val MAX_ALBUM_RETRIES = 3
        const val UPLOAD_HEAL_AFTER_MS = 15_000L
        const val UPLOAD_HARD_HEAL_AFTER_MS = 90_000L
        const val RETRY_BASE_MS = 5_000L
        const val RETRY_MAX_MS = 60_000L
    }
}
