package com.reiux.lumen.ui

import android.content.Context
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.memory.MemoryCache
import coil3.request.Options
import com.reiux.lumen.data.network.GooglePhotosWebClient
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import okio.FileSystem
import okio.Path.Companion.toOkioPath

/**
 * Small bounded disk cache for authenticated G-photos images (thumbnails and previews).
 *
 * Coil cannot cache responses that come from a custom fetcher reliably, so the bytes are stored
 * here under a hash of the URL. The directory starts with "lumen_" so the existing cache
 * clearing in Settings > Storage removes it together with the TeleDrive caches.
 */
internal class GPhotosImageCache(
    private val dir: File,
    private val maxBytes: Long = 192L * 1024L * 1024L
) {
    private var knownBytes = -1L

    fun cachedFile(url: String): File? =
        fileFor(url).takeIf { it.isFile && it.length() > 0 }

    @Synchronized
    fun store(url: String, bytes: ByteArray) {
        dir.mkdirs()
        val target = fileFor(url)
        val temp = File(dir, target.name + ".tmp")
        val replaced = if (target.exists()) target.length() else 0L
        val written = runCatching {
            temp.writeBytes(bytes)
            if (target.exists()) target.delete()
            temp.renameTo(target)
        }.onFailure { temp.delete() }.isSuccess
        if (!written) return
        if (knownBytes < 0) {
            knownBytes = dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
        } else {
            knownBytes += bytes.size - replaced
        }
        if (knownBytes > maxBytes) trim()
    }

    @Synchronized
    fun clear() {
        dir.deleteRecursively()
        knownBytes = -1L
    }

    private fun fileFor(url: String): File {
        val digest = MessageDigest.getInstance("MD5").digest(url.toByteArray())
        val name = digest.joinToString("") { "%02x".format(it) }
        return File(dir, name)
    }

    private fun trim() {
        val files = dir.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total <= maxBytes * 8 / 10) break
            total -= file.length()
            file.delete()
        }
        knownBytes = total
    }
}

/** Loads G-photos image URLs with the account's web session and caches them on disk. */
internal class AuthenticatedPhotosFetcher(
    private val url: String,
    private val webClient: GooglePhotosWebClient,
    private val emailProvider: () -> String?,
    private val cache: GPhotosImageCache
) : Fetcher {
    override suspend fun fetch(): FetchResult? = withContext(Dispatchers.IO) {
        cache.cachedFile(url)?.let { file ->
            return@withContext SourceFetchResult(
                source = ImageSource(file.toOkioPath(), FileSystem.SYSTEM),
                mimeType = null,
                dataSource = DataSource.DISK
            )
        }
        val email = emailProvider()
        val client = if (!email.isNullOrBlank()) webClient.httpClientFor(email) else OkHttpClient()
        val request = Request.Builder().url(url).get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code} loading $url")
            }
            val body = response.body ?: throw IllegalStateException("Empty image body")
            val bytes = body.source().readByteArray()
            val mimeType = body.contentType()?.let { "${it.type}/${it.subtype}" }
            cache.store(url, bytes)
            val cached = cache.cachedFile(url)
            SourceFetchResult(
                source = if (cached != null) {
                    ImageSource(cached.toOkioPath(), FileSystem.SYSTEM)
                } else {
                    ImageSource(Buffer().apply { write(bytes) }, FileSystem.SYSTEM)
                },
                mimeType = mimeType,
                dataSource = if (cached != null) DataSource.DISK else DataSource.NETWORK
            )
        }
    }

    class Factory(
        private val webClient: GooglePhotosWebClient,
        private val emailProvider: () -> String?,
        private val cache: GPhotosImageCache
    ) : Fetcher.Factory<coil3.Uri> {
        override fun create(data: coil3.Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            val raw = data.toString()
            if (!raw.startsWith("https://") && !raw.startsWith("http://")) return null
            return AuthenticatedPhotosFetcher(raw, webClient, emailProvider, cache)
        }
    }
}

/** Builds the singleton G-photos image loader (memory cache + [GPhotosImageCache]). */
internal fun buildGPhotosImageLoader(
    context: Context,
    webClient: GooglePhotosWebClient,
    emailProvider: () -> String?
): ImageLoader {
    val cache = GPhotosImageCache(File(context.cacheDir, "lumen_gphotos_fetcher_cache"))
    return ImageLoader.Builder(context)
        .memoryCache {
            MemoryCache.Builder()
                .maxSizePercent(context, 0.12)
                .build()
        }
        .components {
            add(AuthenticatedPhotosFetcher.Factory(webClient, emailProvider, cache))
        }
        .build()
}
