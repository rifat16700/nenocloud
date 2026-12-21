package com.drdisagree.teledrive.presentation.platform

import android.app.Activity
import android.os.Environment
import androidx.activity.compose.LocalActivity
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.drdisagree.teledrive.BuildConfig
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.core.files.DocumentTreePaths
import com.drdisagree.teledrive.core.files.StandardBackupFolder
import com.drdisagree.teledrive.core.permissions.manifestPermission
import com.drdisagree.teledrive.core.permissions.openAllFilesAccess
import com.drdisagree.teledrive.core.permissions.openAppSettings
import com.drdisagree.teledrive.core.permissions.openBatteryOptimization
import com.drdisagree.teledrive.domain.model.AppTheme
import com.drdisagree.teledrive.domain.model.LauncherIcon
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.presentation.applock.requireDeviceOwner
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.settings_launcher_icon_note
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import com.drdisagree.teledrive.presentation.common.openLink
import com.drdisagree.teledrive.presentation.common.shareLocalFiles
import com.drdisagree.teledrive.presentation.components.FileSystemFolderPickerDialog
import com.drdisagree.teledrive.presentation.components.FolderListResult
import com.drdisagree.teledrive.presentation.components.LocalFolderItem
import com.drdisagree.teledrive.presentation.theme.TeleDriveTheme
import java.io.File
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@Composable
fun ProvidePlatformActions(content: @Composable () -> Unit) {
    val capabilities = koinInject<PlatformCapabilities>()
    val settingsRepository = koinInject<SettingsRepository>()
    val context = LocalContext.current
    val activity = LocalActivity.current

    val prefs by settingsRepository.preferences.collectAsStateWithLifecycle(UserPreferences())
    val darkTheme = when (prefs.theme) {
        AppTheme.LIGHT -> false
        AppTheme.DARK -> true
        AppTheme.SYSTEM -> isSystemInDarkTheme()
    }

    val urlOpener = remember(context) { UrlOpener { url -> openLink(context, url) } }
    val telegramLinkOpener = remember(context) { AndroidTelegramLinkOpener(context) }

    var activeFolderPickerCallback by remember { mutableStateOf<((PickResult) -> Unit)?>(null) }

    val folderCallback = remember { CallbackHolder<PickResult>() }
    val folderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        val path = uri?.let { DocumentTreePaths.treeToFilePath(context, it) }
        folderCallback.fire(
            when {
                uri == null -> PickResult.Canceled
                path == null -> PickResult.Unreadable
                else -> PickResult.Picked(path)
            }
        )
    }
    val folderPicker = remember {
        FolderPicker { onPicked ->
            activeFolderPickerCallback = onPicked
        }
    }

    val fileCallback = remember { CallbackHolder<PickResult>() }
    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val path = uri?.let { DocumentTreePaths.documentToFilePath(context, it) }
        fileCallback.fire(
            when {
                uri == null -> PickResult.Canceled
                path == null -> PickResult.Unreadable
                else -> PickResult.Picked(path)
            }
        )
    }
    val filePicker = remember {
        FilePicker { onPicked ->
            fileCallback.arm(onPicked)
            fileLauncher.launch(arrayOf("*/*"))
        }
    }

    val imageCallback = remember { CallbackHolder<PickResult>() }
    val imageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) {
            imageCallback.fire(PickResult.Canceled)
        } else {
            thread {
                val copy = File(context.cacheDir, "$PICKED_IMAGES_DIR/${System.currentTimeMillis()}")
                val copied = runCatching {
                    copy.parentFile?.mkdirs()
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        copy.outputStream().use { output -> input.copyTo(output) }
                    } != null
                }.getOrDefault(false)
                imageCallback.fire(
                    if (copied) PickResult.Picked(copy.absolutePath) else PickResult.Unreadable
                )
            }
        }
    }
    val imagePicker = remember {
        ImagePicker { onPicked ->
            imageCallback.arm(onPicked)
            imageLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }
    }

    val multiCallback = remember { CallbackHolder<List<String>>() }
    val multiLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> multiCallback.fire(uris.map { it.toString() }) }
    val multiFilePicker = remember {
        MultiFilePicker { onPicked ->
            multiCallback.arm(onPicked)
            multiLauncher.launch(arrayOf("*/*"))
        }
    }

    val fileSharer = remember(context) {
        FileSharer { paths, mimeType, chooserTitle ->
            shareLocalFiles(context, paths, mimeType, chooserTitle)
        }
    }

    val imageClipboard = remember(context) { AndroidImageClipboard(context.applicationContext) }

    val deviceOwnerGate = remember(activity) {
        DeviceOwnerGate { title, subtitle, onDenied, onConfirmed ->
            requireDeviceOwner(
                activity = activity as? FragmentActivity,
                title = title,
                subtitle = subtitle,
                onDenied = onDenied,
                onConfirmed = onConfirmed
            )
        }
    }

    val consentCallback = remember { CallbackHolder<Boolean>() }
    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        consentCallback.fire(result.resultCode == Activity.RESULT_OK)
    }
    val deleteConsentLauncher = remember {
        DeleteConsentLauncher { request, onResult ->
            consentCallback.arm(onResult)
            consentLauncher.launch(IntentSenderRequest.Builder(request).build())
        }
    }

    val permissionCallback = remember { CallbackHolder<Unit>() }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissionCallback.fire(Unit) }
    val permissionRequester = remember {
        PermissionRequester { permissions, onDone ->
            val manifest = permissions.mapNotNull { it.manifestPermission }
            if (manifest.isEmpty()) {
                onDone()
            } else {
                permissionCallback.arm { onDone() }
                permissionLauncher.launch(manifest.toTypedArray())
            }
        }
    }

    val systemScreens = remember(context) {
        object : SystemScreens {
            override fun openAppSettings() = openAppSettings(context)
            override fun openAllFilesAccess() = openAllFilesAccess(context)
            override fun openBatteryOptimization() = openBatteryOptimization(context)
        }
    }

    val standardFolders = remember {
        StandardBackupFolder.entries.map { StandardFolderOption(it.labelRes, it.path) }
    }
    val launcherIconOptions = remember {
        object : LauncherIconOptions {
            override val icons = listOf(
                LauncherIcon.CLASSIC,
                LauncherIcon.MIDNIGHT,
                LauncherIcon.GLASS,
                LauncherIcon.AURORA
            )
            override val note = Res.string.settings_launcher_icon_note
            @Composable
            override fun Preview(icon: LauncherIcon, modifier: Modifier) {
                val (bgRes, fgRes) = when (icon) {
                    LauncherIcon.MIDNIGHT -> R.drawable.ic_thecloud_midnight_bg to R.drawable.ic_thecloud_fg
                    LauncherIcon.GLASS -> R.drawable.ic_thecloud_glass_bg to R.drawable.ic_thecloud_glass_fg
                    LauncherIcon.AURORA -> R.drawable.ic_thecloud_aurora_bg to R.drawable.ic_thecloud_fg
                    else -> R.drawable.ic_thecloud_bg to R.drawable.ic_thecloud_fg
                }
                Box(modifier = modifier) {
                    AsyncImage(model = bgRes, contentDescription = null, modifier = Modifier.fillMaxSize())
                    AsyncImage(model = fgRes, contentDescription = null, modifier = Modifier.fillMaxSize())
                }
            }
        }
    }
    val appIcon: @Composable (Modifier) -> Unit = { modifier ->
        val (bgRes, fgRes) = when (prefs.launcherIcon) {
            LauncherIcon.MIDNIGHT -> R.drawable.ic_thecloud_midnight_bg to R.drawable.ic_thecloud_fg
            LauncherIcon.GLASS -> R.drawable.ic_thecloud_glass_bg to R.drawable.ic_thecloud_glass_fg
            LauncherIcon.AURORA -> R.drawable.ic_thecloud_aurora_bg to R.drawable.ic_thecloud_fg
            else -> R.drawable.ic_thecloud_bg to R.drawable.ic_thecloud_fg
        }
        Box(modifier = modifier) {
            AsyncImage(model = bgRes, contentDescription = null, modifier = Modifier.fillMaxSize())
            AsyncImage(model = fgRes, contentDescription = null, modifier = Modifier.fillMaxSize())
        }
    }

    val appUpdater = remember(context) { com.drdisagree.teledrive.update.CloudAppUpdater.get(context) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, appUpdater) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> appUpdater.checkIfDue("foreground")
                Lifecycle.Event.ON_RESUME -> appUpdater.onHostResumed()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val externalStorageRoot = remember {
        Environment.getExternalStorageDirectory().absolutePath
    }

    CompositionLocalProvider(
        LocalAppIcon provides appIcon,
        LocalLauncherIconOptions provides launcherIconOptions,
        LocalStandardFolders provides standardFolders,
        LocalUrlOpener provides urlOpener,
        LocalTelegramLinkOpener provides telegramLinkOpener,
        LocalFolderPicker provides folderPicker,
        LocalFilePicker provides filePicker,
        LocalImagePicker provides imagePicker,
        LocalMultiFilePicker provides multiFilePicker,
        LocalFileSharer provides fileSharer,
        LocalImageClipboard provides imageClipboard,
        LocalDeviceOwnerGate provides deviceOwnerGate,
        LocalDeleteConsentLauncher provides deleteConsentLauncher,
        LocalPermissionRequester provides permissionRequester,
        LocalSystemScreens provides systemScreens,
        LocalAppVersion provides BuildConfig.VERSION_NAME,
        LocalAppUpdater provides appUpdater,
        LocalPlatformScreens provides AndroidPlatformScreens,
        LocalPlatformCapabilities provides capabilities
    ) {
        content()

        activeFolderPickerCallback?.let { callback ->
            TeleDriveTheme(
                darkTheme = darkTheme,
                themeColor = prefs.themeColor,
                themeStyle = prefs.themeStyle,
                pureBlack = prefs.pureBlack
            ) {
                FileSystemFolderPickerDialog(
                    rootPath = externalStorageRoot,
                    listSubfolders = { path ->
                        withContext(Dispatchers.IO) {
                            val dir = File(path)
                            val javaFiles = runCatching { dir.listFiles() }.getOrNull()
                            if (javaFiles == null) {
                                FolderListResult.Unreadable
                            } else {
                                val items = javaFiles.filter { it.isDirectory }
                                    .sortedBy { it.name.lowercase() }
                                    .map { LocalFolderItem(it.name, it.absolutePath) }
                                FolderListResult.Success(items)
                            }
                        }
                    },
                    createSubfolder = { parentPath, name ->
                        withContext(Dispatchers.IO) {
                            runCatching { File(parentPath, name).mkdir() }.getOrDefault(false)
                        }
                    },
                    onUseSaf = {
                        val cb = callback
                        activeFolderPickerCallback = null
                        folderCallback.arm(cb)
                        folderLauncher.launch(null)
                    },
                    onConfirm = { path ->
                        activeFolderPickerCallback = null
                        callback(PickResult.Picked(path))
                    },
                    onDismiss = {
                        activeFolderPickerCallback = null
                        callback(PickResult.Canceled)
                    }
                )
            }
        }
    }
}

private const val PICKED_IMAGES_DIR = "picked-images"
