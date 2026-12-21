package com.reiux.lumen.data.network

import android.content.Context
import android.content.SharedPreferences
import com.reiux.lumen.data.model.GoogleAccount
import com.reiux.lumen.util.LumenLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class WebSessionAuthRequiredException(
    val email: String,
    message: String = "Connect Google Photos web session for $email"
) : IOException(message)

enum class WebLibrarySource(val code: Int) {
    LIBRARY(1),
    ARCHIVE(2),
    ALL(3)
}

enum class GPhotosVideoQuality(
    val label: String,
    val subtitle: String,
    val formatSuffix: String
) {
    AUTO("Auto", "Balanced speed & clarity (recommended)", "=m22"),
    P144("144p", "Lowest resolution · most data saved", "=m17"),
    P240("240p", "Very low resolution", "=m36"),
    SD_360("360p", "Data saver", "=m18"),
    SD_480("480p", "SD", "=m59"),
    HD_720("720p", "HD · fast start", "=m22"),
    HD_1080("1080p", "Full HD", "=m37"),
    ORIGINAL("Original", "Original quality upload", "=dv");

    companion object {
        fun fromLabel(value: String?): GPhotosVideoQuality =
            entries.firstOrNull {
                it.label.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true)
            } ?: AUTO
    }
}

data class GooglePhotosWebItem(
    val mediaKey: String,
    val dedupKey: String,
    val thumbUrl: String,
    val width: Int,
    val height: Int,
    val timestampMs: Long,
    val creationTimestampMs: Long,
    val durationMs: Long?,
    val isFavorite: Boolean,
    val isArchived: Boolean,
    val isLivePhoto: Boolean,
    val geoLocationName: String?,
    val descriptionShort: String?,
    val isOwned: Boolean = true
) {
    val isVideo: Boolean get() = durationMs != null && durationMs > 0L

    fun gridThumbUrl(sizePx: Int = 480): String =
        if (thumbUrl.isBlank()) "" else "$thumbUrl=w$sizePx-h$sizePx-c-no"

    fun previewImageUrl(maxPx: Int = 1920): String =
        if (thumbUrl.isBlank()) "" else "$thumbUrl=w$maxPx-h$maxPx-no"

    fun streamVideoFallbackUrl(): String =
        if (thumbUrl.isBlank()) "" else "$thumbUrl=m22"
}

data class GooglePhotosWebAlbum(
    val mediaKey: String,
    val title: String,
    val thumbUrl: String,
    val itemCount: Int,
    val isShared: Boolean,
    val authKey: String? = null
) {
    fun coverThumbUrl(sizePx: Int = 520): String =
        if (thumbUrl.isBlank()) "" else "$thumbUrl=w$sizePx-h$sizePx-c-no"
}

data class GooglePhotosWebPage(
    val items: List<GooglePhotosWebItem>,
    val nextPageId: String?,
    val albumTitle: String? = null
)

data class GooglePhotosAlbumsPage(
    val albums: List<GooglePhotosWebAlbum>,
    val nextPageId: String?
)

data class GooglePhotosQuota(
    val totalUsedBytes: Long,
    val totalAvailableBytes: Long,
    val usedByPhotosBytes: Long
)

data class GooglePhotosItemDetails(
    val mediaKey: String,
    val dedupKey: String,
    val fileName: String?,
    val description: String?,
    val sizeBytes: Long?,
    val width: Int?,
    val height: Int?,
    val timestampMs: Long?,
    val timezoneOffsetSeconds: Int?,
    val downloadUrl: String?,
    val downloadOriginalUrl: String?,
    val cameraInfo: String?,
    val locationName: String?,
    val latitude: Double?,
    val longitude: Double?,
    val durationMs: Long?,
    val isFavorite: Boolean,
    val isArchived: Boolean,
    val albumTitles: List<String>,
    val spaceTakenBytes: Long?,
    val isOriginalQuality: Boolean?,
    val savedToYourPhotos: Boolean
)

private data class WizGlobalData(
    val email: String,
    val at: String,
    val fSid: String,
    val bl: String,
    val path: String,
    val rapt: String?
)

private class AccountWebCookieJar(
    private val prefs: SharedPreferences,
    private val accountKey: String
) : CookieJar {
    private val lock = Any()
    private var cache: MutableList<Cookie>? = null

    private fun ensureLoaded(): MutableList<Cookie> {
        cache?.let { return it }
        val raw = prefs.getString(accountKey, null)
        val parsed = mutableListOf<Cookie>()
        if (!raw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(raw)
                val now = System.currentTimeMillis()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val expiresAt = obj.optLong("expiresAt", Long.MAX_VALUE)
                    if (expiresAt <= now) continue
                    val builder = Cookie.Builder()
                        .name(obj.optString("name"))
                        .value(obj.optString("value"))
                        .path(obj.optString("path", "/"))
                    val domain = obj.optString("domain")
                    if (obj.optBoolean("hostOnly", false)) builder.hostOnlyDomain(domain) else builder.domain(domain)
                    if (expiresAt != Long.MAX_VALUE) builder.expiresAt(expiresAt)
                    if (obj.optBoolean("secure", false)) builder.secure()
                    if (obj.optBoolean("httpOnly", false)) builder.httpOnly()
                    parsed.add(builder.build())
                }
            }
        }
        cache = parsed
        return parsed
    }

    private fun persistLocked(cookies: List<Cookie>) {
        val arr = JSONArray()
        for (c in cookies) {
            arr.put(
                JSONObject().apply {
                    put("name", c.name)
                    put("value", c.value)
                    put("domain", c.domain)
                    put("path", c.path)
                    put("expiresAt", c.expiresAt)
                    put("secure", c.secure)
                    put("httpOnly", c.httpOnly)
                    put("hostOnly", c.hostOnly)
                }
            )
        }
        prefs.edit().putString(accountKey, arr.toString()).apply()
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        synchronized(lock) {
            val list = ensureLoaded()
            val now = System.currentTimeMillis()
            for (c in cookies) {
                list.removeAll { it.name == c.name && it.domain == c.domain && it.path == c.path }
                if (c.expiresAt > now) {
                    list.add(c)
                }
            }
            persistLocked(list)
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(lock) {
        val now = System.currentTimeMillis()
        ensureLoaded().filter { it.expiresAt > now && it.matches(url) }
    }

    fun hasSessionCookies(): Boolean = synchronized(lock) {
        val photosUrl = "https://photos.google.com/".toHttpUrlOrNull() ?: return@synchronized false
        loadForRequest(photosUrl).any {
            it.name == "SID" || it.name == "__Secure-1PSID" || it.name == "__Secure-3PSID"
        }
    }

    fun saveRawHeaderCookies(urlString: String, rawCookieHeader: String) {
        val url = urlString.toHttpUrlOrNull() ?: return
        val parsed = rawCookieHeader.split(";")
            .mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) null else {
                    val name = part.substring(0, idx).trim()
                    val value = part.substring(idx + 1).trim()
                    if (name.isEmpty()) null else {
                        val domain = when {
                            url.host.endsWith("googleusercontent.com") -> "googleusercontent.com"
                            url.host.endsWith("google.com") -> "google.com"
                            else -> url.host
                        }
                        Cookie.Builder()
                            .name(name)
                            .value(value)
                            .domain(domain)
                            .path("/")
                            .secure()
                            .build()
                    }
                }
            }
        saveFromResponse(url, parsed)
    }

    fun clear() {
        synchronized(lock) {
            cache = mutableListOf()
            prefs.edit().remove(accountKey).apply()
        }
    }
}

/**
 * Client for Google Photos Website (`photos.google.com/_/PhotosUi/data/batchexecute`) supporting
 * multi-account web session cookies bridged from GMS master tokens or interactive WebView cookies.
 */
class GooglePhotosWebClient(context: Context) {

    private val cookiePrefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(COOKIE_PREFS_NAME, Context.MODE_PRIVATE)
    private val cookieJars = ConcurrentHashMap<String, AccountWebCookieJar>()
    private val sharedConnectionPool = okhttp3.ConnectionPool(16, 5, TimeUnit.MINUTES)
    private val sharedDispatcher = okhttp3.Dispatcher().apply {
        maxRequests = 48
        maxRequestsPerHost = 16
    }
    private val httpClients = ConcurrentHashMap<String, OkHttpClient>()
    private val sessions = ConcurrentHashMap<String, WizGlobalData>()
    private val sessionLocks = ConcurrentHashMap<String, Mutex>()
    private val resolvedVideoCache = ConcurrentHashMap<String, List<String>>()

    private fun cookieJarFor(email: String): AccountWebCookieJar {
        val key = emailKey(email)
        return cookieJars.computeIfAbsent(key) { AccountWebCookieJar(cookiePrefs, key) }
    }

    fun httpClientFor(email: String): OkHttpClient {
        val key = emailKey(email)
        return httpClients.computeIfAbsent(key) {
            OkHttpClient.Builder()
                .cookieJar(cookieJarFor(email))
                .connectionPool(sharedConnectionPool)
                .dispatcher(sharedDispatcher)
                .followRedirects(true)
                .followSslRedirects(true)
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .build()
        }
    }

    fun cookieHeaderFor(email: String, url: String): String {
        val parsed = url.toHttpUrlOrNull() ?: return ""
        val cookies = cookieJarFor(email).loadForRequest(parsed)
        return cookies.joinToString("; ") { "${it.name}=${it.value}" }
    }

    fun importWebViewCookies(email: String, cookiesByUrl: Map<String, String>) {
        val jar = cookieJarFor(email)
        cookiesByUrl.forEach { (url, header) ->
            jar.saveRawHeaderCookies(url, header)
        }
        sessions.remove(email.lowercase())
    }

    fun invalidateSession(email: String, clearCookiesToo: Boolean = false) {
        sessions.remove(email.lowercase())
        if (clearCookiesToo) {
            cookieJarFor(email).clear()
        }
    }

    fun clearCachedSessions() {
        sessions.clear()
        resolvedVideoCache.clear()
    }

    private suspend fun ensureSession(account: GoogleAccount, forceRefresh: Boolean = false): WizGlobalData =
        withContext(Dispatchers.IO) {
            val cacheKey = account.email.lowercase()
            if (!forceRefresh) {
                sessions[cacheKey]?.let { return@withContext it }
            }
            val mutex = sessionLocks.computeIfAbsent(cacheKey) { Mutex() }
            mutex.withLock {
                if (!forceRefresh) {
                    sessions[cacheKey]?.let { return@withLock it }
                }
                val jar = cookieJarFor(account.email)
                val client = httpClientFor(account.email)

                if (!forceRefresh && jar.hasSessionCookies()) {
                    try {
                        val existing = fetchWizGlobalData(client, account.email)
                        sessions[cacheKey] = existing
                        return@withLock existing
                    } catch (e: WebSessionAuthRequiredException) {
                        LumenLogger.d(TAG, "Saved web cookies expired for ${account.email}, refreshing...")
                    } catch (e: Exception) {
                        LumenLogger.w(TAG) { "Failed loading Photos page with saved cookies: ${e.message}" }
                    }
                }

                // Attempt automatic web session bridge from the account's masterToken via Google weblogin
                if (account.masterToken.isNotBlank()) {
                    val bridged = runCatching { bridgeWebSessionViaMasterToken(account, client) }
                        .onFailure { LumenLogger.w(TAG) { "Weblogin bridge failed for ${account.email}: ${it.message}" } }
                        .getOrNull()
                    if (bridged != null) {
                        sessions[cacheKey] = bridged
                        return@withLock bridged
                    }
                }

                throw WebSessionAuthRequiredException(account.email)
            }
        }

    private fun bridgeWebSessionViaMasterToken(account: GoogleAccount, webClient: OkHttpClient): WizGlobalData {
        val authClient = webClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
        val formBody = FormBody.Builder()
            .add("accountType", "HOSTED_OR_GOOGLE")
            .add("Email", account.email)
            .add("Token", account.masterToken)
            .add("androidId", account.androidId.ifEmpty { "0000000000000000" })
            .add("service", "weblogin:continue=https://photos.google.com/")
            .add("source", "android")
            .add("app", GoogleAuthClient.GOOGLE_PHOTOS_PKG)
            .add("callerPkg", GoogleAuthClient.GOOGLE_PHOTOS_PKG)
            .add("callerSig", GoogleAuthClient.GOOGLE_PHOTOS_SIG)
            .add("client_sig", GoogleAuthClient.GOOGLE_PHOTOS_SIG)
            .add("google_play_services_version", "240913000")
            .build()

        val authReq = Request.Builder()
            .url(GoogleAuthClient.AUTH_ENDPOINT)
            .post(formBody)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .header("User-Agent", "GoogleAuth/1.4 (Pixel XL PQ2A.190205.001)")
            .build()

        val authResp = authClient.newCall(authReq).execute().use { resp ->
            resp.body?.string().orEmpty()
        }
        val kv = mutableMapOf<String, String>()
        for (line in authResp.lines()) {
            val idx = line.indexOf('=')
            if (idx > 0) kv[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
        }
        val mergeUrl = kv["Auth"]
        if (mergeUrl.isNullOrBlank() || (!mergeUrl.startsWith("https://") && !mergeUrl.startsWith("http://"))) {
            throw WebSessionAuthRequiredException(account.email, kv["Error"] ?: "Weblogin required")
        }

        // Follow MergeSession into photos.google.com so cookies land in this account's jar
        val mergeReq = Request.Builder()
            .url(mergeUrl)
            .get()
            .header("User-Agent", WEB_USER_AGENT)
            .build()
        val finalHtml = webClient.newCall(mergeReq).execute().use { resp ->
            val finalUrl = resp.request.url.toString()
            if (!finalUrl.startsWith("https://photos.google.com")) {
                throw WebSessionAuthRequiredException(account.email, "Redirected to sign-in")
            }
            resp.body?.string().orEmpty()
        }
        return parseWizGlobalData(finalHtml, account.email)
            ?: fetchWizGlobalData(webClient, account.email)
    }

    private fun fetchWizGlobalData(client: OkHttpClient, expectedEmail: String): WizGlobalData {
        val req = Request.Builder()
            .url(PHOTOS_WEB_HOME)
            .get()
            .header("User-Agent", WEB_USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml")
            .build()
        val (finalUrl, html) = client.newCall(req).execute().use { resp ->
            resp.request.url.toString() to resp.body?.string().orEmpty()
        }
        if (!finalUrl.startsWith("https://photos.google.com") || finalUrl.contains("accounts.google.com")) {
            throw WebSessionAuthRequiredException(expectedEmail)
        }
        return parseWizGlobalData(html, expectedEmail)
            ?: throw WebSessionAuthRequiredException(expectedEmail)
    }

    private fun parseWizGlobalData(html: String, expectedEmail: String): WizGlobalData? {
        val markerIdx = html.indexOf("WIZ_global_data")
        if (markerIdx < 0) return null
        val braceStart = html.indexOf('{', markerIdx)
        if (braceStart < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        var end = -1
        for (i in braceStart until minOf(html.length, braceStart + 65_536)) {
            val ch = html[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\') {
                if (inString) escaped = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (ch == '{') depth++
                else if (ch == '}') {
                    depth--
                    if (depth == 0) {
                        end = i + 1
                        break
                    }
                }
            }
        }
        if (end <= braceStart) return null
        return runCatching {
            val json = JSONObject(html.substring(braceStart, end))
            val at = json.optString("SNlM0e")
            val fSid = json.optString("FdrFJe")
            val bl = json.optString("cfb2h")
            val path = json.optString("eptZe", "/_/PhotosUi/").ifBlank { "/_/PhotosUi/" }
            val pageEmail = json.optString("oPEP7c", expectedEmail)
            val rapt = json.optString("Dbw5Ud").takeIf { it.isNotBlank() && it != "null" }
            if (at.isBlank() || fSid.isBlank() || bl.isBlank()) return@runCatching null
            WizGlobalData(
                email = pageEmail,
                at = at,
                fSid = fSid,
                bl = bl,
                path = if (path.endsWith("/")) path else "$path/",
                rapt = rapt
            )
        }.getOrNull()
    }

    private suspend fun executeRpc(
        account: GoogleAccount,
        rpcId: String,
        payloadArray: JSONArray
    ): Any? = withContext(Dispatchers.IO) {
        var session = ensureSession(account, forceRefresh = false)
        for (attempt in 0..1) {
            try {
                val client = httpClientFor(account.email)
                val innerTuple = JSONArray().apply {
                    put(rpcId)
                    put(payloadArray.toString())
                    put(JSONObject.NULL)
                    put("generic")
                }
                val outerBatch = JSONArray().apply {
                    put(JSONArray().apply { put(innerTuple) })
                }

                val bodyString = "f.req=${enc(outerBatch.toString())}&at=${enc(session.at)}&"
                val queryBuilder = StringBuilder()
                    .append("rpcids=").append(enc(rpcId))
                    .append("&source-path=").append(enc("/"))
                    .append("&f.sid=").append(enc(session.fSid))
                    .append("&bl=").append(enc(session.bl))
                    .append("&pageId=none&rt=c")
                session.rapt?.let { queryBuilder.append("&rapt=").append(enc(it)) }

                val url = "https://photos.google.com${session.path}data/batchexecute?$queryBuilder"
                val req = Request.Builder()
                    .url(url)
                    .post(bodyString.toRequestBody("application/x-www-form-urlencoded;charset=UTF-8".toMediaType()))
                    .header("User-Agent", WEB_USER_AGENT)
                    .header("Origin", "https://photos.google.com")
                    .header("Referer", PHOTOS_WEB_HOME)
                    .build()

                val respText = client.newCall(req).execute().use { resp ->
                    if (resp.code == 401 || resp.code == 403) {
                        throw SessionExpiredException("HTTP ${resp.code}")
                    }
                    if (!resp.isSuccessful) {
                        throw IOException("Google Photos RPC $rpcId failed: HTTP ${resp.code}")
                    }
                    resp.body?.string().orEmpty()
                }

                val wrbLine = respText.lines().firstOrNull { it.contains("wrb.fr") }
                    ?: throw SessionExpiredException("Missing wrb.fr envelope for $rpcId")
                val arr = JSONArray(wrbLine)
                val envelope = arr.optJSONArray(0) ?: throw IOException("Malformed envelope for $rpcId")
                val payloadJsonStr = envelope.optString(2, "")
                if (payloadJsonStr.isBlank() || payloadJsonStr == "null") {
                    val errStatus = envelope.opt(5)
                    val code = (errStatus as? JSONArray)?.optInt(0) ?: (errStatus as? Number)?.toInt()
                    if (code != null) {
                        throw IOException("Google Photos returned error $code for $rpcId")
                    }
                    return@withContext null
                }
                return@withContext org.json.JSONTokener(payloadJsonStr).nextValue()
            } catch (e: SessionExpiredException) {
                if (attempt == 0) {
                    session = ensureSession(account, forceRefresh = true)
                    continue
                }
                throw WebSessionAuthRequiredException(account.email, e.message ?: "Session expired")
            }
        }
        null
    }

    suspend fun getLibraryTimeline(
        account: GoogleAccount,
        pageId: String? = null,
        source: WebLibrarySource = WebLibrarySource.LIBRARY,
        pageSize: Int = 200
    ): GooglePhotosWebPage {
        val payload = JSONArray().apply {
            put(pageId ?: JSONObject.NULL)
            put(JSONObject.NULL)
            put(pageSize)
            put(JSONObject.NULL)
            put(1)
            put(source.code)
        }
        val data = executeRpc(account, "lcxiM", payload) as? JSONArray
            ?: return GooglePhotosWebPage(emptyList(), null)
        val rawItems = data.optJSONArray(0)
        val next = data.optString(1).takeIf { it.isNotBlank() && it != "null" }
        return GooglePhotosWebPage(
            items = parseItemList(rawItems),
            nextPageId = next
        )
    }

    suspend fun searchMedia(
        account: GoogleAccount,
        query: String,
        pageId: String? = null
    ): GooglePhotosWebPage {
        val payload = JSONArray().apply {
            put(query)
            put(JSONObject.NULL)
            put(pageId ?: JSONObject.NULL)
        }
        val data = executeRpc(account, "EzkLib", payload) as? JSONArray
            ?: return GooglePhotosWebPage(emptyList(), null)
        return parseGenericPage(data)
    }

    suspend fun getFavorites(account: GoogleAccount, pageId: String? = null): GooglePhotosWebPage {
        val payload = JSONArray().apply {
            put("Favorites")
            put(JSONArray().apply {
                put(JSONArray().apply {
                    put(5)
                    put("8")
                    put(0)
                    put(9)
                })
            })
            put(pageId ?: JSONObject.NULL)
        }
        val data = executeRpc(account, "EzkLib", payload) as? JSONArray
            ?: return GooglePhotosWebPage(emptyList(), null)
        return parseGenericPage(data)
    }

    suspend fun getRecentlyAdded(account: GoogleAccount, pageId: String? = null): GooglePhotosWebPage {
        val payload = JSONArray().apply {
            put("")
            put(JSONArray().apply {
                put(JSONArray().apply {
                    put(4)
                    put("ra")
                    put(0)
                    put(0)
                })
            })
            put(pageId ?: JSONObject.NULL)
        }
        val data = executeRpc(account, "EzkLib", payload) as? JSONArray
            ?: return GooglePhotosWebPage(emptyList(), null)
        return parseGenericPage(data)
    }

    suspend fun getTrash(account: GoogleAccount, pageId: String? = null): GooglePhotosWebPage {
        val payload = JSONArray().apply { put(pageId ?: JSONObject.NULL) }
        val data = executeRpc(account, "zy0IHe", payload) as? JSONArray
            ?: return GooglePhotosWebPage(emptyList(), null)
        return parseGenericPage(data)
    }

    suspend fun getAlbums(
        account: GoogleAccount,
        pageId: String? = null,
        pageSize: Int = 100
    ): GooglePhotosAlbumsPage {
        val payload = JSONArray().apply {
            put(pageId ?: JSONObject.NULL)
            put(JSONObject.NULL)
            put(JSONObject.NULL)
            put(JSONObject.NULL)
            put(1)
            put(JSONObject.NULL)
            put(JSONObject.NULL)
            put(pageSize)
            put(JSONArray().apply { put(2) })
            put(5)
        }
        val data = executeRpc(account, "Z5xsfc", payload) as? JSONArray
            ?: return GooglePhotosAlbumsPage(emptyList(), null)
        val rawAlbums = data.optJSONArray(0)
        val next = data.optString(1).takeIf { it.isNotBlank() && it != "null" }
        val list = mutableListOf<GooglePhotosWebAlbum>()
        if (rawAlbums != null) {
            for (i in 0 until rawAlbums.length()) {
                val entry = rawAlbums.optJSONArray(i) ?: continue
                val key = entry.optString(0).takeIf { it.isNotBlank() && it != "null" } ?: continue
                val thumb = entry.optJSONArray(1)?.optString(0).orEmpty()
                val ext = findExtMap(entry)
                val albumMeta = ext?.optJSONArray("72930366")
                val title = albumMeta?.optString(1)?.takeIf { it.isNotBlank() && it != "null" } ?: "Untitled Album"
                val count = albumMeta?.optInt(3, 0) ?: 0
                val shared = albumMeta?.optBoolean(4, false) ?: false
                val authKey = albumMeta?.optString(5)?.takeIf { it.isNotBlank() && it != "null" }
                list.add(
                    GooglePhotosWebAlbum(
                        mediaKey = key,
                        title = title,
                        thumbUrl = thumb,
                        itemCount = count,
                        isShared = shared,
                        authKey = authKey
                    )
                )
            }
        }
        return GooglePhotosAlbumsPage(list, next)
    }

    suspend fun getAlbumItems(
        account: GoogleAccount,
        albumMediaKey: String,
        pageId: String? = null,
        authKey: String? = null
    ): GooglePhotosWebPage {
        val payload = JSONArray().apply {
            put(albumMediaKey)
            put(pageId ?: JSONObject.NULL)
            put(JSONObject.NULL)
            put(authKey ?: JSONObject.NULL)
        }
        val data = executeRpc(account, "snAcKc", payload) as? JSONArray
            ?: return GooglePhotosWebPage(emptyList(), null)
        val rawItems = data.optJSONArray(1)
        val next = data.optString(2).takeIf { it.isNotBlank() && it != "null" }
        val albumTitle = data.optJSONArray(3)?.optString(1)?.takeIf { it.isNotBlank() && it != "null" }
        return GooglePhotosWebPage(
            items = parseItemList(rawItems),
            nextPageId = next,
            albumTitle = albumTitle
        )
    }

    suspend fun getItemDetails(
        account: GoogleAccount,
        mediaKey: String,
        albumMediaKey: String? = null,
        authKey: String? = null
    ): GooglePhotosItemDetails? {
        val basicPayload = JSONArray().apply {
            put(mediaKey)
            put(JSONObject.NULL)
            put(authKey ?: JSONObject.NULL)
            put(JSONObject.NULL)
            put(albumMediaKey ?: JSONObject.NULL)
        }
        val basic = executeRpc(account, "VrseUb", basicPayload) as? JSONArray
        val ext = runCatching {
            val extPayload = JSONArray().apply {
                put(mediaKey)
                put(1)
                put(authKey ?: JSONObject.NULL)
                put(JSONObject.NULL)
                put(1)
            }
            executeRpc(account, "fDcn4b", extPayload) as? JSONArray
        }.getOrNull()

        val row = basic?.optJSONArray(0)
        val extRow = ext?.optJSONArray(0)
        val extMap = findExtMap(row)

        val resolvedKey = row?.optString(0)?.takeIf { it.isNotBlank() } ?: extRow?.optString(0) ?: return null
        val dedup = row?.optString(3)?.takeIf { it.isNotBlank() } ?: extRow?.optString(11).orEmpty()
        val downloadUrl = basic?.optString(1)?.takeIf { it.isNotBlank() && it != "null" }
        val downloadOriginalUrl = basic?.optString(7)?.takeIf { it.isNotBlank() && it != "null" }
        val fileName = extRow?.optString(2)?.takeIf { it.isNotBlank() && it != "null" }
        val desc = extRow?.optString(1)?.takeIf { it.isNotBlank() && it != "null" }
            ?: basic?.optString(10)?.takeIf { it.isNotBlank() && it != "null" }
        val sizeBytes = extRow?.optLong(5, -1L)?.takeIf { it > 0L }
        val width = row?.optJSONArray(1)?.optInt(1)?.takeIf { it > 0 } ?: extRow?.optInt(6)?.takeIf { it > 0 }
        val height = row?.optJSONArray(1)?.optInt(2)?.takeIf { it > 0 } ?: extRow?.optInt(7)?.takeIf { it > 0 }
        val ts = row?.optLong(2, 0L)?.takeIf { it > 0L } ?: extRow?.optLong(3, 0L)?.takeIf { it > 0L }
        val timezoneOffset = row?.optInt(4, 0)?.takeIf { row.opt(4) != null }?.div(1000)
        val durationMs = extMap?.optJSONArray("76647426")?.optLong(0, -1L)?.takeIf { it > 0L }
        val isFav = extMap?.optJSONArray("163238866")?.optBoolean(0, false) ?: false
        val isArchived = row?.optBoolean(13, false) ?: false

        val spaceArray = extMap?.optJSONArray("318563170")?.optJSONArray(0)
        val spaceTaken = spaceArray?.optLong(1, -1L)?.takeIf { it >= 0L }
        val isOriginalQuality = spaceArray?.let { it.optInt(2, 0) == 2 }
        val savedToYourPhotos = run {
            val arr = row?.optJSONArray(12) ?: return@run true
            (0 until arr.length()).none { index ->
                val sub = arr.optJSONArray(index) ?: return@none false
                (0 until sub.length()).any { sub.optInt(it) == 20 }
            }
        }

        val locationName = extRow?.optJSONArray(13)?.optJSONArray(2)?.optJSONArray(0)?.optJSONArray(1)?.optJSONArray(0)?.optString(0)
            ?.takeIf { it.isNotBlank() && it != "null" }
        val coordinates = row?.optJSONArray(9)?.optJSONArray(0)
            ?: row?.optJSONArray(13)?.optJSONArray(0)
        val latitude = coordinates?.optDouble(0)?.takeIf { !it.isNaN() }
        val longitude = coordinates?.optDouble(1)?.takeIf { !it.isNaN() }
        val cameraParts = mutableListOf<String>()
        val camArr = extRow?.optJSONArray(23)
        if (camArr != null) {
            for (i in 0 until minOf(camArr.length(), 4)) {
                val part = camArr.optString(i)?.takeIf { it.isNotBlank() && it != "null" }
                if (part != null) cameraParts.add(part)
            }
        }
        val albums = mutableListOf<String>()
        val albumArr = extRow?.optJSONArray(19)
        if (albumArr != null) {
            for (i in 0 until albumArr.length()) {
                val aEntry = albumArr.optJSONArray(i) ?: continue
                val title = findExtMap(aEntry)?.optJSONArray("72930366")?.optString(1)
                if (!title.isNullOrBlank() && title != "null") albums.add(title)
            }
        }

        return GooglePhotosItemDetails(
            mediaKey = resolvedKey,
            dedupKey = dedup,
            fileName = fileName,
            description = desc,
            sizeBytes = sizeBytes,
            width = width,
            height = height,
            timestampMs = ts,
            timezoneOffsetSeconds = timezoneOffset,
            downloadUrl = downloadUrl,
            downloadOriginalUrl = downloadOriginalUrl,
            cameraInfo = cameraParts.joinToString(" · ").ifBlank { null },
            locationName = locationName,
            latitude = latitude,
            longitude = longitude,
            durationMs = durationMs,
            isFavorite = isFav,
            isArchived = isArchived,
            albumTitles = albums,
            spaceTakenBytes = spaceTaken,
            isOriginalQuality = isOriginalQuality,
            savedToYourPhotos = savedToYourPhotos
        )
    }

    suspend fun getStorageQuota(account: GoogleAccount): GooglePhotosQuota? {
        val data = executeRpc(account, "EzwWhf", JSONArray()) as? JSONArray ?: return null
        val qArr = data.optJSONArray(6) ?: return null
        val used = qArr.optLong(0, -1L)
        val avail = qArr.optLong(1, -1L)
        val photos = qArr.optLong(3, 0L)
        if (used < 0L || avail <= 0L) return null
        return GooglePhotosQuota(used, avail, photos)
    }

    suspend fun setFavorite(account: GoogleAccount, dedupKeys: List<String>, favorite: Boolean) {
        if (dedupKeys.isEmpty()) return
        val mapped = JSONArray().apply {
            dedupKeys.forEach { key ->
                put(JSONArray().apply {
                    put(JSONObject.NULL)
                    put(key)
                })
            }
        }
        val payload = JSONArray().apply {
            put(mapped)
            put(JSONArray().apply { put(if (favorite) 1 else 2) })
        }
        executeRpc(account, "Ftfh0", payload)
    }

    suspend fun setArchive(account: GoogleAccount, dedupKeys: List<String>, archived: Boolean) {
        if (dedupKeys.isEmpty()) return
        val mapped = JSONArray().apply {
            dedupKeys.forEach { key ->
                put(JSONArray().apply {
                    put(JSONObject.NULL)
                    put(JSONArray().apply { put(if (archived) 1 else 2) })
                    put(JSONArray().apply {
                        put(JSONObject.NULL)
                        put(key)
                    })
                })
            }
        }
        val payload = JSONArray().apply {
            put(mapped)
            put(JSONObject.NULL)
            put(1)
        }
        executeRpc(account, "w7TP3c", payload)
    }

    /** Updates the caption shown under the item (`AQNOFd`). */
    suspend fun setDescription(account: GoogleAccount, dedupKey: String, description: String) {
        val payload = JSONArray().apply {
            put(JSONObject.NULL)
            put(description)
            put(dedupKey)
        }
        executeRpc(account, "AQNOFd", payload)
    }

    /** Updates the taken date/time (`DaSgWe`). Timezone offset is in seconds, e.g. 19800 for GMT+5:30. */
    suspend fun setItemTimestamp(
        account: GoogleAccount,
        dedupKey: String,
        timestampMs: Long,
        timezoneOffsetSeconds: Int
    ) {
        val payload = JSONArray().apply {
            put(JSONArray().apply {
                put(JSONArray().apply {
                    put(dedupKey)
                    put(timestampMs)
                    put(timezoneOffsetSeconds)
                })
            })
        }
        executeRpc(account, "DaSgWe", payload)
    }

    /** Removes the location from items (`EtUHOe` mode `1`). */
    suspend fun deleteGeoData(account: GoogleAccount, dedupKeys: List<String>) {
        if (dedupKeys.isEmpty()) return
        val keys = JSONArray().apply {
            dedupKeys.forEach { key ->
                put(JSONArray().apply {
                    put(JSONObject.NULL)
                    put(key)
                })
            }
        }
        val payload = JSONArray().apply {
            put(keys)
            put(JSONArray().apply { put(1) })
        }
        executeRpc(account, "EtUHOe", payload)
    }

    /**
     * Sets the location of items (`EtUHOe` mode `2`). Coordinates are in Google's micro-degree
     * units; [googlePlaceId] may be empty when only a point is known.
     */
    suspend fun setGeoData(
        account: GoogleAccount,
        dedupKeys: List<String>,
        centerPoint: List<Int>,
        visiblePoint1: List<Int>,
        visiblePoint2: List<Int>,
        scale: Int,
        googlePlaceId: String
    ) {
        if (dedupKeys.isEmpty()) return
        val keys = JSONArray().apply {
            dedupKeys.forEach { key ->
                put(JSONArray().apply {
                    put(JSONObject.NULL)
                    put(key)
                })
            }
        }
        val payload = JSONArray().apply {
            put(keys)
            put(JSONArray().apply {
                put(2)
                put(JSONArray(centerPoint))
                put(JSONArray().apply {
                    put(JSONArray(visiblePoint1))
                    put(JSONArray(visiblePoint2))
                })
                put(JSONArray().apply {
                    put(JSONObject.NULL)
                    put(JSONObject.NULL)
                    put(scale)
                })
                put(googlePlaceId)
            })
        }
        executeRpc(account, "EtUHOe", payload)
    }

    suspend fun moveToTrash(account: GoogleAccount, dedupKeys: List<String>) {        if (dedupKeys.isEmpty()) return
        val payload = JSONArray().apply {
            put(JSONObject.NULL)
            put(1)
            put(JSONArray(dedupKeys))
            put(3)
        }
        executeRpc(account, "XwAOJf", payload)
    }

    suspend fun restoreFromTrash(account: GoogleAccount, dedupKeys: List<String>) {
        if (dedupKeys.isEmpty()) return
        val payload = JSONArray().apply {
            put(JSONObject.NULL)
            put(3)
            put(JSONArray(dedupKeys))
            put(2)
        }
        executeRpc(account, "XwAOJf", payload)
    }

    /**
     * Permanently deletes trashed items from Google Photos Trash (`XwAOJf` mode `2`),
     * falling back cleanly if the backend expects source flag `3` instead of `2`.
     */
    suspend fun permanentlyDeleteFromTrash(account: GoogleAccount, dedupKeys: List<String>) {
        if (dedupKeys.isEmpty()) return
        val primary = JSONArray().apply {
            put(JSONObject.NULL)
            put(2)
            put(JSONArray(dedupKeys))
            put(2)
        }
        try {
            executeRpc(account, "XwAOJf", primary)
        } catch (t: Throwable) {
            if (t is WebSessionAuthRequiredException) throw t
            val fallback = JSONArray().apply {
                put(JSONObject.NULL)
                put(2)
                put(JSONArray(dedupKeys))
                put(3)
            }
            executeRpc(account, "XwAOJf", fallback)
        }
    }

    /** Warms session & connection pool asynchronously across CDN hosts so videos start quickly. */
    suspend fun warmupConnection(account: GoogleAccount) = withContext(Dispatchers.IO) {
        runCatching { ensureSession(account) }
        val client = httpClientFor(account.email)
        listOf(
            "https://lh3.googleusercontent.com/",
            "https://photos.fife.usercontent.google.com/",
            "https://video-downloads.googleusercontent.com/"
        ).forEach { host ->
            val req = Request.Builder()
                .url(host)
                .head()
                .header("User-Agent", WEB_USER_AGENT)
                .build()
            runCatching { client.newCall(req).execute().close() }
        }
    }

    private fun videoCacheKey(email: String?, mediaKey: String, quality: GPhotosVideoQuality): String =
        "${email.orEmpty().lowercase()}:$mediaKey:${quality.name}"

    fun getCachedVideoStreamUrls(
        accountEmail: String?,
        item: GooglePhotosWebItem,
        quality: GPhotosVideoQuality
    ): List<String> {
        val key = videoCacheKey(accountEmail, item.mediaKey, quality)
        val cached = resolvedVideoCache[key]
        val fast = buildFastVideoStreamUrls(item, quality)
        return if (cached.isNullOrEmpty()) fast else (cached + fast).distinct()
    }

    /**
     * Returns direct progressive MP4 stream URLs ordered by [quality].
     */
    fun buildFastVideoStreamUrls(
        item: GooglePhotosWebItem,
        quality: GPhotosVideoQuality
    ): List<String> = buildFastStreamUrls(item, quality)

    suspend fun prefetchVideoUrls(
        account: GoogleAccount,
        item: GooglePhotosWebItem,
        quality: GPhotosVideoQuality = GPhotosVideoQuality.AUTO
    ): List<String> = withContext(Dispatchers.IO) {
        val key = videoCacheKey(account.email, item.mediaKey, quality)
        resolvedVideoCache[key]?.let { if (it.isNotEmpty()) return@withContext it }

        val candidates = resolveFallbackVideoUrls(account, item, quality, forceRefresh = false)
        if (candidates.isEmpty()) return@withContext emptyList()

        val client = httpClientFor(account.email)
        val verifiedFirst = resolveFirstWorkingRedirect(client, candidates)
        val ordered = if (verifiedFirst != null) {
            (listOf(verifiedFirst) + candidates).distinct()
        } else {
            candidates
        }
        if (resolvedVideoCache.size >= 96) {
            resolvedVideoCache.keys.take(24).forEach { resolvedVideoCache.remove(it) }
        }
        resolvedVideoCache[key] = ordered
        ordered
    }

    private fun resolveFirstWorkingRedirect(
        client: OkHttpClient,
        candidates: List<String>
    ): String? {
        for (url in candidates.take(4)) {
            if (url.isBlank()) continue
            val req = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", WEB_USER_AGENT)
                .header("Referer", PHOTOS_WEB_HOME)
                .header("Range", "bytes=0-0")
                .build()
            val finalUrl = runCatching {
                client.newCall(req).execute().use { resp ->
                    val ct = resp.header("Content-Type").orEmpty().lowercase()
                    val isMedia = resp.isSuccessful &&
                        !ct.startsWith("text/html") &&
                        !ct.startsWith("text/plain") &&
                        !ct.startsWith("image/")
                    if (isMedia) resp.request.url.toString() else null
                }
            }.getOrNull()
            if (finalUrl != null) return finalUrl
        }
        return null
    }

    suspend fun resolveFallbackVideoUrls(
        account: GoogleAccount,
        item: GooglePhotosWebItem,
        quality: GPhotosVideoQuality = GPhotosVideoQuality.AUTO,
        forceRefresh: Boolean = false
    ): List<String> = withContext(Dispatchers.IO) {
        runCatching { ensureSession(account, forceRefresh = forceRefresh) }
        val client = httpClientFor(account.email)
        val details = runCatching { getItemDetails(account, item.mediaKey) }.getOrNull()
        val list = linkedSetOf<String>()
        if (quality == GPhotosVideoQuality.ORIGINAL) {
            details?.downloadOriginalUrl?.takeIf { it.isNotBlank() }?.let(list::add)
            details?.downloadUrl?.takeIf { it.isNotBlank() }?.let(list::add)
        } else {
            if (item.thumbUrl.contains("photos.fife.")) {
                details?.downloadUrl?.takeIf { it.isNotBlank() }?.let(list::add)
            }
            list.addAll(buildFastVideoStreamUrls(item, quality))
            details?.downloadUrl?.takeIf { it.isNotBlank() }?.let(list::add)
            details?.downloadOriginalUrl?.takeIf { it.isNotBlank() }?.let(list::add)
        }
        if (list.isEmpty()) {
            val scraped = runCatching { scrapeVideoUrlsFromPhotoPage(client, item.mediaKey) }
                .getOrDefault(emptyList())
            list.addAll(scraped)
        }
        val finalList = list.toList()
        if (finalList.isNotEmpty()) {
            resolvedVideoCache[videoCacheKey(account.email, item.mediaKey, quality)] = finalList
        }
        finalList
    }

    private fun scrapeVideoUrlsFromPhotoPage(client: OkHttpClient, mediaKey: String): List<String> {
        val req = Request.Builder()
            .url("https://photos.google.com/photo/$mediaKey")
            .get()
            .header("User-Agent", WEB_USER_AGENT)
            .build()
        val html = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) "" else resp.body?.string().orEmpty()
        }
        if (html.isBlank()) return emptyList()
        val found = linkedSetOf<String>()
        val regex = Regex("""https://video-downloads\.googleusercontent\.com/[^"'\s\\<>]+""")
        regex.findAll(html).forEach { m ->
            found.add(m.value.replace("\\u003d", "=").replace("\\u0026", "&"))
        }
        return found.toList()
    }

    suspend fun <T> openAuthenticatedStream(
        account: GoogleAccount,
        url: String,
        block: (InputStream, String?, Long) -> T
    ): T = openAuthenticatedDownload(account, url) { input, mime, length, _ ->
        block(input, mime, length)
    }

    /**
     * Like [openAuthenticatedStream], but the block also receives the file name from the
     * response's Content-Disposition header - the original name of the photo or video.
     */
    suspend fun <T> openAuthenticatedDownload(
        account: GoogleAccount,
        url: String,
        block: (InputStream, String?, Long, String?) -> T
    ): T = withContext(Dispatchers.IO) {
        val client = httpClientFor(account.email)
        val req = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", WEB_USER_AGENT)
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Download failed: HTTP ${resp.code}")
            val body = resp.body ?: throw IOException("Empty response body")
            val mime = body.contentType()?.toString()
            val fileName = resp.header("Content-Disposition")?.let(::fileNameFromDisposition)
            block(body.byteStream(), mime, body.contentLength(), fileName)
        }
    }

    private fun fileNameFromDisposition(disposition: String): String? =
        parseContentDispositionFileName(disposition)

    /**
     * The metadata RPC often omits the file name, but the download response carries it in
     * Content-Disposition. Requests a single byte so the original name can be shown and reused.
     */
    suspend fun fetchOriginalFileName(account: GoogleAccount, url: String): String? =
        withContext(Dispatchers.IO) {
            if (url.isBlank()) return@withContext null
            runCatching {
                val req = Request.Builder()
                    .url(url)
                    .get()
                    .header("User-Agent", WEB_USER_AGENT)
                    .header("Range", "bytes=0-0")
                    .build()
                httpClientFor(account.email).newCall(req).execute().use { resp ->
                    parseContentDispositionFileName(resp.header("Content-Disposition"))
                }
            }.getOrNull()
        }

    private fun parseContentDispositionFileName(value: String?): String? {
        if (value.isNullOrBlank()) return null
        // RFC 5987 form: filename*=UTF-8''name.ext (may be percent-encoded).
        val extended = Regex("""filename\*\s*=\s*([^;]+)""", RegexOption.IGNORE_CASE)
            .find(value)?.groupValues?.getOrNull(1)?.trim()
        if (!extended.isNullOrBlank()) {
            val encoded = extended.substringAfter("''", extended)
            runCatching { URLDecoder.decode(encoded, "UTF-8") }
                .getOrNull()?.takeIf { it.isNotBlank() }
                ?.let { return it }
        }
        // Plain form: filename="name.ext"
        val plain = Regex("""filename\s*=\s*"?([^";]+)"?""", RegexOption.IGNORE_CASE)
            .find(value)?.groupValues?.getOrNull(1)?.trim()?.trim('"')
        return plain?.takeIf { it.isNotBlank() }
    }

    private class SessionExpiredException(message: String) : IOException(message)

    companion object {
        private const val TAG = "GooglePhotosWebClient"
        private const val COOKIE_PREFS_NAME = "lumen_gphotos_web_cookies"
        private const val PHOTOS_WEB_HOME = "https://photos.google.com/"
        private const val WEB_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 15; Pixel 9 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

        internal fun buildFastStreamUrls(
            item: GooglePhotosWebItem,
            quality: GPhotosVideoQuality
        ): List<String> {
            if (item.thumbUrl.isBlank()) return emptyList()
            val orderedSuffixes = when (quality) {
                GPhotosVideoQuality.AUTO -> listOf("=m22", "=m18", "=m37", "=dv")
                GPhotosVideoQuality.P144 -> listOf("=m17", "=m18", "=m36", "=m22", "=dv")
                GPhotosVideoQuality.P240 -> listOf("=m36", "=m18", "=m17", "=m22", "=dv")
                GPhotosVideoQuality.SD_360 -> listOf("=m18", "=m36", "=m22", "=m17", "=dv")
                GPhotosVideoQuality.SD_480 -> listOf("=m59", "=m22", "=m18", "=m36", "=dv")
                GPhotosVideoQuality.HD_720 -> listOf("=m22", "=m18", "=m37", "=dv")
                GPhotosVideoQuality.HD_1080 -> listOf("=m37", "=m22", "=m18", "=dv")
                GPhotosVideoQuality.ORIGINAL -> listOf("=dv", "=m37", "=m22", "=m18")
            }
            return orderedSuffixes.map { suffix -> "${item.thumbUrl}$suffix" }
        }

        private fun emailKey(email: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(email.trim().lowercase().toByteArray())
            return "acc_" + digest.take(12).joinToString("") { "%02x".format(it) }
        }

    private fun parseGenericPage(data: JSONArray): GooglePhotosWebPage {
        val rawItems = data.optJSONArray(0)
        val next = data.optString(1).takeIf { it.isNotBlank() && it != "null" }
        return GooglePhotosWebPage(parseItemList(rawItems), next)
    }

    private fun parseItemList(arr: JSONArray?): List<GooglePhotosWebItem> {
        if (arr == null) return emptyList()
        val result = ArrayList<GooglePhotosWebItem>(arr.length())
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONArray(i) ?: continue
            parseSingleItem(item)?.let { parsed ->
                // Trash pages can contain stale duplicate entries; duplicate mediaKeys
                // produce duplicate Compose keys and crash the gallery grid.
                if (seen.add(parsed.mediaKey)) result.add(parsed)
            }
        }
        return result
    }

    private fun parseSingleItem(item: JSONArray): GooglePhotosWebItem? {
        val mediaKey = item.optString(0).takeIf { it.isNotBlank() && it != "null" } ?: return null
        val thumbArr = item.optJSONArray(1)
        val thumb = thumbArr?.optString(0)?.takeIf { it.isNotBlank() && it != "null" } ?: return null
        val width = thumbArr.optInt(1, 0)
        val height = thumbArr.optInt(2, 0)
        val ts = item.optLong(2, 0L)
        val dedup = item.optString(3).takeIf { it.isNotBlank() && it != "null" } ?: mediaKey
        val creationTs = item.optLong(5, ts)
        val isArchived = item.optBoolean(13, false)
        val extMap = findExtMap(item)
        val isFav = extMap?.optJSONArray("163238866")?.optBoolean(0, false) ?: false
        val duration = extMap?.optJSONArray("76647426")?.optLong(0, -1L)?.takeIf { it > 0L }
        val desc = extMap?.optJSONArray("396644657")?.optString(0)?.takeIf { it.isNotBlank() && it != "null" }
        val isLive = extMap?.has("146008172") == true
        val geoName = extMap?.optJSONArray("129168200")
            ?.optJSONArray(1)
            ?.optJSONArray(4)
            ?.optJSONArray(0)
            ?.optJSONArray(1)
            ?.optJSONArray(0)
            ?.optString(0)
            ?.takeIf { it.isNotBlank() && it != "null" }

        return GooglePhotosWebItem(
            mediaKey = mediaKey,
            dedupKey = dedup,
            thumbUrl = thumb,
            width = width,
            height = height,
            timestampMs = ts,
            creationTimestampMs = creationTs,
            durationMs = duration,
            isFavorite = isFav,
            isArchived = isArchived,
            isLivePhoto = isLive,
            geoLocationName = geoName,
            descriptionShort = desc
        )
    }

    private fun findExtMap(arr: JSONArray?): JSONObject? {
        if (arr == null) return null
        for (i in (arr.length() - 1) downTo 0) {
            val obj = arr.optJSONObject(i)
            if (obj != null) return obj
        }
        return null
    }
    }
}
