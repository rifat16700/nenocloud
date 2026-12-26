package com.drdisagree.teledrive

import android.app.Application
import android.content.ComponentCallbacks2
import android.net.Uri
import java.io.File
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.drdisagree.teledrive.core.common.AppNotifications
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.logging.DebugLogController
import com.drdisagree.teledrive.core.proxy.ProxyFailover
import com.drdisagree.teledrive.core.media.FacePerson
import com.drdisagree.teledrive.core.media.FaceRecognitionBridge
import com.drdisagree.teledrive.core.media.FaceRecognizer
import com.drdisagree.teledrive.core.telegram.BundledTelegramCredentials
import com.nanocloud.NanoCloudFaceEngine
import com.drdisagree.teledrive.core.telegram.ForegroundReconnector
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.publish.PublishScheduler
import com.drdisagree.teledrive.core.transfer.MaintenanceScheduler
import com.drdisagree.teledrive.core.transfer.MediaStoreWatcher
import com.drdisagree.teledrive.di.appModules
import com.drdisagree.teledrive.data.repository.FolderOwnershipRepair
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.domain.repository.TrashRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.workmanager.koin.workManagerFactory
import org.koin.core.context.startKoin

class TeleDriveApplication : Application(), SingletonImageLoader.Factory {

    private val imageLoader: ImageLoader by inject()

    private val appNotifications: AppNotifications by inject()

    private val maintenanceScheduler: MaintenanceScheduler by inject()

    private val settingsRepository: SettingsRepository by inject()

    private val transferRepository: TransferRepository by inject()

    private val fileRepository: FileRepository by inject()

    private val folderOwnershipRepair: FolderOwnershipRepair by inject()

    private val trashRepository: TrashRepository by inject()

    private val mediaStoreWatcher: MediaStoreWatcher by inject()

    private val publishScheduler: PublishScheduler by inject()

    private val proxyFailover: ProxyFailover by inject()

    private val debugLogController: DebugLogController by inject()

    private val telegramClient: TelegramClient by inject()

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun newImageLoader(context: PlatformContext): ImageLoader = imageLoader

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            imageLoader.memoryCache?.clear()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        imageLoader.memoryCache?.clear()
    }

    override fun onCreate() {
        super.onCreate()
        com.drdisagree.teledrive.presentation.LauncherIconController.init(this)
        SafeLog.verbose = BuildConfig.DEBUG
        // Seed build-time Telegram API credentials synchronously before Koin/ViewModels initialize
        // so onboarding never shows the manual API Access step.
        BundledTelegramCredentials.set(BuildConfig.TELEGRAM_API_ID, BuildConfig.TELEGRAM_API_HASH)
        // Register offline ML Kit face recognition bridge for pre-upload tagging & Gallery People chips.
        FaceRecognitionBridge.recognizer = object : FaceRecognizer {
            private val engine by lazy { NanoCloudFaceEngine.getInstance(this@TeleDriveApplication) }

            override suspend fun detectFaceIds(localPath: String, mimeType: String): List<String> =
                engine.detectAndAssignFaceIdsForMedia(Uri.fromFile(File(localPath)), mimeType)

            override fun listPeople(): List<FacePerson> =
                engine.listProfiles().map {
                    FacePerson(
                        id = it.id,
                        name = it.name,
                        sampleCount = it.sampleCount,
                        phone = it.phone,
                        email = it.email,
                        address = it.address,
                        relationship = it.relationship,
                        birthday = it.birthday,
                        notes = it.notes
                    )
                }

            override fun renamePerson(faceId: String, displayName: String): Boolean =
                engine.renameFace(faceId, displayName)

            override fun updatePersonProfile(person: FacePerson): Boolean =
                engine.updateProfile(
                    faceId = person.id,
                    name = person.name,
                    phone = person.phone,
                    email = person.email,
                    address = person.address,
                    relationship = person.relationship,
                    birthday = person.birthday,
                    notes = person.notes
                )

            override fun mergePeople(sourceFaceId: String, targetFaceId: String): Boolean =
                engine.mergeFaces(sourceFaceId, targetFaceId)

            override fun clearAll() = engine.clearAll()
        }
        startKoin {
            androidContext(this@TeleDriveApplication)
            workManagerFactory()
            modules(appModules)
        }
        appNotifications.createChannels()
        mediaStoreWatcher.start()
        proxyFailover.start(applicationScope)
        ForegroundReconnector(
            scope = applicationScope,
            connectionState = { telegramClient.connectionState.value },
            reconnect = telegramClient::reconnect
        ).register(this)
        debugLogController.start(applicationScope, alwaysVerbose = BuildConfig.DEBUG)
        applicationScope.launch(Dispatchers.IO) {
            runCatching { com.reiux.lumen.LumenEngine.get(this@TeleDriveApplication) }
        }
        // checkOnLaunch() scans the updates directory for stale APKs; keep that off the main
        // thread so it cannot extend cold start.
        applicationScope.launch(Dispatchers.IO) {
            runCatching {
                com.drdisagree.teledrive.update.CloudAppUpdater.get(this@TeleDriveApplication)
                    .checkOnLaunch()
            }
        }
        applicationScope.launch {
            // Auto-inject TELEGRAM_API_ID/HASH from BuildConfig (GitHub Actions secrets) so login never prompts for keys.
            runCatching {
                if (!settingsRepository.hasStoredTelegramCredentials()) {
                    BundledTelegramCredentials.current?.let {
                        settingsRepository.setTelegramCredentials(it)
                    }
                }
            }
            transferRepository.recoverOrphanedTransfers()
            fileRepository.sweepImportOrphans()
            folderOwnershipRepair.runOnce()
            folderOwnershipRepair.refileStrayFiles()
            publishScheduler.kick()
            trashRepository.repairTrashTree()
            val prefs = settingsRepository.preferences.first()
            maintenanceScheduler.scheduleAll(
                backupEnabled = prefs.autoBackupEnabled && prefs.backupIntervalHours > 0,
                backupIntervalHours = prefs.backupIntervalHours,
                wifiOnly = prefs.backupWifiOnly,
                chargingOnly = prefs.backupChargingOnly,
                instantBackup = prefs.instantBackupEnabled,
                updateChecks = false
            )
        }
    }
}
