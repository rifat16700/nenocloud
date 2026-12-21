package com.drdisagree.teledrive.update

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.FileProvider
import com.drdisagree.teledrive.BuildConfig
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.presentation.common.openLink
import com.drdisagree.teledrive.presentation.platform.AppUpdaterController
import com.drdisagree.teledrive.presentation.platform.CloudAppUpdateUiState
import com.drdisagree.teledrive.presentation.platform.CloudReleaseNotesBlock
import com.drdisagree.teledrive.presentation.platform.CloudUpdatePhase
import com.drdisagree.teledrive.presentation.settings.CloudRepoLinks
import com.drdisagree.teledrive.presentation.settings.CloudUpdater
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * In-app updater (AppUpdates state machine):
 * - Checks GitHub releases on launch and when returning to foreground (if >1 hour old)
 * - Auto-pops a clean bottom sheet for newer releases with 24h "Later" snooze & "Don't ask again"
 * - Downloads the APK inside the app with live progress + foreground notification service
 * - Guides unknown-apps install permission seamlessly and launches the system installer
 */
class CloudAppUpdater private constructor(
    private val context: Context
) : AppUpdaterController {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val updatesDir: File
        get() = File(context.filesDir, "updates").apply { mkdirs() }

    private val _state = MutableStateFlow(
        CloudAppUpdateUiState(
            installedVersion = BuildConfig.VERSION_NAME,
            autoCheckEnabled = prefs.getBoolean(KEY_AUTO_CHECK, true),
            promptOff = prefs.getBoolean(KEY_PROMPT_OFF, false),
            isMeteredNetwork = isMeteredNetwork()
        )
    )
    override val state: StateFlow<CloudAppUpdateUiState> = _state.asStateFlow()

    private var activeCheckJob: Job? = null
    private var activeDownloadJob: Job? = null
    private var infoTimestampMs: Long = 0L
    private var autoCheckAtMs: Long = 0L
    private var autoCheckInFlight: Boolean = false
    private var userRequestedCheck: Boolean = false
    private var installWhenReady: Boolean = false
    private var awaitingInstallPermission: Boolean = false

    private var candidateTag: String? = null
    private var candidateDownloadUrl: String? = null
    private var candidateApkFile: File? = null

    /** A cold start always looks for a release, ignoring the persisted hourly throttle. */
    private var forceCheck = false

    init {
        // Stat calls only; the updates directory scan and stale-APK cleanup run from
        // checkOnLaunch() on Dispatchers.IO (see TeleDriveApplication).
        restoreDownloadedIfPresent()
    }

    fun checkOnLaunch() {
        discardInstalledOrStaleApks()
        forceCheck = true
        try {
            checkIfDue("launch")
        } finally {
            forceCheck = false
        }
    }

    override fun checkIfDue(reason: String) {
        val current = _state.value
        if (!current.autoCheckEnabled) return
        if (current.phase == CloudUpdatePhase.DOWNLOADING || current.phase == CloudUpdatePhase.CHECKING) {
            return
        }
        if (current.phase == CloudUpdatePhase.READY) {
            if (shouldPromptLocked(current)) {
                _state.update { it.copy(sheetVisible = true, openedByAutoPrompt = true) }
            }
            return
        }
        if (!isOnline()) return

        val lastCheckedAt = prefs.getLong(KEY_CHECKED_AT, 0L)
        val nowElapsed = SystemClock.elapsedRealtime()
        if (!forceCheck && !isAutoCheckDue(System.currentTimeMillis(), lastCheckedAt, nowElapsed, autoCheckAtMs)) {
            if (current.phase == CloudUpdatePhase.AVAILABLE && shouldPromptLocked(current)) {
                markPrompted(current.latestTag.orEmpty())
                _state.update {
                    it.copy(
                        sheetVisible = true,
                        openedByAutoPrompt = true,
                        isMeteredNetwork = isMeteredNetwork()
                    )
                }
            }
            return
        }

        autoCheckAtMs = nowElapsed
        autoCheckInFlight = true
        runReleaseFetch(userInitiated = false, openSheetOnCheck = false)
    }

    override fun checkNow(openSheet: Boolean) {
        val cur = _state.value
        if (cur.phase == CloudUpdatePhase.DOWNLOADING) {
            if (openSheet) {
                _state.update { it.copy(sheetVisible = true, openedByAutoPrompt = false) }
            }
            return
        }
        if (restoreDownloadedIfPresent()) {
            if (openSheet) {
                _state.update { it.copy(sheetVisible = true, openedByAutoPrompt = false) }
            }
            return
        }
        if ((cur.phase == CloudUpdatePhase.AVAILABLE || cur.phase == CloudUpdatePhase.UP_TO_DATE) &&
            SystemClock.elapsedRealtime() - infoTimestampMs < FRESH_MS
        ) {
            if (openSheet) {
                _state.update {
                    it.copy(
                        sheetVisible = true,
                        openedByAutoPrompt = false,
                        isMeteredNetwork = isMeteredNetwork()
                    )
                }
            }
            return
        }
        runReleaseFetch(userInitiated = true, openSheetOnCheck = openSheet)
    }

    override fun openAvailableSheet() {
        restoreDownloadedIfPresent()
        _state.update {
            it.copy(
                sheetVisible = true,
                openedByAutoPrompt = false,
                needsInstallPermission = false,
                installerMissing = false,
                isMeteredNetwork = isMeteredNetwork()
            )
        }
        CloudUpdateService.clearReady(context)
    }

    private fun runReleaseFetch(userInitiated: Boolean, openSheetOnCheck: Boolean) {
        if (userInitiated && activeCheckJob?.isActive == true && autoCheckInFlight) {
            userRequestedCheck = true
            if (openSheetOnCheck) {
                _state.update {
                    it.copy(
                        phase = CloudUpdatePhase.CHECKING,
                        sheetVisible = true,
                        openedByAutoPrompt = false,
                        errorDetail = null
                    )
                }
            }
            return
        }

        activeCheckJob?.cancel()
        userRequestedCheck = userInitiated
        if (userInitiated) {
            _state.update {
                it.copy(
                    phase = CloudUpdatePhase.CHECKING,
                    sheetVisible = openSheetOnCheck || it.sheetVisible,
                    openedByAutoPrompt = false,
                    needsInstallPermission = false,
                    installerMissing = false,
                    errorDetail = null
                )
            }
        }

        activeCheckJob = scope.launch(Dispatchers.IO) {
            val result = runCatching { fetchGitHubReleases() }
            scope.launch(Dispatchers.Main.immediate) {
                autoCheckInFlight = false
                val wasUserCheck = userRequestedCheck
                userRequestedCheck = false

                result.onSuccess { fetched ->
                    infoTimestampMs = SystemClock.elapsedRealtime()
                    prefs.edit().putLong(KEY_CHECKED_AT, System.currentTimeMillis()).apply()

                    if (fetched.isUpdateAvailable) {
                        candidateTag = fetched.latestTag
                        candidateDownloadUrl = fetched.apkDownloadUrl
                        val alreadyFile = findDownloadedApk(fetched.latestTag)
                        candidateApkFile = alreadyFile

                        val phase = if (alreadyFile != null) {
                            CloudUpdatePhase.READY
                        } else {
                            CloudUpdatePhase.AVAILABLE
                        }
                        prefs.edit()
                            .putString(KEY_KNOWN_TAG, fetched.latestTag)
                            .putString(KEY_READY_NOTES, encodeNotes(fetched.releases))
                            .apply()

                        val nextStateBase = _state.value.copy(
                            phase = phase,
                            latestTag = fetched.latestTag,
                            apkSizeBytes = fetched.apkSizeBytes ?: alreadyFile?.length(),
                            releases = fetched.releases,
                            releaseUrl = fetched.releaseUrl,
                            isMeteredNetwork = isMeteredNetwork(),
                            errorDetail = null,
                            installerMissing = false,
                            needsInstallPermission = false
                        )
                        val shouldAutoOpen = !wasUserCheck && shouldPromptLocked(nextStateBase)
                        if (shouldAutoOpen) {
                            markPrompted(fetched.latestTag)
                        }
                        _state.value = nextStateBase.copy(
                            sheetVisible = wasUserCheck || shouldAutoOpen || nextStateBase.sheetVisible,
                            openedByAutoPrompt = if (wasUserCheck) false else (shouldAutoOpen || nextStateBase.openedByAutoPrompt)
                        )
                    } else {
                        prefs.edit().remove(KEY_KNOWN_TAG).apply()
                        _state.update {
                            it.copy(
                                phase = CloudUpdatePhase.UP_TO_DATE,
                                latestTag = fetched.latestTag,
                                releaseUrl = fetched.releaseUrl,
                                releases = fetched.releases.take(1),
                                errorDetail = null
                            )
                        }
                    }
                }.onFailure { err ->
                    SafeLog.w(TAG, "Update check failed: ${err.message}")
                    if (!wasUserCheck) return@onFailure
                    val fallbackReady = restoreDownloadedIfPresent()
                    if (!fallbackReady) {
                        _state.update {
                            it.copy(
                                phase = CloudUpdatePhase.CHECK_FAILED,
                                errorDetail = "Could not check for updates. Check your internet connection and try again."
                            )
                        }
                    }
                }
            }
        }
    }

    override fun startDownload() {
        val url = candidateDownloadUrl
        val tag = candidateTag ?: _state.value.latestTag
        if (url.isNullOrBlank() || tag.isNullOrBlank()) {
            openReleasePage(_state.value.releaseUrl)
            return
        }
        findDownloadedApk(tag)?.let { existing ->
            candidateApkFile = existing
            _state.update {
                it.copy(
                    phase = CloudUpdatePhase.READY,
                    downloadedBytes = existing.length(),
                    totalBytes = existing.length()
                )
            }
            if (installWhenReady) {
                installWhenReady = false
                installApk()
            }
            return
        }
        if (_state.value.phase == CloudUpdatePhase.DOWNLOADING) return

        installWhenReady = true
        _state.update {
            it.copy(
                phase = CloudUpdatePhase.DOWNLOADING,
                downloadedBytes = 0L,
                totalBytes = it.apkSizeBytes ?: -1L,
                cancelling = false,
                errorDetail = null,
                installerMissing = false,
                needsInstallPermission = false
            )
        }
        CloudUpdateService.start(context)

        activeDownloadJob?.cancel()
        activeDownloadJob = scope.launch(Dispatchers.IO) {
            val destFile = apkFileForTag(tag)
            val tmpFile = File(updatesDir, "${destFile.name}.part")
            try {
                if (tmpFile.exists()) tmpFile.delete()
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "TheCloud-Updater/${BuildConfig.VERSION_NAME}")
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("Server returned HTTP ${resp.code}")
                    }
                    val body = resp.body ?: throw IllegalStateException("Empty download stream")
                    val total = body.contentLength().takeIf { it > 0L } ?: _state.value.apkSizeBytes ?: -1L
                    var downloaded = 0L
                    var lastPublishMs = 0L
                    body.byteStream().use { input ->
                        FileOutputStream(tmpFile).use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                if (_state.value.cancelling) {
                                    throw CancellationException("Cancelled by user")
                                }
                                val n = input.read(buf)
                                if (n == -1) break
                                output.write(buf, 0, n)
                                downloaded += n
                                val now = SystemClock.elapsedRealtime()
                                if (now - lastPublishMs >= 150L) {
                                    lastPublishMs = now
                                    val snapshotBytes = downloaded
                                    val snapshotTotal = total
                                    scope.launch(Dispatchers.Main.immediate) {
                                        _state.update { cur ->
                                            if (cur.phase == CloudUpdatePhase.DOWNLOADING) {
                                                cur.copy(downloadedBytes = snapshotBytes, totalBytes = snapshotTotal)
                                            } else cur
                                        }
                                    }
                                }
                            }
                            output.flush()
                        }
                    }
                    if (tmpFile.length() < 1024L * 1024L) {
                        throw IllegalStateException("Downloaded file is incomplete")
                    }
                    if (destFile.exists()) destFile.delete()
                    if (!tmpFile.renameTo(destFile)) {
                        tmpFile.copyTo(destFile, overwrite = true)
                        tmpFile.delete()
                    }
                }

                scope.launch(Dispatchers.Main.immediate) {
                    candidateApkFile = destFile
                    prefs.edit()
                        .putString(KEY_READY_TAG, tag)
                        .putString(KEY_READY_NOTES, encodeNotes(_state.value.releases))
                        .apply()
                    _state.update {
                        it.copy(
                            phase = CloudUpdatePhase.READY,
                            downloadedBytes = destFile.length(),
                            totalBytes = destFile.length(),
                            cancelling = false
                        )
                    }
                    if (_state.value.sheetVisible && installWhenReady) {
                        installWhenReady = false
                        installApk()
                    } else {
                        CloudUpdateService.postReady(context, tag)
                    }
                }
            } catch (_: CancellationException) {
                runCatching { tmpFile.delete() }
                scope.launch(Dispatchers.Main.immediate) {
                    installWhenReady = false
                    _state.update {
                        it.copy(
                            phase = CloudUpdatePhase.AVAILABLE,
                            cancelling = false,
                            downloadedBytes = 0L
                        )
                    }
                }
            } catch (t: Throwable) {
                runCatching { tmpFile.delete() }
                SafeLog.w(TAG, "APK download failed: ${t.message}")
                scope.launch(Dispatchers.Main.immediate) {
                    installWhenReady = false
                    _state.update {
                        it.copy(
                            phase = CloudUpdatePhase.DOWNLOAD_FAILED,
                            cancelling = false,
                            errorDetail = t.message ?: "Download failed"
                        )
                    }
                }
            }
        }
    }

    override fun cancelDownload() {
        if (_state.value.phase != CloudUpdatePhase.DOWNLOADING || _state.value.cancelling) return
        _state.update { it.copy(cancelling = true) }
        activeDownloadJob?.cancel()
    }

    override fun installApk() {
        val apk = candidateApkFile ?: findDownloadedApk(_state.value.latestTag ?: "")
        if (apk == null || !apk.exists()) {
            _state.update { it.copy(phase = CloudUpdatePhase.DOWNLOAD_FAILED, installerMissing = false) }
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            _state.update { it.copy(needsInstallPermission = true, installerMissing = false) }
            return
        }

        _state.update { it.copy(needsInstallPermission = false, installerMissing = false) }
        val uri: Uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.fileprovider", apk)
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        systemInstallerPackage(context.packageManager, viewIntent)?.let { installerPkg ->
            viewIntent.setPackage(installerPkg)
        }
        val started = try {
            context.startActivity(viewIntent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }

        if (!started) {
            _state.update { it.copy(installerMissing = true) }
        } else {
            prefs.edit()
                .putString(KEY_INSTALLING_TAG, _state.value.latestTag ?: candidateTag ?: "")
                .putString(KEY_INSTALLING_NOTES, encodeNotes(_state.value.releases))
                .apply()
            CloudUpdateService.clearReady(context)
        }
    }

    override fun requestInstallPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            installApk()
            return
        }
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            awaitingInstallPermission = true
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            _state.update { it.copy(needsInstallPermission = false) }
            installApk()
        }
    }

    override fun dismissPermissionPrompt() {
        awaitingInstallPermission = false
        _state.update { it.copy(needsInstallPermission = false) }
    }

    override fun onHostResumed() {
        if (awaitingInstallPermission) {
            awaitingInstallPermission = false
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                context.packageManager.canRequestPackageInstalls()
            ) {
                installApk()
            } else {
                _state.update { it.copy(needsInstallPermission = true) }
            }
        }
    }

    override fun dismissSheet() {
        _state.update { it.copy(sheetVisible = false, needsInstallPermission = false) }
    }

    override fun dontAskAgain() {
        prefs.edit().putBoolean(KEY_PROMPT_OFF, true).apply()
        _state.update { it.copy(promptOff = true, sheetVisible = false) }
    }

    override fun setAutoCheckEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_CHECK, enabled).apply()
        if (enabled) {
            prefs.edit().putBoolean(KEY_PROMPT_OFF, false).apply()
        }
        _state.update { it.copy(autoCheckEnabled = enabled, promptOff = if (enabled) false else it.promptOff) }
        if (enabled) {
            checkIfDue("setting_enabled")
        }
    }

    override fun openReleasePage(url: String) {
        openLink(context, url.ifBlank { CloudRepoLinks.RELEASES_PAGE_URL })
    }

    private fun shouldPromptLocked(s: CloudAppUpdateUiState): Boolean {
        if (!s.autoCheckEnabled || s.promptOff) return false
        if (s.phase != CloudUpdatePhase.AVAILABLE && s.phase != CloudUpdatePhase.READY) return false
        val tag = s.latestTag ?: return false
        if (CloudUpdater.compareSemver(tag, BuildConfig.VERSION_NAME) <= 0) return false
        val promptedTag = prefs.getString(KEY_PROMPTED_TAG, null)
        val promptedAt = prefs.getLong(KEY_PROMPTED_AT, 0L)
        val since = System.currentTimeMillis() - promptedAt
        return promptedTag != tag || since < 0L || since >= PROMPT_AGAIN_MS
    }

    private fun markPrompted(tag: String) {
        if (tag.isBlank()) return
        prefs.edit()
            .putString(KEY_PROMPTED_TAG, tag)
            .putLong(KEY_PROMPTED_AT, System.currentTimeMillis())
            .apply()
    }

    private fun restoreDownloadedIfPresent(): Boolean {
        val readyTag = prefs.getString(KEY_READY_TAG, null) ?: return false
        if (CloudUpdater.compareSemver(readyTag, BuildConfig.VERSION_NAME) <= 0) return false
        val apk = findDownloadedApk(readyTag) ?: return false
        candidateTag = readyTag
        candidateApkFile = apk
        val notes = decodeNotes(prefs.getString(KEY_READY_NOTES, null))
        _state.update {
            it.copy(
                phase = CloudUpdatePhase.READY,
                latestTag = readyTag,
                apkSizeBytes = apk.length(),
                downloadedBytes = apk.length(),
                totalBytes = apk.length(),
                releases = if (notes.isNotEmpty()) notes else it.releases,
                releaseUrl = notes.firstOrNull()?.releaseUrl ?: it.releaseUrl
            )
        }
        return true
    }

    private fun discardInstalledOrStaleApks() {
        val dir = File(context.filesDir, "updates")
        if (!dir.exists()) return
        val installingTag = prefs.getString(KEY_INSTALLING_TAG, null)
        if (!installingTag.isNullOrBlank() &&
            CloudUpdater.compareSemver(BuildConfig.VERSION_NAME, installingTag) >= 0
        ) {
            prefs.edit()
                .putString(KEY_WHATS_NEW_NOTES, prefs.getString(KEY_INSTALLING_NOTES, null))
                .remove(KEY_INSTALLING_TAG)
                .remove(KEY_INSTALLING_NOTES)
                .apply()
        }
        dir.listFiles()?.forEach { f ->
            if (f.name.endsWith(".part")) {
                f.delete()
            } else if (f.name.endsWith(".apk")) {
                val tag = f.name.removePrefix("thecloud-").removeSuffix(".apk")
                if (CloudUpdater.compareSemver(tag, BuildConfig.VERSION_NAME) <= 0) {
                    f.delete()
                }
            }
        }
    }

    private fun findDownloadedApk(tag: String): File? {
        if (tag.isBlank()) return null
        val f = apkFileForTag(tag)
        return f.takeIf { it.exists() && it.length() > 1024L * 1024L }
    }

    private fun apkFileForTag(tag: String): File {
        val safe = tag.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(updatesDir, "thecloud-$safe.apk")
    }

    private data class FetchedReleases(
        val isUpdateAvailable: Boolean,
        val latestTag: String,
        val apkDownloadUrl: String?,
        val apkSizeBytes: Long?,
        val releaseUrl: String,
        val releases: List<CloudReleaseNotesBlock>
    )

    private fun fetchGitHubReleases(): FetchedReleases {
        val req = Request.Builder()
            .url(CloudRepoLinks.RELEASES_API_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "TheCloud-Android-Updater/${BuildConfig.VERSION_NAME}")
            .get()
            .build()
        val bodyText = httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("GitHub returned HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
        val array = JSONArray(bodyText)
        val parsed = mutableListOf<Pair<CloudReleaseNotesBlock, Pair<String?, Long?>>>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            if (obj.optBoolean("draft", false)) continue
            val tag = obj.optString("tag_name").trim()
            if (tag.isBlank()) continue
            val name = obj.optString("name").trim().ifBlank { tag }
            val htmlUrl = obj.optString("html_url").trim().ifBlank { CloudRepoLinks.RELEASES_PAGE_URL }
            val body = obj.optString("body").trim()
            val prerelease = obj.optBoolean("prerelease", false)
            val assets = obj.optJSONArray("assets")
            var chosenUrl: String? = null
            var chosenSize: Long? = null
            if (assets != null) {
                for (j in 0 until assets.length()) {
                    val a = assets.optJSONObject(j) ?: continue
                    val assetName = a.optString("name")
                    if (assetName.endsWith(".apk", ignoreCase = true)) {
                        val url = a.optString("browser_download_url")
                        val size = a.optLong("size", 0L).takeIf { it > 0L }
                        if (chosenUrl == null || assetName.contains("arm64", ignoreCase = true)) {
                            chosenUrl = url
                            chosenSize = size
                        }
                    }
                }
            }
            val block = CloudReleaseNotesBlock(
                versionTag = tag,
                releaseName = name,
                releaseUrl = htmlUrl,
                bullets = CloudUpdater.simplifyReleaseNotes(body),
                isPrerelease = prerelease
            )
            parsed.add(block to (chosenUrl to chosenSize))
        }

        if (parsed.isEmpty()) {
            return FetchedReleases(
                isUpdateAvailable = false,
                latestTag = BuildConfig.VERSION_NAME,
                apkDownloadUrl = null,
                apkSizeBytes = null,
                releaseUrl = CloudRepoLinks.RELEASES_PAGE_URL,
                releases = emptyList()
            )
        }

        val sorted = parsed.sortedWith { a, b ->
            CloudUpdater.compareSemver(b.first.versionTag, a.first.versionTag)
        }
        val newest = sorted.first()
        val newerReleases = sorted.filter {
            CloudUpdater.compareSemver(it.first.versionTag, BuildConfig.VERSION_NAME) > 0
        }.map { it.first }

        return if (newerReleases.isNotEmpty()) {
            FetchedReleases(
                isUpdateAvailable = true,
                latestTag = newest.first.versionTag,
                apkDownloadUrl = newest.second.first,
                apkSizeBytes = newest.second.second,
                releaseUrl = newest.first.releaseUrl,
                releases = newerReleases
            )
        } else {
            FetchedReleases(
                isUpdateAvailable = false,
                latestTag = newest.first.versionTag,
                apkDownloadUrl = null,
                apkSizeBytes = null,
                releaseUrl = newest.first.releaseUrl,
                releases = listOf(newest.first)
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun systemInstallerPackage(pm: PackageManager, viewIntent: Intent): String? {
        val installIntent = Intent(Intent.ACTION_INSTALL_PACKAGE)
            .setDataAndType(viewIntent.data, viewIntent.type)
        val installers = pm.queryIntentActivities(installIntent, 0)
            .mapNotNull { info ->
                val ai = info.activityInfo ?: return@mapNotNull null
                val appInfo = ai.applicationInfo ?: return@mapNotNull null
                if ((appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0) ai.packageName else null
            }
            .distinct()
        if (installers.isNotEmpty()) return installers.first()

        val viewers = pm.queryIntentActivities(viewIntent, 0)
            .mapNotNull { info ->
                val ai = info.activityInfo ?: return@mapNotNull null
                val appInfo = ai.applicationInfo ?: return@mapNotNull null
                if ((appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0) ai.packageName else null
            }
            .distinct()
        return viewers.singleOrNull()
    }

    private fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun isMeteredNetwork(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        return cm.isActiveNetworkMetered
    }

    private fun encodeNotes(releases: List<CloudReleaseNotesBlock>): String {
        val arr = JSONArray()
        for (r in releases) {
            arr.put(
                JSONObject()
                    .put("tag", r.versionTag)
                    .put("name", r.releaseName)
                    .put("url", r.releaseUrl)
                    .put("pre", r.isPrerelease)
                    .put("bullets", JSONArray(r.bullets))
            )
        }
        return arr.toString()
    }

    private fun decodeNotes(raw: String?): List<CloudReleaseNotesBlock> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val bulletsArr = obj.optJSONArray("bullets")
                    val bullets = buildList {
                        if (bulletsArr != null) {
                            for (j in 0 until bulletsArr.length()) {
                                bulletsArr.optString(j).takeIf { it.isNotBlank() }?.let(::add)
                            }
                        }
                    }
                    add(
                        CloudReleaseNotesBlock(
                            versionTag = obj.optString("tag"),
                            releaseName = obj.optString("name"),
                            releaseUrl = obj.optString("url", CloudRepoLinks.RELEASES_PAGE_URL),
                            bullets = bullets,
                            isPrerelease = obj.optBoolean("pre", false)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        private const val TAG = "CloudAppUpdater"
        private const val PREFS_NAME = "thecloud_app_updates"
        private const val KEY_AUTO_CHECK = "auto_check_enabled"
        private const val KEY_PROMPT_OFF = "prompt_off"
        private const val KEY_PROMPTED_TAG = "prompted_tag"
        private const val KEY_PROMPTED_AT = "prompted_at_ms"
        private const val KEY_CHECKED_AT = "checked_at_ms"
        private const val KEY_KNOWN_TAG = "known_tag"
        private const val KEY_READY_TAG = "ready_tag"
        private const val KEY_READY_NOTES = "ready_notes"
        private const val KEY_INSTALLING_TAG = "installing_tag"
        private const val KEY_INSTALLING_NOTES = "installing_notes"
        private const val KEY_WHATS_NEW_NOTES = "whats_new_notes"

        private const val FRESH_MS = 10L * 60L * 1000L
        private const val AUTO_CHECK_MS = 60L * 60L * 1000L
        private const val AUTO_RETRY_MS = 5L * 60L * 1000L
        private const val PROMPT_AGAIN_MS = 24L * 60L * 60L * 1000L

        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: CloudAppUpdater? = null

        fun get(context: Context): CloudAppUpdater =
            instance ?: synchronized(this) {
                instance ?: CloudAppUpdater(context.applicationContext).also { instance = it }
            }

        internal fun isAutoCheckDue(
            nowMs: Long,
            lastCheckedAtMs: Long,
            nowElapsedMs: Long,
            lastAutoCheckElapsedMs: Long
        ): Boolean {
            val sinceAnswer = nowMs - lastCheckedAtMs
            if (lastCheckedAtMs > 0L && sinceAnswer in 0L until AUTO_CHECK_MS) {
                return false
            }
            return lastAutoCheckElapsedMs == 0L || nowElapsedMs - lastAutoCheckElapsedMs >= AUTO_RETRY_MS
        }
    }
}
