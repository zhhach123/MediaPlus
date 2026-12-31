package com.zhhach.mediaplus.feature.movie.data

import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.core.storage.KeyValueStore
import com.zhhach.mediaplus.core.storage.edit
import com.zhhach.mediaplus.core.util.FormatUtil
import com.zhhach.mediaplus.feature.movie.model.MagnetItem
import com.zhhach.mediaplus.feature.movie.model.MagnetSourceId
import com.zhhach.mediaplus.feature.movie.model.MagnetUtils
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MagnetSearchRepository(private val prefs: KeyValueStore) {

    companion object {
        const val PREFS_NAME = "magnet_search_prefs"
        private const val KEY_ALLOW_ADULT = "allow_adult_sources_v2"

        private const val CUE_PRIMARY_GATEWAY = "https://cue-api.nyork.cn"
        private const val CUE_FALLBACK_GATEWAY = "https://cue.mukicheung.com"
        private const val KNABEN_API_URL = "https://api.knaben.org/v1"
        private const val NYAA_RSS_BASE = "https://nyaa.si/?page=rss&c=0_0&f=0&q="
        private const val SUKEBEI_RSS_BASE = "https://sukebei.nyaa.si/?page=rss&c=0_0&f=0&q="
        private const val MIKAN_RSS_BASE = "https://mikanani.me/RSS/Search?searchstr="
        private const val DMHY_RSS_BASE = "https://share.dmhy.org/topics/rss/rss.xml?keyword="
        private const val APIBAY_BASE = "https://apibay.org/q.php?cat=0&q="
        private const val ACGRIP_RSS_BASE = "https://acg.rip/.xml?term="

        private val HEX40_REGEX = Regex("""([a-fA-F0-9]{40})""")
        private val CJK_REGEX = Regex("""[\u4E00-\u9FFF\u3040-\u30FF\u3400-\u4DBF]""")
        private val CJK_DIGIT_SPACE_REGEX = Regex("""([\u4E00-\u9FFF])\s+(\d+)\b""")
        private val JAV_CODE_REGEX = Regex("""(?<![A-Za-z0-9-])([A-Za-z]{2,6})(\d{3,5})(?![A-Za-z0-9-])""")
        private val JAV_EXCLUDED_PREFIXES = setOf("EP", "VOL", "OVA", "OAD", "PART", "DISC", "CD", "MP", "AV")
        private val ANIME_HINTS = listOf(
            "anime", "subs", "sub", "ova", "oad", "bdrip", "webrip", "raw",
            "字幕", "番剧", "动漫", "剧场版", "新番", "全集", "国漫", "日漫"
        )
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun isAllowAdultSources(): Boolean = prefs.getBoolean(KEY_ALLOW_ADULT, true)

    fun setAllowAdultSources(allow: Boolean) {
        prefs.edit { putBoolean(KEY_ALLOW_ADULT, allow) }
    }

    suspend fun search(
        query: String,
        source: MagnetSourceId,
        allowAdult: Boolean = isAllowAdultSources()
    ): List<MagnetItem> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        // If user pasted a magnet link directly, turn it into an immediate actionable item.
        if (trimmed.startsWith("magnet:?", ignoreCase = true)) {
            val hash = MagnetUtils.extractInfoHash(trimmed)
            if (hash.isNotBlank()) {
                val dn = Regex("""dn=([^&]+)""").find(trimmed)?.groupValues?.getOrNull(1)
                    ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
                    ?: "磁力任务 ${hash.take(8)}"
                return listOf(
                    MagnetItem(
                        title = dn,
                        infoHash = hash,
                        magnetUri = MagnetUtils.enrichMagnetWithTrackers(trimmed),
                        sizeText = "解析后显示",
                        seeders = 0,
                        leechers = 0,
                        dateText = "直接磁力",
                        sourceName = "自定义磁力",
                        qualityTags = MagnetUtils.extractQualityTags(dn)
                    )
                )
            }
        }

        return when (source) {
            MagnetSourceId.ALL -> searchAll(trimmed, allowAdult)
            MagnetSourceId.CUE_4K -> searchCueGateway(trimmed)
            MagnetSourceId.KNABEN -> searchKnaben(trimmed, allowAdult)
            MagnetSourceId.NYAA -> searchNyaa(trimmed)
            MagnetSourceId.SUKEBEI -> {
                if (!allowAdult) emptyList() else searchSukebei(trimmed)
            }
            MagnetSourceId.MIKAN -> searchMikan(trimmed)
            MagnetSourceId.DMHY -> searchDmhy(trimmed)
            MagnetSourceId.APIBAY -> searchApiBay(trimmed)
            MagnetSourceId.ACGRIP -> searchAcgRip(trimmed, maxTorrentDownloads = 4)
        }
    }

    private suspend fun searchAll(query: String, allowAdult: Boolean): List<MagnetItem> = coroutineScope {
        val cueJob = async { runCatching { searchCueGateway(query) }.getOrDefault(emptyList()) }
        val knabenJob = async { runCatching { searchKnaben(query, allowAdult) }.getOrDefault(emptyList()) }
        val nyaaJob = async { runCatching { searchNyaa(query) }.getOrDefault(emptyList()) }
        val mikanJob = async { runCatching { searchMikan(query) }.getOrDefault(emptyList()) }
        val dmhyJob = async { runCatching { searchDmhy(query) }.getOrDefault(emptyList()) }
        val apiBayJob = async { runCatching { searchApiBay(query) }.getOrDefault(emptyList()) }
        val sukebeiJob = if (allowAdult) {
            async<List<MagnetItem>> { runCatching { searchSukebei(query) }.getOrDefault(emptyList()) }
        } else {
            null
        }

        val mikanResults = mikanJob.await()
        val dmhyResults = dmhyJob.await()

        // ACG.RIP fallback: only triggered in Chinese or anime searches when Mikan + DMHY < 2
        val acgRipResults = if (isChineseOrAnimeQuery(query) && (mikanResults.size + dmhyResults.size) < 2) {
            runCatching { searchAcgRip(query, maxTorrentDownloads = 2) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val merged = buildList {
            addAll(cueJob.await())
            addAll(knabenJob.await())
            addAll(nyaaJob.await())
            if (sukebeiJob != null) addAll(sukebeiJob.await())
            addAll(mikanResults)
            addAll(dmhyResults)
            addAll(apiBayJob.await())
            addAll(acgRipResults)
        }

        val seenHashes = LinkedHashSet<String>()
        merged
            .sortedWith(
                compareByDescending<MagnetItem> { it.qualityScore }
                    .thenByDescending { it.seeders }
            )
            .filter { item ->
                val key = item.infoHash.lowercase().ifBlank { item.title }
                seenHashes.add(key)
            }
    }

    // ==================== 0. Cue 4K Gateway (POST JSON) ====================

    private suspend fun searchCueGateway(query: String): List<MagnetItem> = coroutineScope {
        val compact = CJK_DIGIT_SPACE_REGEX.replace(query.trim(), "$1$2")
        val variants = buildList {
            if (compact != query.trim()) add(compact)
            add(query.trim())
        }
        val gateways = listOf(CUE_PRIMARY_GATEWAY, CUE_FALLBACK_GATEWAY)
        var lastError: Throwable? = null

        for (gateway in gateways) {
            var gatewayReachable = false
            for (q in variants) {
                val payload = buildJsonObject { put("query", q) }.toString()
                val body = runCatching {
                    HttpClient.postJson(
                        url = "$gateway/v1/search",
                        jsonBody = payload,
                        headers = mapOf("Accept" to "application/json")
                    )
                }.onFailure { lastError = it }.getOrNull() ?: continue

                gatewayReachable = true
                val parsed = parseCueGatewayResponse(body, gateway)
                if (parsed.isNotEmpty()) {
                    return@coroutineScope parsed
                }
            }
            if (gatewayReachable) {
                return@coroutineScope emptyList()
            }
        }
        lastError?.let { throw it }
        emptyList()
    }

    private suspend fun parseCueGatewayResponse(body: String, gateway: String): List<MagnetItem> = coroutineScope {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return@coroutineScope emptyList()
        val items = root["items"] as? JsonArray ?: return@coroutineScope emptyList()

        // First collect items with direct magnets, and optionally resolve up to 6 items that only have `ref`
        var pendingResolveCount = 0
        val jobs = items.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val rawName = obj["name"].asStr().trim()
            val rawTitle = obj["title"].asStr().trim()
            val displayTitle = rawName.ifBlank { rawTitle }
            if (displayTitle.isBlank()) return@mapNotNull null

            val directMagnet = obj["magnet"].asStr().trim()
            val ref = obj["ref"].asStr().trim()
            val resolution = obj["resolution"].asInt()
            val year = obj["year"].asInt()
            val rawSize = obj["size"].asLong()

            if (directMagnet.isBlank() && (ref.isBlank() || pendingResolveCount >= 6)) {
                return@mapNotNull null
            }
            if (directMagnet.isBlank()) pendingResolveCount++

            async {
                val resolvedMagnet = directMagnet.ifBlank {
                    resolveCueRef(gateway, ref)
                }
                val hash = MagnetUtils.extractInfoHash(resolvedMagnet)
                if (hash.isBlank()) return@async null

                val magnetUri = if (resolvedMagnet.startsWith("magnet:?", ignoreCase = true)) {
                    MagnetUtils.enrichMagnetWithTrackers(resolvedMagnet)
                } else {
                    MagnetUtils.buildMagnetUri(hash, displayTitle)
                }

                val parsedSize = if (rawSize > 0L) {
                    rawSize to FormatUtil.formatFileSize(rawSize)
                } else {
                    MagnetUtils.parseSizeBytes(displayTitle)
                }
                val sizeBytes = parsedSize?.first ?: 0L
                val sizeText = parsedSize?.second ?: "未知大小"
                val dateText = if (year in 1900..2100) year.toString() else ""

                MagnetItem(
                    title = displayTitle,
                    infoHash = hash,
                    magnetUri = magnetUri,
                    sizeText = sizeText,
                    seeders = 0,
                    leechers = 0,
                    dateText = dateText,
                    sourceName = "Cue 4K",
                    qualityTags = MagnetUtils.extractQualityTags(displayTitle, resolutionHint = resolution),
                    sizeBytes = sizeBytes,
                    qualityScore = MagnetUtils.computeQualityScore(
                        title = displayTitle,
                        seeders = 0,
                        sizeBytes = sizeBytes,
                        resolutionHint = resolution,
                        isCueSource = true
                    )
                )
            }
        }
        val seen = LinkedHashSet<String>()
        jobs.awaitAll()
            .filterNotNull()
            .sortedByDescending { it.qualityScore }
            .filter { seen.add(it.infoHash.lowercase()) }
    }

    private suspend fun resolveCueRef(gateway: String, ref: String): String {
        if (ref.isBlank()) return ""
        val payload = buildJsonObject { put("ref", ref) }.toString()
        val body = runCatching {
            HttpClient.postJson(
                url = "$gateway/v1/resolve",
                jsonBody = payload,
                headers = mapOf("Accept" to "application/json")
            )
        }.getOrNull() ?: return ""
        val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return ""
        return obj["magnet"].asStr().trim()
    }

    // ==================== 1. Knaben (POST JSON) ====================

    private suspend fun searchKnaben(query: String, allowAdult: Boolean): List<MagnetItem> {
        val payload = buildJsonObject {
            put("query", query)
            put("search_type", "100%")
            put("search_field", "title")
            put("order_by", "seeders")
            put("order_direction", "desc")
            put("size", 40)
            put("hide_unsafe", true)
            put("hide_xxx", !allowAdult)
        }.toString()

        val body = HttpClient.postJson(KNABEN_API_URL, payload)
        val root = json.parseToJsonElement(body).jsonObject
        val hits = root["hits"] as? JsonArray ?: return emptyList()

        return hits.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val title = obj["title"].asStr().trim()
            val magnetRaw = obj["magnetUrl"].asStr().ifBlank { obj["link"].asStr() }
            val hash = MagnetUtils.extractInfoHash(obj["hash"].asStr())
                .ifBlank { MagnetUtils.extractInfoHash(magnetRaw) }
            if (title.isBlank() || hash.isBlank()) return@mapNotNull null

            val magnetUri = if (magnetRaw.startsWith("magnet:?", ignoreCase = true)) {
                MagnetUtils.enrichMagnetWithTrackers(magnetRaw)
            } else {
                MagnetUtils.buildMagnetUri(hash, title)
            }
            val bytes = obj["bytes"].asLong()
            val seeders = obj["seeders"].asInt()
            val peers = obj["peers"].asInt()
            val dateText = obj["date"].asStr().substringBefore("T").substringBefore(" ")
            val origin = obj["cachedOrigin"].asStr().trim()
            val sourceLabel = if (origin.isNotBlank()) "Knaben·$origin" else "Knaben"

            MagnetItem(
                title = title,
                infoHash = hash,
                magnetUri = magnetUri,
                sizeText = if (bytes > 0L) FormatUtil.formatFileSize(bytes) else "未知大小",
                seeders = seeders,
                leechers = peers,
                dateText = dateText,
                sourceName = sourceLabel,
                qualityTags = MagnetUtils.extractQualityTags(title),
                sizeBytes = bytes,
                qualityScore = MagnetUtils.computeQualityScore(title, seeders, bytes)
            )
        }
    }

    // ==================== 2. Nyaa (RSS XML) ====================

    private suspend fun searchNyaa(query: String): List<MagnetItem> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val xml = HttpClient.getString("$NYAA_RSS_BASE$encoded")
        return parseNyaaStyleRss(xml, sourceName = "Nyaa")
    }

    // ==================== 3. Sukebei Nyaa (RSS XML) ====================

    private suspend fun searchSukebei(query: String): List<MagnetItem> {
        val normalized = normalizeSukebeiQuery(query)
        val encoded = URLEncoder.encode(normalized, "UTF-8")
        val xml = HttpClient.getString("$SUKEBEI_RSS_BASE$encoded")
        return parseNyaaStyleRss(xml, sourceName = "Sukebei")
    }

    internal fun normalizeSukebeiQuery(raw: String): String {
        return JAV_CODE_REGEX.replace(raw.trim()) { match ->
            val prefix = match.groupValues[1].uppercase(Locale.US)
            val number = match.groupValues[2]
            if (prefix in JAV_EXCLUDED_PREFIXES) {
                match.value
            } else {
                "$prefix-$number"
            }
        }
    }

    private fun parseNyaaStyleRss(xml: String, sourceName: String): List<MagnetItem> {
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        return doc.select("item").mapNotNull { item ->
            val title = item.xmlText("title")
            val hash = MagnetUtils.extractInfoHash(item.xmlText("nyaa:infoHash"))
            if (title.isBlank() || hash.isBlank()) return@mapNotNull null

            val seeders = item.xmlText("nyaa:seeders").toIntOrNull() ?: 0
            val leechers = item.xmlText("nyaa:leechers").toIntOrNull() ?: 0
            val sizeText = item.xmlText("nyaa:size").ifBlank { "未知大小" }
            val dateText = formatRssDate(item.xmlText("pubDate"))

            val parsedSizeBytes = MagnetUtils.parseSizeBytes(sizeText)?.first ?: 0L
            MagnetItem(
                title = title,
                infoHash = hash,
                magnetUri = MagnetUtils.buildMagnetUri(hash, title),
                sizeText = sizeText,
                seeders = seeders,
                leechers = leechers,
                dateText = dateText,
                sourceName = sourceName,
                qualityTags = MagnetUtils.extractQualityTags(title),
                sizeBytes = parsedSizeBytes,
                qualityScore = MagnetUtils.computeQualityScore(title, seeders, parsedSizeBytes)
            )
        }
    }

    // ==================== 4. 蜜柑计划 Mikan (RSS XML) ====================

    private suspend fun searchMikan(query: String): List<MagnetItem> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val xml = HttpClient.getString("$MIKAN_RSS_BASE$encoded")
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())

        return doc.select("item").mapNotNull { item ->
            val title = item.xmlText("title")
            val enclosure = item.getElementsByTag("enclosure").firstOrNull()
            val enclosureUrl = enclosure?.attr("url").orEmpty()
            val link = item.xmlText("link")
            val guid = item.xmlText("guid")

            val hash = extractHex40(enclosureUrl)
                .ifBlank { extractHex40(link) }
                .ifBlank { extractHex40(guid) }
            if (title.isBlank() || hash.isBlank()) return@mapNotNull null

            val sizeBytes = enclosure?.attr("length")?.toLongOrNull()
                ?: item.xmlText("contentLength").toLongOrNull()
                ?: 0L
            val pubDateRaw = item.xmlText("pubDate")

            MagnetItem(
                title = title,
                infoHash = hash,
                magnetUri = MagnetUtils.buildMagnetUri(hash, title),
                sizeText = if (sizeBytes > 0L) FormatUtil.formatFileSize(sizeBytes) else "未知大小",
                seeders = 0,
                leechers = 0,
                dateText = formatRssDate(pubDateRaw),
                sourceName = "蜜柑计划",
                qualityTags = MagnetUtils.extractQualityTags(title),
                sizeBytes = sizeBytes,
                qualityScore = MagnetUtils.computeQualityScore(title, 0, sizeBytes)
            )
        }
    }

    // ==================== 5. 动漫花园 DMHY (RSS XML) ====================

    private suspend fun searchDmhy(query: String): List<MagnetItem> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val xml = HttpClient.getString("$DMHY_RSS_BASE$encoded")
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())

        return doc.select("item").mapNotNull { item ->
            val title = item.xmlText("title")
            val enclosure = item.getElementsByTag("enclosure").firstOrNull()
            val enclosureUrl = enclosure?.attr("url").orEmpty()
            val hash = MagnetUtils.extractInfoHash(enclosureUrl)
            if (title.isBlank() || hash.isBlank()) return@mapNotNull null

            val magnetUri = if (enclosureUrl.startsWith("magnet:?", ignoreCase = true)) {
                MagnetUtils.enrichMagnetWithTrackers(enclosureUrl)
            } else {
                MagnetUtils.buildMagnetUri(hash, title)
            }
            val sizeBytes = enclosure?.attr("length")?.toLongOrNull() ?: 0L
            val dateText = formatRssDate(item.xmlText("pubDate"))

            MagnetItem(
                title = title,
                infoHash = hash,
                magnetUri = magnetUri,
                sizeText = if (sizeBytes > 0L) FormatUtil.formatFileSize(sizeBytes) else "未知大小",
                seeders = 0,
                leechers = 0,
                dateText = dateText,
                sourceName = "动漫花园",
                qualityTags = MagnetUtils.extractQualityTags(title),
                sizeBytes = sizeBytes,
                qualityScore = MagnetUtils.computeQualityScore(title, 0, sizeBytes)
            )
        }
    }

    // ==================== 6. APIBay / TPB (JSON) ====================

    private suspend fun searchApiBay(query: String): List<MagnetItem> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val body = HttpClient.getString("$APIBAY_BASE$encoded")
        val arr = json.parseToJsonElement(body).jsonArray
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

        return arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val hash = MagnetUtils.extractInfoHash(obj["info_hash"].asStr())
            val name = obj["name"].asStr()
            if (hash.isBlank() || hash.all { it == '0' } || name.equals("No results returned", true)) {
                return@mapNotNull null
            }
            val sizeBytes = obj["size"].asLong()
            val seeders = obj["seeders"].asInt()
            val leechers = obj["leechers"].asInt()
            val addedSec = obj["added"].asLong()
            val dateText = if (addedSec > 0L) dateFormat.format(Date(addedSec * 1000L)) else ""

            MagnetItem(
                title = name,
                infoHash = hash,
                magnetUri = MagnetUtils.buildMagnetUri(hash, name),
                sizeText = FormatUtil.formatFileSize(sizeBytes),
                seeders = seeders,
                leechers = leechers,
                dateText = dateText,
                sourceName = "APIBay",
                qualityTags = MagnetUtils.extractQualityTags(name),
                sizeBytes = sizeBytes,
                qualityScore = MagnetUtils.computeQualityScore(name, seeders, sizeBytes)
            )
        }
    }

    // ==================== 7. ACG.RIP (RSS XML + 本地 Bencode SHA-1 解析) ====================

    private suspend fun searchAcgRip(query: String, maxTorrentDownloads: Int = 2): List<MagnetItem> = coroutineScope {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val xml = HttpClient.getString("$ACGRIP_RSS_BASE$encoded")
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        val items = doc.select("item").take(maxTorrentDownloads)

        items.map { item ->
            async {
                runCatching {
                    val title = item.xmlText("title")
                    if (title.isBlank()) return@runCatching null

                    val enclosure = item.getElementsByTag("enclosure").firstOrNull()
                    val torrentUrl = enclosure?.attr("url").orEmpty().ifBlank {
                        val link = item.xmlText("link")
                        if (link.isNotBlank() && !link.endsWith(".torrent")) "$link.torrent" else link
                    }
                    if (torrentUrl.isBlank()) return@runCatching null

                    val torrentBytes = HttpClient.getBytes(torrentUrl)
                    val parsed = BencodeTorrentParser.parseInfoHashAndSize(torrentBytes)
                        ?: return@runCatching null

                    val enclosureBytes = enclosure?.attr("length")?.toLongOrNull() ?: 0L
                    val totalSize = if (parsed.totalSizeBytes > 0L) parsed.totalSizeBytes else enclosureBytes
                    val dateText = formatRssDate(item.xmlText("pubDate"))

                    MagnetItem(
                        title = title,
                        infoHash = parsed.infoHashHex,
                        magnetUri = MagnetUtils.buildMagnetUri(parsed.infoHashHex, title),
                        sizeText = if (totalSize > 0L) FormatUtil.formatFileSize(totalSize) else "未知大小",
                        seeders = 0,
                        leechers = 0,
                        dateText = dateText,
                        sourceName = "ACG.RIP",
                        qualityTags = MagnetUtils.extractQualityTags(title),
                        sizeBytes = totalSize,
                        qualityScore = MagnetUtils.computeQualityScore(title, 0, totalSize)
                    )
                }.getOrNull()
            }
        }.awaitAll().filterNotNull()
    }

    // ==================== Helpers ====================

    private fun isChineseOrAnimeQuery(query: String): Boolean {
        if (CJK_REGEX.containsMatchIn(query)) return true
        val lower = query.lowercase(Locale.US)
        return ANIME_HINTS.any { it in lower }
    }

    private fun Element.xmlText(tagName: String): String {
        return getElementsByTag(tagName).firstOrNull()?.text()?.trim().orEmpty()
    }

    private fun extractHex40(text: String): String {
        if (text.isBlank()) return ""
        return HEX40_REGEX.find(text)?.groupValues?.getOrNull(1)?.lowercase().orEmpty()
    }

    private fun formatRssDate(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        // Handle ISO-8601 dates (e.g., Mikan "2026-04-17T12:00:00.000")
        if (trimmed.length >= 10 && trimmed[4] == '-' && trimmed[7] == '-') {
            return trimmed.substring(0, 10)
        }
        val patterns = listOf(
            "EEE, dd MMM yyyy HH:mm:ss Z",
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "dd MMM yyyy HH:mm:ss Z"
        )
        val outFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        for (pattern in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).parse(trimmed)
            }.getOrNull()
            if (parsed != null) return outFmt.format(parsed)
        }
        return trimmed.take(16)
    }

    private fun JsonElement?.asStr(): String =
        (this as? JsonPrimitive)?.contentOrNull ?: ""

    private fun JsonElement?.asInt(): Int =
        (this as? JsonPrimitive)?.intOrNull ?: (this as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0

    private fun JsonElement?.asLong(): Long =
        (this as? JsonPrimitive)?.longOrNull ?: (this as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: 0L
}

/**
 * Minimal, strict BitTorrent Bencode parser that locates the raw byte range of the top-level
 * `"info"` dictionary to compute its SHA-1 InfoHash (BTIH) and optional total content size.
 */
private object BencodeTorrentParser {

    data class ParsedTorrent(
        val infoHashHex: String,
        val totalSizeBytes: Long
    )

    fun parseInfoHashAndSize(data: ByteArray): ParsedTorrent? {
        if (data.isEmpty() || data[0] != 'd'.code.toByte()) return null
        var pos = 1
        while (pos < data.size && data[pos] != 'e'.code.toByte()) {
            val keyRes = readByteString(data, pos) ?: return null
            val key = String(data, keyRes.contentStart, keyRes.contentLen, Charsets.UTF_8)
            val valStart = keyRes.nextPos
            val valEnd = skipValue(data, valStart)
            if (valEnd < 0) return null

            if (key == "info") {
                val digest = MessageDigest.getInstance("SHA-1")
                digest.update(data, valStart, valEnd - valStart)
                val hex = digest.digest().joinToString("") { "%02x".format(it) }
                val size = extractInfoTotalSize(data, valStart, valEnd)
                return ParsedTorrent(infoHashHex = hex, totalSizeBytes = size)
            }
            pos = valEnd
        }
        return null
    }

    private data class ByteStringSlice(
        val contentStart: Int,
        val contentLen: Int,
        val nextPos: Int
    )

    private fun readByteString(data: ByteArray, start: Int): ByteStringSlice? {
        var p = start
        var len = 0
        var hasDigit = false
        while (p < data.size) {
            val b = data[p].toInt()
            if (b in '0'.code..'9'.code) {
                hasDigit = true
                len = len * 10 + (b - '0'.code)
                p++
            } else if (b == ':'.code && hasDigit) {
                val contentStart = p + 1
                val nextPos = contentStart + len
                if (len < 0 || nextPos > data.size) return null
                return ByteStringSlice(contentStart, len, nextPos)
            } else {
                return null
            }
        }
        return null
    }

    private fun readInteger(data: ByteArray, start: Int): Pair<Long, Int>? {
        if (start >= data.size || data[start] != 'i'.code.toByte()) return null
        var p = start + 1
        while (p < data.size && data[p] != 'e'.code.toByte()) p++
        if (p >= data.size) return null
        val value = String(data, start + 1, p - (start + 1), Charsets.US_ASCII).toLongOrNull() ?: return null
        return value to (p + 1)
    }

    private fun skipValue(data: ByteArray, start: Int): Int {
        if (start < 0 || start >= data.size) return -1
        return when (data[start].toInt().toChar()) {
            'i' -> {
                var p = start + 1
                while (p < data.size && data[p] != 'e'.code.toByte()) p++
                if (p < data.size) p + 1 else -1
            }
            'l' -> {
                var p = start + 1
                while (p < data.size && data[p] != 'e'.code.toByte()) {
                    p = skipValue(data, p)
                    if (p < 0) return -1
                }
                if (p < data.size) p + 1 else -1
            }
            'd' -> {
                var p = start + 1
                while (p < data.size && data[p] != 'e'.code.toByte()) {
                    val key = readByteString(data, p) ?: return -1
                    p = skipValue(data, key.nextPos)
                    if (p < 0) return -1
                }
                if (p < data.size) p + 1 else -1
            }
            in '0'..'9' -> readByteString(data, start)?.nextPos ?: -1
            else -> -1
        }
    }

    private fun extractInfoTotalSize(data: ByteArray, infoStart: Int, infoEnd: Int): Long {
        if (infoStart >= infoEnd || data[infoStart] != 'd'.code.toByte()) return 0L
        var pos = infoStart + 1
        var singleLength = 0L
        var multiLength = 0L

        while (pos < infoEnd && data[pos] != 'e'.code.toByte()) {
            val keyRes = readByteString(data, pos) ?: break
            val key = String(data, keyRes.contentStart, keyRes.contentLen, Charsets.UTF_8)
            val valStart = keyRes.nextPos
            val valEnd = skipValue(data, valStart)
            if (valEnd < 0 || valEnd > infoEnd) break

            when (key) {
                "length" -> {
                    singleLength = readInteger(data, valStart)?.first?.coerceAtLeast(0L) ?: 0L
                }
                "files" -> {
                    if (valStart < valEnd && data[valStart] == 'l'.code.toByte()) {
                        var fp = valStart + 1
                        while (fp < valEnd && data[fp] != 'e'.code.toByte()) {
                            val itemEnd = skipValue(data, fp)
                            if (itemEnd < 0 || itemEnd > valEnd) break
                            if (data[fp] == 'd'.code.toByte()) {
                                var dp = fp + 1
                                while (dp < itemEnd && data[dp] != 'e'.code.toByte()) {
                                    val fk = readByteString(data, dp) ?: break
                                    val fkName = String(data, fk.contentStart, fk.contentLen, Charsets.UTF_8)
                                    val fvStart = fk.nextPos
                                    val fvEnd = skipValue(data, fvStart)
                                    if (fvEnd < 0 || fvEnd > itemEnd) break
                                    if (fkName == "length") {
                                        multiLength += readInteger(data, fvStart)?.first?.coerceAtLeast(0L) ?: 0L
                                    }
                                    dp = fvEnd
                                }
                            }
                            fp = itemEnd
                        }
                    }
                }
            }
            pos = valEnd
        }
        return if (multiLength > 0L) multiLength else singleLength
    }
}
