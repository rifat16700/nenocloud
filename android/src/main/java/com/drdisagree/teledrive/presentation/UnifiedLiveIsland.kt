package com.drdisagree.teledrive.presentation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.drdisagree.teledrive.presentation.components.ConfirmDialog
import com.drdisagree.teledrive.presentation.components.LiquidGlassProgressBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.presentation.copy.CopyRunUi
import com.drdisagree.teledrive.presentation.copy.CopyStage
import com.drdisagree.teledrive.presentation.components.colorOsSpringPress
import com.drdisagree.teledrive.presentation.components.glass.GlassStyles
import com.drdisagree.teledrive.presentation.components.glass.LocalGlassBackdrop
import com.drdisagree.teledrive.presentation.components.glass.LocalLiquidGlass
import com.drdisagree.teledrive.presentation.components.glass.liquidGlass
import com.drdisagree.teledrive.presentation.theme.ColorOsStyle
import com.reiux.lumen.LumenDownloadStatus
import com.reiux.lumen.LumenLiveStatus
import java.util.Locale
import kotlin.math.roundToInt

data class LiveIslandChannel(
    val id: AppWorkspace,
    val label: String,
    val statusText: String,
    val subtitle: String,
    val percent: Int,
    val isPaused: Boolean,
    val accent: Color,
    val icon: ImageVector,
    val onPauseToggle: () -> Unit,
    val onCancel: () -> Unit,
    val taskNoun: String = "upload",
    val taskGerund: String = "uploading",
    val canPause: Boolean = true
)

@Composable
fun UnifiedLiveIsland(
    activeWorkspace: AppWorkspace,
    onSwitchWorkspace: (AppWorkspace) -> Unit,
    teledriveTransfers: List<TransferTask>,
    teledrivePausedTransfers: List<TransferTask>,
    lumenStatus: LumenLiveStatus?,
    lumenDownloadStatus: LumenDownloadStatus? = null,
    gphotosCopyRun: CopyRunUi? = null,
    onCancelLumenDownload: () -> Unit = {},
    onPauseTeledrive: () -> Unit,
    onResumeTeledrive: () -> Unit,
    onCancelTeledrive: () -> Unit,
    onPauseLumen: () -> Unit,
    onResumeLumen: () -> Unit,
    onCancelLumen: () -> Unit
) {
    val channels = buildList {
        val tdRunning = teledriveTransfers.filter { it.state == TransferState.RUNNING }
        val tdActiveCount = teledriveTransfers.size
        val tdPausedCount = teledrivePausedTransfers.size
        val copyRun = gphotosCopyRun?.takeIf { it.active || it.paused }
        val copyDownloading = copyRun?.items?.count {
            it.downloadStage == CopyStage.DOWNLOADING || it.downloadStage == CopyStage.PAUSED
        } ?: 0
        val copyUploading = copyRun?.items?.count {
            it.uploadStage == CopyStage.UPLOADING || it.uploadStage == CopyStage.PAUSED
        } ?: 0
        val copyDownloadSpeed = copyRun?.items?.sumOf { it.downloadSpeed } ?: 0L
        if (tdActiveCount > 0 || tdPausedCount > 0 || copyRun != null) {
            val transferPaused = tdActiveCount == 0 && tdPausedCount > 0
            val allPaused = if (copyRun != null) {
                copyRun.paused && tdActiveCount == 0
            } else {
                transferPaused
            }
            val totalBytes = teledriveTransfers.sumOf { it.sizeBytes.coerceAtLeast(0L) }
            val transferredBytes = teledriveTransfers.sumOf {
                it.transferredBytes.coerceIn(0L, it.sizeBytes.coerceAtLeast(0L))
            }
            val transferPercent = if (totalBytes > 0L) {
                ((transferredBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
            } else {
                0
            }
            val percent = copyRun?.percent ?: transferPercent
            val speedBps = tdRunning.sumOf { it.speedBytesPerSecond.coerceAtLeast(0L) } +
                    copyDownloadSpeed
            val incomingCount = (teledriveTransfers + teledrivePausedTransfers)
                .count { it.type.isIncoming }
            val outgoingCount = tdActiveCount + tdPausedCount - incomingCount
            val downloadingCount = incomingCount + copyDownloading
            val uploadingCount = outgoingCount + copyUploading
            val fileCount = maxOf(tdActiveCount + tdPausedCount, copyRun?.total ?: 0)
            val downloadLeg = downloadingCount > 0
            val uploadLeg = uploadingCount > 0
            val status = when {
                allPaused && downloadLeg && !uploadLeg -> "Download paused"
                allPaused && uploadLeg && !downloadLeg -> "Upload paused"
                allPaused -> "Paused"
                downloadLeg && uploadLeg -> "Downloading + uploading"
                downloadLeg -> "Downloading"
                uploadLeg -> "Uploading"
                else -> "Transferring"
            }
            val taskNoun = if (copyRun != null) {
                "copy"
            } else if (incomingCount > 0 && outgoingCount == 0) {
                "download"
            } else if (outgoingCount > 0 && incomingCount == 0) {
                "upload"
            } else {
                "transfer"
            }
            val detail = buildString {
                val legs = buildList {
                    if (downloadingCount > 0) add("$downloadingCount downloading")
                    if (uploadingCount > 0) add("$uploadingCount uploading")
                }
                if (legs.isEmpty()) append(fileLabel(fileCount)) else append(legs.joinToString(" • "))
                if (!allPaused && speedBps > 0L) {
                    append(" • ")
                    append(formatSpeed(speedBps))
                }
            }
            add(
                LiveIslandChannel(
                    id = AppWorkspace.TELEDRIVE,
                    label = "TeleDrive",
                    statusText = status,
                    subtitle = detail,
                    percent = percent,
                    isPaused = allPaused,
                    accent = MaterialTheme.colorScheme.primary,
                    icon = if (downloadLeg && !uploadLeg) Icons.Rounded.Download else Icons.Rounded.CloudUpload,
                    onPauseToggle = if (allPaused) onResumeTeledrive else onPauseTeledrive,
                    onCancel = onCancelTeledrive,
                    taskNoun = taskNoun,
                    taskGerund = when {
                        copyRun != null -> "copying"
                        taskNoun == "download" -> "downloading"
                        taskNoun == "upload" -> "uploading"
                        else -> "transferring"
                    }
                )
            )
        }
        if (lumenStatus != null && (lumenStatus.isActive || lumenStatus.isPaused)) {
            val fileCount = lumenStatus.totalCount.coerceAtLeast(0)
            val detail = buildString {
                append(fileLabel(fileCount))
                lumenStatus.uploadSpeed?.takeIf { it.isNotBlank() }?.let {
                    append(" • ")
                    append(it)
                }
            }
            add(
                LiveIslandChannel(
                    id = AppWorkspace.LUMEN,
                    label = "G-photos",
                    statusText = if (lumenStatus.isPaused) "Paused" else "Uploading",
                    subtitle = detail,
                    percent = lumenStatus.progressPercent,
                    isPaused = lumenStatus.isPaused,
                    accent = MaterialTheme.colorScheme.tertiary,
                    icon = Icons.Rounded.PhotoLibrary,
                    onPauseToggle = if (lumenStatus.isPaused) onResumeLumen else onPauseLumen,
                    onCancel = onCancelLumen
                )
            )
        }
        if (lumenDownloadStatus != null) {
            val detail = buildString {
                append(fileLabel(lumenDownloadStatus.totalCount.coerceAtLeast(0)))
                if (lumenDownloadStatus.speedBytesPerSecond > 0L) {
                    append(" • ")
                    append(formatSpeed(lumenDownloadStatus.speedBytesPerSecond))
                }
            }
            add(
                LiveIslandChannel(
                    id = AppWorkspace.LUMEN,
                    label = "G-photos",
                    statusText = "Downloading",
                    subtitle = detail,
                    percent = lumenDownloadStatus.progressPercent,
                    isPaused = false,
                    accent = MaterialTheme.colorScheme.tertiary,
                    icon = Icons.Rounded.Download,
                    onPauseToggle = {},
                    onCancel = onCancelLumenDownload,
                    taskNoun = "download",
                    taskGerund = "downloading",
                    canPause = false
                )
            )
        }
    }

    var cachedChannels by remember { mutableStateOf<List<LiveIslandChannel>>(emptyList()) }
    if (channels.isNotEmpty()) {
        cachedChannels = channels
    }

    AnimatedVisibility(
        visible = channels.isNotEmpty(),
        enter = expandVertically(spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)) + fadeIn(),
        exit = shrinkVertically(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium)) + fadeOut()
    ) {
        val visibleChannels = if (channels.isNotEmpty()) channels else cachedChannels
        if (visibleChannels.isEmpty()) return@AnimatedVisibility
        var expanded by remember { mutableStateOf(false) }
        var pendingCancel by remember { mutableStateOf<LiveIslandChannel?>(null) }
        var islandBounds by remember { mutableStateOf(IntRect(0, 0, 0, 0)) }
        val haptic = LocalHapticFeedback.current
        // Paused channels render a static dim icon, so the breathing animation is only created
        // while something is actually running. Otherwise the island would request frames forever.
        val dotAlpha: State<Float>? = if (visibleChannels.all { it.isPaused }) {
            null
        } else {
            val pulse = rememberInfiniteTransition(label = "islandPulse")
            pulse.animateFloat(
                initialValue = 0.45f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(750), RepeatMode.Reverse),
                label = "islandDotAlpha"
            )
        }
        val overallPercent = visibleChannels
            .map { it.percent.coerceIn(0, 100) }
            .average()
            .roundToInt()
        val activeAccent = visibleChannels
            .firstOrNull { it.id == activeWorkspace }?.accent
            ?: visibleChannels.first().accent

        val t = ColorOsStyle.glassIntensity()
        val backdrop = LocalGlassBackdrop.current
        val useRealGlass = backdrop != null && LocalLiquidGlass.current && t > 0f
        val islandColor = if (t > 0f) {
            if (ColorOsStyle.isDark()) {
                Color(0xFF0B0E16).copy(alpha = (0.90f - 0.70f * t).coerceIn(0.16f, 0.90f))
            } else {
                Color.White.copy(alpha = (0.92f - 0.66f * t).coerceIn(0.22f, 0.92f))
            }
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        }
        val islandShape = RoundedCornerShape(22.dp)

        // Anchor the details popup just below the pill: first tap expands, second tap on the
        // pill (or any tap outside the popup) minimises it again.
        val density = LocalDensity.current
        val popupGapPx = with(density) { 8.dp.toPx() }
        val popupPositionProvider = remember(islandBounds, popupGapPx) {
            object : PopupPositionProvider {
                override fun calculatePosition(
                    anchorBounds: IntRect,
                    windowSize: IntSize,
                    layoutDirection: LayoutDirection,
                    popupContentSize: IntSize
                ): IntOffset {
                    val x = ((windowSize.width - popupContentSize.width) / 2f)
                        .roundToInt()
                        .coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))
                    val y = (islandBounds.bottom + popupGapPx).roundToInt()
                        .coerceIn(0, maxOf(0, windowSize.height - popupContentSize.height))
                    return IntOffset(x, y)
                }
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(spring(dampingRatio = 0.72f, stiffness = 420f))
                .colorOsSpringPress(0.975f, pullStrength = 0.9f)
                .clip(islandShape)
                .onGloballyPositioned { coordinates ->
                    val bounds = coordinates.boundsInWindow()
                    islandBounds = IntRect(
                        bounds.left.roundToInt(),
                        bounds.top.roundToInt(),
                        bounds.right.roundToInt(),
                        bounds.bottom.roundToInt()
                    )
                }
                .let { m ->
                    if (useRealGlass) {
                        m.liquidGlass(backdrop, GlassStyles.bar(22.dp, islandColor))
                    } else {
                        m
                    }
                },
            shape = islandShape,
            color = if (useRealGlass) Color.Transparent else islandColor,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = ColorOsStyle.glassBorder(emphasized = true),
            shadowElevation = if (t > 0f) 8.dp else 3.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Compact, clean pill. Tap to expand; tap outside the popup to minimise.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            expanded = !expanded
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(activeAccent.copy(alpha = (dotAlpha?.value ?: 0.55f) * 0.9f))
                    )
                    Spacer(Modifier.width(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        visibleChannels.take(2).forEach { channel ->
                            Icon(
                                imageVector = channel.icon,
                                contentDescription = null,
                                tint = channel.accent.copy(alpha = if (channel.isPaused) 0.55f else 0.95f),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = compactStatusText(visibleChannels),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "$overallPercent%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = activeAccent
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = if (expanded) "Collapse" else "Expand",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 2.dp).size(18.dp)
                    )
                }

                // Thin overall progress line keeps the pill informative but clean.
                LiquidGlassProgressBar(
                    progress = { (overallPercent / 100f).coerceIn(0f, 1f) },
                    color = activeAccent,
                    height = 2.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 8.dp)
                )
            }
        }

        // Expanded details as a Popup: tapping outside dismisses it (minimises the window).
        if (expanded) {
            Popup(
                popupPositionProvider = popupPositionProvider,
                onDismissRequest = { expanded = false },
                properties = PopupProperties(focusable = true, dismissOnClickOutside = true)
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = islandColor,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = ColorOsStyle.glassBorder(emphasized = true),
                    shadowElevation = 12.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .animateContentSize(spring(dampingRatio = 0.72f, stiffness = 420f))
                ) {
                    Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(role = Role.Button) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        expanded = false
                                    }
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Transfer details",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "$overallPercent%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowUp,
                                    contentDescription = "Minimise",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 4.dp).size(18.dp)
                                )
                            }
                            visibleChannels.forEach { channel ->
                                ExpandedChannelCard(
                                    channel = channel,
                                    haptic = haptic,
                                    pulseAlpha = dotAlpha?.value,
                                    onOpenWorkspace = {
                                        expanded = false
                                        onSwitchWorkspace(channel.id)
                                    },
                                    onCancelRequest = { pendingCancel = channel }
                                )
                            }
                        }
                    }
                }
            }

        val cancelTarget = pendingCancel
        if (cancelTarget != null) {
            ConfirmDialog(
                title = "Cancel ${cancelTarget.taskNoun}?",
                message = "Stop ${cancelTarget.taskGerund} ${cancelTarget.label} files?",
                confirmLabel = "Cancel ${cancelTarget.taskNoun}",
                destructive = true,
                onConfirm = {
                    pendingCancel = null
                    cancelTarget.onCancel()
                },
                onDismiss = { pendingCancel = null }
            )
        }
    }
}

private fun compactStatusText(channels: List<LiveIslandChannel>): String {
    if (channels.isEmpty()) return "Uploading"
    if (channels.size == 1) {
        val c = channels.first()
        return buildString {
            append(c.statusText)
            append(" • ")
            append(c.subtitle)
        }
    }
    val names = channels.map { it.label }.distinct().joinToString(" · ")
    val allPaused = channels.all { it.isPaused }
    val totalFiles = channels.sumOf { extractFileCount(it.subtitle) }
    return buildString {
        val status = channels.map { it.statusText }.distinct().joinToString(" · ")
        append(status)
        if (totalFiles > 0) {
            append(" • ")
            append(fileLabel(totalFiles))
        }
        append(" · ")
        append(names)
    }
}

private fun extractFileCount(subtitle: String): Int {
    val num = subtitle.substringBefore(" ").toIntOrNull() ?: return 0
    return num
}

private fun fileLabel(count: Int): String {
    val safe = count.coerceAtLeast(0)
    return if (safe == 1) "1 file" else "$safe files"
}

private fun formatSpeed(bytesPerSecond: Long): String {
    val bps = bytesPerSecond.coerceAtLeast(0L).toDouble()
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bps >= gb -> String.format(Locale.US, "%.1f GB/s", bps / gb)
        bps >= mb -> String.format(Locale.US, "%.1f MB/s", bps / mb)
        bps >= kb -> String.format(Locale.US, "%.0f KB/s", bps / kb)
        else -> "${bps.toLong()} B/s"
    }
}

@Composable
private fun ExpandedChannelCard(
    channel: LiveIslandChannel,
    haptic: HapticFeedback,
    pulseAlpha: Float?,
    onOpenWorkspace: () -> Unit,
    onCancelRequest: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = ColorOsStyle.subtleCardColor(MaterialTheme.colorScheme.surfaceContainer),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = ColorOsStyle.glassBorder(emphasized = false)
            ?: BorderStroke(0.6.dp, channel.accent.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onOpenWorkspace)
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(channel.accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = channel.icon,
                            contentDescription = null,
                            tint = channel.accent.copy(
                                alpha = if (channel.isPaused) 0.55f else (pulseAlpha ?: 1f)
                            ),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = channel.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = channel.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${channel.statusText} • ${channel.subtitle}",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (channel.canPause) {
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            channel.onPauseToggle()
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = if (channel.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onCancelRequest()
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Cancel",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }

            LiquidGlassProgressBar(
                progress = { (channel.percent / 100f).coerceIn(0f, 1f) },
                color = channel.accent,
                height = 4.dp,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
