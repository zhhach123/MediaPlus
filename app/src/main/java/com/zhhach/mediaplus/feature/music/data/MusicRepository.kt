package com.zhhach.mediaplus.feature.music.data

import android.content.Context
import androidx.core.content.edit
import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.feature.music.model.MusicCollectionInfo
import com.zhhach.mediaplus.feature.music.model.MusicPlatform
import com.zhhach.mediaplus.feature.music.model.MusicQuality
import com.zhhach.mediaplus.feature.music.model.MusicSearchResult
import com.zhhach.mediaplus.feature.music.model.MusicSong
import com.zhhach.mediaplus.feature.music.model.QuarkShareResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.Request
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Client for https://flac.music.hi.cn/ajax.php (configurable domain).
 * Supports multi-platform search (K/FLAC, A, B, Quark), play/download URL resolution,
 * LRC lyrics retrieval, and Kuwo / NetEase album & playlist link parsing.
 */
class MusicRepository(appContext: Context) {

    companion object {
        const val DEFAULT_BASE_URL = "https://flac.music.hi.cn"
        private const val PREFS_NAME = "music_source_prefs"
        private const val KEY_BASE_URL = "base_url"
        private const val DEFAULT_COVER = "https://y.qq.com/mediastyle/global/img/album_300.png"
        private const val URL_CACHE_TTL_MS = 900_000L // 15 min (avoid stale signed URLs)
        private const val KUWO_MIN_INTERVAL_MS = 550L

        /**
         * Known Kuwo placeholder/promo audio filenames returned intermittently by rate-limited
         * or non-VIP upstream nodes (~75 KB "酷我音乐" default audio).
         */
        private val KUWO_DECOY_FILENAMES = setOf(
            "2044590383.mp3",
            "212477113.aac"
        )
        private val KUWO_DECOY_EXACT_SIZES = setOf(76_979L, 76_766L)
        private const val MIN_VALID_KUWO_AUDIO_BYTES = 260_000L
    }

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val kuwoThrottleMutex = Mutex()
    private var lastKuwoRequestAtMs = 0L

    private val probeClient by lazy {
        HttpClient.client.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private data class CachedUrl(val url: String, val expiresAt: Long)
    private val urlCache = ConcurrentHashMap<String, CachedUrl>()

    private data class ParsedLink(val platform: String, val type: String, val id: String)

    fun getBaseUrl(): String {
        val saved = prefs.getString(KEY_BASE_URL, "")?.trim().orEmpty()
        return (if (saved.startsWith("http")) saved else DEFAULT_BASE_URL).trimEnd('/')
    }

    fun updateBaseUrl(newUrl: String) {
        val cleaned = newUrl.trim().trimEnd('/').ifBlank { DEFAULT_BASE_URL }
        if (cleaned.startsWith("http://") || cleaned.startsWith("https://")) {
            prefs.edit { putString(KEY_BASE_URL, cleaned) }
            urlCache.clear()
        }
    }

    private fun buildHeaders(baseUrl: String, noCache: Boolean = false): Map<String, String> = buildMap {
        put("Referer", "$baseUrl/")
        put("Origin", baseUrl)
        put("X-Requested-With", "XMLHttpRequest")
        if (noCache) {
            put("Cache-Control", "no-cache")
            put("Pragma", "no-cache")
        }
    }

    private fun isMyhkw(platform: String): Boolean = platform.startsWith("myhkw:")

    private suspend fun callAjax(
        act: String,
        rawParams: Map<String, String>,
        noCache: Boolean = false
    ): JsonObject {
        val params = rawParams.toMutableMap()
        val platformVal = params["platform"] ?: ""
        if (act == "search" && isMyhkw(platformVal)) {
            params["platform"] = "myhkw"
            params["type"] = platformVal.removePrefix("myhkw:")
        }
        val baseUrl = getBaseUrl()
        val body = HttpClient.postForm("$baseUrl/ajax.php?act=$act", params, buildHeaders(baseUrl, noCache))
        return json.parseToJsonElement(body).jsonObject
    }

    suspend fun search(
        query: String,
        platform: MusicPlatform,
        page: Int = 1,
        size: Int = 20
    ): MusicSearchResult {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return MusicSearchResult(emptyList(), 0, false)

        if (!isMyhkw(platform.id)) {
            val link = parseMusicLink(trimmed)
            if (link != null) {
                return fetchByCollection(
                    type = link.type,
                    id = link.id,
                    platformId = link.platform,
                    page = page,
                    size = size
                )
            }
        }

        val root = callAjax(
            act = "search",
            rawParams = mapOf(
                "platform" to platform.id,
                "keyword" to trimmed,
                "page" to page.toString(),
                "size" to size.toString()
            )
        )
        return parseSearchResponse(root, platform.id, size)
    }

    suspend fun getAlbum(albumId: String, platformId: String): MusicSearchResult {
        return fetchByCollection(
            type = "album",
            id = albumId,
            platformId = platformId,
            page = 1,
            size = 100
        )
    }

    private suspend fun fetchByCollection(
        type: String,
        id: String,
        platformId: String,
        page: Int,
        size: Int
    ): MusicSearchResult {
        val params = buildMap {
            put("platform", platformId)
            put("id", id)
            if (type != "album") {
                put("page", page.toString())
                put("size", size.toString())
            }
        }
        val root = callAjax(type, params)
        val result = parseSearchResponse(root, platformId, size, collectionType = type)
        return if (type == "album" || type == "song") {
            result.copy(hasMore = false)
        } else {
            result
        }
    }

    /**
     * Resolves a verified playable/downloadable audio URL.
     *
     * Guards against Kuwo ("无损 K" / "线路 A") intermittently returning Kuwo's ~75 KB default
     * placeholder audio (`2044590383.mp3` / `212477113.aac`) by:
     * 1. Throttling burst requests to reduce upstream node rate-limiting.
     * 2. Inspecting URL signatures, format matching, and `HEAD` Content-Length before accepting/caching.
     * 3. Retrying with backoff so the upstream pool rotates to a healthy node.
     * 4. For preview (`allowFallback = true`), falling back to alternate qualities or NetEase (线路 B).
     */
    suspend fun resolveAudioUrl(
        song: MusicSong,
        quality: MusicQuality,
        activePlatform: MusicPlatform,
        allowFallback: Boolean = false
    ): String {
        val cacheKey = "${song.platform}-${song.requestSongId}-${quality.format}-${quality.bitrate}"
        val now = System.currentTimeMillis()
        urlCache[cacheKey]?.let { cached ->
            if (now < cached.expiresAt && !isKnownKuwoDecoyUrl(cached.url, quality)) {
                return cached.url
            } else {
                urlCache.remove(cacheKey)
            }
        }

        val effectivePlatform = if (song.platform == "myhkw") {
            "myhkw"
        } else {
            song.platform.ifBlank { activePlatform.id }
        }
        val isKuwoLike = effectivePlatform == "kuwo" ||
            (effectivePlatform == "myhkw" && activePlatform == MusicPlatform.MYHKW_KW)

        // Phase 1: Try requested quality with automatic decoy rejection & backoff retries
        val maxAttempts = if (isKuwoLike) {
            if (allowFallback) 4 else 6
        } else {
            2
        }
        val retryDelaysMs = longArrayOf(650L, 1100L, 1600L, 2100L, 2600L)
        var lastError: Throwable? = null
        var sawKuwoDecoy = false

        for (attempt in 0 until maxAttempts) {
            if (attempt > 0) {
                delay(retryDelaysMs.getOrElse(attempt - 1) { 2000L })
            }
            try {
                val url = requestRawAudioUrl(
                    effectivePlatform = effectivePlatform,
                    song = song,
                    quality = quality,
                    throttleKuwo = isKuwoLike
                )
                val check = verifyAudioUrl(url, quality)
                if (check.isValid) {
                    urlCache[cacheKey] = CachedUrl(url, System.currentTimeMillis() + URL_CACHE_TTL_MS)
                    return url
                }
                if (check.isKuwoDecoy) {
                    sawKuwoDecoy = true
                }
                lastError = IOException(check.reason)
            } catch (t: Throwable) {
                lastError = t
            }
        }

        // Phase 2 (preview only): Try alternate qualities on the same song, then NetEase (线路 B)
        if (allowFallback) {
            val altQualities = song.qualities.filterNot {
                it.format.equals(quality.format, ignoreCase = true) && it.bitrate == quality.bitrate
            }
            for (alt in altQualities) {
                repeat(2) { idx ->
                    if (idx > 0) delay(700L)
                    runCatching {
                        val altUrl = requestRawAudioUrl(
                            effectivePlatform = effectivePlatform,
                            song = song,
                            quality = alt,
                            throttleKuwo = isKuwoLike
                        )
                        if (verifyAudioUrl(altUrl, alt).isValid) {
                            return altUrl
                        }
                    }
                }
            }

            // Cross-line fallback to NetEase (线路 B) when Kuwo is returning decoy audio
            if (isKuwoLike) {
                resolveViaNetEaseFallback(song)?.let { neteaseUrl ->
                    return neteaseUrl
                }
            }
        }

        if (sawKuwoDecoy) {
            throw IOException(
                "无损 K 节点连续多次返回酷我默认提示音频（已自动重试 $maxAttempts 次并拦截）。请稍后重试，或切换其他音质 /「线路 B」"
            )
        }
        throw lastError ?: IOException("获取播放/下载地址失败，请稍后重试")
    }

    private suspend fun requestRawAudioUrl(
        effectivePlatform: String,
        song: MusicSong,
        quality: MusicQuality,
        throttleKuwo: Boolean
    ): String {
        if (throttleKuwo) {
            kuwoThrottleMutex.withLock {
                val elapsed = System.currentTimeMillis() - lastKuwoRequestAtMs
                if (elapsed in 0 until KUWO_MIN_INTERVAL_MS) {
                    delay(KUWO_MIN_INTERVAL_MS - elapsed)
                }
                lastKuwoRequestAtMs = System.currentTimeMillis()
            }
        }
        val root = callAjax(
            act = "getUrl",
            rawParams = mapOf(
                "platform" to effectivePlatform,
                "songid" to song.requestSongId,
                "format" to quality.format,
                "bitrate" to quality.bitrate,
                "time" to song.time,
                "sign" to song.sign
            ),
            noCache = true
        )
        val code = root["code"].asIntOrNull() ?: -1
        if (code != 0) {
            throw IOException(root["msg"].asStringOrEmpty().ifBlank { "获取播放/下载地址失败" })
        }
        val url = (root["data"] as? JsonObject)?.get("url").asStringOrEmpty().trim()
        if (url.isBlank()) {
            throw IOException("接口未返回有效音频地址")
        }
        return url
    }

    private data class UrlVerifyResult(
        val isValid: Boolean,
        val isKuwoDecoy: Boolean = false,
        val reason: String = ""
    )

    private fun isKnownKuwoDecoyUrl(url: String, quality: MusicQuality): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        val pathOnly = lower.substringBefore('?')
        val fileName = pathOnly.substringAfterLast('/')
        if (fileName in KUWO_DECOY_FILENAMES) return true

        val isKuwoHost = lower.contains(".kuwo.cn/")
        if (isKuwoHost) {
            // Requested lossless FLAC but got Kuwo MP3/AAC fallback
            if (quality.format.equals("flac", ignoreCase = true) &&
                (pathOnly.endsWith(".mp3") || pathOnly.endsWith(".aac"))
            ) {
                return true
            }
        }
        return false
    }

    private suspend fun verifyAudioUrl(url: String, quality: MusicQuality): UrlVerifyResult {
        if (isKnownKuwoDecoyUrl(url, quality)) {
            return UrlVerifyResult(
                isValid = false,
                isKuwoDecoy = true,
                reason = "检测到酷我默认提示音频链接"
            )
        }
        val lower = url.lowercase(Locale.ROOT)
        val isKuwoHost = lower.contains(".kuwo.cn/")
        if (!isKuwoHost) {
            return UrlVerifyResult(isValid = true)
        }

        // Fast HEAD check on Kuwo CDN to catch any new decoy file IDs (~75 KB placeholder audio)
        val headInfo = probeHeadInfo(url) ?: return UrlVerifyResult(isValid = true)
        if (headInfo.httpCode in 400..499) {
            return UrlVerifyResult(
                isValid = false,
                isKuwoDecoy = false,
                reason = "音频链接无效 (HTTP ${headInfo.httpCode})"
            )
        }

        val contentLength = headInfo.contentLength
        if (contentLength > 0L) {
            if (contentLength in KUWO_DECOY_EXACT_SIZES || contentLength < MIN_VALID_KUWO_AUDIO_BYTES) {
                return UrlVerifyResult(
                    isValid = false,
                    isKuwoDecoy = true,
                    reason = "检测到酷我异常小文件音频 (${contentLength / 1024} KB)"
                )
            }
            val declaredBytes = parseDeclaredSizeBytes(quality.size)
            if (declaredBytes >= 800_000L && contentLength < (declaredBytes * 0.12).toLong()) {
                return UrlVerifyResult(
                    isValid = false,
                    isKuwoDecoy = true,
                    reason = "音频文件大小与标称音质严重不符"
                )
            }
        }
        return UrlVerifyResult(isValid = true)
    }

    private data class HeadProbeInfo(val httpCode: Int, val contentLength: Long)

    private suspend fun probeHeadInfo(url: String): HeadProbeInfo? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(url)
                .head()
                .header("User-Agent", HttpClient.DEFAULT_USER_AGENT)
                .build()
            probeClient.newCall(req).execute().use { resp ->
                val len = resp.header("Content-Length")?.trim()?.toLongOrNull() ?: -1L
                HeadProbeInfo(resp.code, len)
            }
        }.getOrNull()
    }

    private fun parseDeclaredSizeBytes(raw: String): Long {
        val m = Regex("""(\d+(?:\.\d+)?)\s*(kb|mb|gb)""", RegexOption.IGNORE_CASE).find(raw)
            ?: return -1L
        val value = m.groupValues[1].toDoubleOrNull() ?: return -1L
        return when (m.groupValues[2].lowercase(Locale.ROOT)) {
            "kb" -> (value * 1024.0).toLong()
            "mb" -> (value * 1024.0 * 1024.0).toLong()
            "gb" -> (value * 1024.0 * 1024.0 * 1024.0).toLong()
            else -> -1L
        }
    }

    private suspend fun resolveViaNetEaseFallback(song: MusicSong): String? {
        val keyword = listOf(song.name, song.artist).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (keyword.isBlank()) return null
        val searchRes = runCatching {
            search(query = keyword, platform = MusicPlatform.MYHKW_WY, page = 1, size = 5)
        }.getOrNull() ?: return null

        val normalizedTarget = normalizeSongKey(song.name)
        val matched = searchRes.list.firstOrNull { candidate ->
            val candName = normalizeSongKey(candidate.name)
            candName == normalizedTarget ||
                candName.contains(normalizedTarget) ||
                normalizedTarget.contains(candName)
        } ?: searchRes.list.firstOrNull() ?: return null

        val fallbackQuality = matched.bestPreviewQuality ?: MusicQuality("mp3", "320", "")
        return runCatching {
            val url = requestRawAudioUrl(
                effectivePlatform = "myhkw",
                song = matched,
                quality = fallbackQuality,
                throttleKuwo = false
            )
            if (verifyAudioUrl(url, fallbackQuality).isValid) url else null
        }.getOrNull()
    }

    private fun normalizeSongKey(raw: String): String {
        return raw.lowercase(Locale.ROOT)
            .replace(Regex("""[（(\[【].*?[）)\]】]"""), "")
            .replace(Regex("""[\s\-_·.,!！?？《》"'“”]"""), "")
            .trim()
    }

    suspend fun getLyric(song: MusicSong, activePlatform: MusicPlatform): String {
        val effectivePlatform = if (song.platform == "myhkw") "myhkw" else song.platform.ifBlank { activePlatform.id }
        val root = callAjax(
            act = "getLyric",
            rawParams = mapOf(
                "platform" to effectivePlatform,
                "songid" to song.requestSongId,
                "time" to song.time,
                "sign" to song.sign
            )
        )
        val code = root["code"].asIntOrNull() ?: -1
        if (code != 0) {
            throw IOException(root["msg"].asStringOrEmpty().ifBlank { "获取歌词失败" })
        }
        return root["data"].asStringOrEmpty()
    }

    suspend fun getQuarkShare(song: MusicSong, code: String = ""): QuarkShareResult {
        val root = callAjax(
            act = "getShare",
            rawParams = mapOf(
                "platform" to "quark",
                "songid" to song.id,
                "time" to song.time,
                "sign" to song.sign,
                "code" to code
            )
        )
        val resCode = root["code"].asIntOrNull() ?: -1
        val dataObj = root["data"] as? JsonObject
        if (resCode != 0) {
            val codeRequired = dataObj?.get("code_required")?.asBooleanOrFalse() == true
            if (codeRequired) {
                return QuarkShareResult(url = "", passcode = "", codeRequired = true)
            }
            throw IOException(root["msg"].asStringOrEmpty().ifBlank { "获取夸克分享失败" })
        }
        val url = dataObj?.get("url").asStringOrEmpty()
        val passcode = dataObj?.get("passcode").asStringOrEmpty()
        if (url.isBlank()) throw IOException("未返回有效的夸克分享链接")
        return QuarkShareResult(url = url, passcode = passcode, codeRequired = false)
    }

    private fun parseSearchResponse(
        root: JsonObject,
        fallbackPlatform: String,
        pageSize: Int,
        collectionType: String? = null
    ): MusicSearchResult {
        val code = root["code"].asIntOrNull() ?: -1
        if (code != 0) {
            throw IOException(root["msg"].asStringOrEmpty().ifBlank { "搜索接口返回异常 (code=$code)" })
        }
        val dataObj = root["data"] as? JsonObject
            ?: return MusicSearchResult(emptyList(), 0, false)

        val listArr = dataObj["list"] as? JsonArray ?: JsonArray(emptyList())
        val songs = listArr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val minfoArr = obj["minfo"] as? JsonArray ?: JsonArray(emptyList())
            val qualities = minfoArr.mapNotNull { qElem ->
                val qObj = qElem as? JsonObject ?: return@mapNotNull null
                val format = qObj["format"].asStringOrEmpty()
                if (format.isBlank()) return@mapNotNull null
                MusicQuality(
                    format = format,
                    bitrate = qObj["bitrate"].asStringOrEmpty(),
                    size = qObj["size"].asStringOrEmpty()
                )
            }
            val rawPic = obj["pic_url"].asStringOrEmpty()
            val picUrl = when {
                rawPic.startsWith("//") -> "https:$rawPic"
                rawPic.isNotBlank() -> rawPic
                else -> DEFAULT_COVER
            }
            MusicSong(
                id = obj["id"].asStringOrEmpty(),
                mediaId = obj["media_id"].asStringOrEmpty(),
                name = obj["name"].asStringOrEmpty(),
                artist = obj["artist"].asStringOrEmpty(),
                albumName = obj["album_name"].asStringOrEmpty(),
                albumId = obj["album_id"].asStringOrEmpty(),
                picUrl = picUrl,
                platform = obj["platform"].asStringOrEmpty().ifBlank { fallbackPlatform },
                hasSq = obj["hasSQ"].asBooleanOrFalse() || qualities.any { it.format.equals("flac", true) },
                hasHq = obj["hasHQ"].asBooleanOrFalse() || qualities.any { it.bitrate == "320" },
                time = obj["time"].asStringOrEmpty(),
                sign = obj["sign"].asStringOrEmpty(),
                qualities = qualities
            )
        }

        val total = dataObj["total"].asIntOrNull()
        val hasMore = dataObj["has_more"]?.asBooleanOrNull() ?: (songs.size >= pageSize)

        val infoObj = dataObj["info"] as? JsonObject
        val collectionInfo = if (infoObj != null && collectionType != null) {
            val rawInfoPic = infoObj["pic_url"].asStringOrEmpty()
            val cleanDesc = infoObj["description"].asStringOrEmpty()
                .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("<[^>]+>"), "")
                .replace("&nbsp;", " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            MusicCollectionInfo(
                type = collectionType,
                name = infoObj["name"].asStringOrEmpty(),
                picUrl = when {
                    rawInfoPic.startsWith("//") -> "https:$rawInfoPic"
                    rawInfoPic.isNotBlank() -> rawInfoPic
                    else -> DEFAULT_COVER
                },
                description = cleanDesc
            )
        } else null

        return MusicSearchResult(
            list = songs,
            total = total,
            hasMore = hasMore,
            collectionInfo = collectionInfo
        )
    }

    private fun parseMusicLink(input: String): ParsedLink? {
        val urlRegex = Regex("""^(?:https?://)?(?:(?:y\.)?music\.163\.com|(?:www\.|m\.)?kuwo\.cn)(?:[/?#]|$)""", RegexOption.IGNORE_CASE)
        if (!urlRegex.containsMatchIn(input)) return null
        val normalized = if (input.startsWith("http", ignoreCase = true)) input else "https://${input.trimStart('/')}"
        val uri = runCatching { URI(normalized) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null

        if (host.endsWith("kuwo.cn")) {
            val queryParams = parseQueryParams(uri.rawQuery)
            queryParams["albumid"]?.takeIf { it.all(Char::isDigit) }?.let {
                return ParsedLink("kuwo", "album", it)
            }
            val path = uri.path ?: ""
            val patterns = listOf(
                "album" to Regex("/album_detail/(\\d+)"),
                "playlist" to Regex("/playlist_detail/(\\d+)"),
                "song" to Regex("/play_detail/(\\d+)"),
                "song" to Regex("/yinyue/(\\d+)")
            )
            for ((type, re) in patterns) {
                re.find(path)?.groupValues?.getOrNull(1)?.let { id ->
                    return ParsedLink("kuwo", type, id)
                }
            }
        }
        return null
    }

    private fun parseQueryParams(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return rawQuery.split("&").mapNotNull { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) null
            else URLDecoder.decode(part.substring(0, idx), "UTF-8") to
                URLDecoder.decode(part.substring(idx + 1), "UTF-8")
        }.toMap()
    }

    private fun JsonElement?.asStringOrEmpty(): String =
        (this as? JsonPrimitive)?.contentOrNull ?: ""

    private fun JsonElement?.asIntOrNull(): Int? =
        (this as? JsonPrimitive)?.intOrNull

    private fun JsonElement?.asBooleanOrNull(): Boolean? =
        (this as? JsonPrimitive)?.booleanOrNull

    private fun JsonElement?.asBooleanOrFalse(): Boolean =
        asBooleanOrNull() ?: ((this as? JsonPrimitive)?.contentOrNull == "1" || (this as? JsonPrimitive)?.contentOrNull.equals("true", true))
}
