package com.zhhach.mediaplus.feature.anime.data.sources

import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.feature.anime.data.AnimeSource
import com.zhhach.mediaplus.feature.anime.model.AnimeDetail
import com.zhhach.mediaplus.feature.anime.model.AnimeEpisode
import com.zhhach.mediaplus.feature.anime.model.AnimeItem
import com.zhhach.mediaplus.feature.anime.model.AnimeSection
import com.zhhach.mediaplus.feature.anime.model.AnimeSourceId
import com.zhhach.mediaplus.feature.anime.model.AnimeVideoStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * 稀饭动漫 Next (https://next.xifanacg.com) JSON API source with automatic mirror failover.
 *
 * Uses the official public Supabase REST/RPC & playback edge function pool:
 * - Primary / fallback mirrors: supa.xifanacg.com, api2.xifandm.net,
 *   rzmsnqblptbceicadbyd.galentwww.cn, api.xifanacg.com
 * - Pure JSON HTTP calls (no WebView sniffing needed) returning direct MP4/M3U8 streams.
 */
class XifanAnimeSource : AnimeSource {

    override val id: AnimeSourceId = AnimeSourceId.XIFAN
    override var baseUrl: String = id.defaultDomain

    companion object {
        private const val PUBLISHABLE_API_KEY = "sb_publishable_OBIVAWACIX6lPXrO98_z24_HcsmalkA"
        private const val WEB_ORIGIN = "https://next.xifanacg.com"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val OFFICIAL_MIRRORS = listOf(
            "https://supa.xifanacg.com",
            "https://api2.xifandm.net",
            "https://rzmsnqblptbceicadbyd.galentwww.cn",
            "https://api.xifanacg.com"
        )
    }

    private val json = Json { ignoreUnknownKeys = true }

    // Shorter per-mirror timeouts so failover across mirrors feels snappy
    private val failoverClient by lazy {
        HttpClient.client.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    @Volatile
    private var lastWorkingOrigin: String? = null

    private fun candidateOrigins(): List<String> {
        val list = LinkedHashSet<String>()
        lastWorkingOrigin?.let { list.add(it) }
        val configured = baseUrl.trim().trimEnd('/')
        if (configured.startsWith("http") && !configured.contains("next.xifanacg.com", ignoreCase = true)) {
            list.add(configured)
        }
        OFFICIAL_MIRRORS.forEach { list.add(it) }
        return list.toList()
    }

    private suspend fun executeApi(
        path: String,
        method: String = "GET",
        jsonBody: String? = null
    ): String = withContext(Dispatchers.IO) {
        var lastError: Throwable? = null
        for (origin in candidateOrigins()) {
            val url = "$origin$path"
            try {
                val builder = Request.Builder()
                    .url(url)
                    .header("User-Agent", HttpClient.DEFAULT_USER_AGENT)
                    .header("Accept", "application/json")
                    .header("apikey", PUBLISHABLE_API_KEY)
                    .header("Authorization", "Bearer $PUBLISHABLE_API_KEY")
                    .header("Origin", WEB_ORIGIN)
                    .header("Referer", "$WEB_ORIGIN/")
                if (method.equals("POST", ignoreCase = true)) {
                    builder.post((jsonBody ?: "{}").toRequestBody(JSON_MEDIA_TYPE))
                } else {
                    builder.get()
                }
                failoverClient.newCall(builder.build()).execute().use { response ->
                    val body = response.body.string()
                    if (response.isSuccessful) {
                        lastWorkingOrigin = origin
                        return@withContext body
                    }
                    lastError = IOException("HTTP ${response.code} ($origin)")
                    // Retry other mirrors on 5xx / 429 / Cloudflare errors
                    if (response.code in 400..499 && response.code != 429 && response.code != 408) {
                        throw lastError
                    }
                }
            } catch (e: Throwable) {
                lastError = e
            }
        }
        throw IOException("稀饭动漫接口连接失败：${lastError?.message ?: "请检查网络或稍后重试"}", lastError)
    }

    private suspend fun queryAnimes(
        searchTerm: String,
        page: Int,
        perPage: Int,
        sortBy: String
    ): List<AnimeItem> {
        val payload = buildJsonObject {
            put("search_term", searchTerm)
            put("page_number", page)
            put("items_per_page", perPage)
            put("sort_by", sortBy)
            put("sort_order", "desc")
            put("filter_only_published", true)
        }.toString()
        val raw = executeApi("/rest/v1/rpc/search_animes", method = "POST", jsonBody = payload)
        val arr = json.parseToJsonElement(raw).jsonArray
        return arr.mapNotNull { parseAnimeItem(it) }
    }

    override suspend fun getHomeData(): List<AnimeSection> = coroutineScope {
        // First request locks onto the fastest responsive mirror before parallel fan-out
        val latest = queryAnimes("", page = 1, perPage = 12, sortBy = "updated_at")
        val popularDeferred = async {
            runCatching { queryAnimes("", page = 1, perPage = 12, sortBy = "view_count") }
                .getOrDefault(emptyList())
        }
        val topRatedDeferred = async {
            runCatching { queryAnimes("", page = 1, perPage = 12, sortBy = "bangumi_score") }
                .getOrDefault(emptyList())
        }

        val sections = mutableListOf<AnimeSection>()
        if (latest.isNotEmpty()) {
            sections.add(AnimeSection(title = "最近更新", animes = latest))
        }
        val popular = popularDeferred.await()
        if (popular.isNotEmpty()) {
            sections.add(AnimeSection(title = "热门追番", animes = popular))
        }
        val topRated = topRatedDeferred.await()
        if (topRated.isNotEmpty()) {
            sections.add(AnimeSection(title = "高分精选", animes = topRated))
        }
        sections
    }

    override suspend fun getWeekData(): Map<Int, List<AnimeItem>> {
        val path = "/rest/v1/animes" +
            "?select=id,title,cover_url,update_weekday,current_episodes,total_episodes,is_finished" +
            "&update_weekday=not.is.null&is_published=eq.true&is_finished=eq.false" +
            "&order=view_count.desc&limit=120"
        val raw = executeApi(path, method = "GET")
        val arr = json.parseToJsonElement(raw).jsonArray
        val grouped = linkedMapOf<Int, MutableList<AnimeItem>>()
        for (el in arr) {
            val obj = el as? JsonObject ?: continue
            val day = obj.intValue("update_weekday") ?: continue
            if (day !in 0..6) continue
            val item = parseAnimeItem(obj) ?: continue
            grouped.getOrPut(day) { mutableListOf() }.add(item)
        }
        return grouped
    }

    override suspend fun getSearchData(query: String, page: Int): List<AnimeItem> {
        return queryAnimes(
            searchTerm = query.trim(),
            page = page.coerceAtLeast(1),
            perPage = 24,
            sortBy = "bangumi_score"
        )
    }

    override suspend fun getAnimeDetail(detailUrl: String): AnimeDetail {
        val animeId = extractAnimeId(detailUrl)
            ?: throw IOException("无法解析稀饭动漫番剧 ID：$detailUrl")

        val payload = buildJsonObject { put("p_id", animeId) }.toString()
        val raw = executeApi("/rest/v1/rpc/get_anime_detail", method = "POST", jsonBody = payload)
        val root = json.parseToJsonElement(raw).jsonObject

        val animeObj = root["anime"] as? JsonObject ?: root
        val title = animeObj.stringValue("title")
        val coverUrl = animeObj.stringValue("cover_url")
        val desc = animeObj.stringValue("description")

        val tags = mutableListOf<String>()
        animeObj.intValue("release_year")?.takeIf { it > 0 }?.let { tags.add("${it}年") }
        animeObj.doubleValue("bangumi_score")?.takeIf { it > 0.0 }?.let { tags.add("评分 $it") }
        (animeObj["meta_tags"] as? JsonArray)?.forEach { tagEl ->
            val t = (tagEl as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (t.isNotBlank() && t !in tags) tags.add(t)
        }

        val channels = linkedMapOf<Int, List<AnimeEpisode>>()
        val sourcesArr = root["sources"] as? JsonArray
        sourcesArr?.forEachIndexed { idx, srcEl ->
            val srcObj = srcEl as? JsonObject ?: return@forEachIndexed
            val sourceId = srcObj.intValue("id")
            val epsArr = srcObj["episodes"] as? JsonArray ?: return@forEachIndexed
            val episodes = epsArr.mapNotNull { epEl ->
                val epObj = epEl as? JsonObject ?: return@mapNotNull null
                val epId = epObj.longValue("id") ?: return@mapNotNull null
                val epNum = epObj.doubleValue("episode_number")
                val epTitle = epObj.stringValue("title")
                val kind = epObj.stringValue("kind").lowercase()
                val label = formatEpisodeLabel(epNum, epTitle, kind)
                val epUrl = if (sourceId != null) {
                    "xifan://play/$epId?source=$sourceId"
                } else {
                    "xifan://play/$epId"
                }
                AnimeEpisode(name = label, url = epUrl)
            }
            if (episodes.isNotEmpty()) {
                channels[idx] = episodes
            }
        }

        val relatedList = mutableListOf<AnimeItem>()
        val seenIds = mutableSetOf(animeId)
        listOf("series_seasons", "related").forEach { key ->
            (root[key] as? JsonArray)?.forEach { relEl ->
                val relObj = relEl as? JsonObject ?: return@forEach
                val relId = relObj.longValue("id") ?: return@forEach
                if (seenIds.add(relId)) {
                    parseAnimeItem(relObj)?.let { relatedList.add(it) }
                }
            }
        }

        return AnimeDetail(
            title = title,
            imgUrl = coverUrl,
            description = desc,
            tags = tags,
            channels = channels,
            relatedAnimes = relatedList.take(16)
        )
    }

    override suspend fun getVideoStream(episodeUrl: String): AnimeVideoStream {
        val (episodeId, sourceId) = parsePlayParams(episodeUrl)
            ?: throw IOException("无法解析稀饭动漫剧集 ID：$episodeUrl")

        // Prefer the user-selected channel's source_id first, then fall back to all sources
        val primaryUrl = requestPlaybackUrl(episodeId, sourceId)
        val resolvedUrl = primaryUrl
            ?: (if (sourceId != null) requestPlaybackUrl(episodeId, null) else null)
            ?: throw IOException("未获取到稀饭动漫可用播放地址")

        // IMPORTANT: Do NOT send a Referer header — WoPan CDN (apn.moedot.net) returns HTTP 400 if Referer is set.
        return AnimeVideoStream(
            url = encodeNonAsciiUrl(resolvedUrl),
            headers = emptyMap()
        )
    }

    private suspend fun requestPlaybackUrl(episodeId: Long, sourceId: Int?): String? {
        val payload = buildJsonObject {
            put("action", "fallback")
            put("episode_id", episodeId)
            if (sourceId != null) {
                put("source_id", sourceId)
            }
        }.toString()
        val raw = executeApi("/functions/v1/issue-web-playback", method = "POST", jsonBody = payload)
        val obj = json.parseToJsonElement(raw).jsonObject
        val directUrl = obj.stringValue("url")
        if (directUrl.startsWith("http")) return directUrl

        val candidates = obj["candidates"] as? JsonArray ?: return null
        if (sourceId != null) {
            val matched = candidates.firstNotNullOfOrNull { el ->
                val cand = el as? JsonObject ?: return@firstNotNullOfOrNull null
                if (cand.intValue("source_id") == sourceId) {
                    cand.stringValue("url").takeIf { it.startsWith("http") }
                } else {
                    null
                }
            }
            if (matched != null) return matched
        }
        return candidates.firstNotNullOfOrNull { el ->
            val cand = el as? JsonObject ?: return@firstNotNullOfOrNull null
            cand.stringValue("url").takeIf { it.startsWith("http") }
        }
    }

    private fun parseAnimeItem(el: JsonElement): AnimeItem? {
        val obj = el as? JsonObject ?: return null
        val animeId = obj.longValue("id") ?: return null
        val title = obj.stringValue("title")
        if (title.isBlank()) return null
        val cover = obj.stringValue("cover_url")
        val currentEp = obj.intValue("current_episodes") ?: 0
        val totalEp = obj.intValue("total_episodes") ?: 0
        val finished = (obj["is_finished"] as? JsonPrimitive)?.booleanOrNull == true
        val epInfo = when {
            finished && totalEp > 0 -> "全${totalEp}集"
            finished && currentEp > 0 -> "全${currentEp}集"
            currentEp > 0 -> "更新至第${currentEp}集"
            else -> ""
        }
        return AnimeItem(
            title = title,
            imgUrl = cover,
            detailUrl = "/anime/$animeId",
            episodeInfo = epInfo
        )
    }

    private fun formatEpisodeLabel(epNum: Double?, title: String, kind: String): String {
        val numStr = epNum?.let {
            if (it % 1.0 == 0.0) it.toInt().toString() else it.toString()
        }.orEmpty()
        val prefix = when (kind) {
            "sp", "ex" -> "SP$numStr"
            "ova" -> "OVA$numStr"
            "oad" -> "OAD$numStr"
            "movie" -> if (numStr.isNotBlank()) "剧场版$numStr" else "剧场版"
            else -> if (numStr.isNotBlank()) "第${numStr}集" else ""
        }
        val cleanTitle = title.trim()
        return when {
            prefix.isBlank() && cleanTitle.isNotBlank() -> cleanTitle
            cleanTitle.isBlank() || cleanTitle == prefix || cleanTitle == numStr -> prefix.ifBlank { "正片" }
            else -> "$prefix $cleanTitle"
        }
    }

    private fun extractAnimeId(detailUrl: String): Long? {
        val trimmed = detailUrl.trim()
        trimmed.toLongOrNull()?.let { return it }
        return Regex("""/anime/(\d+)""").find(trimmed)?.groupValues?.getOrNull(1)?.toLongOrNull()
    }

    private fun parsePlayParams(episodeUrl: String): Pair<Long, Int?>? {
        val trimmed = episodeUrl.trim()
        val epId = Regex("""/play/(\d+)""").find(trimmed)?.groupValues?.getOrNull(1)?.toLongOrNull()
            ?: trimmed.toLongOrNull()
            ?: return null
        val sourceId = Regex("""[?&]source=(\d+)""").find(trimmed)?.groupValues?.getOrNull(1)?.toIntOrNull()
        return epId to sourceId
    }

    private fun encodeNonAsciiUrl(rawUrl: String): String {
        if (rawUrl.all { it.code < 128 && it != ' ' }) return rawUrl
        return runCatching {
            val uri = URI(rawUrl)
            uri.toASCIIString()
        }.getOrElse {
            rawUrl.replace(" ", "%20")
        }
    }

    private fun JsonObject.stringValue(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    private fun JsonObject.intValue(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.longValue(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull

    private fun JsonObject.doubleValue(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull
}
