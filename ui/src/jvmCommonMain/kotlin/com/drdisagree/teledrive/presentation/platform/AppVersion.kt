package com.drdisagree.teledrive.presentation.platform

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.StateFlow

enum class CloudUpdatePhase {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    CHECK_FAILED,
    AVAILABLE,
    DOWNLOADING,
    DOWNLOAD_FAILED,
    READY
}

data class CloudReleaseNotesBlock(
    val versionTag: String,
    val releaseName: String,
    val releaseUrl: String,
    val bullets: List<String>,
    val isPrerelease: Boolean = false
)

data class CloudAppUpdateUiState(
    val phase: CloudUpdatePhase = CloudUpdatePhase.IDLE,
    val installedVersion: String = "",
    val latestTag: String? = null,
    val apkSizeBytes: Long? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val cancelling: Boolean = false,
    val needsInstallPermission: Boolean = false,
    val installerMissing: Boolean = false,
    val isMeteredNetwork: Boolean = false,
    val sheetVisible: Boolean = false,
    val openedByAutoPrompt: Boolean = false,
    val autoCheckEnabled: Boolean = true,
    val promptOff: Boolean = false,
    val whatsNewMode: Boolean = false,
    val releases: List<CloudReleaseNotesBlock> = emptyList(),
    val releaseUrl: String = "https://github.com/ra-rear/thecloud/releases",
    val errorDetail: String? = null
)

interface AppUpdaterController {
    val state: StateFlow<CloudAppUpdateUiState>
    fun checkNow(openSheet: Boolean = true)
    fun checkIfDue(reason: String)
    fun openAvailableSheet()
    fun startDownload()
    fun cancelDownload()
    fun installApk()
    fun requestInstallPermission()
    fun dismissPermissionPrompt()
    fun onHostResumed()
    fun dismissSheet()
    fun dontAskAgain()
    fun setAutoCheckEnabled(enabled: Boolean)
    fun openReleasePage(url: String)
}

val LocalAppVersion = staticCompositionLocalOf { "2.7.0" }
val LocalAppUpdater = staticCompositionLocalOf<AppUpdaterController?> { null }
