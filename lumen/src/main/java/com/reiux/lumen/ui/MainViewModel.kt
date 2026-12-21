package com.reiux.lumen.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.reiux.lumen.LumenEngine
import com.reiux.lumen.R
import com.reiux.lumen.data.model.AccountBlock
import com.reiux.lumen.data.model.AlbumTargetMode
import com.reiux.lumen.data.model.AuthFailureKind
import com.reiux.lumen.data.model.BackupFolder
import com.reiux.lumen.data.model.BackupSettings
import com.reiux.lumen.data.model.GoogleAccount
import com.reiux.lumen.data.model.UploadItem
import com.reiux.lumen.data.model.UploadStatus
import com.reiux.lumen.data.repository.AlbumSyncState
import com.reiux.lumen.data.repository.SettingsRepository
import com.reiux.lumen.ui.components.NavDestination
import com.reiux.lumen.util.LocalMediaFolder
import com.reiux.lumen.util.LumenLogger
import com.reiux.lumen.util.MediaFileReader
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

sealed class ScanState {
    object Idle : ScanState()
    data class Scanning(
        val filesFound: Int,
        val foldersScanned: Int,
        val currentFolderName: String
    ) : ScanState()
    data class Done(val totalFilesFound: Int) : ScanState()
}

data class ShareUploadBatch(
    val batchId: String = UUID.randomUUID().toString(),
    val uris: List<Uri>
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = LumenEngine.get(application)
    val accountRepo = app.accountRepository
    val settingsRepo = app.settingsRepository
    val uploadRepo = app.uploadRepository

    val isSecureStorageAvailable = accountRepo.isSecureStorageAvailable

    private val _selectedDestination = MutableStateFlow(NavDestination.BACKUP)
    val selectedDestination: StateFlow<NavDestination> = _selectedDestination.asStateFlow()

    var secureStorageWarningShown = false

    // --- Transient Intent / Share State (preserved across fold/unfold/rotation) ---
    private val _incomingShareBatch = MutableStateFlow<ShareUploadBatch?>(null)
    val incomingShareBatch: StateFlow<ShareUploadBatch?> = _incomingShareBatch.asStateFlow()

    private val _queuedShareReplacement = MutableStateFlow<ShareUploadBatch?>(null)
    val queuedShareReplacement: StateFlow<ShareUploadBatch?> = _queuedShareReplacement.asStateFlow()

    private val _pendingShortcutAction = MutableStateFlow<String?>(null)
    val pendingShortcutAction: StateFlow<String?> = _pendingShortcutAction.asStateFlow()

    var hasRequestedMediaLocationUpgrade: Boolean = false

    fun setIncomingShareBatch(batch: ShareUploadBatch?) {
        _incomingShareBatch.value = batch
    }

    fun setQueuedShareReplacement(batch: ShareUploadBatch?) {
        _queuedShareReplacement.value = batch
    }

    fun setPendingShortcutAction(action: String?) {
        _pendingShortcutAction.value = action
    }

    private val connectivityObserver = com.reiux.lumen.util.ConnectivityObserver(application)
    val isOnline: StateFlow<Boolean> = connectivityObserver.isConnected
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _remoteAlbums = MutableStateFlow<List<com.reiux.lumen.data.network.GoogleAlbum>>(emptyList())
    val remoteAlbums: StateFlow<List<com.reiux.lumen.data.network.GoogleAlbum>> = _remoteAlbums.asStateFlow()

    private val _isFetchingAlbums = MutableStateFlow(false)
    val isFetchingAlbums: StateFlow<Boolean> = _isFetchingAlbums.asStateFlow()

    fun loadAlbums() {
        viewModelScope.launch {
            val accList = accounts.value
            val emails = accList.map { it.email }.toSet().ifEmpty {
                setOfNotNull(selectedAccount.value?.email)
            }
            if (emails.isEmpty()) return@launch
            _isFetchingAlbums.value = true
            try {
                val engine = com.reiux.lumen.LumenEngine.get(getApplication())
                val merged = LinkedHashMap<String, com.reiux.lumen.data.network.GoogleAlbum>()
                withContext(Dispatchers.IO) {
                    val localSaved = settingsRepo.getAllRecentAlbums(emails)
                    for (acc in accList) {
                        val webPage = runCatching { engine.photosWebClient.getAlbums(acc, pageId = null) }.getOrNull()
                        if (webPage != null) {
                            for (webAlbum in webPage.albums) {
                                settingsRepo.saveAlbumMediaKey(acc.email, webAlbum.title, webAlbum.mediaKey)
                                val idKey = "${acc.email.lowercase()}:${webAlbum.mediaKey}"
                                merged[idKey] = com.reiux.lumen.data.network.GoogleAlbum(
                                    mediaKey = webAlbum.mediaKey,
                                    title = webAlbum.title,
                                    accountEmail = acc.email,
                                    isMissing = false
                                )
                            }
                        }
                    }
                    for (saved in localSaved) {
                        val idKey = "${saved.accountEmail.orEmpty().lowercase()}:${saved.mediaKey}"
                        if (idKey !in merged) {
                            merged[idKey] = saved
                        }
                    }
                }
                _remoteAlbums.value = merged.values.toList()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                com.reiux.lumen.util.LumenLogger.w("UI") { "Failed to fetch web albums: ${e.message}" }
            } finally {
                _isFetchingAlbums.value = false
            }
        }
    }

    fun removeAlbum(album: com.reiux.lumen.data.network.GoogleAlbum) {
        val targetEmail = album.accountEmail ?: selectedAccount.value?.email ?: return
        settingsRepo.removeRecentAlbum(targetEmail, album.title)
        settingsRepo.removeRecentAlbum(targetEmail, album.mediaKey)
    }

    @JvmOverloads
    fun addAlbum(
        keyOrUrl: String,
        nickname: String?,
        targetAccountEmail: String? = null,
        previousAccountEmail: String? = null
    ): com.reiux.lumen.data.network.GoogleAlbum {
        val accountEmail = targetAccountEmail ?: selectedAccount.value?.email ?: ""
        val engine = com.reiux.lumen.LumenEngine.get(getApplication())
        val resolvedKey = com.reiux.lumen.data.network.GooglePhotosClient.resolveAlbumInput(keyOrUrl)
        val titleToSave = nickname?.ifBlank { null } ?: resolvedKey.ifBlank { keyOrUrl.trim() }

        settingsRepo.saveAlbumMediaKey(accountEmail, titleToSave, resolvedKey, previousAccountEmail)
        val resultAlbum = com.reiux.lumen.data.network.GoogleAlbum(
            mediaKey = resolvedKey,
            title = titleToSave,
            accountEmail = accountEmail
        )
        _remoteAlbums.value = (listOf(resultAlbum) + _remoteAlbums.value).distinctBy {
            "${it.accountEmail.orEmpty().lowercase()}:${it.mediaKey}:${it.title}"
        }
        return resultAlbum
    }

    private val _scrollToAccountForNudge = MutableStateFlow(false)
    val scrollToAccountForNudge: StateFlow<Boolean> = _scrollToAccountForNudge.asStateFlow()

    private var previousQueueCounts = ""

    init {
        // Track queue state transitions as before -> after
        viewModelScope.launch {
            uploadRepo.queue.collect { q ->
                val pending = q.count { it.status == UploadStatus.QUEUED }
                val active = q.count {
                    it.status == UploadStatus.HASHING ||
                    it.status == UploadStatus.CHECKING ||
                    it.status == UploadStatus.UPLOADING ||
                    it.status == UploadStatus.COMMITTING
                }
                val completed = q.count { it.status == UploadStatus.COMPLETED || it.status == UploadStatus.SKIPPED }
                val failed = q.count { it.status == UploadStatus.FAILED }
                val counts = "pending=$pending active=$active completed=$completed failed=$failed"
                if (previousQueueCounts.isNotEmpty() && previousQueueCounts != counts) {
                    LumenLogger.d("UploadState") {
                        "Queue state transition: before=($previousQueueCounts) -> after=($counts)"
                    }
                }
                previousQueueCounts = counts
            }
        }
    }

    val accounts: StateFlow<List<GoogleAccount>> = accountRepo.accounts
    val selectedAccount: StateFlow<GoogleAccount?> = accountRepo.selectedAccount

    init {
        viewModelScope.launch(Dispatchers.IO) {
            combine(selectedAccount, accounts) { sel, list -> Pair(sel, list) }.collect { (_, list) ->
                val emails = list.map { it.email }.toSet()
                if (_remoteAlbums.value.isEmpty()) {
                    _remoteAlbums.value = settingsRepo.getAllRecentAlbums(emails)
                }
                if (list.isNotEmpty()) {
                    loadAlbums()
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            accountRepo.accounts.collect { list ->
                if (list.isNotEmpty()) {
                    val primaryEmail = list.first().email
                    val currentFolders = settingsRepo.getAllFolders()
                    var needsMigration = false
                    val migrated = currentFolders.map { f ->
                        if (f.accountEmail.isNullOrBlank()) {
                            needsMigration = true
                            f.copy(accountEmail = primaryEmail)
                        } else f
                    }
                    if (needsMigration) {
                        LumenLogger.i("Migration", "Auto-migrated unassigned folders to primary account: $primaryEmail")
                        settingsRepo.saveFolders(migrated)
                    }
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            settingsRepo.recentAlbumsFlow.collect { _ ->
                val emails = accounts.value.map { it.email }.toSet()
                _remoteAlbums.value = settingsRepo.getAllRecentAlbums(emails)
            }
        }
    }

    val settings: StateFlow<BackupSettings> = settingsRepo.settings
    val isUploading: StateFlow<Boolean> = uploadRepo.isUploading
    val isPaused: StateFlow<Boolean> = uploadRepo.isPaused
    val currentUploadingItem: StateFlow<UploadItem?> = uploadRepo.currentUploadingItem
    val queue: StateFlow<List<UploadItem>> = uploadRepo.queue
    val completedCount: StateFlow<Int> = uploadRepo.completedCount
    val skippedCount: StateFlow<Int> = uploadRepo.skippedCount
    val conditionNotice: StateFlow<String?> = uploadRepo.conditionNotice
    val uploadSpeed: StateFlow<String?> = uploadRepo.uploadSpeed

    private val _isAddingAccount = MutableStateFlow(false)
    val isAddingAccount: StateFlow<Boolean> = _isAddingAccount.asStateFlow()

    private val _addAccountError = MutableStateFlow<String?>(null)
    val addAccountError: StateFlow<String?> = _addAccountError.asStateFlow()

    private val _scanState = MutableStateFlow<ScanState>(ScanState.Idle)
    val scanState: StateFlow<ScanState> = _scanState.asStateFlow()

    val accountBlock: StateFlow<AccountBlock?> = combine(selectedAccount, uploadRepo.accountBlock) { selAcc, realBlock ->
        val email = selAcc?.email
        if (!email.isNullOrBlank()) uploadRepo.peekAccountBlock(email) else realBlock
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private var scanJob: Job? = null

    private val _deviceFolders = MutableStateFlow<List<LocalMediaFolder>>(emptyList())
    val deviceFolders: StateFlow<List<LocalMediaFolder>> = _deviceFolders.asStateFlow()

    private val _isDiscoveringFolders = MutableStateFlow(false)
    val isDiscoveringFolders: StateFlow<Boolean> = _isDiscoveringFolders.asStateFlow()

    val albumSyncState: StateFlow<AlbumSyncState> = uploadRepo.albumSyncState

    override fun onCleared() {
        super.onCleared()
        connectivityObserver.unregister()
        scanJob?.cancel()
    }

    fun selectDestination(dest: NavDestination) {
        LumenLogger.i("Navigation", "Navigated to tab: ${dest.title}")
        _selectedDestination.value = dest
    }

    fun cancelScan() {
        scanJob?.cancel()
        scanJob = null
        _scanState.value = ScanState.Idle
        LumenLogger.i("BackupUI") { "User cancelled folder indexing" }
    }

    fun clearAccountBlock() {
        val email = selectedAccount.value?.email
        if (!email.isNullOrBlank()) {
            uploadRepo.clearAccountBlock(email)
        }
    }

    // --- Backup Operations ---
    fun startBackup() {
        val appCtx = getApplication<Application>()
        if (!isOnline.value) {
            LumenLogger.w("BackupUI", "Cannot start backup: No internet connection")
            android.widget.Toast.makeText(appCtx, appCtx.getString(R.string.backup_offline_toast), android.widget.Toast.LENGTH_SHORT).show()
            return
        }

        if (_scanState.value is ScanState.Scanning || uploadRepo.isUploading.value) {
            LumenLogger.d("BackupUI", "Backup or scan already in progress, ignoring start request")
            return
        }
        val allAccounts = accounts.value
        if (allAccounts.isEmpty()) {
            LumenLogger.w("BackupUI", "Cannot start backup: No account available")
            return
        }

        val currentSettings = settings.value

        scanJob?.cancel()
        scanJob = viewModelScope.launch(Dispatchers.IO) {
            _scanState.value = ScanState.Scanning(0, 0, "")
            val scanStart = System.currentTimeMillis()

            try {
                var totalFilesFound = 0
                for (account in allAccounts) {
                    val enabledFolders = settingsRepo.getFoldersForAccount(account.email).filter { it.enabled }
                    val validFolders = enabledFolders.filter {
                        if (it.accountEmail.isNullOrBlank()) {
                            LumenLogger.w("BackupUI") { "Skipping folder '${it.displayName}' because no account is assigned" }
                            false
                        } else true
                    }
                    if (validFolders.isEmpty()) continue

                    var lastProgress = com.reiux.lumen.util.ScanProgress(0, 0, "")
                    com.reiux.lumen.util.MediaFileReader.scanMediaFilesIncremental(getApplication(), validFolders)
                        .collect { progress ->
                            lastProgress = progress
                            if (!progress.isComplete) {
                                _scanState.value = ScanState.Scanning(
                                    filesFound = totalFilesFound + progress.filesFound,
                                    foldersScanned = progress.foldersScanned,
                                    currentFolderName = progress.currentFolderName
                                )
                            }
                        }

                    totalFilesFound += lastProgress.filesFound
                    if (lastProgress.scannedFiles.isNotEmpty()) {
                        uploadRepo.enqueueScannedFiles(
                            scannedFiles = lastProgress.scannedFiles,
                            account = account,
                            storageSaver = currentSettings.storageSaverQuality,
                            useQuota = currentSettings.useQuota,
                            allowDeleteAfterBackup = true
                        )
                    }
                }

                val durationMs = System.currentTimeMillis() - scanStart
                LumenLogger.i("BackupUI") { "Indexing complete: $totalFilesFound files found across accounts in ${durationMs}ms" }

                if (!uploadRepo.isUploading.value && uploadRepo.queue.value.any { it.status == UploadStatus.QUEUED }) {
                    val resumeAcc = selectedAccount.value ?: allAccounts.firstOrNull()
                    if (resumeAcc != null) {
                        uploadRepo.startQueue(
                            account = resumeAcc,
                            storageSaver = currentSettings.storageSaverQuality,
                            useQuota = currentSettings.useQuota
                        )
                    }
                }

                _scanState.value = ScanState.Done(totalFilesFound)
                delay(800L)
                _scanState.value = ScanState.Idle
            } catch (ce: CancellationException) {
                LumenLogger.i("BackupUI") { "Folder scan job cancelled" }
                _scanState.value = ScanState.Idle
                throw ce
            } catch (e: Exception) {
                LumenLogger.e("BackupUI", tr = e) { "Folder scan error: ${e.message}" }
                _scanState.value = ScanState.Idle
            }
        }
    }

    fun uploadSelectedUris(
        uris: List<Uri>,
        context: Context,
        targetAlbumMode: AlbumTargetMode = AlbumTargetMode.NONE,
        customAlbumName: String? = null,
        customAlbumNickname: String? = null,
        targetAccount: GoogleAccount? = null
    ) {
        val account = targetAccount ?: selectedAccount.value
        if (account == null) {
            LumenLogger.w("BackupUI", "Cannot upload selected URIs: No account selected")
            android.widget.Toast.makeText(
                getApplication<Application>(),
                getApplication<Application>().getString(R.string.manual_upload_no_account_toast),
                android.widget.Toast.LENGTH_LONG
            ).show()
            return
        }

        val appCtx = getApplication<Application>()
        if (!com.reiux.lumen.util.DeviceConditions.isInternetAvailable(appCtx)) {
            LumenLogger.w("BackupUI", "Cannot upload selected URIs: No internet connection")
            android.widget.Toast.makeText(appCtx, appCtx.getString(R.string.backup_offline_toast), android.widget.Toast.LENGTH_SHORT).show()
            return
        }

        LumenLogger.i("BackupUI", "User picked ${uris.size} URIs via System Photo Picker (authorities=${uris.map { it.authority }.distinct()}, albumMode=$targetAlbumMode, customName='$customAlbumName', customNickname='$customAlbumNickname')")

        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val files = mutableListOf<File>()
                    val originalPaths = mutableListOf<String?>()
                    val nameCounts = mutableMapOf<String, Int>()
                    val unsupported = mutableListOf<String>()
                    val failureReasons = mutableListOf<String>()
                    var enqueued = false
                    try {
                        for (uri in uris) {
                            ensureActive()
                            val originalName = MediaFileReader.getFileNameFromUri(appCtx, uri)
                            if (!MediaFileReader.isSupportedMedia(originalName)) {
                                unsupported.add(originalName)
                                continue
                            }
                            val realPath = MediaFileReader.resolveRealFilePathFromUri(appCtx, uri)
                            val directFile = realPath?.let { File(it) }?.takeIf { it.exists() && it.canRead() && it.length() > 0 }
                            val occurrenceIndex = nameCounts.getOrDefault(originalName, 0)
                            nameCounts[originalName] = occurrenceIndex + 1

                            val file = directFile ?: MediaFileReader.stageUriFile(appCtx, uri, originalName, occurrenceIndex)
                            if (file != null) {
                                files.add(file)
                                originalPaths.add(realPath ?: file.absolutePath)
                            } else {
                                failureReasons.add(readFailureReason(appCtx, uri))
                            }
                        }
                        if (files.isEmpty() && uris.isNotEmpty()) {
                            val allUnsupported = unsupported.size == uris.size
                            LumenLogger.w(
                                "BackupUI",
                                if (allUnsupported) {
                                    "None of the ${uris.size} picked URIs is a supported media file: $unsupported"
                                } else {
                                    "Could not read any of the ${uris.size} picked URIs"
                                }
                            )
                            withContext(Dispatchers.Main) {
                                android.widget.Toast.makeText(
                                    appCtx,
                                    if (allUnsupported) {
                                        appCtx.getString(R.string.backup_pick_unsupported_toast)
                                    } else {
                                        appCtx.getString(
                                            R.string.backup_pick_failed_toast,
                                            failureReasons.distinct().joinToString(", ")
                                        )
                                    },
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                        if (files.isNotEmpty()) {
                            val currentSettings = settings.value
                            uploadRepo.enqueueFiles(
                                files = files,
                                account = account,
                                storageSaver = currentSettings.storageSaverQuality,
                                useQuota = currentSettings.useQuota,
                                targetAlbumMode = targetAlbumMode,
                                customAlbumName = customAlbumName,
                                customAlbumNickname = customAlbumNickname,
                                originalFilePaths = originalPaths,
                                allowDeleteAfterBackup = false
                            )
                            enqueued = true
                        }
                    } finally {
                        if (!enqueued && files.isNotEmpty()) {
                            withContext(Dispatchers.IO + NonCancellable) {
                                files.forEach { MediaFileReader.cleanupStagedFile(appCtx, it) }
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                LumenLogger.e("BackupUI", tr = e) { "Error staging URIs for upload: ${e.message}" }
                android.widget.Toast.makeText(
                    getApplication<Application>(),
                    getApplication<Application>().getString(
                        R.string.backup_pick_failed_toast,
                        e.javaClass.simpleName
                    ),
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    /** One short label for why the provider refused a picked URI; shown in the failure toast. */
    private fun readFailureReason(context: Context, uri: Uri): String = try {
        context.contentResolver.openInputStream(uri)?.use { "stream ok" } ?: "empty stream"
    } catch (e: SecurityException) {
        "no permission"
    } catch (e: java.io.FileNotFoundException) {
        "file missing"
    } catch (e: Exception) {
        e.javaClass.simpleName
    }

    fun pauseBackup() {
        LumenLogger.i("BackupUI", "pauseBackup called")
        scanJob?.cancel()
        scanJob = null
        _scanState.value = ScanState.Idle
        uploadRepo.pauseQueue()
    }

    fun resumeBackup() {
        val appCtx = getApplication<Application>()
        if (!isOnline.value) {
            LumenLogger.w("BackupUI", "Cannot resume backup: No internet connection")
            android.widget.Toast.makeText(appCtx, appCtx.getString(R.string.backup_offline_toast), android.widget.Toast.LENGTH_SHORT).show()
            return
        }

        val account = selectedAccount.value ?: accounts.value.firstOrNull()
        if (account == null) {
            LumenLogger.w("BackupUI", "Cannot resume backup: No account available")
            return
        }

        LumenLogger.i("BackupUI", "Resuming backup queue")
        uploadRepo.resumeQueue(
            account = account,
            storageSaver = settings.value.storageSaverQuality,
            useQuota = settings.value.useQuota
        )
    }

    fun cancelBackup() {
        LumenLogger.w("BackupUI", "User clicked Cancel Backup")
        scanJob?.cancel()
        scanJob = null
        _scanState.value = ScanState.Idle
        uploadRepo.cancelQueue()
    }

    fun acknowledgeAccountRisk() {
        LumenLogger.i("Settings", "User acknowledged account risk disclosure")
        settingsRepo.updateHasAcknowledgedAccountRisk(true)
    }

    fun clearCompleted() {
        LumenLogger.i("BackupUI", "User clicked Clear Completed")
        uploadRepo.clearCompleted()
    }

    fun retryFailedUploads() {
        val appCtx = getApplication<Application>()
        if (!isOnline.value) {
            LumenLogger.w("BackupUI", "Cannot retry failed uploads: No internet connection")
            android.widget.Toast.makeText(appCtx, appCtx.getString(R.string.backup_offline_toast), android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        LumenLogger.i("BackupUI", "User clicked Retry Failed Uploads")
        val currentQueue = uploadRepo.queue.value
        val failedIds = currentQueue.filter { it.status == UploadStatus.FAILED || it.status == UploadStatus.STOPPED }.map { it.id }.toSet()
        if (failedIds.isEmpty()) return

        uploadRepo.retryFailedItems(failedIds)
        val selectedAcc = selectedAccount.value ?: accounts.value.firstOrNull()
        if (selectedAcc != null) {
            uploadRepo.startQueue(selectedAcc, settingsRepo.settings.value.storageSaverQuality, settingsRepo.settings.value.useQuota)
        }
    }

    fun retrySingleItem(itemId: String) {
        val appCtx = getApplication<Application>()
        if (!isOnline.value) {
            LumenLogger.w("BackupUI", "Cannot retry item $itemId: No internet connection")
            android.widget.Toast.makeText(appCtx, appCtx.getString(R.string.backup_offline_toast), android.widget.Toast.LENGTH_SHORT).show()
            return
        }

        val account = selectedAccount.value ?: accounts.value.firstOrNull()
        if (account == null) {
            LumenLogger.w("BackupUI", "Cannot retry item $itemId: No account available")
            return
        }

        LumenLogger.i("BackupUI", "User retried single upload item $itemId")
        uploadRepo.retryFailedItems(setOf(itemId))
        uploadRepo.resumeQueue(
            account = account,
            storageSaver = settings.value.storageSaverQuality,
            useQuota = settings.value.useQuota
        )
    }

    // --- Folders Operations ---
    fun toggleFolder(path: String, enabled: Boolean) = toggleFolder(path, null, enabled)
    fun toggleFolder(path: String, accountEmail: String?, enabled: Boolean) {
        LumenLogger.i("FoldersUI", "Toggled folder '$path' (email=$accountEmail) to enabled=$enabled")
        settingsRepo.toggleFolder(path, accountEmail, enabled)
    }

    @JvmOverloads
    fun addFolder(folder: BackupFolder, previousAccountEmail: String? = null) {
        val targetEmail = folder.accountEmail ?: selectedAccount.value?.email
        val folderWithEmail = if (folder.accountEmail.isNullOrBlank() && !targetEmail.isNullOrBlank()) {
            folder.copy(accountEmail = targetEmail)
        } else folder
        val lookupEmail = previousAccountEmail ?: folderWithEmail.accountEmail
        val previousFolder = settings.value.folders.firstOrNull {
            SettingsRepository.matchesFolderPath(it.path, folderWithEmail.path) &&
                (matchesAccount(it.accountEmail, lookupEmail) || matchesAccount(it.accountEmail, folderWithEmail.accountEmail))
        }
        val albumChangedOrSet = folderWithEmail.targetAlbumMode != AlbumTargetMode.NONE && (
            previousFolder == null ||
                !matchesAccount(previousFolder.accountEmail, folderWithEmail.accountEmail) ||
                previousFolder.targetAlbumMode != folderWithEmail.targetAlbumMode ||
                previousFolder.customAlbumName != folderWithEmail.customAlbumName ||
                previousFolder.displayName != folderWithEmail.displayName
            )
        LumenLogger.i("FoldersUI", "Added folder '${folderWithEmail.path}' (${folderWithEmail.displayName}) for email=$targetEmail")
        settingsRepo.addFolder(folderWithEmail, previousAccountEmail)
        if (albumChangedOrSet && settingsRepo.settings.value.autoSyncAlbums && folderWithEmail.enabled && isOnline.value) {
            syncFolderToAlbum(folderWithEmail)
        }
    }

    fun discoverDeviceFolders() {
        if (_isDiscoveringFolders.value) return
        viewModelScope.launch {
            _isDiscoveringFolders.value = true
            try {
                _deviceFolders.value = MediaFileReader.discoverLocalMediaFolders(getApplication())
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                LumenLogger.w("FoldersUI") { "Device folder discovery failed: ${e.message}" }
            } finally {
                _isDiscoveringFolders.value = false
            }
        }
    }

    private fun findConfiguredFolderForDiscovered(path: String, targetEmail: String?): BackupFolder? {
        val folders = settings.value.folders
        if (!targetEmail.isNullOrBlank()) {
            folders.firstOrNull {
                SettingsRepository.matchesFolderPath(it.path, path) &&
                    matchesAccount(it.accountEmail, targetEmail)
            }?.let { return it }
        }
        return folders.firstOrNull {
            SettingsRepository.matchesFolderPath(it.path, path) &&
                (targetEmail.isNullOrBlank() || it.accountEmail.isNullOrBlank())
        }
    }

    fun toggleDiscoveredFolder(
        discovered: LocalMediaFolder,
        enabled: Boolean,
        accountEmail: String?
    ) {
        val targetEmail = accountEmail ?: selectedAccount.value?.email
        val existing = findConfiguredFolderForDiscovered(discovered.path, targetEmail)
        if (existing != null) {
            if (existing.accountEmail.isNullOrBlank() && !targetEmail.isNullOrBlank()) {
                addFolder(
                    existing.copy(enabled = enabled, accountEmail = targetEmail),
                    previousAccountEmail = ""
                )
            } else {
                toggleFolder(existing.path, existing.accountEmail ?: targetEmail, enabled)
            }
        } else if (enabled) {
            addFolder(
                BackupFolder(
                    path = discovered.path,
                    displayName = discovered.displayName,
                    enabled = true,
                    includeSubfolders = false,
                    accountEmail = targetEmail
                )
            )
        }
    }

    fun assignAlbumToDiscoveredFolder(
        discovered: LocalMediaFolder,
        mode: AlbumTargetMode,
        customAlbumName: String?,
        customAlbumNickname: String?,
        accountEmail: String?
    ) {
        val targetEmail = accountEmail ?: selectedAccount.value?.email
        val existing = findConfiguredFolderForDiscovered(discovered.path, targetEmail)
        val resolvedEmail = existing?.accountEmail?.takeIf { it.isNotBlank() } ?: targetEmail
        val prevEmail = if (existing != null && existing.accountEmail.isNullOrBlank() && !resolvedEmail.isNullOrBlank()) {
            ""
        } else {
            existing?.accountEmail
        }
        val updated = (existing ?: BackupFolder(
            path = discovered.path,
            displayName = discovered.displayName,
            enabled = true,
            includeSubfolders = false,
            accountEmail = resolvedEmail
        )).copy(
            enabled = existing?.enabled ?: true,
            targetAlbumMode = mode,
            customAlbumName = customAlbumName,
            customAlbumNickname = customAlbumNickname,
            accountEmail = resolvedEmail
        )
        addFolder(updated, previousAccountEmail = prevEmail)
    }

    fun syncAllAlbums() {
        if (!isOnline.value) {
            android.widget.Toast.makeText(getApplication(), R.string.toast_album_sync_offline, android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val targets = settings.value.folders.filter {
            it.enabled && it.targetAlbumMode != AlbumTargetMode.NONE && !it.accountEmail.isNullOrBlank()
        }
        if (targets.isEmpty()) {
            android.widget.Toast.makeText(getApplication(), R.string.toast_album_sync_none, android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        uploadRepo.syncFoldersToAlbums(targets)
    }

    fun syncFolderToAlbum(folder: BackupFolder) {
        if (folder.targetAlbumMode == AlbumTargetMode.NONE) {
            android.widget.Toast.makeText(getApplication(), R.string.toast_album_sync_none, android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        if (!isOnline.value) {
            android.widget.Toast.makeText(getApplication(), R.string.toast_album_sync_offline, android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val resolved = if (folder.accountEmail.isNullOrBlank()) {
            folder.copy(accountEmail = selectedAccount.value?.email)
        } else folder
        if (resolved.accountEmail.isNullOrBlank()) return

        uploadRepo.syncFoldersToAlbums(listOf(resolved))
    }

    fun cancelAlbumSync() {
        uploadRepo.cancelAlbumSync()
    }

    fun dismissAlbumSyncState() {
        uploadRepo.resetAlbumSyncState()
    }

    fun removeFolder(path: String) = removeFolder(path, null)
    fun removeFolder(path: String, accountEmail: String?) {
        LumenLogger.i("FoldersUI", "Removed folder '$path' (email=$accountEmail)")
        settingsRepo.removeFolder(path, accountEmail)
    }

    fun setIncludeSubfolders(path: String, includeSubfolders: Boolean) = setIncludeSubfolders(path, null, includeSubfolders)
    fun setIncludeSubfolders(path: String, accountEmail: String?, includeSubfolders: Boolean) {
        LumenLogger.i("FoldersUI", "Set includeSubfolders=$includeSubfolders for folder '$path' (email=$accountEmail)")
        settingsRepo.setIncludeSubfolders(path, accountEmail, includeSubfolders)
    }

    fun setFolderDeleteAfterBackup(path: String, accountEmail: String?, enabled: Boolean) {
        LumenLogger.i("FoldersUI", "Set deleteAfterBackup=$enabled for folder '$path' (email=$accountEmail)")
        settingsRepo.setFolderDeleteAfterBackup(path, accountEmail, enabled)
    }

    private fun matchesAccount(e1: String?, e2: String?): Boolean {
        if (e1.isNullOrBlank() && e2.isNullOrBlank()) return true
        if (e1.isNullOrBlank() || e2.isNullOrBlank()) return false
        return e1.equals(e2, ignoreCase = true)
    }

    // --- Settings Operations ---
    fun updateAutoBackup(enabled: Boolean) {
        LumenLogger.i("SettingsUI", "Auto backup updated to: $enabled")
        settingsRepo.updateAutoBackup(enabled)
    }

    fun updateWifiOnly(enabled: Boolean) {
        LumenLogger.i("SettingsUI", "Backup over Wi-Fi only updated to: $enabled")
        settingsRepo.updateWifiOnly(enabled)
    }

    fun updateChargingOnly(enabled: Boolean) {
        LumenLogger.i("SettingsUI", "Backup while charging only updated to: $enabled")
        settingsRepo.updateChargingOnly(enabled)
    }

    fun updateStorageSaver(enabled: Boolean) {
        LumenLogger.i("SettingsUI", "Storage Saver quality updated to: $enabled")
        settingsRepo.updateStorageSaver(enabled)
    }

    fun updateUseQuota(enabled: Boolean) {
        LumenLogger.i("SettingsUI", "Use Account Quota updated to: $enabled")
        settingsRepo.updateUseQuota(enabled)
    }

    fun updateUploadThreads(threads: Int) {
        val safeThreads = threads.coerceIn(1, 20)
        LumenLogger.i("SettingsUI", "Concurrent upload threads updated to: $safeThreads")
        settingsRepo.updateUploadThreads(safeThreads)
    }

    fun updateColorPreset(preset: String) {
        LumenLogger.i("SettingsUI", "Color preset updated to: $preset")
        settingsRepo.updateColorPreset(preset)
    }

    fun updateNotifications(enabled: Boolean) {
        LumenLogger.i("SettingsUI", "Notifications updated to: $enabled")
        settingsRepo.updateNotifications(enabled)
    }

    fun updateDeleteAfterBackup(enabled: Boolean) {
        LumenLogger.i("SettingsUI", "Delete photos after backup updated to: $enabled")
        settingsRepo.updateDeleteAfterBackup(enabled)
    }

    fun updateAutoSyncAlbums(enabled: Boolean) {
        LumenLogger.i("SettingsUI", "Auto-sync albums updated to: $enabled")
        settingsRepo.updateAutoSyncAlbums(enabled)
    }

    fun markAccountSwipeNudgeShown() {
        settingsRepo.markAccountSwipeNudgeShown()
    }

    fun consumeScrollToAccountForNudge() {
        _scrollToAccountForNudge.value = false
    }

    fun setHasCompletedOnboarding(completed: Boolean) {
        LumenLogger.i("Onboarding", "Onboarding state updated to: $completed")
        settingsRepo.updateHasCompletedOnboarding(completed)
    }

    fun updateSaveLogs(enabled: Boolean, context: Context) {
        LumenLogger.i("SettingsUI", "Save debug logs to file updated to: $enabled")
        settingsRepo.updateSaveLogs(enabled)
        com.reiux.lumen.util.LumenLogger.setFileLogging(enabled, getApplication())
    }

    fun exportLogs(context: Context) {
        LumenLogger.i("SettingsUI", "User triggered export logs")
        com.reiux.lumen.util.LumenLogger.exportLogs(context)
    }

    fun clearLogs(context: Context) {
        LumenLogger.i("SettingsUI", "User cleared debug logs")
        com.reiux.lumen.util.LumenLogger.clearLogs(context)
    }

    // --- Accounts Operations ---
    fun selectAccount(email: String) {
        LumenLogger.i("AccountsUI", "Switched active account to: $email")
        accountRepo.selectAccount(email)
        uploadRepo.getAccountBlock(email)
    }

    fun updateDisplayName(email: String, displayName: String) {
        LumenLogger.i("AccountsUI", "Updated display name for $email to '$displayName'")
        accountRepo.updateDisplayName(email, displayName)
    }

    fun removeAccount(email: String) {
        LumenLogger.i("AccountsUI", "Removed account: $email")
        val cleanEmail = email.trim()
        val removedAvatarPath = accountRepo.accounts.value
            .firstOrNull { it.email.equals(cleanEmail, ignoreCase = true) }
            ?.avatarPath

        uploadRepo.removeAccountData(cleanEmail)
        settingsRepo.removeAccountData(cleanEmail)
        accountRepo.removeAccount(cleanEmail)

        val appCtx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO + NonCancellable) {
            uploadRepo.purgeAccountHashCache(cleanEmail)
            try {
                val avatarsDir = File(appCtx.filesDir, "avatars")
                val avatarsCanonicalPrefix = try {
                    avatarsDir.canonicalPath.trimEnd('/') + "/"
                } catch (_: Exception) {
                    avatarsDir.absolutePath.trimEnd('/') + "/"
                }
                val candidates = linkedSetOf(
                    File(avatarsDir, "${email.hashCode()}.jpg"),
                    File(avatarsDir, "${email.lowercase().hashCode()}.jpg"),
                    File(avatarsDir, "${cleanEmail.hashCode()}.jpg"),
                    File(avatarsDir, "${cleanEmail.lowercase().hashCode()}.jpg")
                )
                if (!removedAvatarPath.isNullOrBlank()) {
                    val savedAvatarFile = File(removedAvatarPath)
                    val savedCanonical = try {
                        savedAvatarFile.canonicalPath
                    } catch (_: Exception) {
                        savedAvatarFile.absolutePath
                    }
                    if (savedCanonical.startsWith(avatarsCanonicalPrefix)) {
                        candidates.add(savedAvatarFile)
                    }
                }
                for (avatarFile in candidates) {
                    if (avatarFile.exists()) {
                        avatarFile.delete()
                    }
                }
            } catch (e: Exception) {
                LumenLogger.w("AccountsUI") { "Failed cleaning avatar files for removed account: ${e.message}" }
            }
        }
    }

    fun addAccountWithToken(token: String) {
        LumenLogger.i("AccountsUI", "Adding account via OAuth token...")
        viewModelScope.launch {
            _isAddingAccount.value = true
            _addAccountError.value = null
            accountRepo.addAccountFromOAuthToken(token)
                .onSuccess {
                    LumenLogger.i("AccountsUI", "Successfully added account via OAuth token: ${it.email}")
                    uploadRepo.clearAccountBlock(it.email)
                    _isAddingAccount.value = false
                }
                .onFailure {
                    LumenLogger.e("AccountsUI", "Failed to authenticate account with OAuth token: ${it.message}", it)
                    // Set the error BEFORE clearing the loading flag: the add-account dialog
                    // closes on "finished + no error", so the error must be committed first
                    // or a one-frame gap can be read as success.
                    _addAccountError.value = it.message ?: "Failed to authenticate account"
                    _isAddingAccount.value = false
                }
        }
    }

    fun addAccountWithCredential(credential: String) {
        LumenLogger.i("AccountsUI", "Importing account credential string...")
        viewModelScope.launch {
            _isAddingAccount.value = true
            _addAccountError.value = null
            accountRepo.importCredentialString(credential)
                .onSuccess {
                    LumenLogger.i("AccountsUI", "Successfully imported credential for: ${it.email}")
                    uploadRepo.clearAccountBlock(it.email)
                    _isAddingAccount.value = false
                }
                .onFailure {
                    LumenLogger.e("AccountsUI", "Failed to import credential string: ${it.message}", it)
                    // Set the error BEFORE clearing the loading flag (see addAccountWithToken).
                    _addAccountError.value = it.message ?: "Failed to import credential"
                    _isAddingAccount.value = false
                }
        }
    }

    fun clearAddAccountError() {
        _addAccountError.value = null
    }

    fun updateAccountAvatar(email: String, uri: Uri, context: Context) {
        LumenLogger.i("AccountsUI", "Updating custom avatar for $email")
        val appCtx = getApplication<Application>()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                var tempFile: File? = null
                try {
                    val avatarDir = File(appCtx.filesDir, "avatars").apply { mkdirs() }
                    val targetFile = File(avatarDir, "${email.hashCode()}.jpg")
                    val staged = File(avatarDir, "${email.hashCode()}_${UUID.randomUUID()}.tmp")
                    tempFile = staged
                    val copied = appCtx.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(staged).use { output ->
                            MediaFileReader.copyStreamWithLimit(input, output, MediaFileReader.MAX_AVATAR_BYTES)
                        }
                        true
                    } ?: false
                    if (copied && staged.exists() && staged.length() > 0L) {
                        if (targetFile.exists()) targetFile.delete()
                        if (!staged.renameTo(targetFile)) {
                            staged.copyTo(targetFile, overwrite = true)
                            staged.delete()
                        }
                        if (targetFile.exists()) {
                            accountRepo.updateAvatar(email, targetFile.absolutePath)
                        }
                    } else {
                        staged.delete()
                    }
                } catch (ce: CancellationException) {
                    tempFile?.delete()
                    throw ce
                } catch (e: IOException) {
                    tempFile?.delete()
                    LumenLogger.w("AccountsUI") { "Avatar stream failed or exceeded limit for $email: ${e.message}" }
                } catch (e: Exception) {
                    tempFile?.delete()
                    LumenLogger.w("AccountsUI") { "Failed to update custom avatar for $email: ${e.message}" }
                }
            }
        }
    }

    private fun getFileNameFromUri(context: Context, uri: Uri): String {
        return MediaFileReader.getFileNameFromUri(context, uri)
    }
}
