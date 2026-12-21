package com.drdisagree.teledrive.presentation.copy

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.StateFlow

/**
 * Where a single G-photos item is in the copy pipeline.
 *
 * Downloads and uploads overlap across items (the next item downloads while the previous one
 * uploads), so each item tracks both legs separately.
 */
enum class CopyStage {
    QUEUED,
    DOWNLOADING,
    UPLOADING,
    PAUSED,
    COMPLETED,
    SKIPPED,
    FAILED,
    CANCELLED;

    val isTerminal: Boolean
        get() = this == COMPLETED || this == SKIPPED || this == FAILED || this == CANCELLED
}

data class CopyItemUi(
    val key: String,
    val name: String,
    val isVideo: Boolean,
    val downloadStage: CopyStage = CopyStage.QUEUED,
    val downloadedBytes: Long = 0L,
    val downloadTotal: Long = 0L,
    val downloadSpeed: Long = 0L,
    val uploadStage: CopyStage = CopyStage.QUEUED,
    val uploadedBytes: Long = 0L,
    val uploadTotal: Long = 0L,
    val uploadSpeed: Long = 0L,
    /** Raw TeleDrive transfer state, for diagnostics. */
    val uploadState: String? = null,
    val error: String? = null
) {
    val isFailed: Boolean
        get() = downloadStage == CopyStage.FAILED || uploadStage == CopyStage.FAILED

    /** The whole pipeline is done: uploaded, or the download died before an upload existed. */
    val isFinished: Boolean
        get() = uploadStage.isTerminal ||
                downloadStage == CopyStage.FAILED ||
                downloadStage == CopyStage.CANCELLED

    /** The one stage worth showing in a list row. */
    val stage: CopyStage
        get() = when {
            uploadStage == CopyStage.UPLOADING || uploadStage == CopyStage.PAUSED -> uploadStage
            uploadStage.isTerminal -> uploadStage
            downloadStage == CopyStage.FAILED || downloadStage == CopyStage.CANCELLED -> downloadStage
            downloadStage == CopyStage.PAUSED -> CopyStage.PAUSED
            downloadStage == CopyStage.DOWNLOADING -> CopyStage.DOWNLOADING
            else -> CopyStage.QUEUED
        }

    val downloadFraction: Float
        get() = fractionOf(downloadStage, downloadedBytes, downloadTotal)

    val uploadFraction: Float
        get() = fractionOf(uploadStage, uploadedBytes, uploadTotal)

    val fraction: Float get() = (downloadFraction + uploadFraction) / 2f

    companion object {
        fun fractionOf(stage: CopyStage, bytes: Long, total: Long): Float = when (stage) {
            CopyStage.COMPLETED,
            CopyStage.SKIPPED,
            CopyStage.FAILED,
            CopyStage.CANCELLED -> 1f

            CopyStage.QUEUED -> 0f
            CopyStage.PAUSED -> if (total > 0L) (bytes.toFloat() / total).coerceIn(0f, 1f) else 0f
            else -> if (total > 0L) (bytes.toFloat() / total).coerceIn(0f, 1f) else 0f
        }
    }
}

/** Which way a copy run moves media. */
enum class CopyDirection { TO_TELEDRIVE, TO_GPHOTOS, TO_DEVICE }

/** One copy run: a selection or an album heading into one TeleDrive folder. */
data class CopyRunUi(
    val id: Long = 0L,
    val active: Boolean = true,
    val paused: Boolean = false,
    /** A run restored after the app died: paused until the user resumes it. */
    val resumable: Boolean = false,
    val direction: CopyDirection = CopyDirection.TO_TELEDRIVE,
    val destination: String? = null,
    /** Folders created by the run itself (the album's subfolder). */
    val folderCount: Int = 0,
    val startedAt: Long = 0L,
    val finishedAt: Long? = null,
    val items: List<CopyItemUi> = emptyList()
) {
    val total: Int get() = items.size
    val completed: Int get() = items.count { it.uploadStage == CopyStage.COMPLETED }
    val skipped: Int get() = items.count { it.uploadStage == CopyStage.SKIPPED }
    val failed: Int get() = items.count { it.isFailed }
    val finished: Int get() = items.count { it.isFinished }

    val totalBytes: Long
        get() = items.sumOf { maxOf(it.downloadTotal, it.uploadTotal) }

    val doneBytes: Long
        get() = items.sumOf {
            when {
                it.uploadStage == CopyStage.COMPLETED -> maxOf(it.uploadTotal, it.downloadTotal)
                else -> maxOf(it.downloadedBytes, it.uploadedBytes)
            }
        }

    val percent: Int
        get() = if (items.isEmpty()) 0
        else ((items.sumOf { it.fraction.toDouble() } / items.size) * 100.0)
            .toInt()
            .coerceIn(0, 100)

    val currentName: String?
        get() = items.firstOrNull { it.uploadStage == CopyStage.UPLOADING }?.name
            ?: items.firstOrNull { it.downloadStage == CopyStage.DOWNLOADING }?.name

    val speed: Long
        get() = items.firstOrNull { it.uploadStage == CopyStage.UPLOADING }?.uploadSpeed
            ?: items.firstOrNull { it.downloadStage == CopyStage.DOWNLOADING }?.downloadSpeed
            ?: 0L
}

/** A finished run, kept for the history list. */
data class CopyHistoryUi(
    val finishedAt: Long,
    val total: Int,
    val completed: Int,
    val skipped: Int,
    val failed: Int,
    val destination: String? = null
)

data class GPhotosCopyUiState(
    val run: CopyRunUi? = null,
    val history: List<CopyHistoryUi> = emptyList()
)

/**
 * Bridges the Android-side copy engine into the shared UI tree so the progress pill and the
 * details dialog read the same state.
 */
class GPhotosCopyController(
    val state: StateFlow<GPhotosCopyUiState>,
    val onPauseResume: () -> Unit,
    val onResume: () -> Unit,
    val onCancel: () -> Unit,
    val onCancelItem: (String) -> Unit,
    val onRetryFailed: () -> Unit,
    val onDismissRun: () -> Unit
)

val LocalGPhotosCopy = staticCompositionLocalOf<GPhotosCopyController?> { null }

/** Status of G-photos -> device downloads (the gallery "save" flow). */
val LocalGPhotosDownload = staticCompositionLocalOf<GPhotosCopyController?> { null }
