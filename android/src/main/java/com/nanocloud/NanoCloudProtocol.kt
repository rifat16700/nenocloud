package com.nanocloud

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Unified NanoCloud v2.2 protocol shared identically with PC (pc-v2/src/nanocloud-protocol.js).
 * Storage: 100% Telegram Saved Messages (zero extra channels created).
 */
object NanoCloudProtocol {

    /** 1.9 GB max chunk size per Telegram document (safely below the 2 GB limit). */
    const val MAX_CHUNK_BYTES: Long = 1900L * 1024L * 1024L

    /** Anti-FloodWait cooldown delay between sequential file/chunk uploads. */
    const val UPLOAD_COOLDOWN_MS: Long = 2500L

    const val MAP_TAG_PHOTOS = "#map_photos"
    const val MAP_TAG_DRIVE = "#map_drive"
    const val MAP_TAG_FULLPC = "#map_fullpc"
    const val MAP_TAG_FACES = "#map_faces"

    const val MAP_FILE_PHOTOS = "nanocloud-photos-map.json"
    const val MAP_FILE_DRIVE = "nanocloud-drive-map.json"
    const val MAP_FILE_FULLPC = "nanocloud-fullpc-map.json"
    const val MAP_FILE_FACES = "nanocloud-faces-map.json"

    private val PHOTO_EXTS = setOf(".jpg", ".jpeg", ".png", ".webp", ".gif", ".bmp", ".heic", ".heif")
    private val VIDEO_EXTS = setOf(".mp4", ".mkv", ".mov", ".avi", ".webm", ".m4v", ".3gp", ".wmv")
    private val AUDIO_EXTS = setOf(".mp3", ".m4a", ".aac", ".wav", ".flac", ".ogg", ".opus", ".wma")

    enum class StoragePillar(val key: String, val hashtag: String, val mapTag: String, val mapFile: String) {
        PHOTOS("photos", "#photos", MAP_TAG_PHOTOS, MAP_FILE_PHOTOS),
        DRIVE("drive", "#drive", MAP_TAG_DRIVE, MAP_FILE_DRIVE),
        FULL_PC("fullpc", "#fullpc", MAP_TAG_FULLPC, MAP_FILE_FULLPC);

        companion object {
            fun fromKey(raw: String?): StoragePillar {
                return entries.firstOrNull { it.key.equals(raw, ignoreCase = true) } ?: DRIVE
            }
        }
    }

    data class ParsedEntry(
        val pillar: StoragePillar,
        val deviceId: String,
        val serial: Long,
        val category: String,
        val dateCompact: String,
        val path: String,
        val partIndex: Int = 0,
        val partTotal: Int = 0,
        val chunkGroupId: String = "",
        val faceIds: List<String> = emptyList(),
        val hashtags: List<String> = emptyList(),
        val isAutoSync: Boolean = false,
        val isDeleted: Boolean = false
    )

    fun classifyMedia(path: String?): String {
        val s = (path ?: "").lowercase(Locale.US)
        val dot = s.lastIndexOf('.')
        val ext = if (dot >= 0) s.substring(dot) else ""
        return when {
            PHOTO_EXTS.contains(ext) -> "photo"
            VIDEO_EXTS.contains(ext) -> "video"
            AUDIO_EXTS.contains(ext) -> "audio"
            else -> "file"
        }
    }

    fun sanitizePipeField(value: String?): String {
        return (value ?: "").replace(Regex("[|\\r\\n]+"), " ").trim()
    }

    private fun formatCompactDate(timestampMs: Long): String {
        val fmt = SimpleDateFormat("yyyyMMdd", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date(if (timestampMs > 0L) timestampMs else System.currentTimeMillis()))
    }

    fun buildCaption(
        pillar: StoragePillar,
        deviceId: String,
        serial: Long,
        category: String,
        timestampMs: Long,
        filePath: String,
        partIndex: Int = 0,
        partTotal: Int = 0,
        chunkGroupId: String = "",
        faceIds: List<String> = emptyList(),
        isAutoSync: Boolean = false,
        isDeleted: Boolean = false
    ): String {
        val fields = mutableListOf(
            "#nc",
            pillar.key,
            sanitizePipeField(deviceId),
            serial.toString(),
            sanitizePipeField(category),
            formatCompactDate(timestampMs),
            sanitizePipeField(filePath).take(240)
        )
        if (partTotal > 1 && partIndex > 0) {
            fields.add("part:$partIndex/$partTotal")
            if (chunkGroupId.isNotBlank()) {
                fields.add("cid:${sanitizePipeField(chunkGroupId)}")
            }
        }
        val cleanFaces = faceIds.map { sanitizePipeField(it) }.filter { it.isNotEmpty() }.distinct()
        if (cleanFaces.isNotEmpty()) {
            fields.add("faces:${cleanFaces.joinToString(",")}")
        }
        val tags = mutableListOf(pillar.hashtag, if (isAutoSync) "#autosync" else "#manual")
        if (isDeleted) {
            tags.add("#deleted")
        }
        return "${fields.joinToString("|")} ${tags.joinToString(" ")}".take(1000)
    }

    fun parseCaption(caption: String?): ParsedEntry? {
        val text = (caption ?: "").trim()
        if (!text.startsWith("#nc|")) return null
        val firstSpace = text.indexOf(' ')
        val body = if (firstSpace >= 0) text.substring(0, firstSpace) else text
        val tagPart = if (firstSpace >= 0) text.substring(firstSpace + 1) else ""
        val parts = body.split('|')
        if (parts.size < 7) return null

        var partIndex = 0
        var partTotal = 0
        var chunkGroupId = ""
        var faceIds: List<String> = emptyList()

        for (i in 7 until parts.size) {
            val seg = parts[i]
            when {
                seg.startsWith("part:") -> {
                    val match = Regex("^part:(\\d+)/(\\d+)$").matchEntire(seg)
                    if (match != null) {
                        partIndex = match.groupValues[1].toIntOrNull() ?: 0
                        partTotal = match.groupValues[2].toIntOrNull() ?: 0
                    }
                }
                seg.startsWith("cid:") -> chunkGroupId = seg.substring(4)
                seg.startsWith("faces:") -> {
                    faceIds = seg.substring(6)
                        .split(',')
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                }
            }
        }
        val tags = tagPart.split(Regex("\\s+")).filter { it.startsWith('#') }
        return ParsedEntry(
            pillar = StoragePillar.fromKey(parts[1]),
            deviceId = parts[2],
            serial = parts[3].toLongOrNull() ?: 0L,
            category = parts[4],
            dateCompact = parts[5],
            path = parts[6],
            partIndex = partIndex,
            partTotal = partTotal,
            chunkGroupId = chunkGroupId,
            faceIds = faceIds,
            hashtags = tags,
            isAutoSync = tags.contains("#autosync"),
            isDeleted = tags.contains("#deleted")
        )
    }

    fun markDeleted(caption: String?): String {
        val s = (caption ?: "").trim()
        if (s.isEmpty()) return "#deleted"
        if (Regex("(^|\\s)#deleted(\\s|$)").containsMatchIn(s)) return s
        return "$s #deleted".take(1000)
    }

    fun restoreDeleted(caption: String?): String {
        return (caption ?: "")
            .replace(Regex("(^|\\s)#deleted(?=\\s|$)"), "")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
    }

    fun stripTagsForTelegram(caption: String?): String {
        val parsed = parseCaption(caption)
            ?: return (caption ?: "")
                .replace(Regex("#(?:nc|photos|drive|fullpc|autosync|manual|deleted|map_\\w+)\\b", RegexOption.IGNORE_CASE), "")
                .trim()
        return parsed.path.substringAfterLast('/').substringAfterLast('\\')
    }

    fun isMapCaption(caption: String?): Boolean {
        val s = (caption ?: "").trim()
        return s == MAP_TAG_PHOTOS || s == MAP_TAG_DRIVE || s == MAP_TAG_FULLPC || s == MAP_TAG_FACES
                || s.startsWith("$MAP_TAG_PHOTOS ")
                || s.startsWith("$MAP_TAG_DRIVE ")
                || s.startsWith("$MAP_TAG_FULLPC ")
                || s.startsWith("$MAP_TAG_FACES ")
    }
}
