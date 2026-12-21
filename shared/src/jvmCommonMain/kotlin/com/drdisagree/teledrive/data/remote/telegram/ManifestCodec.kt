package com.drdisagree.teledrive.data.remote.telegram

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Captions are "td1:" plus JSON. */
class ManifestCodec {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    fun encode(manifest: RemoteFileManifest): String {
        val fields = json.encodeToJsonElement(RemoteFileManifest.serializer(), manifest).jsonObject
        val payload = json.encodeToString(
            JsonObject.serializer(),
            ExtraFields.appendTo(fields, manifest.extra)
        )
        return PREFIX_PLAIN + payload
    }

    fun decode(caption: String): RemoteFileManifest? = runCatching {
        if (caption.startsWith(PREFIX_PLAIN)) {
            parse(caption.removePrefix(PREFIX_PLAIN))
        } else {
            null
        }
    }.getOrNull()

    private fun parse(payload: String): RemoteFileManifest {
        val fields = json.parseToJsonElement(payload).jsonObject
        return json.decodeFromJsonElement(RemoteFileManifest.serializer(), fields).copy(
            extra = ExtraFields.unknownIn(fields, RemoteFileManifest.serializer().descriptor)
        )
    }

    companion object {
        private const val PREFIX_PLAIN = "td1:"
    }
}
