package com.reiux.lumen

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lightweight state for G-photos "Save to device" (download) operations.
 *
 * The upload queue has [LumenEngine.liveStatus]; downloads are tracked here so the
 * live island can show them without tying the gallery to the upload engine.
 */
data class LumenDownloadStatus(
    val totalCount: Int,
    val completedCount: Int,
    val progressPercent: Int,
    val bytesDownloaded: Long,
    val speedBytesPerSecond: Long,
    val currentFileName: String?
)

object LumenDownloadTracker {
    private val _status = MutableStateFlow<LumenDownloadStatus?>(null)
    val status: StateFlow<LumenDownloadStatus?> = _status.asStateFlow()

    private val lock = Any()
    private var cancelRequested = false
    private var lastSampleBytes = 0L
    private var lastSampleTime = 0L

    fun start(totalCount: Int) {
        synchronized(lock) {
            cancelRequested = false
            lastSampleBytes = 0L
            lastSampleTime = System.currentTimeMillis()
            _status.value = LumenDownloadStatus(
                totalCount = totalCount.coerceAtLeast(0),
                completedCount = 0,
                progressPercent = 0,
                bytesDownloaded = 0L,
                speedBytesPerSecond = 0L,
                currentFileName = null
            )
        }
    }

    fun setCurrent(fileName: String?) {
        synchronized(lock) {
            _status.value?.let { status ->
                _status.value = status.copy(currentFileName = fileName)
            }
        }
    }

    fun addBytes(bytes: Long) {
        if (bytes <= 0L) return
        synchronized(lock) {
            val status = _status.value ?: return
            val now = System.currentTimeMillis()
            val elapsed = now - lastSampleTime
            val delta = status.bytesDownloaded - lastSampleBytes
            val speed = if (elapsed >= 200L && delta > 0L) {
                (delta * 1000L) / elapsed
            } else {
                status.speedBytesPerSecond
            }
            if (elapsed >= 200L) {
                lastSampleBytes = status.bytesDownloaded
                lastSampleTime = now
            }
            _status.value = status.copy(
                bytesDownloaded = status.bytesDownloaded + bytes,
                speedBytesPerSecond = speed
            )
        }
    }

    fun itemFinished() {
        synchronized(lock) {
            val status = _status.value ?: return
            val completed = (status.completedCount + 1).coerceAtMost(status.totalCount)
            val percent = if (status.totalCount > 0) {
                (completed * 100) / status.totalCount
            } else {
                0
            }
            _status.value = status.copy(
                completedCount = completed,
                progressPercent = percent,
                currentFileName = null
            )
        }
    }

    fun requestCancel() {
        synchronized(lock) { cancelRequested = true }
    }

    fun isCancelRequested(): Boolean = synchronized(lock) { cancelRequested }

    fun finish() {
        synchronized(lock) { _status.value = null }
    }
}
