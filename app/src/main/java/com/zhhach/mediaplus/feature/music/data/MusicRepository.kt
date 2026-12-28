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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap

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
        private const val URL_CACHE_TTL_MS = 3_600_000L
    }

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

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

    private fun buildHeaders(baseUrl: String): Map<String, String> = mapOf(
        "Referer" to "$baseUrl/",
        "Origin" to baseUrl,
        "X-Requested-With" to "XMLHttpRequest"
    )

    private fun isMyhkw(platform: String): Boolean = platform.startsWith("myhkw:")

    private suspend fun callAjax(act: String, rawParams: Map<String, String>): JsonObject {
        val params = rawParams.toMutableMap()
        val platformVal = params["platform"] ?: ""
        if (act == "search" && isMyhkw(platformVal)) {
            params["platform"] = "myhkw"
            params["type"] = platformVal.removePrefix("myhkw:")
        }
        val baseUrl = getBaseUrl()
        val body = HttpClient.postForm("$baseUrl/ajax.php?act=$act", params, buildHeaders(baseUrl))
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

    suspend fun resolveAudioUrl(
        song: MusicSong,
        quality: MusicQuality,
        activePlatform: MusicPlatform
    ): String {
        val cacheKey = "${song.requestSongId}-${quality.format}-${quality.bitrate}"
        val now = System.currentTimeMillis()
        urlCache[cacheKey]?.let { cached ->
            if (now < cached.expiresAt) return cached.url
        }

        val effectivePlatform = if (song.platform == "myhkw") "myhkw" else song.platform.ifBlank { activePlatform.id }
        val root = callAjax(
            act = "getUrl",
            rawParams = mapOf(
                "platform" to effectivePlatform,
                "songid" to song.requestSongId,
                "format" to quality.format,
                "bitrate" to quality.bitrate,
                "time" to song.time,
                "sign" to song.sign
            )
        )
        val code = root["code"].asIntOrNull() ?: -1
        if (code != 0) {
            throw IOException(root["msg"].asStringOrEmpty().ifBlank { "获取播放/下载地址失败" })
        }
        val url = (root["data"] as? JsonObject)?.get("url").asStringOrEmpty()
        if (url.isBlank()) {
            throw IOException("接口未返回有效音频地址")
        }
        urlCache[cacheKey] = CachedUrl(url, now + URL_CACHE_TTL_MS)
        return url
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
