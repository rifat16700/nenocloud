package com.drdisagree.teledrive.presentation.copy

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.components.ConfirmDialog
import com.drdisagree.teledrive.presentation.components.EmptyState
import com.drdisagree.teledrive.presentation.components.LiquidGlassProgressBar
import com.drdisagree.teledrive.presentation.components.glass.GlassScaffold
import com.drdisagree.teledrive.presentation.components.glass.GlassToolbarItem
import com.drdisagree.teledrive.presentation.components.glass.GlassToolbarTitle
import com.drdisagree.teledrive.presentation.components.liftedTopAppBarColors

/**
 * Full copy status window for one direction: big progress header, large controls, a summary and
 * every file of the run. Opened from the home card.
 */
@Composable
fun CopyStatusScreen(
    direction: CopyDirection,
    onBack: () -> Unit
) {
    val controller = when (direction) {
        CopyDirection.TO_TELEDRIVE -> LocalGPhotosCopy.current
        CopyDirection.TO_GPHOTOS -> LocalGPhotosUpload.current?.status
        CopyDirection.TO_DEVICE -> LocalGPhotosDownload.current
    }

    GlassScaffold(
        topBar = {
            TopAppBar(
                colors = liftedTopAppBarColors(false),
                navigationIcon = {
                    GlassToolbarItem {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back"
                            )
                        }
                    }
                },
                title = {
                    GlassToolbarTitle {
                        Text(
                            if (direction == CopyDirection.TO_DEVICE) {
                                "Download status"
                            } else {
                                "Copy status"
                            }
                        )
                    }
                }
            )
        }
    ) { padding ->
        if (controller == null) {
            EmptyState(
                icon = Icons.Rounded.CloudUpload,
                title = "No copy in progress",
                description = "Copy something from G-photos or send something to G-photos and its status shows up here.",
                modifier = Modifier.padding(padding)
            )
            return@GlassScaffold
        }
        val state by controller.state.collectAsStateWithLifecycle()
        val run = state.run
        if (run == null) {
            EmptyState(
                icon = Icons.Rounded.CloudUpload,
                title = "No copy in progress",
                description = "Copy something from G-photos or send something to G-photos and its status shows up here.",
                modifier = Modifier.padding(padding)
            )
            return@GlassScaffold
        }

        var pendingCancelItem by remember { mutableStateOf<CopyItemUi?>(null) }
        var confirmCancelAll by remember { mutableStateOf(false) }

        pendingCancelItem?.let { item ->
            ConfirmDialog(
                title = "Cancel ${item.name}?",
                message = "Its download or upload will be cancelled and the temporary file removed.",
                confirmLabel = "Cancel item",
                destructive = true,
                onConfirm = {
                    val key = item.key
                    pendingCancelItem = null
                    controller.onCancelItem(key)
                },
                onDismiss = { pendingCancelItem = null }
            )
        }
        if (confirmCancelAll) {
            ConfirmDialog(
                title = when (direction) {
                    CopyDirection.TO_GPHOTOS -> "Cancel sending?"
                    CopyDirection.TO_DEVICE -> "Cancel download?"
                    CopyDirection.TO_TELEDRIVE -> "Cancel copy?"
                },
                message = when (direction) {
                    CopyDirection.TO_GPHOTOS ->
                        "Downloading, uploading and queued files of this send will be cancelled. Files already in G-photos stay there."

                    CopyDirection.TO_DEVICE ->
                        "The download will stop. Files already saved to your device stay there."

                    CopyDirection.TO_TELEDRIVE ->
                        "Downloading, uploading and queued files of this copy will be cancelled. Files already copied stay in TeleDrive."
                },
                confirmLabel = "Cancel",
                destructive = true,
                onConfirm = {
                    confirmCancelAll = false
                    controller.onCancel()
                },
                onDismiss = { confirmCancelAll = false }
            )
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 8.dp,
                end = 16.dp,
                bottom = 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "header") { ProgressHeader(run) }
            item(key = "controls") {
                Controls(
                    run = run,
                    onPauseResume = controller.onPauseResume,
                    onResume = controller.onResume,
                    onCancel = { confirmCancelAll = true },
                    onRetryFailed = controller.onRetryFailed
                )
            }
            item(key = "summary") { SummaryCard(run) }
            item(key = "files-title") { SectionTitle("Files") }
            items(run.items, key = { "item-${it.key}" }) { item ->
                FileRow(
                    item = item,
                    direction = run.direction,
                    canCancel = run.active || run.paused || run.resumable,
                    onCancel = { pendingCancelItem = item }
                )
            }
            if (state.history.isNotEmpty()) {
                item(key = "history-title") {
                    SectionTitle(
                        if (direction == CopyDirection.TO_DEVICE) "Recent downloads" else "Recent copies"
                    )
                }
                item(key = "history") { HistoryCard(state.history) }
            }
        }
    }
}

@Composable
private fun ProgressHeader(run: CopyRunUi) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.extraLarge
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = when (run.direction) {
                    CopyDirection.TO_GPHOTOS -> "TeleDrive → G-photos"
                    CopyDirection.TO_DEVICE -> "G-photos → device"
                    CopyDirection.TO_TELEDRIVE -> "G-photos → TeleDrive"
                },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = run.destination ?: "TeleDrive",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${run.percent}%",
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold
            )
            LiquidGlassProgressBar(
                progress = { run.percent / 100f },
                modifier = Modifier.padding(horizontal = 8.dp),
                height = 8.dp
            )
            Text(
                text = "${run.finished} of ${run.total} files" +
                        " · ${Formatters.bytes(run.doneBytes)} / ${Formatters.bytes(run.totalBytes)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            val currentName = run.currentName
            if (run.active && currentName != null) {
                Text(
                    text = currentName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (run.speed > 0L) {
                    Text(
                        text = Formatters.speed(run.speed),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun Controls(
    run: CopyRunUi,
    onPauseResume: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRetryFailed: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (run.active) {
                BigButton(
                    text = if (run.paused) "Resume" else "Pause",
                    icon = if (run.paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                    onClick = onPauseResume,
                    modifier = Modifier.weight(1f)
                )
            } else if (run.paused || run.resumable) {
                BigButton(
                    text = "Resume",
                    icon = Icons.Rounded.PlayArrow,
                    onClick = onResume,
                    modifier = Modifier.weight(1f)
                )
            }
            if (run.active || run.paused || run.resumable) {
                OutlinedButton(
                    onClick = onCancel,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier
                        .height(52.dp)
                        .weight(1f)
                ) {
                    Icon(Icons.Outlined.Cancel, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Cancel", style = MaterialTheme.typography.titleSmall)
                }
            }
        }
        if (!run.active && run.failed > 0) {
            BigButton(
                text = "Retry failed (${run.failed})",
                icon = Icons.Rounded.Refresh,
                onClick = onRetryFailed,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun BigButton(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilledTonalButton(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.height(52.dp)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun SummaryCard(run: CopyRunUi) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.extraLarge
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SectionTitle("Summary")
            SummaryLine(
                label = "Files",
                value = "${run.total}"
            )
            SummaryLine(
                label = "Folders created",
                value = "${run.folderCount}"
            )
            SummaryLine(
                label = "Total size",
                value = Formatters.bytes(run.totalBytes)
            )
            SummaryLine(
                label = if (run.direction == CopyDirection.TO_DEVICE) "Saved" else "Copied",
                value = "${run.completed} · ${Formatters.bytes(run.doneBytes)}"
            )
            SummaryLine(
                label = "Skipped (already there)",
                value = "${run.skipped}"
            )
            SummaryLine(
                label = "Failed",
                value = "${run.failed}",
                emphasize = run.failed > 0
            )
        }
    }
}

@Composable
private fun SummaryLine(label: String, value: String, emphasize: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (emphasize) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
private fun FileRow(
    item: CopyItemUi,
    direction: CopyDirection,
    canCancel: Boolean,
    onCancel: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = RoundedCornerShape(20.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (item.isVideo) Icons.Rounded.Movie else Icons.Rounded.Image,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!item.stage.isTerminal) {
                    LiquidGlassProgressBar(progress = { item.fraction }, height = 4.dp)
                }
                Text(
                    text = itemStatus(item, direction),
                    style = MaterialTheme.typography.labelMedium,
                    color = when {
                        item.isFailed -> MaterialTheme.colorScheme.error
                        item.stage == CopyStage.COMPLETED || item.stage == CopyStage.SKIPPED ->
                            MaterialTheme.colorScheme.primary

                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (canCancel && !item.isFinished) {
                IconButton(onClick = onCancel, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Cancel,
                        contentDescription = "Cancel ${item.name}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryCard(history: List<CopyHistoryUi>) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.extraLarge
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
            history.take(MAX_HISTORY_SHOWN).forEachIndexed { index, entry ->
                if (index > 0) HorizontalDivider(Modifier.padding(vertical = 10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = entry.destination ?: "TeleDrive",
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = Formatters.dateTime(entry.finishedAt),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = buildString {
                            append("${entry.completed}/${entry.total}")
                            if (entry.skipped > 0) append(" · ${entry.skipped} skipped")
                            if (entry.failed > 0) append(" · ${entry.failed} failed")
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (entry.failed > 0) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }
    }
}

private fun itemStatus(item: CopyItemUi, direction: CopyDirection): String = when {
    item.isFailed -> item.error ?: "Failed"
    item.stage == CopyStage.COMPLETED ->
        if (direction == CopyDirection.TO_DEVICE) "Saved to device" else "Copied"
    item.stage == CopyStage.SKIPPED -> "Already in the folder"
    item.stage == CopyStage.CANCELLED -> "Cancelled"
    item.stage == CopyStage.PAUSED -> "Paused"
    item.stage == CopyStage.UPLOADING ->
        "Uploading · ${Formatters.percent(item.uploadFraction)}" +
                item.uploadState?.let { " ($it)" }.orEmpty()

    item.stage == CopyStage.DOWNLOADING ->
        "Downloading · ${Formatters.bytes(item.downloadedBytes)}" +
                if (item.downloadTotal > 0) " / ${Formatters.bytes(item.downloadTotal)}" else ""

    item.downloadedBytes > 0 && item.downloadedBytes >= item.downloadTotal ->
        "Downloaded, waiting to upload"

    else -> "Queued"
}

private const val MAX_HISTORY_SHOWN = 5
