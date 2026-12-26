package com.drdisagree.teledrive.core.media

import kotlin.concurrent.Volatile

data class FacePerson(
    val id: String,
    val name: String,
    val sampleCount: Int,
    val phone: String = "",
    val email: String = "",
    val address: String = "",
    val relationship: String = "",
    val birthday: String = "",
    val notes: String = ""
)

interface FaceRecognizer {
    suspend fun detectFaceIds(localPath: String, mimeType: String): List<String>
    fun listPeople(): List<FacePerson>
    fun renamePerson(faceId: String, displayName: String): Boolean
    fun updatePersonProfile(person: FacePerson): Boolean = renamePerson(person.id, person.name)
    fun mergePeople(sourceFaceId: String, targetFaceId: String): Boolean = false
    fun clearAll() {}
}

object FaceRecognitionBridge {
    @Volatile
    var recognizer: FaceRecognizer? = null
}
