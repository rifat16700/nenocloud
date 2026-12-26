package com.nanocloud

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.sqrt

/**
 * 100% offline pre-upload Face Recognition engine backed by ML Kit Face Detection
 * and a persistent SQLite face embedding store (nanocloud_faces.db).
 *
 * Workflow before uploading a photo:
 *   1. Detect all faces via ML Kit (accurate mode + landmarks).
 *   2. Compute a compact L2-normalized descriptor from each face crop + landmark ratios.
 *   3. Match against stored faces via cosine similarity (>= 0.82); reuse existing face_id
 *      or allocate a new persistent ID (f_001, f_002, ...).
 *   4. Return comma-separated IDs so captions carry |faces:f_001,f_004 for PC & Mobile search.
 */
class NanoCloudFaceEngine private constructor(private val context: Context) {

    data class FaceProfile(
        val id: String,
        val name: String,
        val thumbMsgId: Long,
        val sampleCount: Int,
        val phone: String = "",
        val email: String = "",
        val address: String = "",
        val relationship: String = "",
        val birthday: String = "",
        val notes: String = ""
    )

    private val dbHelper = FaceDbHelper(context.applicationContext)
    private val detector by lazy {
        val opts = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setMinFaceSize(0.08f)
            .build()
        FaceDetection.getClient(opts)
    }

    suspend fun detectAndAssignFaceIds(imageUri: Uri): List<String> = withContext(Dispatchers.Default) {
        val bitmap = decodeScaledBitmap(imageUri, 1024) ?: return@withContext emptyList()
        try {
            val faces = detectFaces(bitmap)
            if (faces.isEmpty()) return@withContext emptyList()
            val assigned = linkedSetOf<String>()
            for (face in faces) {
                val vec = extractFaceDescriptor(bitmap, face) ?: continue
                val id = matchOrCreateFace(vec)
                assigned.add(id)
            }
            assigned.toList()
        } catch (_: Exception) {
            emptyList()
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun detectAndAssignFaceIdsForMedia(uri: Uri, mimeType: String?): List<String> {
        val mt = (mimeType ?: "").lowercase(Locale.US)
        return if (mt.startsWith("video/")) {
            detectAndAssignFaceIdsFromVideo(uri)
        } else if (mt.startsWith("image/") || mt.isEmpty()) {
            detectAndAssignFaceIds(uri)
        } else {
            emptyList()
        }
    }

    /**
     * Extracts up to 4 representative keyframes (15%, 40%, 65%, 85%) from a video via
     * MediaMetadataRetriever and assigns persistent comma-separated Face IDs.
     */
    suspend fun detectAndAssignFaceIdsFromVideo(videoUri: Uri): List<String> = withContext(Dispatchers.Default) {
        val mmr = MediaMetadataRetriever()
        val assigned = linkedSetOf<String>()
        try {
            mmr.setDataSource(context, videoUri)
            val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val fractions = if (durMs > 2_000L) listOf(0.15, 0.40, 0.65, 0.85) else listOf(0.5)
            for (frac in fractions) {
                val timeUs = (durMs * frac * 1000.0).toLong().coerceAtLeast(0L)
                val frame = mmr.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
                try {
                    val faces = detectFaces(frame)
                    for (face in faces) {
                        val vec = extractFaceDescriptor(frame, face) ?: continue
                        assigned.add(matchOrCreateFace(vec))
                    }
                } finally {
                    frame.recycle()
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { mmr.release() }
        }
        assigned.toList()
    }

    fun renameFace(faceId: String, displayName: String): Boolean {
        val cleanId = faceId.trim()
        val cleanName = displayName.trim()
        if (cleanId.isEmpty() || cleanName.isEmpty()) return false
        val cv = ContentValues().apply {
            put("name", cleanName)
            put("updated_at", System.currentTimeMillis())
        }
        return dbHelper.writableDatabase.update("faces", cv, "id = ?", arrayOf(cleanId)) > 0
    }

    fun updateProfile(
        faceId: String,
        name: String,
        phone: String,
        email: String,
        address: String,
        relationship: String,
        birthday: String,
        notes: String
    ): Boolean {
        val cleanId = faceId.trim()
        if (cleanId.isEmpty()) return false
        val cleanName = name.trim().ifEmpty { cleanId }
        val cv = ContentValues().apply {
            put("name", cleanName)
            put("phone", phone.trim())
            put("email", email.trim())
            put("address", address.trim())
            put("relationship", relationship.trim())
            put("birthday", birthday.trim())
            put("notes", notes.trim())
            put("updated_at", System.currentTimeMillis())
        }
        return dbHelper.writableDatabase.update("faces", cv, "id = ?", arrayOf(cleanId)) > 0
    }

    fun clearAll() {
        dbHelper.writableDatabase.delete("faces", null, null)
    }

    fun listProfiles(): List<FaceProfile> {
        val out = mutableListOf<FaceProfile>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT id, name, thumb_msg_id, sample_count, " +
                "COALESCE(phone, ''), COALESCE(email, ''), COALESCE(address, ''), " +
                "COALESCE(relationship, ''), COALESCE(birthday, ''), COALESCE(notes, '') " +
                "FROM faces ORDER BY sample_count DESC, name ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    FaceProfile(
                        id = c.getString(0),
                        name = c.getString(1),
                        thumbMsgId = c.getLong(2),
                        sampleCount = c.getInt(3),
                        phone = c.getString(4),
                        email = c.getString(5),
                        address = c.getString(6),
                        relationship = c.getString(7),
                        birthday = c.getString(8),
                        notes = c.getString(9)
                    )
                )
            }
        }
        return out
    }

    /**
     * Exports #map_faces JSON payload compatible with PC (pc-v2/src/index-store.js).
     */
    fun exportFacesMapJson(): String {
        val root = JSONObject()
        root.put("version", 2)
        root.put("savedAt", System.currentTimeMillis())
        val arr = JSONArray()
        dbHelper.readableDatabase.rawQuery(
            "SELECT id, name, thumb_msg_id, sample_count, vector, " +
                "COALESCE(phone, ''), COALESCE(email, ''), COALESCE(address, ''), " +
                "COALESCE(relationship, ''), COALESCE(birthday, ''), COALESCE(notes, '') FROM faces",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val obj = JSONObject()
                obj.put("id", c.getString(0))
                obj.put("name", c.getString(1))
                obj.put("thumbMsgId", c.getLong(2))
                obj.put("count", c.getInt(3))
                obj.put("vector", c.getString(4))
                obj.put("phone", c.getString(5))
                obj.put("email", c.getString(6))
                obj.put("address", c.getString(7))
                obj.put("relationship", c.getString(8))
                obj.put("birthday", c.getString(9))
                obj.put("notes", c.getString(10))
                arr.put(obj)
            }
        }
        root.put("faces", arr)
        return root.toString()
    }

    /**
     * Imports remote #map_faces JSON from Telegram so renamed people, profile details & IDs sync across devices.
     */
    fun importFacesMapJson(json: String) {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return
        val arr = root.optJSONArray("faces") ?: return
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                if (id.isEmpty()) continue
                val cv = ContentValues().apply {
                    put("id", id)
                    put("name", obj.optString("name", id))
                    put("thumb_msg_id", obj.optLong("thumbMsgId", 0L))
                    put("sample_count", obj.optInt("count", 1))
                    put("vector", obj.optString("vector", ""))
                    put("phone", obj.optString("phone", ""))
                    put("email", obj.optString("email", ""))
                    put("address", obj.optString("address", ""))
                    put("relationship", obj.optString("relationship", ""))
                    put("birthday", obj.optString("birthday", ""))
                    put("notes", obj.optString("notes", ""))
                    put("updated_at", System.currentTimeMillis())
                }
                db.insertWithOnConflict("faces", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private suspend fun detectFaces(bitmap: Bitmap): List<Face> =
        suspendCancellableCoroutine { cont ->
            val img = InputImage.fromBitmap(bitmap, 0)
            detector.process(img)
                .addOnSuccessListener { list -> if (cont.isActive) cont.resume(list) }
                .addOnFailureListener { if (cont.isActive) cont.resume(emptyList()) }
        }

    private fun extractFaceDescriptor(bitmap: Bitmap, face: Face): FloatArray? {
        val box = face.boundingBox
        val safe = Rect(
            box.left.coerceIn(0, bitmap.width - 1),
            box.top.coerceIn(0, bitmap.height - 1),
            box.right.coerceIn(1, bitmap.width),
            box.bottom.coerceIn(1, bitmap.height)
        )
        if (safe.width() < 24 || safe.height() < 24) return null

        val crop = Bitmap.createBitmap(bitmap, safe.left, safe.top, safe.width(), safe.height())
        val grid = Bitmap.createScaledBitmap(crop, 8, 8, true)
        crop.recycle()

        val vec = FloatArray(72)
        var idx = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                val px = grid.getPixel(x, y)
                val r = ((px shr 16) and 0xFF) / 255f
                val g = ((px shr 8) and 0xFF) / 255f
                val b = (px and 0xFF) / 255f
                vec[idx++] = 0.299f * r + 0.587f * g + 0.114f * b
            }
        }
        grid.recycle()

        // Append normalized geometric landmark ratios for better pose stability.
        val w = safe.width().toFloat().coerceAtLeast(1f)
        val h = safe.height().toFloat().coerceAtLeast(1f)
        val landmarks = listOf(
            FaceLandmark.LEFT_EYE,
            FaceLandmark.RIGHT_EYE,
            FaceLandmark.NOSE_BASE,
            FaceLandmark.MOUTH_BOTTOM
        )
        for (lmType in landmarks) {
            val pt = face.getLandmark(lmType)?.position
            vec[idx++] = if (pt != null) (pt.x - safe.left) / w else 0.5f
            vec[idx++] = if (pt != null) (pt.y - safe.top) / h else 0.5f
        }
        return normalizeL2(vec)
    }

    @Synchronized
    private fun matchOrCreateFace(candidate: FloatArray): String {
        val db = dbHelper.writableDatabase
        var bestId: String? = null
        var bestSim = -1f
        var bestCount = 1
        var bestVec: FloatArray? = null

        db.rawQuery("SELECT id, vector, sample_count FROM faces", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                val raw = c.getString(1)
                val count = c.getInt(2).coerceAtLeast(1)
                val stored = decodeVector(raw) ?: continue
                val sim = cosineSimilarity(candidate, stored)
                if (sim > bestSim) {
                    bestSim = sim
                    bestId = id
                    bestCount = count
                    bestVec = stored
                }
            }
        }

        if (bestId != null && bestSim >= MATCH_THRESHOLD && bestVec != null) {
            val updated = FloatArray(candidate.size) { i ->
                (bestVec!![i] * bestCount + candidate[i]) / (bestCount + 1)
            }
            val cv = ContentValues().apply {
                put("vector", encodeVector(normalizeL2(updated)))
                put("sample_count", bestCount + 1)
                put("updated_at", System.currentTimeMillis())
            }
            db.update("faces", cv, "id = ?", arrayOf(bestId))
            return bestId!!
        }

        val nextNum = countFaces(db) + 1
        val newId = String.format(Locale.US, "f_%03d", nextNum)
        val cv = ContentValues().apply {
            put("id", newId)
            put("name", newId)
            put("thumb_msg_id", 0L)
            put("sample_count", 1)
            put("vector", encodeVector(candidate))
            put("updated_at", System.currentTimeMillis())
        }
        db.insert("faces", null, cv)
        return newId
    }

    private fun countFaces(db: SQLiteDatabase): Int {
        db.rawQuery("SELECT COUNT(*) FROM faces", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    private fun decodeScaledBitmap(uri: Uri, maxDim: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            var sample = 1
            while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        } catch (_: Exception) {
            null
        }
    }

    private class FaceDbHelper(context: Context) :
        SQLiteOpenHelper(context, "nanocloud_faces.db", null, 2) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS faces (" +
                    "id TEXT PRIMARY KEY, " +
                    "name TEXT NOT NULL, " +
                    "thumb_msg_id INTEGER DEFAULT 0, " +
                    "sample_count INTEGER DEFAULT 1, " +
                    "vector TEXT NOT NULL, " +
                    "phone TEXT DEFAULT '', " +
                    "email TEXT DEFAULT '', " +
                    "address TEXT DEFAULT '', " +
                    "relationship TEXT DEFAULT '', " +
                    "birthday TEXT DEFAULT '', " +
                    "notes TEXT DEFAULT '', " +
                    "updated_at INTEGER NOT NULL)"
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            onCreate(db)
            if (oldVersion < 2) {
                val columns = listOf("phone", "email", "address", "relationship", "birthday", "notes")
                for (col in columns) {
                    runCatching { db.execSQL("ALTER TABLE faces ADD COLUMN $col TEXT DEFAULT ''") }
                }
            }
        }
    }

    companion object {
        private const val MATCH_THRESHOLD = 0.88f

        @Volatile
        private var instance: NanoCloudFaceEngine? = null

        fun getInstance(context: Context): NanoCloudFaceEngine {
            return instance ?: synchronized(this) {
                instance ?: NanoCloudFaceEngine(context.applicationContext).also { instance = it }
            }
        }

        private fun normalizeL2(vec: FloatArray): FloatArray {
            var sum = 0f
            for (v in vec) sum += v * v
            val norm = sqrt(sum).coerceAtLeast(1e-6f)
            return FloatArray(vec.size) { vec[it] / norm }
        }

        private fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
            if (a.size != b.size) return -1f
            var dot = 0f
            for (i in a.indices) dot += a[i] * b[i]
            return dot
        }

        private fun encodeVector(vec: FloatArray): String {
            return vec.joinToString(",") { String.format(Locale.US, "%.4f", it) }
        }

        private fun decodeVector(raw: String?): FloatArray? {
            if (raw.isNullOrBlank()) return null
            val parts = raw.split(',')
            if (parts.isEmpty()) return null
            return FloatArray(parts.size) { i -> parts[i].toFloatOrNull() ?: 0f }
        }
    }
}
