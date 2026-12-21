package com.reiux.lumen

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.pm.ShortcutManagerCompat
import com.reiux.lumen.data.model.UploadStatus
import com.reiux.lumen.data.network.GoogleAuthClient
import com.reiux.lumen.data.network.GooglePhotosClient
import com.reiux.lumen.data.network.GooglePhotosWebClient
import com.reiux.lumen.data.repository.AccountRepository
import com.reiux.lumen.data.repository.GPhotosDownloadRepository
import com.reiux.lumen.data.repository.SettingsRepository
import com.reiux.lumen.data.repository.UploadRepository
import com.reiux.lumen.service.BackgroundUploadWorker
import com.reiux.lumen.service.MediaContentJobService
import com.reiux.lumen.service.UploadForegroundService
import com.reiux.lumen.util.FolderWatcherManager
import com.reiux.lumen.util.LumenLogger
import com.reiux.lumen.util.MediaFileReader
import com.reiux.lumen.util.MediaPermissionState
import com.reiux.lumen.util.mediaPermissionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.CopyOnWriteArraySet
import kotlinx.coroutines.withContext

data class LumenLiveStatus(
    val isActive: Boolean,
    val isPaused: Boolean,
    val currentFileName: String?,
    val completedCount: Int,
    val totalCount: Int,
    val progressPercent: Int,
    val uploadSpeed: String?,
    val conditionNotice: String?
)

class LumenEngine private constructor(private val appContext: Context) {

    val settingsRepository: SettingsRepository = SettingsRepository(appContext)
    val authClient: GoogleAuthClient = GoogleAuthClient()
    val photosClient: GooglePhotosClient = GooglePhotosClient()
    val accountRepository: AccountRepository
    val uploadRepository: UploadRepository
    val downloadRepository: GPhotosDownloadRepository
    val photosWebClient: GooglePhotosWebClient = GooglePhotosWebClient(appContext)
    val gphotosImageLoader: coil3.ImageLoader by lazy {
        com.reiux.lumen.ui.buildGPhotosImageLoader(appContext, photosWebClient) {
            accountRepository.selectedAccount.value?.email
        }
    }
    val folderWatcher: FolderWatcherManager
    val mediaScanMutex = Mutex()

    @Volatile
    var startedFromBootBroadcast: Boolean = false

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Process-wide scope for work that must outlive the screen that started it. */
    val backgroundScope: CoroutineScope get() = appScope

    private val _liveStatus = MutableStateFlow<LumenLiveStatus?>(null)
    val liveStatus: StateFlow<LumenLiveStatus?> = _liveStatus.asStateFlow()
    private val cacheClearHooks = CopyOnWriteArraySet<() -> Unit>()

    fun registerCacheClearHook(hook: () -> Unit): () -> Unit {
        cacheClearHooks.add(hook)
        return { cacheClearHooks.remove(hook) }
    }

    fun measureCachesBytes(): Long {
        val dir = appContext.cacheDir ?: return 0L
        val entries = dir.listFiles().orEmpty()
        var total = 0L
        for (entry in entries) {
            if (isSharedLumenCacheEntry(entry.name)) {
                total += directoryBytes(entry)
            }
        }
        return total
    }

    suspend fun clearAllCaches() = withContext(Dispatchers.IO) {
        cacheClearHooks.forEach { runCatching { it() } }
        runCatching { coil3.SingletonImageLoader.get(appContext).memoryCache?.clear() }
        runCatching { coil3.SingletonImageLoader.get(appContext).diskCache?.clear() }
        val entries = appContext.cacheDir?.listFiles().orEmpty()
        for (entry in entries) {
            if (isSharedLumenCacheEntry(entry.name)) {
                runCatching { entry.deleteRecursively() }
            }
        }
        runCatching { photosWebClient.clearCachedSessions() }
    }

    private fun isSharedLumenCacheEntry(name: String): Boolean =
        name == "image_cache" ||
            name == "coil3_disk_cache" ||
            name == "share_cache" ||
            name == "WebView" ||
            name.startsWith("upload_stage") ||
            name.startsWith("lumen_") ||
            name.startsWith("org.chromium")

    private fun directoryBytes(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles().orEmpty().sumOf { child -> directoryBytes(child) }
    }

    init {
        LumenLogger.init(appContext, settingsRepository.settings.value.saveLogsEnabled)
        accountRepository = AccountRepository(appContext, authClient = authClient)
        uploadRepository = UploadRepository(
            appContext,
            settingsRepository,
            accountRepository,
            authClient = authClient,
            photosClient = photosClient
        )
        downloadRepository = GPhotosDownloadRepository(
            appContext,
            photosWebClient,
            accountRepository
        )
        // Picks up downloads and uploads that were killed with the process.
        runCatching { downloadRepository.resumePending() }

        runCatching { ShortcutManagerCompat.removeAllDynamicShortcuts(appContext) }

        val validAccountEmails = accountRepository.accounts.value.map { it.email }.toSet()
        settingsRepository.cleanStaleAccountBlocks(validAccountEmails)

        val appStartMillis = System.currentTimeMillis()
        appScope.launch {
            runCatching {
                MediaFileReader.cleanupStaleStagingOnStartup(appContext, appStartMillis - 5_000L)
            }
        }

        folderWatcher = FolderWatcherManager(
            context = appContext,
            settingsRepository = settingsRepository,
            watermarkMutex = mediaScanMutex
        ) { newFiles ->
            val currentSettings = settingsRepository.settings.value
            val selectedAccount = accountRepository.selectedAccount.value
                ?: accountRepository.accounts.value.firstOrNull()
                ?: return@FolderWatcherManager
            if (!currentSettings.autoBackupEnabled) return@FolderWatcherManager
            uploadRepository.enqueueFiles(
                files = newFiles,
                account = selectedAccount,
                storageSaver = currentSettings.storageSaverQuality,
                useQuota = currentSettings.useQuota,
                allowDeleteAfterBackup = true
            )
        }

        folderWatcher.start()

        appScope.launch {
            combine(
                settingsRepository.settings,
                accountRepository.accounts
            ) { s, accs -> s.autoBackupEnabled && accs.isNotEmpty() }
                .distinctUntilChanged()
                .collect { shouldWatch ->
                    if (shouldWatch) {
                        MediaContentJobService.ensureMediaWatcherScheduled(appContext)
                    } else {
                        MediaContentJobService.cancelMediaWatcher(appContext)
                    }
                }
        }

        appScope.launch {
            uploadRepository.isUploading.collectLatest { isUploading ->
                if (isUploading) {
                    kotlinx.coroutines.delay(150L)
                    if (!uploadRepository.isUploading.value) return@collectLatest
                    val notificationsEnabled = settingsRepository.settings.value.notificationsEnabled
                    val bootFgsBlockedOnApi35 = Build.VERSION.SDK_INT >= 35 && startedFromBootBroadcast
                    if (bootFgsBlockedOnApi35 || !notificationsEnabled) {
                        BackgroundUploadWorker.enqueue(appContext)
                    } else {
                        UploadForegroundService.startOrUpdate(appContext)
                    }
                } else {
                    startedFromBootBroadcast = false
                    BackgroundUploadWorker.cancel(appContext)
                }
            }
        }

        // Publish combined live status for in-app Dynamic Island / Status Chip
        appScope.launch {
            combine(
                uploadRepository.isUploading,
                uploadRepository.isPaused,
                uploadRepository.currentUploadingItem,
                uploadRepository.queue,
                uploadRepository.uploadSpeed,
                uploadRepository.conditionNotice
            ) { values ->
                val isUploading = values[0] as Boolean
                val isPaused = values[1] as Boolean
                val current = values[2] as com.reiux.lumen.data.model.UploadItem?
                @Suppress("UNCHECKED_CAST")
                val queue = values[3] as List<com.reiux.lumen.data.model.UploadItem>
                val speed = values[4] as String?
                val notice = values[5] as String?
                if (!isUploading && !isPaused) {
                    null
                } else {
                    val activeQueue = queue.filter {
                        it.status == UploadStatus.QUEUED ||
                            it.status == UploadStatus.HASHING ||
                            it.status == UploadStatus.CHECKING ||
                            it.status == UploadStatus.UPLOADING ||
                            it.status == UploadStatus.COMMITTING ||
                            it.status == UploadStatus.COMPLETED ||
                            it.status == UploadStatus.SKIPPED
                    }
                    val done = activeQueue.count {
                        it.status == UploadStatus.COMPLETED || it.status == UploadStatus.SKIPPED
                    }
                    val total = activeQueue.size.coerceAtLeast(1)
                    val pct = if (activeQueue.size == 1 && current != null && current.fileSize > 0L) {
                        ((current.bytesUploaded * 100L) / current.fileSize).toInt().coerceIn(0, 100)
                    } else {
                        ((done.toFloat() / total.toFloat()) * 100f).toInt().coerceIn(0, 100)
                    }
                    LumenLiveStatus(
                        isActive = isUploading,
                        isPaused = isPaused,
                        currentFileName = current?.fileName,
                        completedCount = done,
                        totalCount = activeQueue.size,
                        progressPercent = pct,
                        uploadSpeed = speed,
                        conditionNotice = notice
                    )
                }
            }.collect { status ->
                _liveStatus.value = status
            }
        }
    }

    fun pauseUploads() {
        uploadRepository.pauseQueue()
    }

    fun resumeUploads() {
        val account = accountRepository.selectedAccount.value
            ?: accountRepository.accounts.value.firstOrNull() ?: return
        val settings = settingsRepository.settings.value
        uploadRepository.resumeQueue(
            account = account,
            storageSaver = settings.storageSaverQuality,
            useQuota = settings.useQuota
        )
    }

    fun cancelUploads() {
        uploadRepository.cancelQueue()
        _liveStatus.value = null
    }

    /**
     * Arms Lumen auto-backup watchers/jobs and immediately triggers a scan + queue upload
     * of enabled folders when the user taps the top-right Sync icon.
     */
    fun triggerManualSync(): Boolean {
        val accounts = accountRepository.accounts.value
        if (accounts.isEmpty()) return false
        val settings = settingsRepository.settings.value
        if (settings.autoBackupEnabled) {
            folderWatcher.refreshWatchers()
            MediaContentJobService.ensureMediaWatcherScheduled(appContext)
        }
        checkAndEnqueueRecentMedia(fromBoot = false, clearBootFlag = true, forceManual = true)
        val resumeAcc = accountRepository.selectedAccount.value ?: accounts.firstOrNull()
        if (resumeAcc != null && !uploadRepository.isUploading.value &&
            uploadRepository.queue.value.any { it.status == UploadStatus.QUEUED }
        ) {
            uploadRepository.resumeQueue(
                account = resumeAcc,
                storageSaver = settings.storageSaverQuality,
                useQuota = settings.useQuota
            )
        }
        return true
    }

    @JvmOverloads
    fun checkAndEnqueueRecentMedia(
        fromBoot: Boolean = false,
        clearBootFlag: Boolean = false,
        forceManual: Boolean = false
    ): Job {
        if (fromBoot) {
            startedFromBootBroadcast = true
        } else if (clearBootFlag) {
            startedFromBootBroadcast = false
        }
        return appScope.launch {
            mediaScanMutex.withLock {
                val allAccounts = accountRepository.accounts.value
                if (allAccounts.isEmpty()) return@withLock
                val settings = settingsRepository.settings.value
                if (!forceManual && !settings.autoBackupEnabled) {
                    return@withLock
                }

                val permState = appContext.mediaPermissionState()
                if (permState != MediaPermissionState.Full) {
                    LumenLogger.w("Permissions") {
                        "Skipping media scan: mediaPermissionState=$permState (requires Full to avoid advancing watermarks past unseen photos)"
                    }
                    return@withLock
                }

                val supportedExts = setOf(
                    "jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "dng", "cr2", "nef", "arw",
                    "mp4", "mov", "mkv", "avi", "3gp", "webm"
                )
                val resolver = appContext.contentResolver
                val highestMediaStoreId by lazy { FolderWatcherManager.queryHighestMediaStoreId(resolver) }

                for (account in allAccounts) {
                    val enabledFolders = settingsRepository.getFoldersForAccount(account.email).filter { it.enabled }
                    val validFolders = enabledFolders.filter { !it.accountEmail.isNullOrBlank() }
                    if (validFolders.isEmpty()) continue

                    val foundFiles = mutableListOf<File>()
                    for (folder in validFolders) {
                        val lastWatermarkId = settingsRepository.getFolderWatermarkId(account.email, folder.path)
                        var maxId = lastWatermarkId
                        val folderNewFiles = mutableListOf<File>()

                        val queryUris = listOf(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                        )
                        val projection = mutableListOf(
                            MediaStore.MediaColumns._ID,
                            MediaStore.MediaColumns.DATA,
                            MediaStore.MediaColumns.DATE_ADDED
                        ).apply {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                add(MediaStore.MediaColumns.RELATIVE_PATH)
                                add(MediaStore.MediaColumns.VOLUME_NAME)
                                add(MediaStore.MediaColumns.IS_PENDING)
                            }
                            add(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
                        }.toTypedArray()

                        var selection = "${MediaStore.MediaColumns._ID} > ?"
                        var selectionArgs = arrayOf(lastWatermarkId.toString())
                        if (lastWatermarkId == 0L) {
                            val yesterdaySec = (System.currentTimeMillis() / 1000) - 86400
                            selection = "${MediaStore.MediaColumns.DATE_ADDED} > ?"
                            selectionArgs = arrayOf(yesterdaySec.toString())
                        }

                        val nowSec = System.currentTimeMillis() / 1000
                        var firstNotReadyId: Long? = null
                        for (uri in queryUris) {
                            try {
                                FolderWatcherManager.queryIncludingPending(resolver, uri, projection, selection, selectionArgs, "${MediaStore.MediaColumns._ID} ASC")?.use { cursor ->
                                    val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                                    val dataCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                                    val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH) else -1
                                    val volCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) cursor.getColumnIndex(MediaStore.MediaColumns.VOLUME_NAME) else -1
                                    val bucketCol = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
                                    val pendingCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) cursor.getColumnIndex(MediaStore.MediaColumns.IS_PENDING) else -1
                                    val dateCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)

                                    while (cursor.moveToNext()) {
                                        val mediaId = if (idCol >= 0) cursor.getLong(idCol) else 0L
                                        val path = if (dataCol >= 0) cursor.getString(dataCol) else null
                                        val relPath = if (relCol >= 0) cursor.getString(relCol) else null
                                        val volumeName = if (volCol >= 0) cursor.getString(volCol) else null
                                        val bucketName = if (bucketCol >= 0) cursor.getString(bucketCol) else null

                                        if (FolderWatcherManager.isMediaStoreItemInFolder(path, relPath, bucketName, folder, volumeName)) {
                                            val isPending = pendingCol >= 0 && cursor.getInt(pendingCol) == 1
                                            val file = if (!path.isNullOrEmpty()) File(path) else null
                                            val fileReady = !isPending && file != null && file.exists() && file.isFile && file.length() > 0
                                            val dateAdded = if (dateCol >= 0) cursor.getLong(dateCol) else 0L

                                            if (FolderWatcherManager.shouldHoldWatermark(fileReady, dateAdded, nowSec)) {
                                                if (firstNotReadyId == null || mediaId < firstNotReadyId!!) firstNotReadyId = mediaId
                                                continue
                                            }
                                            if (mediaId > maxId) maxId = mediaId
                                            if (fileReady && file != null &&
                                                FolderWatcherManager.isPathMatchingFolder(file.absolutePath, folder) &&
                                                file.extension.lowercase() in supportedExts
                                            ) {
                                                folderNewFiles.add(file)
                                            }
                                        }
                                    }
                                }
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (e: Exception) {
                                LumenLogger.w("LumenEngine") { "Error querying MediaStore for ${folder.path}: ${e.message}" }
                            }
                        }

                        if (lastWatermarkId == 0L && maxId == 0L && firstNotReadyId == null) {
                            maxId = highestMediaStoreId
                        }
                        val newWatermark = FolderWatcherManager.computeSafeWatermark(lastWatermarkId, maxId, firstNotReadyId)
                        if (newWatermark > lastWatermarkId) {
                            settingsRepository.saveFolderWatermarkId(account.email, folder.path, newWatermark)
                        }
                        foundFiles.addAll(folderNewFiles)
                    }

                    if (foundFiles.isNotEmpty()) {
                        uploadRepository.enqueueFiles(
                            files = foundFiles.distinctBy { it.absolutePath },
                            account = account,
                            storageSaver = settings.storageSaverQuality,
                            useQuota = settings.useQuota,
                            allowDeleteAfterBackup = true
                        )
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_WORKSPACE = "open_workspace"
        const val WORKSPACE_LUMEN = "lumen"

        @Volatile
        private var instance: LumenEngine? = null

        fun get(context: Context): LumenEngine {
            return instance ?: synchronized(this) {
                instance ?: LumenEngine(context.applicationContext).also { instance = it }
            }
        }

        fun createLaunchIntent(context: Context, action: String? = null, internalToken: String? = null): Intent? {
            return context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_WORKSPACE, WORKSPACE_LUMEN)
                if (action != null) putExtra("action", action)
                if (internalToken != null) putExtra("internal_token", internalToken)
            }
        }

        fun createLaunchPendingIntent(context: Context, requestCode: Int, action: String? = null, internalToken: String? = null): PendingIntent {
            val intent = createLaunchIntent(context, action, internalToken)
                ?: Intent().setPackage(context.packageName).putExtra(EXTRA_WORKSPACE, WORKSPACE_LUMEN)
            return PendingIntent.getActivity(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }
    }
}
