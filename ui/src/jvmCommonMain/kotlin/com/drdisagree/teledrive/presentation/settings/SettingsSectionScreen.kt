package com.drdisagree.teledrive.presentation.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.EnhancedEncryption
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.HideImage
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.VpnLock
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.core.telegram.TelegramConnectionState
import com.drdisagree.teledrive.domain.model.AppLanguage
import com.drdisagree.teledrive.domain.model.AppTheme
import com.drdisagree.teledrive.domain.model.LauncherIcon
import com.drdisagree.teledrive.domain.model.LayoutDensity
import com.drdisagree.teledrive.domain.model.ThemeColor
import com.drdisagree.teledrive.domain.model.ThemeStyle
import com.drdisagree.teledrive.domain.model.ViewMode
import com.drdisagree.teledrive.presentation.common.AppBackHandler
import com.drdisagree.teledrive.presentation.common.CollectSnackbarMessages
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.common.UiText
import com.drdisagree.teledrive.presentation.components.ChoiceDialog
import com.drdisagree.teledrive.presentation.components.ConfirmDialog
import com.drdisagree.teledrive.presentation.components.LiquidGlassProgressBar
import com.drdisagree.teledrive.presentation.components.LoadingState
import com.drdisagree.teledrive.presentation.components.VerticalScrollbar
import com.drdisagree.teledrive.presentation.components.glass.GlassScaffold
import com.drdisagree.teledrive.presentation.components.glass.GlassToolbarItem
import com.drdisagree.teledrive.presentation.components.glass.GlassToolbarTitle
import com.drdisagree.teledrive.presentation.components.glass.liquidGlassSupported
import com.drdisagree.teledrive.presentation.components.liftedTopAppBarColors
import com.drdisagree.teledrive.presentation.components.rememberToolbarLift
import com.drdisagree.teledrive.presentation.platform.LocalDeleteConsentLauncher
import com.drdisagree.teledrive.presentation.platform.LocalDownloadLocationConfigurable
import com.drdisagree.teledrive.presentation.platform.LocalFileSharer
import com.drdisagree.teledrive.presentation.platform.LocalFolderPicker
import com.drdisagree.teledrive.presentation.platform.LocalLauncherIconOptions
import com.drdisagree.teledrive.resources.settings_looking_for_key_backup
import com.drdisagree.teledrive.presentation.components.glass.GlassAlertDialog
import com.drdisagree.teledrive.presentation.platform.LocalPlatformCapabilities
import com.drdisagree.teledrive.presentation.platform.LocalDeviceOwnerGate
import com.drdisagree.teledrive.presentation.platform.LocalStandardFolders
import com.drdisagree.teledrive.presentation.platform.PickResult
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.backup_folder_remove_message
import com.drdisagree.teledrive.resources.backup_folder_subtitle
import com.drdisagree.teledrive.resources.backup_interval_labels
import com.drdisagree.teledrive.resources.backup_interval_with_sweep
import com.drdisagree.teledrive.resources.backup_size_limit_labels
import com.drdisagree.teledrive.resources.common_back
import com.drdisagree.teledrive.resources.common_clear
import com.drdisagree.teledrive.resources.common_free_space
import com.drdisagree.teledrive.resources.common_storage_channels
import com.drdisagree.teledrive.resources.language_chinese
import com.drdisagree.teledrive.resources.language_english
import com.drdisagree.teledrive.resources.language_indonesian
import com.drdisagree.teledrive.resources.language_italian
import com.drdisagree.teledrive.resources.language_labels
import com.drdisagree.teledrive.resources.language_portuguese_br
import com.drdisagree.teledrive.resources.language_russian
import com.drdisagree.teledrive.resources.language_spanish
import com.drdisagree.teledrive.resources.language_system
import com.drdisagree.teledrive.resources.launcher_icon_labels
import com.drdisagree.teledrive.resources.lock_timeout_labels
import com.drdisagree.teledrive.resources.rebuild_indexed_files
import com.drdisagree.teledrive.resources.settings_add_another_folder
import com.drdisagree.teledrive.resources.settings_all_device_backup
import com.drdisagree.teledrive.resources.settings_all_device_backup_summary
import com.drdisagree.teledrive.resources.settings_delete_all_backups_action
import com.drdisagree.teledrive.resources.settings_delete_all_backups_confirm
import com.drdisagree.teledrive.resources.settings_delete_all_backups_summary
import com.drdisagree.teledrive.resources.settings_delete_all_backups_title
import com.drdisagree.teledrive.resources.settings_gallery_normal_only
import com.drdisagree.teledrive.resources.settings_gallery_normal_only_summary
import com.drdisagree.teledrive.resources.settings_custom_app_name
import com.drdisagree.teledrive.resources.settings_customize_nav
import com.drdisagree.teledrive.resources.settings_color_style
import com.drdisagree.teledrive.resources.settings_color_style_system
import com.drdisagree.teledrive.resources.settings_app_lock
import com.drdisagree.teledrive.resources.settings_archived_shortcut
import com.drdisagree.teledrive.resources.settings_auto_clear_trash
import com.drdisagree.teledrive.resources.settings_auto_lock
import com.drdisagree.teledrive.resources.settings_automatic_backup
import com.drdisagree.teledrive.resources.settings_back_new_files_instantly
import com.drdisagree.teledrive.resources.settings_back_new_media_instantly
import com.drdisagree.teledrive.resources.settings_background_playback
import com.drdisagree.teledrive.resources.settings_backup_folders_title
import com.drdisagree.teledrive.resources.settings_group_schedule
import com.drdisagree.teledrive.resources.settings_group_rules
import com.drdisagree.teledrive.resources.settings_group_files
import com.drdisagree.teledrive.resources.settings_group_space
import com.drdisagree.teledrive.resources.settings_group_privacy
import com.drdisagree.teledrive.resources.settings_group_encryption
import com.drdisagree.teledrive.resources.settings_group_style
import com.drdisagree.teledrive.resources.settings_group_layout
import com.drdisagree.teledrive.resources.settings_group_content
import com.drdisagree.teledrive.resources.settings_group_network
import com.drdisagree.teledrive.resources.settings_group_transfers
import com.drdisagree.teledrive.resources.settings_group_debugging
import com.drdisagree.teledrive.resources.settings_backup_interval
import com.drdisagree.teledrive.resources.settings_backup_results
import com.drdisagree.teledrive.resources.settings_block_screenshots
import com.drdisagree.teledrive.resources.settings_block_screenshots_app_lock
import com.drdisagree.teledrive.resources.settings_cache_current_size
import com.drdisagree.teledrive.resources.settings_cache_limit
import com.drdisagree.teledrive.resources.settings_cached_previews_thumbnails_temporary
import com.drdisagree.teledrive.resources.settings_change_passphrase
import com.drdisagree.teledrive.resources.settings_choose_folder_device
import com.drdisagree.teledrive.resources.settings_clear_cache_action
import com.drdisagree.teledrive.resources.settings_clear_cache_title
import com.drdisagree.teledrive.resources.settings_clear_thumbnails_action
import com.drdisagree.teledrive.resources.settings_clear_thumbnails_title
import com.drdisagree.teledrive.resources.settings_compact_layout
import com.drdisagree.teledrive.resources.settings_confirm_removing_lock
import com.drdisagree.teledrive.resources.settings_debug_logging
import com.drdisagree.teledrive.resources.settings_delete_after_upload
import com.drdisagree.teledrive.resources.settings_delete_after_upload_summary
import com.drdisagree.teledrive.resources.settings_download_location
import com.drdisagree.teledrive.resources.settings_download_location_default
import com.drdisagree.teledrive.resources.settings_download_location_reset
import com.drdisagree.teledrive.resources.settings_encrypt_thumbnails
import com.drdisagree.teledrive.resources.settings_encrypt_uploads
import com.drdisagree.teledrive.resources.settings_encryption_stays_off
import com.drdisagree.teledrive.resources.settings_exclusions
import com.drdisagree.teledrive.resources.settings_failures
import com.drdisagree.teledrive.resources.settings_files_folders_skipped_backup
import com.drdisagree.teledrive.resources.settings_files_sealed_leaving_device
import com.drdisagree.teledrive.resources.settings_files_stay_telegram_channel
import com.drdisagree.teledrive.resources.settings_folder_unreadable
import com.drdisagree.teledrive.resources.settings_free_up_none
import com.drdisagree.teledrive.resources.settings_free_up_space_title
import com.drdisagree.teledrive.resources.settings_free_up_subtitle
import com.drdisagree.teledrive.resources.settings_gallery_grid_columns
import com.drdisagree.teledrive.resources.settings_gallery_grid_view
import com.drdisagree.teledrive.resources.settings_gallery_previews_regenerated_browse
import com.drdisagree.teledrive.resources.settings_grid_columns
import com.drdisagree.teledrive.resources.settings_grid_view
import com.drdisagree.teledrive.resources.settings_hidden_shortcut
import com.drdisagree.teledrive.resources.settings_hides_app_screenshots_screen
import com.drdisagree.teledrive.resources.settings_keep_folder_structure
import com.drdisagree.teledrive.resources.settings_keep_folder_structure_summary
import com.drdisagree.teledrive.resources.settings_key_backup_stored
import com.drdisagree.teledrive.resources.settings_language
import com.drdisagree.teledrive.resources.settings_liquid_glass
import com.drdisagree.teledrive.resources.settings_liquid_glass_summary
import com.drdisagree.teledrive.resources.settings_link_previews
import com.drdisagree.teledrive.resources.settings_link_previews_subtitle
import com.drdisagree.teledrive.resources.settings_local_copies_files_already
import com.drdisagree.teledrive.resources.settings_log
import com.drdisagree.teledrive.resources.settings_log_telegram
import com.drdisagree.teledrive.resources.settings_no_folders_selected
import com.drdisagree.teledrive.resources.settings_no_recovery_passphrase
import com.drdisagree.teledrive.resources.settings_only_charging
import com.drdisagree.teledrive.resources.settings_parallel_transfers
import com.drdisagree.teledrive.resources.settings_play_videos_load_instead
import com.drdisagree.teledrive.resources.settings_protects_cached_previews_device
import com.drdisagree.teledrive.resources.settings_proxy
import com.drdisagree.teledrive.resources.settings_proxy_subtitle
import com.drdisagree.teledrive.resources.settings_reading_channel
import com.drdisagree.teledrive.resources.settings_rebuild_index_telegram
import com.drdisagree.teledrive.resources.settings_recent_files
import com.drdisagree.teledrive.resources.settings_recent_files_subtitle
import com.drdisagree.teledrive.resources.settings_remove
import com.drdisagree.teledrive.resources.settings_remove_backup_folder
import com.drdisagree.teledrive.resources.settings_removes_session_stored_api
import com.drdisagree.teledrive.resources.settings_require_fingerprint_screen_lock
import com.drdisagree.teledrive.resources.settings_resume_playback
import com.drdisagree.teledrive.resources.settings_resume_playback_summary
import com.drdisagree.teledrive.resources.settings_required_before_encrypt
import com.drdisagree.teledrive.resources.settings_pure_black
import com.drdisagree.teledrive.resources.settings_pure_black_summary
import com.drdisagree.teledrive.resources.settings_coloros_mode
import com.drdisagree.teledrive.resources.settings_coloros_mode_summary
import com.drdisagree.teledrive.resources.settings_stretch_effect
import com.drdisagree.teledrive.resources.settings_stretch_effect_summary
import com.drdisagree.teledrive.resources.settings_restore_encryption_key
import com.drdisagree.teledrive.resources.settings_restores_file_list
import com.drdisagree.teledrive.resources.settings_retry_attempts
import com.drdisagree.teledrive.resources.settings_set
import com.drdisagree.teledrive.resources.settings_set_passphrase
import com.drdisagree.teledrive.resources.settings_share_debug_log
import com.drdisagree.teledrive.resources.settings_share_debug_log_subtitle
import com.drdisagree.teledrive.resources.settings_shown_channels_private_owned
import com.drdisagree.teledrive.resources.settings_shows_archived_collection_home
import com.drdisagree.teledrive.resources.settings_shows_hidden_collection_home
import com.drdisagree.teledrive.resources.settings_skip_files_larger_than
import com.drdisagree.teledrive.resources.settings_start_with_computer
import com.drdisagree.teledrive.resources.settings_start_with_computer_summary
import com.drdisagree.teledrive.resources.settings_state_connected
import com.drdisagree.teledrive.resources.settings_state_connecting
import com.drdisagree.teledrive.resources.settings_state_syncing
import com.drdisagree.teledrive.resources.settings_state_waiting_network
import com.drdisagree.teledrive.resources.settings_stream_downloading
import com.drdisagree.teledrive.resources.settings_switch_drives_create_another
import com.drdisagree.teledrive.resources.settings_telegram_account
import com.drdisagree.teledrive.resources.settings_theme
import com.drdisagree.teledrive.resources.settings_theme_color
import com.drdisagree.teledrive.resources.settings_tighter_list_rows_without
import com.drdisagree.teledrive.resources.settings_transfers_wi_fi_only
import com.drdisagree.teledrive.resources.settings_transfers_wi_fi_only_summary
import com.drdisagree.teledrive.resources.settings_turn_off_app_lock
import com.drdisagree.teledrive.resources.settings_unlock_files_encrypted_earlier
import com.drdisagree.teledrive.resources.settings_uploads_new_files_soon
import com.drdisagree.teledrive.resources.settings_uploads_photos_videos_soon
import com.drdisagree.teledrive.resources.settings_uploads_stay_unencrypted_set
import com.drdisagree.teledrive.resources.settings_wi_fi_only
import com.drdisagree.teledrive.resources.settings_wi_fi_only_summary
import com.drdisagree.teledrive.resources.theme_dark
import com.drdisagree.teledrive.resources.theme_color_labels
import com.drdisagree.teledrive.resources.theme_labels
import com.drdisagree.teledrive.resources.theme_style_labels
import com.drdisagree.teledrive.resources.theme_light
import com.drdisagree.teledrive.resources.theme_system
import com.drdisagree.teledrive.resources.trash_clear_labels
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringArrayResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsSectionScreen(
    section: SettingsSectionType,
    onOpenChannels: () -> Unit,
    onBack: () -> Unit,
    onOpenExclusions: () -> Unit,
    onOpenProxy: () -> Unit,
    onLoggedOut: () -> Unit,
    viewModel: SettingsViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var confirmLogout by remember { mutableStateOf(false) }
    var confirmClearCache by remember { mutableStateOf(false) }

    val deleteConsentLauncher = LocalDeleteConsentLauncher.current

    CollectSnackbarMessages(viewModel.messages, snackbarHostState)
    val fileSharer = LocalFileSharer.current
    val logChooserTitle = stringResource(Res.string.settings_share_debug_log)
    LaunchedEffect(Unit) {
        viewModel.shareRequests.collect { request ->
            fileSharer.share(request.paths, request.mimeType, logChooserTitle)
        }
    }
    LaunchedEffect(Unit) {
        viewModel.deleteConsentRequests.collect { request ->
            deleteConsentLauncher.launch(request) { granted ->
                if (granted) viewModel.freeUpSpace()
            }
        }
    }

    val scrollState = rememberScrollState()
    val lifted by rememberToolbarLift(scrollState)

    GlassScaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = liftedTopAppBarColors(lifted),
                title = {
                    GlassToolbarTitle { Text(stringResource(section.titleRes)) }
                },
                navigationIcon = {
                    GlassToolbarItem {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(Res.string.common_back)
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (state.loading) {
            LoadingState(modifier = Modifier.padding(padding))
            return@GlassScaffold
        }
        Box {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
            ) {
                Spacer(Modifier.height(padding.calculateTopPadding() + 8.dp))
                when (section) {
                    SettingsSectionType.ACCOUNT -> AccountSection(
                        onPickChannel = onOpenChannels,
                        state = state,
                        viewModel = viewModel,
                        onLogout = { confirmLogout = true }
                    )

                    SettingsSectionType.BACKUP -> BackupSection(
                        state = state,
                        viewModel = viewModel,
                        onOpenExclusions = onOpenExclusions
                    )

                    SettingsSectionType.STORAGE -> StorageSection(
                        state = state,
                        viewModel = viewModel,
                        onClearCache = { confirmClearCache = true }
                    )

                    SettingsSectionType.PERMISSIONS ->
                        PermissionsSection(viewModel.permissionChecker)

                    SettingsSectionType.SECURITY -> SecuritySection(state, viewModel)

                    SettingsSectionType.APPEARANCE -> RedesignedAppearanceSection(
                        state = state,
                        viewModel = viewModel
                    )
                    SettingsSectionType.PLAYBACK -> PlaybackSection(state, viewModel)
                    SettingsSectionType.NOTIFICATIONS -> NotificationsSection(state, viewModel)
                    SettingsSectionType.ADVANCED -> AdvancedSection(
                        state = state,
                        viewModel = viewModel,
                        onOpenProxy = onOpenProxy
                    )
                    SettingsSectionType.ABOUT -> CloudAboutSection()
                }
                Spacer(Modifier.height(24.dp + padding.calculateBottomPadding()))
            }
            VerticalScrollbar(scrollState, PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding()))
        }
    }

    if (confirmLogout) {
        ConfirmDialog(
            title = stringResource(Res.string.settings_log_telegram),
            message = stringResource(Res.string.settings_files_stay_telegram_channel),
            confirmLabel = stringResource(Res.string.settings_log),
            destructive = true,
            onConfirm = {
                confirmLogout = false
                viewModel.logout(onLoggedOut)
            },
            onDismiss = { confirmLogout = false }
        )
    }
    if (confirmClearCache) {
        ConfirmDialog(
            title = stringResource(Res.string.settings_clear_cache_title),
            message = stringResource(Res.string.settings_cached_previews_thumbnails_temporary),
            confirmLabel = stringResource(Res.string.settings_clear_cache_action),
            onConfirm = {
                confirmClearCache = false
                viewModel.clearCache()
            },
            onDismiss = { confirmClearCache = false }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AccountSection(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
    onPickChannel: () -> Unit,
    onLogout: () -> Unit
) {
    val indexedSoFar by viewModel.indexedSoFar.collectAsStateWithLifecycle()
    val displayName = state.user?.let {
        listOf(it.firstName, it.lastName).filter(String::isNotBlank).joinToString(" ")
    } ?: stringResource(Res.string.settings_telegram_account)
    val handle = state.user?.username?.let { "@$it" } ?: displayName
    val status = buildString {
        state.user?.phoneNumber?.let { append("+$it · ") }
        append(
            when (state.connection) {
                TelegramConnectionState.READY -> stringResource(Res.string.settings_state_connected)
                TelegramConnectionState.UPDATING -> stringResource(Res.string.settings_state_syncing)
                TelegramConnectionState.CONNECTING -> stringResource(Res.string.settings_state_connecting)
                TelegramConnectionState.WAITING_FOR_NETWORK ->
                    stringResource(Res.string.settings_state_waiting_network)
            }
        )
    }

    // Upstream shows the Telegram profile photo here; this client does not expose it yet, so the
    // header uses a monogram avatar in the app's own style.
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp, bottom = 8.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(88.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer)
        ) {
            Text(
                text = handle.removePrefix("@").take(1).uppercase(),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = handle,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = status,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (state.user?.isPremium == true) {
            Text(
                text = "Premium · 4 GB uploads",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.height(16.dp))
    }

    SettingsGroup {
        add {
            SettingsClickRow(
                icon = Icons.Filled.Refresh,
                title = stringResource(Res.string.settings_rebuild_index_telegram),
                subtitle = when {
                    state.syncing && indexedSoFar > 0 -> pluralStringResource(
                        Res.plurals.rebuild_indexed_files,
                        indexedSoFar,
                        indexedSoFar
                    )
                    state.syncing -> stringResource(Res.string.settings_reading_channel)
                    else -> stringResource(Res.string.settings_restores_file_list)
                },
                onClick = { if (!state.syncing) viewModel.resync() },
                trailing = if (state.syncing) {
                    { LiquidGlassProgressBar(modifier = Modifier.width(32.dp), height = 3.dp) }
                } else null
            )
        }
        add {
            SettingsClickRow(
                icon = Icons.Filled.Storage,
                title = stringResource(Res.string.common_storage_channels),
                subtitle = stringResource(Res.string.settings_switch_drives_create_another),
                onClick = onPickChannel
            )
        }
        add {
            SettingsClickRow(
                icon = Icons.AutoMirrored.Filled.Logout,
                title = stringResource(Res.string.settings_log),
                subtitle = stringResource(Res.string.settings_removes_session_stored_api),
                titleColor = MaterialTheme.colorScheme.error,
                onClick = onLogout
            )
        }
    }
}

@Composable
private fun BackupSection(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
    onOpenExclusions: () -> Unit
) {
    val prefs = state.preferences
    val capabilities = LocalPlatformCapabilities.current
    var folderToRemove by remember { mutableStateOf<String?>(null) }
    val folderUnreadableMessage = UiText.Resource(Res.string.settings_folder_unreadable)
    val folderPicker = LocalFolderPicker.current
    val onPickBackupFolder = {
        folderPicker.pick { result ->
            when (result) {
                is PickResult.Canceled -> Unit
                is PickResult.Unreadable -> viewModel.notify(folderUnreadableMessage)
                is PickResult.Picked -> viewModel.addBackupFolder(result.path)
            }
        }
    }
    var showIntervalDialog by remember { mutableStateOf(false) }
    var showSizeLimitDialog by remember { mutableStateOf(false) }
    var confirmDeleteAllBackups by remember { mutableStateOf(false) }

    if (confirmDeleteAllBackups) {
        ConfirmDialog(
            title = stringResource(Res.string.settings_delete_all_backups_title),
            message = stringResource(Res.string.settings_delete_all_backups_confirm),
            confirmLabel = stringResource(Res.string.settings_delete_all_backups_action),
            destructive = true,
            onConfirm = {
                confirmDeleteAllBackups = false
                viewModel.deleteAllBackedUpItems()
            },
            onDismiss = { confirmDeleteAllBackups = false }
        )
    }

    if (showIntervalDialog) {
        ChoiceDialog(
            title = stringResource(Res.string.settings_backup_interval),
            options = intervalOptions.map { it to intervalLabel(it) },
            selected = prefs.backupIntervalHours,
            onSelect = { hours ->
                showIntervalDialog = false
                viewModel.update { it.copy(backupIntervalHours = hours) }
            },
            onDismiss = { showIntervalDialog = false }
        )
    }
    if (showSizeLimitDialog) {
        ChoiceDialog(
            title = stringResource(Res.string.settings_skip_files_larger_than),
            options = sizeLimitOptions.map { it to sizeLimitLabel(it) },
            selected = prefs.backupMaxFileSizeMb,
            onSelect = { limit ->
                showSizeLimitDialog = false
                viewModel.update { it.copy(backupMaxFileSizeMb = limit) }
            },
            onDismiss = { showSizeLimitDialog = false }
        )
    }

    folderToRemove?.let { folder ->
        ConfirmDialog(
            title = stringResource(Res.string.settings_remove_backup_folder),
            message = stringResource(Res.string.backup_folder_remove_message, folder),
            confirmLabel = stringResource(Res.string.settings_remove),
            destructive = true,
            onConfirm = {
                folderToRemove = null
                viewModel.removeBackupFolder(folder)
            },
            onDismiss = { folderToRemove = null }
        )
    }

    SettingsGroup(stringResource(Res.string.settings_group_schedule)) {
        add {
            SettingsSwitchRow(
                 icon = Icons.Outlined.Backup,
                title = stringResource(Res.string.settings_automatic_backup),
                checked = prefs.autoBackupEnabled,
                onChange = { value ->
                    viewModel.update { it.copy(autoBackupEnabled = value) }
                }
            )
        }
        add(visible = prefs.autoBackupEnabled) {
            SettingsSwitchRow(
                 icon = Icons.Outlined.FlashOn,
                title = stringResource(
                    if (capabilities.supportsBackupConditions) {
                        Res.string.settings_back_new_media_instantly
                    } else {
                        Res.string.settings_back_new_files_instantly
                    }
                ),
                subtitle = stringResource(
                    if (capabilities.supportsBackupConditions) {
                        Res.string.settings_uploads_photos_videos_soon
                    } else {
                        Res.string.settings_uploads_new_files_soon
                    }
                ),
                checked = prefs.instantBackupEnabled,
                onChange = { value ->
                    viewModel.update { it.copy(instantBackupEnabled = value) }
                }
            )
        }
        add(visible = prefs.autoBackupEnabled && capabilities.supportsStartWithComputer) {
            SettingsSwitchRow(
                 icon = Icons.Outlined.Computer,
                title = stringResource(Res.string.settings_start_with_computer),
                subtitle = stringResource(Res.string.settings_start_with_computer_summary),
                checked = prefs.startWithComputer,
                onChange = { value ->
                    viewModel.update { it.copy(startWithComputer = value) }
                }
            )
        }
        add(visible = prefs.autoBackupEnabled) {
            SettingsClickRow(
                 icon = Icons.Outlined.Schedule,
                title = stringResource(Res.string.settings_backup_interval),
                subtitle = if (prefs.instantBackupEnabled && prefs.autoBackupEnabled) {
                    stringResource(
                        Res.string.backup_interval_with_sweep,
                        intervalLabel(prefs.backupIntervalHours)
                    )
                } else {
                    intervalLabel(prefs.backupIntervalHours)
                },
                onClick = { showIntervalDialog = true }
            )
        }
    }
    SettingsGroup(stringResource(Res.string.settings_group_rules)) {
        add(visible = capabilities.supportsBackupConditions) {
            SettingsSwitchRow(
                 icon = Icons.Outlined.Wifi,
                title = stringResource(Res.string.settings_wi_fi_only),
                subtitle = stringResource(Res.string.settings_wi_fi_only_summary),
                checked = prefs.backupWifiOnly,
                onChange = { value -> viewModel.update { it.copy(backupWifiOnly = value) } }
            )
        }
        add(visible = capabilities.supportsBackupConditions) {
            SettingsSwitchRow(
                 icon = Icons.Outlined.BatteryChargingFull,
                title = stringResource(Res.string.settings_only_charging),
                checked = prefs.backupChargingOnly,
                onChange = { value ->
                    viewModel.update { it.copy(backupChargingOnly = value) }
                }
            )
        }
        add {
            SettingsClickRow(
                 icon = Icons.Outlined.FilterAlt,
                title = stringResource(Res.string.settings_skip_files_larger_than),
                subtitle = sizeLimitLabel(prefs.backupMaxFileSizeMb),
                onClick = { showSizeLimitDialog = true }
            )
        }
        add {
            SettingsClickRow(
                 icon = Icons.Outlined.Block,
                title = stringResource(Res.string.settings_exclusions),
                subtitle = stringResource(Res.string.settings_files_folders_skipped_backup),
                onClick = onOpenExclusions
            )
        }
    }
    SettingsSectionTitle(stringResource(Res.string.settings_backup_folders_title))

    val backupFolders by viewModel.backupFolders.collectAsStateWithLifecycle()
    val pausedFolders by viewModel.pausedBackupFolders.collectAsStateWithLifecycle()

    if (prefs.autoBackupEnabled && !prefs.allDeviceBackup && (backupFolders - pausedFolders).isEmpty()) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.errorContainer,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
        ) {
            Text(
                text = stringResource(Res.string.settings_no_folders_selected),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(16.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
    }

    val standardFolders = LocalStandardFolders.current
    val standardPaths = standardFolders.map { it.path }.toSet()
    val customFolders = backupFolders.filterNot { it in standardPaths }
    SettingsGroup {
        add {
            SettingsSwitchRow(
                icon = Icons.Outlined.Backup,
                title = stringResource(Res.string.settings_all_device_backup),
                subtitle = stringResource(Res.string.settings_all_device_backup_summary),
                checked = prefs.allDeviceBackup,
                onChange = { value ->
                    viewModel.update {
                        it.copy(
                            allDeviceBackup = value,
                            autoBackupEnabled = if (value) true else it.autoBackupEnabled
                        )
                    }
                }
            )
        }
        add {
            SettingsSwitchRow(
                icon = Icons.Outlined.HideImage,
                title = stringResource(Res.string.settings_gallery_normal_only),
                subtitle = stringResource(Res.string.settings_gallery_normal_only_summary),
                checked = prefs.galleryNormalFoldersOnly,
                onChange = { value ->
                    viewModel.update { it.copy(galleryNormalFoldersOnly = value) }
                }
            )
        }
        standardFolders.forEach { folder ->
            add {
                SettingsSwitchRow(
                     icon = Icons.Outlined.Folder,
                    title = stringResource(folder.label),
                    subtitle = folder.path,
                    checked = folder.path in backupFolders,
                    onChange = { checked ->
                        if (checked) {
                            viewModel.addBackupFolder(folder.path)
                        } else {
                            viewModel.removeBackupFolder(folder.path)
                        }
                    }
                )
            }
        }
        customFolders.forEach { folder ->
            add {
                SettingsClickRow(
                     icon = Icons.Outlined.FolderOpen,
                    title = folder.trimEnd('/', '\\')
                        .substringAfterLast('/')
                        .substringAfterLast('\\'),
                    subtitle = stringResource(Res.string.backup_folder_subtitle, folder),
                    onClick = { folderToRemove = folder },
                    trailing = {
                        DividedSwitch(
                            checked = folder !in pausedFolders,
                            onCheckedChange = { on ->
                                viewModel.setBackupFolderPaused(folder, paused = !on)
                            }
                        )
                    }
                )
            }
        }
        add {
            SettingsClickRow(
                 icon = Icons.Outlined.CreateNewFolder,
                title = stringResource(Res.string.settings_add_another_folder),
                subtitle = stringResource(Res.string.settings_choose_folder_device),
                onClick = { onPickBackupFolder() }
            )
        }
        add {
            SettingsClickRow(
                icon = Icons.Outlined.DeleteForever,
                title = stringResource(Res.string.settings_delete_all_backups_title),
                subtitle = stringResource(Res.string.settings_delete_all_backups_summary),
                titleColor = MaterialTheme.colorScheme.error,
                onClick = { confirmDeleteAllBackups = true }
            )
        }
    }
}

@Composable
private fun StorageSection(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
    onClearCache: () -> Unit
) {
    val prefs = state.preferences
    val reclaimable by viewModel.reclaimableBytes.collectAsStateWithLifecycle()
    var showTrashDialog by remember { mutableStateOf(false) }
    var confirmFreeUpSpace by remember { mutableStateOf(false) }
    var confirmClearThumbnails by remember { mutableStateOf(false) }

    if (confirmClearThumbnails) {
        ConfirmDialog(
            title = stringResource(Res.string.settings_clear_thumbnails_title),
            message = stringResource(Res.string.settings_gallery_previews_regenerated_browse),
            confirmLabel = stringResource(Res.string.common_clear),
            onConfirm = {
                confirmClearThumbnails = false
                viewModel.clearThumbnails()
            },
            onDismiss = { confirmClearThumbnails = false }
        )
    }

    if (confirmFreeUpSpace) {
        ConfirmDialog(
            title = stringResource(
                Res.string.settings_free_up_space_title,
                Formatters.bytes(reclaimable)
            ),
            message = stringResource(Res.string.settings_local_copies_files_already),
            confirmLabel = stringResource(Res.string.common_free_space),
            destructive = true,
            onConfirm = {
                confirmFreeUpSpace = false
                viewModel.freeUpSpace()
            },
            onDismiss = { confirmFreeUpSpace = false }
        )
    }

    if (showTrashDialog) {
        ChoiceDialog(
            title = stringResource(Res.string.settings_auto_clear_trash),
            options = trashDayOptions.map { it to trashDaysLabel(it) },
            selected = prefs.trashAutoClearDays,
            onSelect = { days ->
                showTrashDialog = false
                viewModel.update { it.copy(trashAutoClearDays = days) }
            },
            onDismiss = { showTrashDialog = false }
        )
    }

    val downloadLocationConfigurable = LocalDownloadLocationConfigurable.current
    val downloadFolderPicker = LocalFolderPicker.current
    SettingsGroup(stringResource(Res.string.settings_group_files)) {
        add(visible = downloadLocationConfigurable) {
            SettingsClickRow(
                 icon = Icons.Outlined.Download,
                title = stringResource(Res.string.settings_download_location),
                subtitle = prefs.downloadDirectory
                    ?: stringResource(Res.string.settings_download_location_default),
                onClick = {
                    downloadFolderPicker.pick { result ->
                        if (result is PickResult.Picked) {
                            viewModel.update { it.copy(downloadDirectory = result.path) }
                        }
                    }
                }
            )
        }
        add(visible = downloadLocationConfigurable && prefs.downloadDirectory != null) {
            SettingsClickRow(
                 icon = Icons.Outlined.RestartAlt,
                title = stringResource(Res.string.settings_download_location_reset),
                subtitle = stringResource(Res.string.settings_download_location_default),
                onClick = { viewModel.update { it.copy(downloadDirectory = null) } }
            )
        }
        add {
            SettingsSwitchRow(
                 icon = Icons.Outlined.AccountTree,
                title = stringResource(Res.string.settings_keep_folder_structure),
                subtitle = stringResource(Res.string.settings_keep_folder_structure_summary),
                checked = prefs.keepFolderStructure,
                onChange = { value ->
                    viewModel.update { it.copy(keepFolderStructure = value) }
                }
            )
        }
        add {
            SettingsSwitchRow(
                 icon = Icons.Outlined.DeleteSweep,
                title = stringResource(Res.string.settings_delete_after_upload),
                subtitle = stringResource(Res.string.settings_delete_after_upload_summary),
                checked = prefs.deleteAfterUpload,
                onChange = { value ->
                    viewModel.update { it.copy(deleteAfterUpload = value) }
                }
            )
        }
    }
    SettingsGroup(stringResource(Res.string.settings_group_space)) {
        add {
            SettingsClickRow(
                 icon = Icons.Outlined.PieChart,
                title = stringResource(Res.string.common_free_space),
                subtitle = if (reclaimable > 0) {
                    stringResource(
                        Res.string.settings_free_up_subtitle,
                        Formatters.bytes(reclaimable)
                    )
                } else {
                    stringResource(Res.string.settings_free_up_none)
                },
                onClick = {
                    if (reclaimable > 0) {
                        confirmFreeUpSpace = true
                    } else {
                        viewModel.reportNothingToFree()
                    }
                }
            )
        }
        add {
            SettingsClickRow(
                 icon = Icons.Outlined.CleaningServices,
                title = stringResource(Res.string.settings_clear_cache_action),
                subtitle = stringResource(
                    Res.string.settings_cache_current_size,
                    Formatters.bytes(state.cacheStats.totalBytes)
                ),
                onClick = onClearCache
            )
        }
        add {
            SettingsClickRow(
                 icon = Icons.Outlined.HideImage,
                title = stringResource(Res.string.settings_clear_thumbnails_action),
                subtitle = Formatters.bytes(state.cacheStats.thumbnailBytes),
                onClick = { confirmClearThumbnails = true }
            )
        }
        add {
            SettingsSliderRow(
                 icon = Icons.Outlined.DataUsage,
                title = stringResource(Res.string.settings_cache_limit),
                value = prefs.maxCacheSizeMb / 256,
                range = 1..16,
                onChange = { value ->
                    viewModel.update { it.copy(maxCacheSizeMb = value * 256) }
                },
                valueLabel = { Formatters.bytes(it * 256L * 1024 * 1024) }
            )
        }
        add {
            SettingsClickRow(
                 icon = Icons.Outlined.DeleteForever,
                title = stringResource(Res.string.settings_auto_clear_trash),
                subtitle = trashDaysLabel(prefs.trashAutoClearDays),
                onClick = { showTrashDialog = true }
            )
        }
    }
}

@Composable
private fun PlaybackSection(state: SettingsUiState, viewModel: SettingsViewModel) {
    val prefs = state.preferences
    SettingsGroup {
        add {
            SettingsSwitchRow(
                 icon = Icons.Outlined.CloudDownload,
                title = stringResource(Res.string.settings_stream_downloading),
                subtitle = stringResource(Res.string.settings_play_videos_load_instead),
                checked = prefs.streamBeforeDownload,
                onChange = { value ->
                    viewModel.update { it.copy(streamBeforeDownload = value) }
                }
            )
        }
        add {
            SettingsSwitchRow(
                 icon = Icons.Outlined.PlayCircle,
                title = stringResource(Res.string.settings_background_playback),
                checked = prefs.backgroundPlayback,
                onChange = { value ->
                    viewModel.update { it.copy(backgroundPlayback = value) }
                }
            )
        }
        add {
            SettingsSwitchRow(
                 icon = Icons.Outlined.Restore,
                title = stringResource(Res.string.settings_resume_playback),
                subtitle = stringResource(Res.string.settings_resume_playback_summary),
                checked = prefs.resumePlayback,
                onChange = { value ->
                    viewModel.update { it.copy(resumePlayback = value) }
                }
            )
        }
    }
}

@Composable
private fun SecuritySection(state: SettingsUiState, viewModel: SettingsViewModel) {
    val prefs = state.preferences
    val capabilities = LocalPlatformCapabilities.current
    val deviceOwnerGate = LocalDeviceOwnerGate.current
    var showLockTimeout by remember { mutableStateOf(false) }
    val lockTimeoutOptions = listOf(0, 1, 5, 10, 15, 30)

    if (showLockTimeout) {
        GlassAlertDialog(
            onDismissRequest = { showLockTimeout = false },
            title = { Text(stringResource(Res.string.settings_auto_lock)) },
            text = {
                Column {
                    lockTimeoutOptions.forEach { minutes ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showLockTimeout = false
                                    viewModel.update { it.copy(autoLockTimeoutMinutes = minutes) }
                                }
                                .padding(vertical = 10.dp)
                        ) {
                            RadioButton(
                                selected = prefs.autoLockTimeoutMinutes == minutes,
                                onClick = null
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                if (minutes == 0) {
                                    "Immediately"
                                } else {
                                    "$minutes min"
                                }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLockTimeout = false }) { Text("Close") }
            }
        )
    }

    val lockPromptSubtitle = stringResource(Res.string.settings_confirm_removing_lock)

    SettingsGroup(stringResource(Res.string.settings_group_privacy)) {
        if (capabilities.supportsAppLock) add {
            SettingsSwitchRow(
                 icon = Icons.Outlined.Lock,
                title = stringResource(Res.string.settings_app_lock),
                subtitle = stringResource(Res.string.settings_require_fingerprint_screen_lock),
                checked = prefs.appLockEnabled,
                onChange = { value ->
                    if (value) {
                        viewModel.update { it.copy(appLockEnabled = true) }
                    } else {
                        deviceOwnerGate.require(
                            title = "Turn off App lock",
                            subtitle = lockPromptSubtitle,
                            onDenied = {}
                        ) {
                            viewModel.update { it.copy(appLockEnabled = false) }
                        }
                    }
                }
            )
        }
        if (capabilities.supportsAppLock && prefs.appLockEnabled) add {
            SettingsClickRow(
                 icon = Icons.Outlined.Timer,
                title = stringResource(Res.string.settings_auto_lock),
                subtitle = if (prefs.autoLockTimeoutMinutes == 0) {
                    "Immediately"
                } else {
                    "${prefs.autoLockTimeoutMinutes} min"
                },
                onClick = { showLockTimeout = true }
            )
        }
        if (capabilities.supportsScreenCaptureBlocking) add {
            SettingsSwitchRow(
                 icon = Icons.Outlined.VisibilityOff,
                title = stringResource(Res.string.settings_block_screenshots),
                subtitle = if (prefs.appLockEnabled) {
                    stringResource(Res.string.settings_block_screenshots_app_lock)
                } else {
                    stringResource(Res.string.settings_hides_app_screenshots_screen)
                },
                checked = prefs.blockScreenCapture || prefs.appLockEnabled,
                onChange = { value ->
                    viewModel.update { it.copy(blockScreenCapture = value) }
                }
            )
        }
    }
}

@Composable
private fun NotificationsSection(state: SettingsUiState, viewModel: SettingsViewModel) {
    val prefs = state.preferences
    SettingsGroup {
        add {
            SettingsSwitchRow(
                 icon = Icons.Outlined.CheckCircle,
                title = stringResource(Res.string.settings_backup_results),
                checked = prefs.backupNotifications,
                onChange = { value ->
                    viewModel.update { it.copy(backupNotifications = value) }
                }
            )
        }
        add {
            SettingsSwitchRow(
                 icon = Icons.Outlined.ErrorOutline,
                title = stringResource(Res.string.settings_failures),
                checked = prefs.failureNotifications,
                onChange = { value ->
                    viewModel.update { it.copy(failureNotifications = value) }
                }
            )
        }
    }
}

@Composable
private fun AdvancedSection(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
    onOpenProxy: () -> Unit
) {
    val prefs = state.preferences
    SettingsGroup(stringResource(Res.string.settings_group_network)) {
        add {
            SettingsClickRow(
                 icon = Icons.Outlined.VpnLock,
                title = stringResource(Res.string.settings_proxy),
                subtitle = stringResource(Res.string.settings_proxy_subtitle),
                onClick = onOpenProxy
            )
        }
        add {
            SettingsSwitchRow(
                 icon = Icons.Outlined.Wifi,
                title = stringResource(Res.string.settings_transfers_wi_fi_only),
                subtitle = stringResource(Res.string.settings_transfers_wi_fi_only_summary),
                checked = !prefs.allowMeteredTransfers,
                onChange = { value ->
                    viewModel.update { it.copy(allowMeteredTransfers = !value) }
                }
            )
        }
    }
    SettingsGroup(stringResource(Res.string.settings_group_transfers)) {
        add {
            SettingsSliderRow(
                 icon = Icons.Outlined.Speed,
                title = stringResource(Res.string.settings_parallel_transfers),
                value = prefs.transferConcurrency,
                range = 1..6,
                onChange = { value ->
                    viewModel.update { it.copy(transferConcurrency = value) }
                }
            )
        }
        add {
            SettingsSliderRow(
                 icon = Icons.Outlined.Replay,
                title = stringResource(Res.string.settings_retry_attempts),
                value = prefs.transferRetryCount,
                range = 0..10,
                onChange = { value ->
                    viewModel.update { it.copy(transferRetryCount = value) }
                }
            )
        }
        add {
            SettingsSwitchRow(
                icon = Icons.Outlined.Autorenew,
                title = "Keep copying until it finishes",
                subtitle = "Retries failed downloads and uploads automatically instead of giving up.",
                checked = prefs.copyRetryUntilDone,
                onChange = { value ->
                    viewModel.update { it.copy(copyRetryUntilDone = value) }
                }
            )
        }
    }
    SettingsGroup(stringResource(Res.string.settings_group_debugging)) {
        add {
            SettingsSwitchRow(
                 icon = Icons.Outlined.BugReport,
                title = stringResource(Res.string.settings_debug_logging),
                checked = prefs.debugLogging,
                onChange = { value -> viewModel.update { it.copy(debugLogging = value) } }
            )
        }
        if (prefs.debugLogging) {
            add {
                SettingsClickRow(
                     icon = Icons.Outlined.Share,
                    title = stringResource(Res.string.settings_share_debug_log),
                    subtitle = stringResource(Res.string.settings_share_debug_log_subtitle),
                    onClick = viewModel::shareDebugLog
                )
            }
        }
    }
}

private val intervalOptions = listOf(1, 2, 4, 6, 12, 24, 48)

@Composable
private fun intervalLabel(hours: Int): String =
    labelFor(Res.array.backup_interval_labels, intervalOptions, hours) { "$it h" }

private val sizeLimitOptions = listOf(0, 100, 500, 1000, 2000, 4000)

@Composable
private fun sizeLimitLabel(mb: Int): String =
    labelFor(Res.array.backup_size_limit_labels, sizeLimitOptions, mb) { "$it MB" }

private val lockTimeoutOptions = listOf(0, 1, 5, 10, 15, 30)

@Composable
private fun lockTimeoutLabel(minutes: Int): String =
    labelFor(Res.array.lock_timeout_labels, lockTimeoutOptions, minutes) { "$it min" }

private val trashDayOptions = listOf(0, 1, 7, 30, 90, 365)

@Composable
private fun trashDaysLabel(days: Int): String =
    labelFor(Res.array.trash_clear_labels, trashDayOptions, days) { "$it d" }

/**
 * Labels live in arrays.xml so translations can reword them; a value outside the set shows as a
 * number.
 */
@Composable
private fun labelFor(
    arrayId: StringArrayResource,
    values: List<Int>,
    value: Int,
    fallback: (Int) -> String
): String {
    val labels = stringArrayResource(arrayId)
    val index = values.indexOf(value)
    return labels.getOrNull(index) ?: fallback(value)
}

@Composable
private fun ChannelCriteria() {
    Text(
        text = stringResource(Res.string.settings_shown_channels_private_owned),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
