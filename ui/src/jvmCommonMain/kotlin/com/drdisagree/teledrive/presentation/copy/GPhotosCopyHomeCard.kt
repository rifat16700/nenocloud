package com.drdisagree.teledrive.presentation.copy

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.components.LiquidGlassProgressBar

/**
 * Compact copy status on the TeleDrive home tab. Tapping it opens the full copy status screen;
 * this card only summarises.
 *
 * Renders nothing until a copy run exists.
 */
@Composable
fun GPhotosCopyHomeCard(
    onOpen: (CopyDirection) -> Unit,
    modifier: Modifier = Modifier,
    controller: GPhotosCopyController? = LocalGPhotosCopy.current
) {
    controller ?: return
    val state by controller.state.collectAsStateWithLifecycle()
    val run = state.run ?: return

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        shape = MaterialTheme.shapes.extraLarge
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { onOpen(run.direction) }
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(MaterialTheme.colorScheme.tertiaryContainer, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (run.active) {
                            Icons.Rounded.CloudUpload
                        } else if (run.failed > 0) {
                            Icons.Rounded.Close
                        } else {
                            Icons.Rounded.Check
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp)
                ) {
                    Text(
                        text = cardTitle(run),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = cardSubtitle(run),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!run.active && !run.paused) {
                    IconButton(
                        onClick = controller.onDismissRun,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss copy summary",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "Open copy status",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (run.active || run.paused || run.resumable) {
                LiquidGlassProgressBar(progress = { run.percent / 100f }, height = 5.dp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (run.active && run.paused) {
                    Icon(
                        imageVector = Icons.Rounded.Pause,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Text(
                    text = countsLine(run),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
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

private fun cardTitle(run: CopyRunUi): String = when (run.direction) {
    CopyDirection.TO_GPHOTOS -> when {
        run.active && run.paused -> "Sending paused"
        run.active -> "Sending to G-photos"
        run.failed > 0 -> "Send finished with errors"
        else -> "Send finished"
    }

    CopyDirection.TO_DEVICE -> when {
        run.active && run.paused -> "Download paused"
        run.active -> "Downloading from G-photos"
        run.failed > 0 -> "Download finished with errors"
        else -> "Download finished"
    }

    CopyDirection.TO_TELEDRIVE -> when {
        run.active && run.paused -> "Copy paused"
        run.active -> "Copying from G-photos"
        run.resumable -> "Copy paused"
        run.failed > 0 -> "Copy finished with errors"
        else -> "Copy finished"
    }
}

private fun cardSubtitle(run: CopyRunUi): String = when (run.direction) {
    CopyDirection.TO_GPHOTOS -> when {
        run.active && run.paused -> run.destination ?: "G-photos"
        run.active -> run.currentName ?: run.destination ?: "G-photos"
        else -> buildString {
            append(run.destination ?: "G-photos")
            append(" · ")
            append(Formatters.bytes(run.totalBytes))
        }
    }

    CopyDirection.TO_DEVICE -> when {
        run.active && run.paused -> run.destination ?: "Device gallery"
        run.active -> run.currentName ?: run.destination ?: "Device gallery"
        else -> buildString {
            append(run.destination ?: "Device gallery")
            append(" · ")
            append(Formatters.bytes(run.totalBytes))
        }
    }

    CopyDirection.TO_TELEDRIVE -> when {
        run.active && run.paused -> run.destination ?: "TeleDrive"
        run.active -> run.currentName ?: run.destination ?: "TeleDrive"
        run.resumable -> "The app was closed - tap Resume to continue"
        else -> buildString {
            append(run.destination ?: "TeleDrive")
            append(" · ")
            append(Formatters.bytes(run.totalBytes))
        }
    }
}

private fun countsLine(run: CopyRunUi): String = buildString {
    append("${run.completed} ")
    append(if (run.direction == CopyDirection.TO_DEVICE) "saved" else "done")
    if (run.skipped > 0) append(" · ${run.skipped} already there")
    if (run.failed > 0) append(" · ${run.failed} failed")
    append(" · ${run.finished}/${run.total}")
}
