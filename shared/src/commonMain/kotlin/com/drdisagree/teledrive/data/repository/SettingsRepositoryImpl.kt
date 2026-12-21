package com.drdisagree.teledrive.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import kotlin.io.encoding.Base64
import com.drdisagree.teledrive.core.telegram.TelegramCredentials
import com.drdisagree.teledrive.data.local.preferences.PreferenceKeys
import com.drdisagree.teledrive.domain.model.AppLanguage
import com.drdisagree.teledrive.domain.model.CardGlassStyle
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.NavBarStyle
import com.drdisagree.teledrive.domain.model.SheetGlassStyle
import com.drdisagree.teledrive.domain.model.TabGlowMode
import com.drdisagree.teledrive.domain.model.ThemeColor
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class SettingsRepositoryImpl(
    private val dataStore: DataStore<Preferences>,
    private val credentialCipher: CredentialCipher
) : SettingsRepository {

    override val preferences: Flow<UserPreferences> = dataStore.data.map { it.toUserPreferences() }

    override suspend fun update(transform: (UserPreferences) -> UserPreferences) {
        dataStore.edit { mutable ->
            val updated = transform(mutable.toUserPreferences())
            mutable.write(updated)
        }
    }

    override suspend fun hasStoredTelegramCredentials(): Boolean {
        val data = dataStore.data.first()
        return data[PreferenceKeys.API_ID_ENCRYPTED] != null &&
                data[PreferenceKeys.API_HASH_ENCRYPTED] != null
    }

    override suspend fun getTelegramCredentials(): TelegramCredentials? {
        val data = dataStore.data.first()
        val apiIdEnc = data[PreferenceKeys.API_ID_ENCRYPTED] ?: return null
        val apiHashEnc = data[PreferenceKeys.API_HASH_ENCRYPTED] ?: return null
        return runCatching {
            TelegramCredentials(
                apiId = credentialCipher.decrypt(Base64.decode(apiIdEnc))
                    .decodeToString()
                    .toInt(),
                apiHash = credentialCipher.decrypt(Base64.decode(apiHashEnc)).decodeToString()
            )
        }.getOrNull()
    }

    override suspend fun setTelegramCredentials(credentials: TelegramCredentials) {
        val apiIdEnc = Base64.encode(credentialCipher.encrypt(credentials.apiId.toString().encodeToByteArray()))
        val apiHashEnc = Base64.encode(credentialCipher.encrypt(credentials.apiHash.encodeToByteArray()))
        dataStore.edit {
            it[PreferenceKeys.API_ID_ENCRYPTED] = apiIdEnc
            it[PreferenceKeys.API_HASH_ENCRYPTED] = apiHashEnc
        }
    }

    override suspend fun clearTelegramCredentials() {
        dataStore.edit {
            it.remove(PreferenceKeys.API_ID_ENCRYPTED)
            it.remove(PreferenceKeys.API_HASH_ENCRYPTED)
        }
    }

    private fun Preferences.toUserPreferences(): UserPreferences {
        val defaults = UserPreferences()
        return UserPreferences(
            onboardingComplete = this[PreferenceKeys.ONBOARDING_COMPLETE]
                ?: defaults.onboardingComplete,
            storageChatId = this[PreferenceKeys.STORAGE_CHAT_ID],
            autoBackupEnabled = this[PreferenceKeys.AUTO_BACKUP_ENABLED]
                ?: defaults.autoBackupEnabled,
            instantBackupEnabled = this[PreferenceKeys.INSTANT_BACKUP_ENABLED]
                ?: defaults.instantBackupEnabled,
            startWithComputer = this[PreferenceKeys.START_WITH_COMPUTER]
                ?: defaults.startWithComputer,
            backupFolders = this[PreferenceKeys.BACKUP_FOLDERS] ?: defaults.backupFolders,
            allDeviceBackup = this[PreferenceKeys.ALL_DEVICE_BACKUP] ?: defaults.allDeviceBackup,
            galleryNormalFoldersOnly = this[PreferenceKeys.GALLERY_NORMAL_FOLDERS_ONLY]
                ?: defaults.galleryNormalFoldersOnly,
            backupWifiOnly = this[PreferenceKeys.BACKUP_WIFI_ONLY] ?: defaults.backupWifiOnly,
            downloadDirectory = this[PreferenceKeys.DOWNLOAD_DIRECTORY],
            keepFolderStructure = this[PreferenceKeys.KEEP_FOLDER_STRUCTURE]
                ?: defaults.keepFolderStructure,
            backupChargingOnly = this[PreferenceKeys.BACKUP_CHARGING_ONLY]
                ?: defaults.backupChargingOnly,
            backupIntervalHours = this[PreferenceKeys.BACKUP_INTERVAL_HOURS]
                ?: defaults.backupIntervalHours,
            backupMaxFileSizeMb = this[PreferenceKeys.BACKUP_MAX_FILE_SIZE_MB]
                ?: defaults.backupMaxFileSizeMb,
            maxCacheSizeMb = this[PreferenceKeys.MAX_CACHE_SIZE_MB] ?: defaults.maxCacheSizeMb,
            trashAutoClearDays = this[PreferenceKeys.TRASH_AUTO_CLEAR_DAYS]
                ?: defaults.trashAutoClearDays,
            blockScreenCapture = this[PreferenceKeys.BLOCK_SCREEN_CAPTURE]
                ?: defaults.blockScreenCapture,
            appLockEnabled = this[PreferenceKeys.APP_LOCK_ENABLED] ?: defaults.appLockEnabled,
            autoLockTimeoutMinutes = this[PreferenceKeys.AUTO_LOCK_TIMEOUT_MINUTES]
                ?: defaults.autoLockTimeoutMinutes,
            encryptFiles = this[PreferenceKeys.ENCRYPT_FILES] ?: defaults.encryptFiles,
            deleteAfterUpload = this[PreferenceKeys.DELETE_AFTER_UPLOAD]
                ?: defaults.deleteAfterUpload,
            encryptThumbnails = this[PreferenceKeys.ENCRYPT_THUMBNAILS]
                ?: defaults.encryptThumbnails,
            folderOwnershipRepaired = this[PreferenceKeys.FOLDER_OWNERSHIP_REPAIRED]
                ?: defaults.folderOwnershipRepaired,
            keyBackupCreated = this[PreferenceKeys.KEY_BACKUP_CREATED]
                ?: defaults.keyBackupCreated,
            theme = enumOrDefault(this[PreferenceKeys.THEME], defaults.theme),
            language = AppLanguage.fromCode(this[PreferenceKeys.LANGUAGE]),
            launcherIcon = enumOrDefault(this[PreferenceKeys.LAUNCHER_ICON], defaults.launcherIcon),
            themeColor = this[PreferenceKeys.THEME_COLOR]
                ?.let { runCatching { enumValueOf<ThemeColor>(it) }.getOrNull() }
                ?: ThemeColor.BLUE.takeIf { this[PreferenceKeys.DYNAMIC_COLOR] == false },
            themeStyle = enumOrDefault(this[PreferenceKeys.THEME_STYLE], defaults.themeStyle),
            pureBlack = this[PreferenceKeys.PURE_BLACK] ?: defaults.pureBlack,
            liquidGlass = this[PreferenceKeys.LIQUID_GLASS] ?: defaults.liquidGlass,
            colorOsMode = this[PreferenceKeys.LIQUID_GLASS] ?: this[PreferenceKeys.COLOR_OS_MODE] ?: defaults.colorOsMode,
            stretchEffect = this[PreferenceKeys.STRETCH_EFFECT] ?: defaults.stretchEffect,
            overscrollStretch = this[PreferenceKeys.OVERSCROLL_STRETCH] ?: defaults.overscrollStretch,
            customAppName = this[PreferenceKeys.CUSTOM_APP_NAME] ?: defaults.customAppName,
            workspaceBarWidthPercent = (this[PreferenceKeys.WORKSPACE_BAR_WIDTH_PERCENT] ?: defaults.workspaceBarWidthPercent).coerceIn(32, 100),
            workspaceBarHeightDp = (this[PreferenceKeys.WORKSPACE_BAR_HEIGHT_DP] ?: defaults.workspaceBarHeightDp).coerceIn(28, 56),
            navBarStyle = enumOrDefault(this[PreferenceKeys.NAV_BAR_STYLE], defaults.navBarStyle),
            navSizePercent = (this[PreferenceKeys.NAV_SIZE_PERCENT] ?: defaults.navSizePercent).coerceIn(80, 125),
            navSpacingDp = (this[PreferenceKeys.NAV_SPACING_DP] ?: defaults.navSpacingDp).coerceIn(0, 40),
            navTransparencyPercent = (this[PreferenceKeys.NAV_TRANSPARENCY_PERCENT] ?: defaults.navTransparencyPercent).coerceIn(0, 100),
            navBlurDp = (this[PreferenceKeys.NAV_BLUR_DP] ?: defaults.navBlurDp).coerceIn(0, 24),
            lensSizePercent = (this[PreferenceKeys.LENS_SIZE_PERCENT] ?: defaults.lensSizePercent).coerceIn(90, 115),
            lensZoomPercent = (this[PreferenceKeys.LENS_ZOOM_PERCENT] ?: defaults.lensZoomPercent).coerceIn(100, 122),
            lensRefractionDp = (this[PreferenceKeys.LENS_REFRACTION_DP] ?: defaults.lensRefractionDp).coerceIn(0, 24),
            lensFrostPercent = (this[PreferenceKeys.LENS_FROST_PERCENT] ?: defaults.lensFrostPercent).coerceIn(0, 16),
            navTabMotion = this[PreferenceKeys.NAV_TAB_MOTION] ?: defaults.navTabMotion,
            navBarStretch = this[PreferenceKeys.NAV_BAR_STRETCH] ?: defaults.navBarStretch,
            tabGlowMode = enumOrDefault(this[PreferenceKeys.TAB_GLOW_MODE], defaults.tabGlowMode),
            navShowLabels = this[PreferenceKeys.NAV_SHOW_LABELS] ?: defaults.navShowLabels,
            navFixedOnScroll = this[PreferenceKeys.NAV_FIXED_ON_SCROLL] ?: defaults.navFixedOnScroll,
            cardGlassStyle = enumOrDefault(this[PreferenceKeys.CARD_GLASS_STYLE], defaults.cardGlassStyle),
            sheetGlassStyle = enumOrDefault(this[PreferenceKeys.SHEET_GLASS_STYLE], defaults.sheetGlassStyle),
            glassIntensityPercent = (this[PreferenceKeys.GLASS_INTENSITY_PERCENT] ?: defaults.glassIntensityPercent).coerceIn(0, 100),
            glassBlurPercent = (this[PreferenceKeys.GLASS_BLUR_PERCENT] ?: defaults.glassBlurPercent).coerceIn(0, 100),
            uiScalePercent = (this[PreferenceKeys.UI_SCALE_PERCENT] ?: defaults.uiScalePercent).coerceIn(70, 120),
            viewMode = enumOrDefault(this[PreferenceKeys.VIEW_MODE], defaults.viewMode),
            galleryViewMode = enumOrDefault(
                this[PreferenceKeys.GALLERY_VIEW_MODE],
                enumOrDefault(this[PreferenceKeys.VIEW_MODE], defaults.galleryViewMode)
            ),
            galleryGridSize = this[PreferenceKeys.GALLERY_GRID_SIZE]
                ?: this[PreferenceKeys.GRID_SIZE]
                ?: defaults.galleryGridSize,
            gridSize = this[PreferenceKeys.GRID_SIZE] ?: defaults.gridSize,
            albumGridSize = this[PreferenceKeys.ALBUM_GRID_SIZE] ?: defaults.albumGridSize,
            layoutDensity = enumOrDefault(
                this[PreferenceKeys.LAYOUT_DENSITY],
                defaults.layoutDensity
            ),
            showHiddenFiles = this[PreferenceKeys.SHOW_HIDDEN_FILES] ?: defaults.showHiddenFiles,
            showArchivedFiles = this[PreferenceKeys.SHOW_ARCHIVED_FILES]
                ?: defaults.showArchivedFiles,
            showRecentFiles = this[PreferenceKeys.SHOW_RECENT_FILES] ?: defaults.showRecentFiles,
            linkPreviews = this[PreferenceKeys.LINK_PREVIEWS] ?: defaults.linkPreviews,
            updateCheckEnabled = this[PreferenceKeys.UPDATE_CHECK_ENABLED]
                ?: defaults.updateCheckEnabled,
            lastUpdateCheckAt = this[PreferenceKeys.LAST_UPDATE_CHECK_AT]
                ?: defaults.lastUpdateCheckAt,
            notifiedUpdateVersion = this[PreferenceKeys.NOTIFIED_UPDATE_VERSION]
                ?: defaults.notifiedUpdateVersion,
            skippedUpdateVersion = this[PreferenceKeys.SKIPPED_UPDATE_VERSION]
                ?: defaults.skippedUpdateVersion,
            proxyEnabled = this[PreferenceKeys.PROXY_ENABLED] ?: defaults.proxyEnabled,
            activeProxyId = this[PreferenceKeys.ACTIVE_PROXY_ID] ?: defaults.activeProxyId,
            textPreviewScale = this[PreferenceKeys.TEXT_PREVIEW_SCALE]
                ?: defaults.textPreviewScale,
            sortField = enumOrDefault(this[PreferenceKeys.SORT_FIELD], defaults.sortField),
            sortDirection = enumOrDefault(
                this[PreferenceKeys.SORT_DIRECTION],
                defaults.sortDirection
            ),
            gallerySortField = enumOrDefault(
                this[PreferenceKeys.GALLERY_SORT_FIELD],
                defaults.gallerySortField
            ).let { if (it == FileSortField.DATE_MODIFIED) FileSortField.DATE_TAKEN else it },
            gallerySortDirection = enumOrDefault(
                this[PreferenceKeys.GALLERY_SORT_DIRECTION],
                defaults.gallerySortDirection
            ),
            collectionSortField = enumOrDefault(
                this[PreferenceKeys.COLLECTION_SORT_FIELD],
                defaults.collectionSortField
            ),
            collectionSortDirection = enumOrDefault(
                this[PreferenceKeys.COLLECTION_SORT_DIRECTION],
                defaults.collectionSortDirection
            ),
            backgroundPlayback = this[PreferenceKeys.BACKGROUND_PLAYBACK]
                ?: defaults.backgroundPlayback,
            resumePlayback = this[PreferenceKeys.RESUME_PLAYBACK]
                ?: defaults.resumePlayback,
            streamBeforeDownload = this[PreferenceKeys.STREAM_BEFORE_DOWNLOAD]
                ?: defaults.streamBeforeDownload,
            preferredAudioLanguage = this[PreferenceKeys.PREFERRED_AUDIO_LANGUAGE]
                ?: defaults.preferredAudioLanguage,
            preferredSubtitleLanguage = this[PreferenceKeys.PREFERRED_SUBTITLE_LANGUAGE]
                ?: defaults.preferredSubtitleLanguage,
            backupNotifications = this[PreferenceKeys.BACKUP_NOTIFICATIONS]
                ?: defaults.backupNotifications,
            failureNotifications = this[PreferenceKeys.FAILURE_NOTIFICATIONS]
                ?: defaults.failureNotifications,
            transferConcurrency = this[PreferenceKeys.TRANSFER_CONCURRENCY]
                ?: defaults.transferConcurrency,
            transferRetryCount = this[PreferenceKeys.TRANSFER_RETRY_COUNT]
                ?: defaults.transferRetryCount,
            copyRetryUntilDone = this[PreferenceKeys.COPY_RETRY_UNTIL_DONE]
                ?: defaults.copyRetryUntilDone,
            allowMeteredTransfers = this[PreferenceKeys.ALLOW_METERED_TRANSFERS]
                ?: defaults.allowMeteredTransfers,
            debugLogging = this[PreferenceKeys.DEBUG_LOGGING] ?: defaults.debugLogging
        )
    }

    private fun androidx.datastore.preferences.core.MutablePreferences.write(prefs: UserPreferences) {
        this[PreferenceKeys.ONBOARDING_COMPLETE] = prefs.onboardingComplete
        prefs.storageChatId?.let { this[PreferenceKeys.STORAGE_CHAT_ID] = it }
            ?: remove(PreferenceKeys.STORAGE_CHAT_ID)
        this[PreferenceKeys.AUTO_BACKUP_ENABLED] = prefs.autoBackupEnabled
        this[PreferenceKeys.INSTANT_BACKUP_ENABLED] = prefs.instantBackupEnabled
        this[PreferenceKeys.START_WITH_COMPUTER] = prefs.startWithComputer
        this[PreferenceKeys.BACKUP_FOLDERS] = prefs.backupFolders
        this[PreferenceKeys.ALL_DEVICE_BACKUP] = prefs.allDeviceBackup
        this[PreferenceKeys.GALLERY_NORMAL_FOLDERS_ONLY] = prefs.galleryNormalFoldersOnly
        this[PreferenceKeys.BACKUP_WIFI_ONLY] = prefs.backupWifiOnly
        prefs.downloadDirectory?.let { this[PreferenceKeys.DOWNLOAD_DIRECTORY] = it }
            ?: remove(PreferenceKeys.DOWNLOAD_DIRECTORY)
        this[PreferenceKeys.KEEP_FOLDER_STRUCTURE] = prefs.keepFolderStructure
        this[PreferenceKeys.BACKUP_CHARGING_ONLY] = prefs.backupChargingOnly
        this[PreferenceKeys.BACKUP_INTERVAL_HOURS] = prefs.backupIntervalHours
        this[PreferenceKeys.BACKUP_MAX_FILE_SIZE_MB] = prefs.backupMaxFileSizeMb
        this[PreferenceKeys.MAX_CACHE_SIZE_MB] = prefs.maxCacheSizeMb
        this[PreferenceKeys.TRASH_AUTO_CLEAR_DAYS] = prefs.trashAutoClearDays
        this[PreferenceKeys.BLOCK_SCREEN_CAPTURE] = prefs.blockScreenCapture
        this[PreferenceKeys.APP_LOCK_ENABLED] = prefs.appLockEnabled
        this[PreferenceKeys.AUTO_LOCK_TIMEOUT_MINUTES] = prefs.autoLockTimeoutMinutes
        this[PreferenceKeys.ENCRYPT_FILES] = prefs.encryptFiles
        this[PreferenceKeys.DELETE_AFTER_UPLOAD] = prefs.deleteAfterUpload
        this[PreferenceKeys.ENCRYPT_THUMBNAILS] = prefs.encryptThumbnails
        this[PreferenceKeys.KEY_BACKUP_CREATED] = prefs.keyBackupCreated
        this[PreferenceKeys.FOLDER_OWNERSHIP_REPAIRED] = prefs.folderOwnershipRepaired
        this[PreferenceKeys.THEME] = prefs.theme.name
        this[PreferenceKeys.LANGUAGE] = prefs.language.code
        this[PreferenceKeys.LAUNCHER_ICON] = prefs.launcherIcon.name
        val themeColor = prefs.themeColor
        if (themeColor != null) {
            this[PreferenceKeys.THEME_COLOR] = themeColor.name
        } else {
            remove(PreferenceKeys.THEME_COLOR)
        }
        remove(PreferenceKeys.DYNAMIC_COLOR)
        this[PreferenceKeys.THEME_STYLE] = prefs.themeStyle.name
        this[PreferenceKeys.PURE_BLACK] = prefs.pureBlack
        this[PreferenceKeys.LIQUID_GLASS] = prefs.liquidGlass
        this[PreferenceKeys.COLOR_OS_MODE] = prefs.liquidGlass
        this[PreferenceKeys.STRETCH_EFFECT] = prefs.stretchEffect
        this[PreferenceKeys.OVERSCROLL_STRETCH] = prefs.overscrollStretch
        this[PreferenceKeys.CUSTOM_APP_NAME] = prefs.customAppName
        this[PreferenceKeys.WORKSPACE_BAR_WIDTH_PERCENT] = prefs.workspaceBarWidthPercent
        this[PreferenceKeys.WORKSPACE_BAR_HEIGHT_DP] = prefs.workspaceBarHeightDp
        this[PreferenceKeys.NAV_BAR_STYLE] = prefs.navBarStyle.name
        this[PreferenceKeys.NAV_SIZE_PERCENT] = prefs.navSizePercent
        this[PreferenceKeys.NAV_SPACING_DP] = prefs.navSpacingDp
        this[PreferenceKeys.NAV_TRANSPARENCY_PERCENT] = prefs.navTransparencyPercent
        this[PreferenceKeys.NAV_BLUR_DP] = prefs.navBlurDp
        this[PreferenceKeys.LENS_SIZE_PERCENT] = prefs.lensSizePercent
        this[PreferenceKeys.LENS_ZOOM_PERCENT] = prefs.lensZoomPercent
        this[PreferenceKeys.LENS_REFRACTION_DP] = prefs.lensRefractionDp
        this[PreferenceKeys.LENS_FROST_PERCENT] = prefs.lensFrostPercent
        this[PreferenceKeys.NAV_TAB_MOTION] = prefs.navTabMotion
        this[PreferenceKeys.NAV_BAR_STRETCH] = prefs.navBarStretch
        this[PreferenceKeys.TAB_GLOW_MODE] = prefs.tabGlowMode.name
        this[PreferenceKeys.NAV_SHOW_LABELS] = prefs.navShowLabels
        this[PreferenceKeys.NAV_FIXED_ON_SCROLL] = prefs.navFixedOnScroll
        this[PreferenceKeys.CARD_GLASS_STYLE] = prefs.cardGlassStyle.name
        this[PreferenceKeys.SHEET_GLASS_STYLE] = prefs.sheetGlassStyle.name
        this[PreferenceKeys.GLASS_INTENSITY_PERCENT] = prefs.glassIntensityPercent
        this[PreferenceKeys.GLASS_BLUR_PERCENT] = prefs.glassBlurPercent
        this[PreferenceKeys.UI_SCALE_PERCENT] = prefs.uiScalePercent
        this[PreferenceKeys.VIEW_MODE] = prefs.viewMode.name
        this[PreferenceKeys.GALLERY_VIEW_MODE] = prefs.galleryViewMode.name
        this[PreferenceKeys.GALLERY_GRID_SIZE] = prefs.galleryGridSize
        this[PreferenceKeys.GRID_SIZE] = prefs.gridSize
        this[PreferenceKeys.ALBUM_GRID_SIZE] = prefs.albumGridSize
        this[PreferenceKeys.LAYOUT_DENSITY] = prefs.layoutDensity.name
        this[PreferenceKeys.SHOW_HIDDEN_FILES] = prefs.showHiddenFiles
        this[PreferenceKeys.SHOW_ARCHIVED_FILES] = prefs.showArchivedFiles
        this[PreferenceKeys.SHOW_RECENT_FILES] = prefs.showRecentFiles
        this[PreferenceKeys.LINK_PREVIEWS] = prefs.linkPreviews
        this[PreferenceKeys.UPDATE_CHECK_ENABLED] = prefs.updateCheckEnabled
        this[PreferenceKeys.LAST_UPDATE_CHECK_AT] = prefs.lastUpdateCheckAt
        this[PreferenceKeys.NOTIFIED_UPDATE_VERSION] = prefs.notifiedUpdateVersion
        this[PreferenceKeys.SKIPPED_UPDATE_VERSION] = prefs.skippedUpdateVersion
        this[PreferenceKeys.PROXY_ENABLED] = prefs.proxyEnabled
        this[PreferenceKeys.ACTIVE_PROXY_ID] = prefs.activeProxyId
        this[PreferenceKeys.TEXT_PREVIEW_SCALE] = prefs.textPreviewScale
        this[PreferenceKeys.SORT_FIELD] = prefs.sortField.name
        this[PreferenceKeys.SORT_DIRECTION] = prefs.sortDirection.name
        this[PreferenceKeys.GALLERY_SORT_FIELD] = prefs.gallerySortField.name
        this[PreferenceKeys.GALLERY_SORT_DIRECTION] = prefs.gallerySortDirection.name
        this[PreferenceKeys.COLLECTION_SORT_FIELD] = prefs.collectionSortField.name
        this[PreferenceKeys.COLLECTION_SORT_DIRECTION] = prefs.collectionSortDirection.name
        this[PreferenceKeys.BACKGROUND_PLAYBACK] = prefs.backgroundPlayback
        this[PreferenceKeys.RESUME_PLAYBACK] = prefs.resumePlayback
        this[PreferenceKeys.STREAM_BEFORE_DOWNLOAD] = prefs.streamBeforeDownload
        this[PreferenceKeys.PREFERRED_AUDIO_LANGUAGE] = prefs.preferredAudioLanguage
        this[PreferenceKeys.PREFERRED_SUBTITLE_LANGUAGE] = prefs.preferredSubtitleLanguage
        this[PreferenceKeys.BACKUP_NOTIFICATIONS] = prefs.backupNotifications
        this[PreferenceKeys.FAILURE_NOTIFICATIONS] = prefs.failureNotifications
        this[PreferenceKeys.TRANSFER_CONCURRENCY] = prefs.transferConcurrency
        this[PreferenceKeys.TRANSFER_RETRY_COUNT] = prefs.transferRetryCount
        this[PreferenceKeys.COPY_RETRY_UNTIL_DONE] = prefs.copyRetryUntilDone
        this[PreferenceKeys.ALLOW_METERED_TRANSFERS] = prefs.allowMeteredTransfers
        this[PreferenceKeys.DEBUG_LOGGING] = prefs.debugLogging
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, default: T): T =
        name?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: default
}
