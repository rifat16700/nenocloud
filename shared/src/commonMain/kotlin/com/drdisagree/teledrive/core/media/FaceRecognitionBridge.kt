package com.drdisagree.teledrive.core.media

import kotlin.concurrent.Volatile

data class FacePerson(
    val id: String,
    val name: String,
    val sampleCount: Int
)

interface FaceRecognizer {
    suspend fun detectFaceIds(localPath: String, mimeType: String): List<String>
    fun listPeople(): List<FacePerson>
    fun renamePerson(faceId: String, displayName: String): Boolean
    fun clearAll() {}
}

object FaceRecognitionBridge {
    @Volatile
    var recognizer: FaceRecognizer? = null
}
