package com.drdisagree.teledrive.core.media

import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.domain.model.DriveFile

class MediaSourceFactory(
    private val telegramClient: TelegramClient,
    private val streamCrypto: StreamCrypto,
    private val filePartDao: FilePartDao
) {

    suspend fun sourceFor(file: DriveFile): MediaByteSource? {
        // Files sealed by an older encrypted build cannot be read anymore.
        if (file.isEncrypted) return null
        val remoteFileId = file.remoteFileId ?: return null
        val stored = filePartDao.partsOf(file.id)
        val parts = stored.mapNotNull { part ->
            part.remoteFileId?.let { MediaPart(it, part.plainOffset, part.plainSize) }
        }
        if (parts.size != stored.size) return null
        return sourceFor(remoteFileId, parts)
    }

    fun sourceFor(remoteFileId: String, parts: List<MediaPart>): MediaByteSource? {
        if (parts.isEmpty()) return TelegramMediaByteSource(telegramClient, remoteFileId)
        return PartedMediaByteSource(
            telegramClient = telegramClient,
            streamCrypto = streamCrypto,
            parts = parts,
            encrypted = false,
            contentKey = null
        )
    }
}
