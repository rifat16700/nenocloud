package com.drdisagree.teledrive.presentation.transfer

import com.drdisagree.teledrive.presentation.copy.CopyStage
import com.reiux.lumen.data.network.GooglePhotosWebAlbum
import com.reiux.lumen.data.network.GooglePhotosWebItem
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** One item of a copy run, as written to disk. */
data class PersistedCopyItem(
    val item: GooglePhotosWebItem,
    val name: String,
    val localPath: String?,
    val fileId: String?,
    val downloadStage: CopyStage,
    val uploadStage: CopyStage,
    val downloadedBytes: Long,
    val downloadTotal: Long,
    val uploadedBytes: Long,
    val uploadTotal: Long,
    val error: String?
)

/** A copy run, as written to disk so it survives the app being killed. */
data class PersistedCopyRun(
    val id: Long,
    val startedAt: Long,
    val destinationId: String?,
    val destinationName: String?,
    val album: GooglePhotosWebAlbum?,
    val folderCreated: Boolean,
    val runDir: String,
    val items: List<PersistedCopyItem>
)

/**
 * Atomic JSON snapshot of the current copy run in the app's private storage. Written after every
 * meaningful transition, read once when the engine starts.
 */
class GPhotosCopyStore(private val file: File) {

    fun save(run: PersistedCopyRun) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(toJson(run).toString())
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }
    }

    fun load(): PersistedCopyRun? = runCatching {
        if (!file.isFile) return null
        fromJson(JSONObject(file.readText()))
    }.getOrNull()

    fun clear() {
        runCatching { file.delete() }
    }

    private fun toJson(run: PersistedCopyRun): JSONObject = JSONObject().apply {
        put("id", run.id)
        put("startedAt", run.startedAt)
        put("destinationId", run.destinationId ?: JSONObject.NULL)
        put("destinationName", run.destinationName ?: JSONObject.NULL)
        put("album", run.album?.let(::albumToJson) ?: JSONObject.NULL)
        put("folderCreated", run.folderCreated)
        put("runDir", run.runDir)
        put("items", JSONArray().apply { run.items.forEach { put(rowToJson(it)) } })
    }

    private fun fromJson(json: JSONObject): PersistedCopyRun = PersistedCopyRun(
        id = json.getLong("id"),
        startedAt = json.getLong("startedAt"),
        destinationId = json.optStringOrNull("destinationId"),
        destinationName = json.optStringOrNull("destinationName"),
        album = json.optJSONObject("album")?.let(::albumFromJson),
        folderCreated = json.optBoolean("folderCreated"),
        runDir = json.getString("runDir"),
        items = json.getJSONArray("items").let { arr ->
            List(arr.length()) { index -> rowFromJson(arr.getJSONObject(index)) }
        }
    )

    private fun rowToJson(row: PersistedCopyItem): JSONObject = JSONObject().apply {
        put("item", itemToJson(row.item))
        put("name", row.name)
        put("localPath", row.localPath ?: JSONObject.NULL)
        put("fileId", row.fileId ?: JSONObject.NULL)
        put("downloadStage", row.downloadStage.name)
        put("uploadStage", row.uploadStage.name)
        put("downloadedBytes", row.downloadedBytes)
        put("downloadTotal", row.downloadTotal)
        put("uploadedBytes", row.uploadedBytes)
        put("uploadTotal", row.uploadTotal)
        put("error", row.error ?: JSONObject.NULL)
    }

    private fun rowFromJson(json: JSONObject): PersistedCopyItem = PersistedCopyItem(
        item = itemFromJson(json.getJSONObject("item")),
        name = json.getString("name"),
        localPath = json.optStringOrNull("localPath"),
        fileId = json.optStringOrNull("fileId"),
        downloadStage = CopyStage.valueOf(json.getString("downloadStage")),
        uploadStage = CopyStage.valueOf(json.getString("uploadStage")),
        downloadedBytes = json.optLong("downloadedBytes"),
        downloadTotal = json.optLong("downloadTotal"),
        uploadedBytes = json.optLong("uploadedBytes"),
        uploadTotal = json.optLong("uploadTotal"),
        error = json.optStringOrNull("error")
    )

    private fun itemToJson(item: GooglePhotosWebItem): JSONObject = JSONObject().apply {
        put("mediaKey", item.mediaKey)
        put("dedupKey", item.dedupKey)
        put("thumbUrl", item.thumbUrl)
        put("width", item.width)
        put("height", item.height)
        put("timestampMs", item.timestampMs)
        put("creationTimestampMs", item.creationTimestampMs)
        put("durationMs", item.durationMs ?: JSONObject.NULL)
        put("isFavorite", item.isFavorite)
        put("isArchived", item.isArchived)
        put("isLivePhoto", item.isLivePhoto)
        put("geoLocationName", item.geoLocationName ?: JSONObject.NULL)
        put("descriptionShort", item.descriptionShort ?: JSONObject.NULL)
        put("isOwned", item.isOwned)
    }

    private fun itemFromJson(json: JSONObject): GooglePhotosWebItem = GooglePhotosWebItem(
        mediaKey = json.getString("mediaKey"),
        dedupKey = json.optString("dedupKey"),
        thumbUrl = json.optString("thumbUrl"),
        width = json.optInt("width"),
        height = json.optInt("height"),
        timestampMs = json.optLong("timestampMs"),
        creationTimestampMs = json.optLong("creationTimestampMs"),
        durationMs = json.optLongOrNull("durationMs"),
        isFavorite = json.optBoolean("isFavorite"),
        isArchived = json.optBoolean("isArchived"),
        isLivePhoto = json.optBoolean("isLivePhoto"),
        geoLocationName = json.optStringOrNull("geoLocationName"),
        descriptionShort = json.optStringOrNull("descriptionShort"),
        isOwned = json.optBoolean("isOwned", true)
    )

    private fun albumToJson(album: GooglePhotosWebAlbum): JSONObject = JSONObject().apply {
        put("mediaKey", album.mediaKey)
        put("title", album.title)
        put("thumbUrl", album.thumbUrl)
        put("itemCount", album.itemCount)
        put("isShared", album.isShared)
        put("authKey", album.authKey ?: JSONObject.NULL)
    }

    private fun albumFromJson(json: JSONObject): GooglePhotosWebAlbum = GooglePhotosWebAlbum(
        mediaKey = json.getString("mediaKey"),
        title = json.optString("title"),
        thumbUrl = json.optString("thumbUrl"),
        itemCount = json.optInt("itemCount"),
        isShared = json.optBoolean("isShared"),
        authKey = json.optStringOrNull("authKey")
    )

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }

    private fun JSONObject.optLongOrNull(key: String): Long? =
        if (isNull(key)) null else optLong(key)
}

