package com.reiux.lumen.ui.screens

import android.content.Context
import android.os.Build
import android.os.Environment
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.reiux.lumen.R
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.drdisagree.teledrive.presentation.components.LiquidGlassSlider
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.drdisagree.teledrive.presentation.settings.CloudAboutDialog
import com.drdisagree.teledrive.presentation.theme.ColorOsStyle
import com.reiux.lumen.data.model.BackupSettings
import com.reiux.lumen.ui.components.DynamicLumenIcon
import com.reiux.lumen.ui.components.ExpressiveAlertDialog
import com.reiux.lumen.ui.components.ExpressiveDialogCallout
import com.reiux.lumen.ui.components.ExpressiveDialogTone
import com.reiux.lumen.ui.components.ExpressiveSwitch
import com.reiux.lumen.ui.components.ExpressiveTonalButton
import com.reiux.lumen.ui.components.GroupPosition
import com.reiux.lumen.ui.components.LocalFoldPosture
import com.reiux.lumen.ui.components.TabletopSplitLayout
import com.reiux.lumen.ui.components.animatedGroupedCardShape
import com.reiux.lumen.ui.components.groupPositionOf
import com.reiux.lumen.ui.components.groupedCardShape
import com.reiux.lumen.ui.components.rememberExpressivePressed
import com.reiux.lumen.ui.components.rememberHapticClick
import com.reiux.lumen.ui.GPhotosThumbnailQuality
import com.reiux.lumen.ui.theme.ColorPreset
import com.reiux.lumen.util.DeviceConditions
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: BackupSettings,
    onUpdateWifiOnly: (Boolean) -> Unit,
    onUpdateChargingOnly: (Boolean) -> Unit,
    onUpdateStorageSaver: (Boolean) -> Unit,
    onUpdateUseQuota: (Boolean) -> Unit,
    onUpdateUploadThreads: (Int) -> Unit,
    onUpdateColorPreset: (String) -> Unit,
    onUpdateNotifications: (Boolean) -> Unit,
    isUploading: Boolean = false,
    onUpdateAutoBackup: (Boolean) -> Unit = {},
    onUpdateDeleteAfterBackup: (Boolean) -> Unit = {},
    onUpdateAutoSyncAlbums: (Boolean) -> Unit = {},
    accountsCount: Int = 0,
    activeAccountEmail: String? = null,
    onOpenAccounts: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    var showAboutDialog by rememberSaveable { mutableStateOf(false) }

    if (showAboutDialog) {
        CloudAboutDialog(onDismiss = { showAboutDialog = false })
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val foldPosture = LocalFoldPosture.current
        val isWideLayout = maxWidth >= 640.dp
        val isTallViewport = maxHeight >= 560.dp

        if (foldPosture.isTabletop && maxHeight >= 520.dp) {
            val isWideTabletop = maxWidth >= 640.dp
            TabletopSplitLayout(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                topContent = {
                    val topScrollState = rememberScrollState()
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .widthIn(max = if (isWideTabletop) 960.dp else 680.dp)
                            .fillMaxSize()
                            .verticalScroll(topScrollState),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(top = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.settings_title),
                                style = MaterialTheme.typography.headlineMediumEmphasized,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.settings_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                },
                bottomContent = {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .widthIn(max = if (isWideTabletop) 960.dp else 680.dp)
                            .fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp)
                    ) {
                        item {
                            AccountsShortcutCard(
                                accountsCount = accountsCount,
                                activeAccountEmail = activeAccountEmail,
                                onClick = onOpenAccounts
                            )
                        }

                        item {
                            Text(
                                text = stringResource(R.string.settings_network_speed_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        item {
                            NetworkAndSpeedCard(
                                settings = settings,
                                onUpdateAutoBackup = onUpdateAutoBackup,
                                onUpdateWifiOnly = onUpdateWifiOnly,
                                onUpdateChargingOnly = onUpdateChargingOnly,
                                onUpdateUploadThreads = onUpdateUploadThreads
                            )
                        }

                        item {
                            Text(
                                text = stringResource(R.string.pref_auto_sync_albums_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        item {
                            StorageAndQualityCard(
                                settings = settings,
                                onUpdateNotifications = onUpdateNotifications,
                                onUpdateAutoSyncAlbums = onUpdateAutoSyncAlbums
                            )
                        }

                        item {
                            AboutAndUpdatesCard(onClick = { showAboutDialog = true })
                        }
                    }
                }
            )
        } else if (isWideLayout) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .wrapContentWidth(Alignment.CenterHorizontally)
                    .widthIn(max = 1080.dp)
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(if (isTallViewport) 28.dp else 16.dp)
            ) {
                // Left Pane: Theme Accent Palette & Developer Tools
                val leftScrollState = rememberScrollState()
                Column(
                    modifier = Modifier
                        .weight(if (isTallViewport) 1f else 0.48f)
                        .fillMaxHeight()
                        .verticalScroll(leftScrollState),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_title),
                            style = MaterialTheme.typography.headlineMediumEmphasized,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.settings_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }

                // Right Pane: Network & Sync Options
                val rightScrollState = rememberScrollState()
                Column(
                    modifier = Modifier
                        .weight(if (isTallViewport) 1f else 0.52f)
                        .fillMaxHeight()
                        .verticalScroll(rightScrollState),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Spacer(modifier = Modifier.height(4.dp))
                    AccountsShortcutCard(
                        accountsCount = accountsCount,
                        activeAccountEmail = activeAccountEmail,
                        onClick = onOpenAccounts
                    )
                    Text(
                        text = stringResource(R.string.settings_network_speed_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    NetworkAndSpeedCard(
                        settings = settings,
                        onUpdateAutoBackup = onUpdateAutoBackup,
                        onUpdateWifiOnly = onUpdateWifiOnly,
                        onUpdateChargingOnly = onUpdateChargingOnly,
                        onUpdateUploadThreads = onUpdateUploadThreads
                    )

                    Text(
                        text = stringResource(R.string.pref_auto_sync_albums_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    StorageAndQualityCard(
                        settings = settings,
                        onUpdateNotifications = onUpdateNotifications,
                        onUpdateAutoSyncAlbums = onUpdateAutoSyncAlbums
                    )

                    AboutAndUpdatesCard(onClick = { showAboutDialog = true })

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        } else {
            // Single Column Layout
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .wrapContentWidth(Alignment.CenterHorizontally)
                    .widthIn(max = 720.dp)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.headlineMediumEmphasized,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.settings_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Google Accounts (moved from bottom bar)
                item {
                    AccountsShortcutCard(
                        accountsCount = accountsCount,
                        activeAccountEmail = activeAccountEmail,
                        onClick = onOpenAccounts
                    )
                }

                // Network & Threads
                item {
                    Text(
                        text = stringResource(R.string.settings_network_speed_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                item {
                    NetworkAndSpeedCard(
                        settings = settings,
                        onUpdateAutoBackup = onUpdateAutoBackup,
                        onUpdateWifiOnly = onUpdateWifiOnly,
                        onUpdateChargingOnly = onUpdateChargingOnly,
                        onUpdateUploadThreads = onUpdateUploadThreads
                    )
                }

                item {
                    Text(
                        text = stringResource(R.string.pref_auto_sync_albums_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                item {
                    StorageAndQualityCard(
                        settings = settings,
                        onUpdateNotifications = onUpdateNotifications,
                        onUpdateAutoSyncAlbums = onUpdateAutoSyncAlbums
                    )
                }

                item {
                    AboutAndUpdatesCard(onClick = { showAboutDialog = true })
                }

                item {
                    Spacer(modifier = Modifier.height(104.dp))
                }
            }
        }
    }
}

@Composable
fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    position: GroupPosition = GroupPosition.Single,
    containerColor: Color = ColorOsStyle.cardContainerColor(MaterialTheme.colorScheme.surfaceContainerLow),
    border: BorderStroke? = ColorOsStyle.glassBorder()
) {
    val interactionSource = remember { MutableInteractionSource() }
    val coroutineScope = rememberCoroutineScope()
    val isGesturePressed by rememberExpressivePressed(interactionSource)
    var clickPulse by remember { mutableStateOf(false) }
    val isPressed = isGesturePressed || clickPulse
    val shape = animatedGroupedCardShape(position = position, pressed = isPressed)

    val haptic = LocalHapticFeedback.current
    val toggleWithHaptic: (Boolean) -> Unit = { next ->
        try { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) } catch (_: Exception) {}
        coroutineScope.launch {
            clickPulse = true
            delay(180L)
            clickPulse = false
        }
        onCheckedChange(next)
    }

    Surface(
        onClick = { toggleWithHaptic(!checked) },
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = border,
        interactionSource = interactionSource
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(16.dp))
            ExpressiveSwitch(
                checked = checked,
                onCheckedChange = toggleWithHaptic
            )
        }
    }
}

@Composable
fun SettingActionRow(
    title: String,
    subtitle: String,
    actionLabel: String,
    enabled: Boolean = true,
    position: GroupPosition = GroupPosition.Single,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val coroutineScope = rememberCoroutineScope()
    val isGesturePressed by rememberExpressivePressed(interactionSource)
    var clickPulse by remember { mutableStateOf(false) }
    val isPressed = isGesturePressed || clickPulse
    val shape = animatedGroupedCardShape(position = position, pressed = isPressed)

    val hapticClick = rememberHapticClick(HapticFeedbackType.TextHandleMove) {
        coroutineScope.launch {
            clickPulse = true
            delay(180L)
            clickPulse = false
        }
        onClick()
    }

    Surface(
        onClick = hapticClick,
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        shape = shape,
        color = ColorOsStyle.cardContainerColor(MaterialTheme.colorScheme.surfaceContainerLow),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = ColorOsStyle.glassBorder(),
        interactionSource = interactionSource
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(16.dp))
            ExpressiveTonalButton(
                onClick = hapticClick,
                enabled = enabled,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun StorageAndQualityCard(
    settings: BackupSettings,
    onUpdateNotifications: (Boolean) -> Unit,
    onUpdateAutoSyncAlbums: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences(GPhotosThumbnailQuality.PREFS_NAME, Context.MODE_PRIVATE)
    }
    var thumbnailQuality by remember { mutableStateOf(GPhotosThumbnailQuality.read(prefs)) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        SettingSwitchRow(
            title = stringResource(R.string.pref_auto_sync_albums_title),
            subtitle = stringResource(R.string.pref_auto_sync_albums_desc),
            checked = settings.autoSyncAlbums,
            onCheckedChange = onUpdateAutoSyncAlbums,
            position = GroupPosition.Top
        )
        SettingSwitchRow(
            title = stringResource(R.string.pref_upload_notifs_title),
            subtitle = stringResource(R.string.pref_upload_notifs_desc),
            checked = settings.notificationsEnabled,
            onCheckedChange = onUpdateNotifications,
            position = GroupPosition.Bottom
        )

        Spacer(modifier = Modifier.height(10.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = ColorOsStyle.cardContainerColor(MaterialTheme.colorScheme.surfaceContainerLow),
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = ColorOsStyle.glassBorder()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Text(
                    text = "Thumbnail quality",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Lower quality loads faster and uses less internet data.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GPhotosThumbnailQuality.entries.forEach { quality ->
                        FilterChip(
                            selected = thumbnailQuality == quality,
                            onClick = {
                                thumbnailQuality = quality
                                GPhotosThumbnailQuality.write(prefs, quality)
                            },
                            label = { Text(quality.label) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NetworkAndSpeedCard(
    settings: BackupSettings,
    onUpdateAutoBackup: (Boolean) -> Unit,
    onUpdateWifiOnly: (Boolean) -> Unit,
    onUpdateChargingOnly: (Boolean) -> Unit,
    onUpdateUploadThreads: (Int) -> Unit
) {
    val sliderHaptic = LocalHapticFeedback.current

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        // 1. Back up new photos and videos
        SettingSwitchRow(
            title = stringResource(R.string.pref_auto_backup_title),
            subtitle = stringResource(R.string.pref_auto_backup_desc),
            checked = settings.autoBackupEnabled,
            onCheckedChange = onUpdateAutoBackup,
            position = GroupPosition.Top
        )

        // 2. Wi-Fi only
        SettingSwitchRow(
            title = stringResource(R.string.pref_wifi_only_title),
            subtitle = stringResource(R.string.pref_wifi_only_desc),
            checked = settings.wifiOnly,
            onCheckedChange = onUpdateWifiOnly,
            position = GroupPosition.Middle
        )

        // 3. While charging only
        SettingSwitchRow(
            title = stringResource(R.string.pref_charging_only_title),
            subtitle = stringResource(R.string.pref_charging_only_desc),
            checked = settings.chargingOnly,
            onCheckedChange = onUpdateChargingOnly,
            position = GroupPosition.Middle
        )

        // 4. Simultaneous Uploads
        var sliderThreads by remember(settings.uploadThreads) {
            mutableFloatStateOf(settings.uploadThreads.toFloat())
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = groupedCardShape(GroupPosition.Bottom),
            color = ColorOsStyle.cardContainerColor(MaterialTheme.colorScheme.surfaceContainerLow),
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = ColorOsStyle.glassBorder()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.pref_upload_threads_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    Text(
                        text = stringResource(R.string.pref_upload_threads_count, sliderThreads.roundToInt()),
                        style = MaterialTheme.typography.labelLargeEmphasized,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    text = stringResource(R.string.pref_upload_threads_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                LiquidGlassSlider(
                    value = sliderThreads,
                    onValueChange = { next ->
                        val prevStep = sliderThreads.roundToInt()
                        val nextStep = next.roundToInt()
                        sliderThreads = next
                        if (nextStep != prevStep) {
                            try { sliderHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) } catch (_: Exception) {}
                        }
                    },
                    onValueChangeFinished = { onUpdateUploadThreads(sliderThreads.roundToInt()) },
                    valueRange = 1f..20f,
                    steps = 18
                )
            }
        }
    }
}

@Composable
private fun AboutAndUpdatesCard(onClick: () -> Unit) {
    val clickWithHaptic = rememberHapticClick(HapticFeedbackType.TextHandleMove, onClick)
    Surface(
        onClick = clickWithHaptic,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = ColorOsStyle.cardContainerColor(MaterialTheme.colorScheme.surfaceContainerLow),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = ColorOsStyle.glassBorder()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "About & Updates",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Version, GitHub repo, updater check & credits",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun AccountsShortcutCard(
    accountsCount: Int,
    activeAccountEmail: String?,
    onClick: () -> Unit
) {
    val clickWithHaptic = rememberHapticClick(HapticFeedbackType.TextHandleMove, onClick)
    Surface(
        onClick = clickWithHaptic,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = ColorOsStyle.cardContainerColor(MaterialTheme.colorScheme.surfaceContainerLow),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = ColorOsStyle.glassBorder()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.AccountCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (accountsCount > 0) "Accounts ($accountsCount)" else "Accounts",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = activeAccountEmail ?: "Add, switch or manage Google accounts",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
