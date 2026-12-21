package com.nanocloud

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.delay
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.concurrent.atomic.AtomicLong

/**
 * 1.9 GB max sequential streaming chunk engine, reassembler, multi-part byte-range mapper,
 * and Anti-FloodWait upload pacer compatible with PC (Tele2Drive pc-v2).
 */
object NanoCloudChunkEngine {

    private const val COPY_BUF_BYTES = 1024 * 1024 // 1 MiB streaming buffer
    private val lastUploadAtMs = AtomicLong(0L)

    data class FilePartRef(
        val msgId: Long,
        val size: Long
    )

    data class MultiPartChunkRange(
        val partIndex: Int,
        val msgId: Long,
        val localOffset: Long,
        val remainingInPart: Long
    )

    /**
     * Returns the number of parts required for a file at 1.9 GB max per Telegram document.
     */
    fun partCountFor(totalBytes: Long): Int {
        if (totalBytes <= 0L) return 1
        return ((totalBytes + NanoCloudProtocol.MAX_CHUNK_BYTES - 1L) / NanoCloudProtocol.MAX_CHUNK_BYTES).toInt()
    }

    /**
     * Maps a global byte offset (e.g. Media3 video seek inside a 5 GB file) onto the exact
     * Saved Messages part index and local byte offset within that part.
     */
    fun mapOffsetToPart(parts: List<FilePartRef>, globalOffset: Long): MultiPartChunkRange? {
        if (parts.isEmpty() || globalOffset < 0L) return null
        var cursor = 0L
        for (i in parts.indices) {
            val part = parts[i]
            val end = cursor + part.size
            if (globalOffset < end) {
                val localOffset = globalOffset - cursor
                return MultiPartChunkRange(
                    partIndex = i,
                    msgId = part.msgId,
                    localOffset = localOffset,
                    remainingInPart = part.size - localOffset
                )
            }
            cursor = end
        }
        return null
    }

    /**
     * Anti-FloodWait pacing delay between sequential uploads.
     */
    suspend fun paceNextUpload() {
        val now = System.currentTimeMillis()
        val elapsed = now - lastUploadAtMs.get()
        val waitMs = NanoCloudProtocol.UPLOAD_COOLDOWN_MS - elapsed
        if (waitMs > 0L) {
            delay(waitMs)
        }
        lastUploadAtMs.set(System.currentTimeMillis())
    }

    /**
     * Backs off cleanly when Telegram returns FLOOD_WAIT_X (waits X + 2 seconds).
     */
    suspend fun handleFloodWait(waitSeconds: Int) {
        val safeSec = waitSeconds.coerceIn(1, 300) + 2
        delay(safeSec * 1000L)
        lastUploadAtMs.set(System.currentTimeMillis())
    }

    /**
     * Sequential streaming splitter: writes ONLY ONE temporary chunk (<= 1.9 GB) to disk at a time
     * and deletes it immediately after [onChunkReady] finishes uploading and confirming msgId.
     */
    suspend fun splitAndStreamUpload(
        context: Context,
        sourceUri: Uri,
        displayName: String,
        totalBytes: Long,
        chunkGroupId: String,
        onChunkReady: suspend (partIndex: Int, partTotal: Int, chunkFile: File) -> Boolean
    ): Boolean {
        val partTotal = partCountFor(totalBytes)
        val chunksDir = File(context.cacheDir, "nanocloud_chunks").apply { mkdirs() }
        val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")

        val input: InputStream = context.contentResolver.openInputStream(sourceUri) ?: return false
        input.use { stream ->
            val buf = ByteArray(COPY_BUF_BYTES)
            for (partIdx in 1..partTotal) {
                val partFile = File(chunksDir, "${chunkGroupId}_p${partIdx}_${safeName}")
                var written = 0L
                val target = minOf(NanoCloudProtocol.MAX_CHUNK_BYTES, totalBytes - (partIdx - 1L) * NanoCloudProtocol.MAX_CHUNK_BYTES)
                try {
                    FileOutputStream(partFile).use { out ->
                        while (written < target) {
                            val toRead = minOf(buf.size.toLong(), target - written).toInt()
                            val n = stream.read(buf, 0, toRead)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            written += n
                        }
                        out.flush()
                    }
                    if (written <= 0L) return false
                    paceNextUpload()
                    val ok = onChunkReady(partIdx, partTotal, partFile)
                    if (!ok) return false
                } finally {
                    // Always delete temp chunk immediately to keep device storage bounded to 1 chunk max.
                    runCatching { partFile.delete() }
                }
            }
        }
        return true
    }

    /**
     * Reassembles downloaded sequential chunk files into a single lossless output file.
     */
    fun mergeChunksToFile(partFiles: List<File>, destination: File): Boolean {
        if (partFiles.isEmpty()) return false
        destination.parentFile?.mkdirs()
        val tmp = File(destination.absolutePath + ".tmp")
        val buf = ByteArray(COPY_BUF_BYTES)
        return try {
            FileOutputStream(tmp).use { out ->
                for (pf in partFiles) {
                    if (!pf.exists()) return false
                    FileInputStream(pf).use { input ->
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                        }
                    }
                }
                out.flush()
            }
            if (destination.exists()) destination.delete()
            tmp.renameTo(destination)
        } catch (_: Exception) {
            runCatching { tmp.delete() }
            false
        }
    }
}
