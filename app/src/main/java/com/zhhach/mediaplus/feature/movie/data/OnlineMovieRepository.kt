package com.zhhach.mediaplus.feature.movie.data

import android.content.Context
import androidx.core.content.edit
import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.feature.movie.model.OnlineMovieCategory
import com.zhhach.mediaplus.feature.movie.model.OnlineMovieEpisode
import com.zhhach.mediaplus.feature.movie.model.OnlineMovieFavorite
import com.zhhach.mediaplus.feature.movie.model.OnlineMovieItem
import com.zhhach.mediaplus.feature.movie.model.OnlineMoviePageResult
import com.zhhach.mediaplus.feature.movie.model.OnlineMoviePlayLine
import com.zhhach.mediaplus.feature.movie.model.OnlineMovieSource
import com.zhhach.mediaplus.feature.movie.model.OnlineMovieSourceType
import com.zhhach.mediaplus.feature.movie.model.OnlineMovieWatchRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

class OnlineMovieRepository(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val categoryCache = ConcurrentHashMap<String, List<OnlineMovieCategory>>()

    private val _watchHistory = MutableStateFlow(loadWatchRecords().sortedByDescending { it.updatedAt })
    val watchHistory: StateFlow<List<OnlineMovieWatchRecord>> = _watchHistory.asStateFlow()

    private val _favorites = MutableStateFlow(loadFavorites().sortedByDescending { it.addedAt })
    val favorites: StateFlow<List<OnlineMovieFavorite>> = _favorites.asStateFlow()

    fun getSources(): List<OnlineMovieSource> {
        val list = BUILTIN_SOURCES.toMutableList()
        val customUrl = getCustomApiUrl()
        if (customUrl.isNotBlank()) {
            list.add(
                0,
                OnlineMovieSource(
                    id = CUSTOM_SOURCE_ID,
                    name = getCustomSourceName().ifBlank { "自定义源" },
                    apiUrl = customUrl,
                    isCustom = true
                )
            )
        }
        return list
    }

    fun getSelectedSource(): OnlineMovieSource {
        val sources = getSources()
        val savedId = prefs.getString(KEY_SELECTED_SOURCE_ID, null)
        return sources.firstOrNull { it.id == savedId } ?: sources.first()
    }

    fun setSelectedSourceId(sourceId: String) {
        prefs.edit { putString(KEY_SELECTED_SOURCE_ID, sourceId) }
    }

    fun getCustomApiUrl(): String {
        return prefs.getString(KEY_CUSTOM_API_URL, "").orEmpty().trim()
    }

    fun getCustomSourceName(): String {
        return prefs.getString(KEY_CUSTOM_SOURCE_NAME, "自定义源").orEmpty().trim()
    }

    fun setCustomSource(name: String, apiUrl: String) {
        val normalizedUrl = normalizeApiUrl(apiUrl)
        val cleanName = name.trim().ifBlank { "自定义源" }
        prefs.edit {
            putString(KEY_CUSTOM_SOURCE_NAME, cleanName)
            putString(KEY_CUSTOM_API_URL, normalizedUrl)
            if (normalizedUrl.isNotBlank()) {
                putString(KEY_SELECTED_SOURCE_ID, CUSTOM_SOURCE_ID)
            } else if (prefs.getString(KEY_SELECTED_SOURCE_ID, null) == CUSTOM_SOURCE_ID) {
                putString(KEY_SELECTED_SOURCE_ID, BUILTIN_SOURCES.first().id)
            }
        }
        categoryCache.remove(CUSTOM_SOURCE_ID)
    }

    fun clearCustomSource() {
        setCustomSource("", "")
    }

    fun clearCategoryCache() {
        categoryCache.clear()
    }

    fun getWatchRecord(uniqueKey: String): OnlineMovieWatchRecord? {
        return _watchHistory.value.firstOrNull { it.uniqueKey == uniqueKey }
    }

    fun getRecentWatchRecords(): List<OnlineMovieWatchRecord> {
        return _watchHistory.value
    }

    fun saveWatchRecord(record: OnlineMovieWatchRecord) {
        val updated = buildList {
            add(record.copy(updatedAt = System.currentTimeMillis()))
            _watchHistory.value
                .filterNot { it.uniqueKey == record.uniqueKey }
                .take(MAX_WATCH_HISTORY - 1)
                .forEach { add(it) }
        }
        _watchHistory.value = updated
        runCatching {
            prefs.edit { putString(KEY_WATCH_HISTORY, json.encodeToString(updated)) }
        }
    }

    fun removeWatchRecord(uniqueKey: String) {
        val updated = _watchHistory.value.filterNot { it.uniqueKey == uniqueKey }
        _watchHistory.value = updated
        runCatching {
            prefs.edit { putString(KEY_WATCH_HISTORY, json.encodeToString(updated)) }
        }
    }

    fun clearWatchHistory() {
        _watchHistory.value = emptyList()
        runCatching {
            prefs.edit { remove(KEY_WATCH_HISTORY) }
        }
    }

    fun isFavorite(uniqueKey: String): Boolean {
        return _favorites.value.any { it.uniqueKey == uniqueKey }
    }

    fun toggleFavorite(item: OnlineMovieItem): Boolean {
        val current = _favorites.value
        val exists = current.any { it.uniqueKey == item.uniqueKey }
        val updated = if (exists) {
            current.filterNot { it.uniqueKey == item.uniqueKey }
        } else {
            listOf(OnlineMovieFavorite.fromItem(item)) + current
        }
        _favorites.value = updated
        runCatching {
            prefs.edit { putString(KEY_FAVORITES, json.encodeToString(updated)) }
        }
        return !exists
    }

    fun removeFavorite(uniqueKey: String) {
        val updated = _favorites.value.filterNot { it.uniqueKey == uniqueKey }
        _favorites.value = updated
        runCatching {
            prefs.edit { putString(KEY_FAVORITES, json.encodeToString(updated)) }
        }
    }

    private fun loadWatchRecords(): List<OnlineMovieWatchRecord> {
        val raw = prefs.getString(KEY_WATCH_HISTORY, null) ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<OnlineMovieWatchRecord>>(raw)
        }.getOrDefault(emptyList())
    }

    private fun loadFavorites(): List<OnlineMovieFavorite> {
        val raw = prefs.getString(KEY_FAVORITES, null) ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<OnlineMovieFavorite>>(raw)
        }.getOrDefault(emptyList())
    }

    suspend fun fetchCategories(
        source: OnlineMovieSource,
        forceRefresh: Boolean = false,
        allowAdult: Boolean = true
    ): List<OnlineMovieCategory> = withContext(Dispatchers.IO) {
        if (source.type == OnlineMovieSourceType.IKANBOT) {
            return@withContext IKANBOT_CATEGORIES.map { it.toCategory() }
        }
        val cacheKey = "${source.id}:$allowAdult"
        if (!forceRefresh) {
            categoryCache[cacheKey]?.let { return@withContext it }
        }
        val url = buildQueryUrl(source.apiUrl, mapOf("ac" to "list", "pg" to "1"))
        val raw = HttpClient.getString(url, headers = JSON_HEADERS)
        val root = parseJsonObject(raw)
        val classArray = root["class"]?.jsonArrayOrNull() ?: return@withContext listOf(OnlineMovieCategory.LATEST)

        val parsed = classArray.mapNotNull { elem ->
            val obj = elem.jsonObjectOrNull() ?: return@mapNotNull null
            val id = obj.intField("type_id") ?: return@mapNotNull null
            val name = obj.stringField("type_name").trim()
            val pid = obj.intField("type_pid") ?: 0
            if (name.isBlank() || (!allowAdult && isBlockedCategory(name))) return@mapNotNull null
            OnlineMovieCategory(id = id, name = name, parentId = pid)
        }

        // Put top-level categories first, then popular sub-categories
        val topLevel = parsed.filter { it.parentId == 0 }
        val subLevel = parsed.filter { it.parentId != 0 }
        val ordered = buildList {
            add(OnlineMovieCategory.LATEST)
            addAll(topLevel)
            addAll(subLevel)
        }.distinctBy { it.id }.take(24)

        categoryCache[cacheKey] = ordered
        ordered
    }

    suspend fun fetchList(
        source: OnlineMovieSource,
        categoryId: Int = 0,
        page: Int = 1,
        allowAdult: Boolean = true
    ): OnlineMoviePageResult = withContext(Dispatchers.IO) {
        if (source.type == OnlineMovieSourceType.IKANBOT) {
            return@withContext fetchIkanbotList(source, categoryId, page)
        }
        val params = linkedMapOf(
            "ac" to "detail",
            "pg" to page.coerceAtLeast(1).toString()
        )
        if (categoryId > 0) {
            params["t"] = categoryId.toString()
        }
        val url = buildQueryUrl(source.apiUrl, params)
        val raw = HttpClient.getString(url, headers = JSON_HEADERS)
        parsePageResult(raw, source, page, allowAdult)
    }

    suspend fun searchSource(
        source: OnlineMovieSource,
        keyword: String,
        page: Int = 1,
        allowAdult: Boolean = true
    ): OnlineMoviePageResult = withContext(Dispatchers.IO) {
        val cleanKeyword = keyword.trim()
        if (cleanKeyword.isEmpty()) {
            return@withContext OnlineMoviePageResult(emptyList(), page = 1, pageCount = 1, total = 0)
        }
        val primary = executeSingleSourceSearch(source, cleanKeyword, page, allowAdult)
        if (primary.items.isNotEmpty() || page > 1) {
            return@withContext primary
        }
        // MoonTV-style fallback: strip brackets / year / subtitle punctuation and retry main title
        val fallbackQuery = getFallbackSearchQuery(cleanKeyword)
        if (fallbackQuery != null) {
            return@withContext executeSingleSourceSearch(source, fallbackQuery, page = 1, allowAdult = allowAdult)
        }
        primary
    }

    private suspend fun executeSingleSourceSearch(
        source: OnlineMovieSource,
        keyword: String,
        page: Int,
        allowAdult: Boolean
    ): OnlineMoviePageResult {
        if (source.type == OnlineMovieSourceType.IKANBOT) {
            return searchIkanbot(source, keyword)
        }
        val params = linkedMapOf(
            "ac" to "detail",
            "wd" to keyword,
            "pg" to page.coerceAtLeast(1).toString()
        )
        val url = buildQueryUrl(source.apiUrl, params)
        val raw = HttpClient.getString(url, headers = JSON_HEADERS)
        return parsePageResult(raw, source, page, allowAdult)
    }

    suspend fun searchAllSources(
        keyword: String,
        allowAdult: Boolean = true
    ): List<OnlineMovieItem> = coroutineScope {
        val cleanKeyword = keyword.trim()
        if (cleanKeyword.isEmpty()) return@coroutineScope emptyList()
        val sources = getSources()

        // Hard 6s timeout per source (inspired by MoonTV) so a single slow site never blocks aggregate search
        suspend fun queryWave(term: String): List<OnlineMovieItem> = coroutineScope {
            sources.map { source ->
                async(Dispatchers.IO) {
                    withTimeoutOrNull(AGGREGATE_SEARCH_TIMEOUT_MS) {
                        runCatching {
                            executeSingleSourceSearch(source, term, page = 1, allowAdult = allowAdult).items
                        }.getOrDefault(emptyList())
                    }.orEmpty()
                }
            }.awaitAll().flatten()
        }

        val primaryResults = queryWave(cleanKeyword)
        val fallbackQuery = getFallbackSearchQuery(cleanKeyword)
        val allResults = if (primaryResults.size < 4 && fallbackQuery != null) {
            primaryResults + queryWave(fallbackQuery)
        } else {
            primaryResults
        }

        val normalizedQuery = normalizeSearchTitle(cleanKeyword)
        val mainQuery = normalizeSearchTitle(extractMainTitle(cleanKeyword))

        allResults
            .distinctBy { it.uniqueKey }
            .sortedWith(
                compareByDescending<OnlineMovieItem> { normalizeSearchTitle(it.title) == normalizedQuery }
                    .thenByDescending { normalizeSearchTitle(extractMainTitle(it.title)) == mainQuery }
                    .thenByDescending { normalizeSearchTitle(it.title).contains(normalizedQuery) }
                    .thenByDescending {
                        mainQuery.isNotBlank() && normalizeSearchTitle(it.title).contains(mainQuery)
                    }
                    .thenByDescending { it.sourceId == IKANBOT_SOURCE_ID }
                    .thenByDescending { it.year.toIntOrNull() ?: 0 }
            )
    }

    suspend fun fetchDetail(
        source: OnlineMovieSource,
        vodId: String,
        existingItem: OnlineMovieItem? = null,
        allowAdult: Boolean = true
    ): OnlineMovieItem? = withContext(Dispatchers.IO) {
        if (source.type == OnlineMovieSourceType.IKANBOT) {
            val lines = fetchIkanbotPlayLines(source.apiUrl, vodId)
            val baseItem = existingItem ?: OnlineMovieItem(
                id = vodId,
                sourceId = source.id,
                sourceName = source.name,
                title = "影片 #$vodId"
            )
            return@withContext baseItem.copy(
                playLines = lines,
                remarks = if (lines.isNotEmpty() && baseItem.remarks.isBlank()) {
                    "${lines.size}条M3U8线路"
                } else baseItem.remarks
            )
        }
        val url = buildQueryUrl(
            source.apiUrl,
            mapOf("ac" to "detail", "ids" to vodId)
        )
        val raw = HttpClient.getString(url, headers = JSON_HEADERS)
        return@withContext parsePageResult(raw, source, requestedPage = 1, allowAdult = allowAdult).items.firstOrNull()
    }

    // ==================== 爱看机器人 (iKanBot) 解析 ====================

    private suspend fun fetchIkanbotList(
        source: OnlineMovieSource,
        categoryId: Int,
        page: Int
    ): OnlineMoviePageResult {
        val spec = IKANBOT_CATEGORIES.firstOrNull { it.id == categoryId } ?: IKANBOT_CATEGORIES.first()
        val safePage = page.coerceAtLeast(1)
        val encodedTag = URLEncoder.encode(spec.tag, "UTF-8").replace("+", "%20")
        val baseUrl = source.apiUrl.trimEnd('/')
        val pageSuffix = if (safePage > 1) "-p-$safePage" else ""
        val url = "$baseUrl/hot/index-${spec.kind}-$encodedTag$pageSuffix.html"

        val html = HttpClient.getString(url, headers = mapOf("Referer" to "$baseUrl/"))
        val doc = Jsoup.parse(html, baseUrl)
        val cards = doc.select("div.v-list a.item[href*=/play/]")
        val items = cards.mapNotNull { link ->
            val href = link.attr("href")
            val id = IKANBOT_PLAY_ID_REGEX.find(href)?.groupValues?.getOrNull(1) ?: return@mapNotNull null
            val img = link.selectFirst("img")
            val title = link.selectFirst("p")?.text()?.trim().orEmpty()
                .ifBlank { img?.attr("alt")?.trim().orEmpty() }
            if (title.isBlank()) return@mapNotNull null
            val cover = extractIkanbotImageUrl(img?.attr("data-src").orEmpty(), img?.attr("src").orEmpty())
            OnlineMovieItem(
                id = id,
                sourceId = source.id,
                sourceName = source.name,
                title = title,
                coverUrl = cover,
                typeName = spec.label,
                remarks = "多线直连"
            )
        }.distinctBy { it.id }

        val hasNext = html.contains("-p-${safePage + 1}.html")
        return OnlineMoviePageResult(
            items = items,
            page = safePage,
            pageCount = if (hasNext) safePage + 1 else safePage,
            total = items.size
        )
    }

    private suspend fun searchIkanbot(
        source: OnlineMovieSource,
        keyword: String
    ): OnlineMoviePageResult {
        val baseUrl = source.apiUrl.trimEnd('/')
        val encoded = URLEncoder.encode(keyword, "UTF-8")
        val url = "$baseUrl/search?q=$encoded"
        val html = HttpClient.getString(url, headers = mapOf("Referer" to "$baseUrl/"))
        val doc = Jsoup.parse(html, baseUrl)

        val items = doc.select("div.media").mapNotNull { media ->
            val titleLink = media.selectFirst("a.title-text[href*=/play/]")
                ?: media.selectFirst("a[href*=/play/]")
                ?: return@mapNotNull null
            val id = IKANBOT_PLAY_ID_REGEX.find(titleLink.attr("href"))?.groupValues?.getOrNull(1)
                ?: return@mapNotNull null
            val img = media.selectFirst("img")
            val rawHeading = titleLink.text().trim()
            val yearMatch = TRAILING_YEAR_REGEX.find(rawHeading)
            val year = yearMatch?.groupValues?.getOrNull(1).orEmpty()
            val title = if (yearMatch != null) {
                rawHeading.removeRange(yearMatch.range).trim()
            } else {
                rawHeading
            }.ifBlank { img?.attr("alt")?.trim().orEmpty() }
            if (title.isBlank()) return@mapNotNull null

            val cover = extractIkanbotImageUrl(img?.attr("data-src").orEmpty(), img?.attr("src").orEmpty())
            val labelText = media.selectFirst("span.label")?.text()?.trim()
                ?.removePrefix("[")?.removeSuffix("]").orEmpty()
            val smallTexts = media.select("span.small").map { it.text().trim() }.filter { it.isNotBlank() }
            val areaOrAlias = smallTexts.getOrNull(0).orEmpty()
            val desc = smallTexts.drop(1).joinToString("\n")

            OnlineMovieItem(
                id = id,
                sourceId = source.id,
                sourceName = source.name,
                title = title,
                coverUrl = cover,
                remarks = labelText.ifBlank { "多线直连" },
                year = year,
                area = areaOrAlias.take(28),
                description = desc
            )
        }.distinctBy { it.id }

        return OnlineMoviePageResult(
            items = items,
            page = 1,
            pageCount = 1,
            total = items.size
        )
    }

    private suspend fun fetchIkanbotPlayLines(
        baseApiUrl: String,
        vodId: String
    ): List<OnlineMoviePlayLine> {
        val baseUrl = baseApiUrl.trimEnd('/')
        val url = "$baseUrl/api/getResN?videoId=$vodId&mtype=2"
        val raw = HttpClient.getString(
            url = url,
            headers = JSON_HEADERS + ("Referer" to "$baseUrl/")
        )
        val root = parseJsonObject(raw)
        val dataObj = root["data"]?.jsonObjectOrNull() ?: return emptyList()
        val listArray = dataObj["list"]?.jsonArrayOrNull() ?: return emptyList()

        data class RankedLine(
            val priority: Int,
            val firstUrl: String,
            val line: OnlineMoviePlayLine
        )

        val ranked = mutableListOf<RankedLine>()
        listArray.forEachIndexed { idx, elem ->
            val obj = elem.jsonObjectOrNull() ?: return@forEachIndexed
            val resDataStr = obj.stringField("resData").trim()
            if (resDataStr.isBlank()) return@forEachIndexed
            val resArray = runCatching { json.parseToJsonElement(resDataStr).jsonArray }.getOrNull()
                ?: return@forEachIndexed

            resArray.forEach { entryElem ->
                val entryObj = entryElem.jsonObjectOrNull() ?: return@forEach
                val flag = entryObj.stringField("flag").trim()
                val rawUrls = entryObj.stringField("url").trim()
                if (rawUrls.isBlank()) return@forEach

                val episodes = rawUrls.split("#").mapIndexedNotNull { epIdx, epRaw ->
                    val trimmed = epRaw.trim()
                    if (trimmed.isBlank()) return@mapIndexedNotNull null
                    val dollarIdx = trimmed.indexOf('$')
                    val (epName, epUrl) = if (dollarIdx >= 0) {
                        trimmed.substring(0, dollarIdx).trim() to trimmed.substring(dollarIdx + 1).trim()
                    } else {
                        "第${epIdx + 1}集" to trimmed
                    }
                    if (!epUrl.startsWith("http://", ignoreCase = true) &&
                        !epUrl.startsWith("https://", ignoreCase = true)
                    ) return@mapIndexedNotNull null
                    if (!isDirectPlayableUrl(epUrl)) return@mapIndexedNotNull null
                    val isM3u8 = epUrl.contains(".m3u8", ignoreCase = true) ||
                        epUrl.contains("/m3u8", ignoreCase = true)
                    OnlineMovieEpisode(
                        name = epName.ifBlank { "第${epIdx + 1}集" },
                        url = epUrl,
                        isM3u8 = isM3u8
                    )
                }

                if (episodes.isNotEmpty()) {
                    val priority = ikanbotLinePriority(flag, episodes.first().url)
                    ranked += RankedLine(
                        priority = priority,
                        firstUrl = episodes.first().url,
                        line = OnlineMoviePlayLine(
                            name = formatLineName(flag, "爱看", idx),
                            episodes = episodes
                        )
                    )
                }
            }
        }

        return ranked
            .distinctBy { it.firstUrl }
            .sortedBy { it.priority }
            .map { it.line }
    }

    private fun ikanbotLinePriority(flag: String, sampleUrl: String): Int {
        val f = flag.lowercase()
        val u = sampleUrl.lowercase()
        // Demote known dead/blocked hosts to the end
        if ("ckrkg.com" in u || "dytt-tvs.com" in u || f == "dbm3u8" || f == "dyttm3u8") {
            return 900
        }
        return when {
            f.contains("jinying") -> 1
            f.contains("xlm3u8") -> 2
            f.contains("gsm3u8") -> 3
            f.contains("jsm3u8") -> 4
            f.contains("modu") -> 5
            f.contains("ukm3u8") -> 6
            f.contains("hym3u8") -> 7
            f.contains("hhm3u8") -> 8
            f.contains("iqiyi") -> 9
            f.contains("lzm3u8") -> 12
            f.contains("ffm3u8") -> 14
            f.contains("bfzy") -> 16
            f.contains("wjm3u8") -> 18
            f.contains("zuida") -> 20
            f.contains("rym3u8") -> 22
            f.contains("m3u8") -> 50
            else -> 100
        }
    }

    private fun extractIkanbotImageUrl(dataSrc: String, src: String): String {
        val raw = dataSrc.trim().ifBlank { src.trim() }
        if (raw.isBlank() || raw.startsWith("data:", ignoreCase = true)) return ""
        return if (raw.startsWith("//")) "https:$raw" else raw
    }

    private fun parsePageResult(
        rawJson: String,
        source: OnlineMovieSource,
        requestedPage: Int,
        allowAdult: Boolean
    ): OnlineMoviePageResult {
        val root = parseJsonObject(rawJson)
        val page = root.intField("page") ?: requestedPage
        val pageCount = root.intField("pagecount") ?: 1
        val total = root.intField("total") ?: 0
        val listArray = root["list"]?.jsonArrayOrNull() ?: JsonArray(emptyList())

        val items = listArray.mapNotNull { elem ->
            val obj = elem.jsonObjectOrNull() ?: return@mapNotNull null
            parseVodItem(obj, source, allowAdult)
        }
        return OnlineMoviePageResult(
            items = items,
            page = page,
            pageCount = pageCount.coerceAtLeast(1),
            total = total
        )
    }

    private fun parseVodItem(
        obj: JsonObject,
        source: OnlineMovieSource,
        allowAdult: Boolean
    ): OnlineMovieItem? {
        val id = obj.stringField("vod_id").trim()
        val title = obj.stringField("vod_name").trim()
        if (id.isBlank() || title.isBlank()) return null

        val typeName = obj.stringField("type_name").trim()
        if (!allowAdult && isBlockedCategory(typeName)) return null

        val playFrom = obj.stringField("vod_play_from")
        val playUrl = obj.stringField("vod_play_url")
        val playNote = obj.stringField("vod_play_note").ifBlank { "$$$" }
        val playLines = parsePlayLines(playFrom, playUrl, playNote, source.name)
        if (playLines.isEmpty()) return null

        val rawDesc = obj.stringField("vod_content").ifBlank { obj.stringField("vod_blurb") }
        val cleanDesc = if (rawDesc.isNotBlank()) {
            Jsoup.parse(rawDesc).text().trim()
        } else ""

        val rawScore = obj.stringField("vod_douban_score")
            .ifBlank { obj.stringField("vod_score") }
            .trim()
        val score = if (rawScore == "0" || rawScore == "0.0") "" else rawScore

        return OnlineMovieItem(
            id = id,
            sourceId = source.id,
            sourceName = source.name,
            title = title,
            coverUrl = obj.stringField("vod_pic").trim(),
            remarks = obj.stringField("vod_remarks").trim(),
            typeName = typeName,
            year = obj.stringField("vod_year").trim(),
            area = obj.stringField("vod_area").trim(),
            score = score,
            actor = obj.stringField("vod_actor").trim().trim(','),
            director = obj.stringField("vod_director").trim().trim(','),
            description = cleanDesc,
            updateTime = obj.stringField("vod_time").trim(),
            playLines = playLines
        )
    }

    private fun parsePlayLines(
        playFromRaw: String,
        playUrlRaw: String,
        playNote: String,
        sourceName: String
    ): List<OnlineMoviePlayLine> {
        if (playUrlRaw.isBlank()) return emptyList()
        val delimiter = playNote.ifBlank { "$$$" }
        val fromParts = playFromRaw.split(delimiter)
        val urlGroups = playUrlRaw.split(delimiter)

        val directLines = mutableListOf<OnlineMoviePlayLine>()
        urlGroups.forEachIndexed { index, group ->
            val rawLineName = fromParts.getOrNull(index).orEmpty().trim()
            val episodes = group.split("#")
                .mapNotNull { entry ->
                    val trimmed = entry.trim()
                    if (trimmed.isBlank()) return@mapNotNull null
                    val dollarIdx = trimmed.indexOf('$')
                    val (epName, epUrl) = if (dollarIdx >= 0) {
                        trimmed.substring(0, dollarIdx).trim() to trimmed.substring(dollarIdx + 1).trim()
                    } else {
                        "正片" to trimmed
                    }
                    if (!epUrl.startsWith("http://", ignoreCase = true) &&
                        !epUrl.startsWith("https://", ignoreCase = true)
                    ) {
                        return@mapNotNull null
                    }
                    if (!isDirectPlayableUrl(epUrl)) return@mapNotNull null
                    val isM3u8 = epUrl.contains(".m3u8", ignoreCase = true) ||
                        epUrl.contains("/m3u8", ignoreCase = true)
                    OnlineMovieEpisode(
                        name = epName.ifBlank { "第${index + 1}集" },
                        url = epUrl,
                        isM3u8 = isM3u8
                    )
                }

            if (episodes.isNotEmpty()) {
                directLines += OnlineMoviePlayLine(
                    name = formatLineName(rawLineName, sourceName, index),
                    episodes = episodes
                )
            }
        }

        // Prioritize lines whose episodes are direct M3U8 streams
        return directLines.sortedByDescending { line ->
            line.episodes.firstOrNull()?.isM3u8 == true
        }
    }

    private fun isDirectPlayableUrl(url: String): Boolean {
        val lower = url.lowercase()
        val pathOnly = lower.substringBefore('?').substringBefore('#')
        return pathOnly.endsWith(".m3u8") ||
            pathOnly.endsWith(".mp4") ||
            pathOnly.endsWith(".mkv") ||
            pathOnly.endsWith(".flv") ||
            lower.contains(".m3u8?") ||
            lower.contains("/m3u8")
    }

    private fun formatLineName(rawFrom: String, sourceName: String, index: Int): String {
        val lower = rawFrom.lowercase()
        return when {
            lower.contains("jinying") -> "金鹰高清 M3U8"
            lower.contains("xlm3u8") -> "新浪高速 M3U8"
            lower.contains("gsm3u8") -> "光速高清 M3U8"
            lower.contains("jsm3u8") -> "极速高清 M3U8"
            lower.contains("modu") -> "魔都高清 M3U8"
            lower.contains("ukm3u8") -> "U酷高清 M3U8"
            lower.contains("hym3u8") -> "虎牙高清 M3U8"
            lower.contains("hhm3u8") -> "豪华高清 M3U8"
            lower.contains("iqiyi") -> "爱奇艺高清 M3U8"
            lower.contains("lzm3u8") -> "量子高清 M3U8"
            lower.contains("ffm3u8") -> "非凡高清 M3U8"
            lower.contains("bfzy") -> "暴风高清 M3U8"
            lower.contains("wjm3u8") -> "无尽 M3U8"
            lower.contains("zuida") -> "最大 M3U8"
            lower.contains("rym3u8") -> "如意 M3U8"
            lower.contains("m3u8") -> "${rawFrom.uppercase()}"
            rawFrom.isNotBlank() -> "$rawFrom 线路"
            else -> "播放线路 ${index + 1}"
        }
    }

    private fun isBlockedCategory(categoryName: String): Boolean {
        if (categoryName.isBlank()) return false
        val lower = categoryName.lowercase()
        return BLOCKED_CATEGORY_KEYWORDS.any { it in lower }
    }

    private fun normalizeApiUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    private fun buildQueryUrl(baseApiUrl: String, params: Map<String, String>): String {
        val separator = if (baseApiUrl.contains('?')) '&' else '?'
        val encoded = params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        return "$baseApiUrl$separator$encoded"
    }

    private fun parseJsonObject(raw: String): JsonObject {
        val start = raw.indexOf('{')
        val clean = if (start > 0) raw.substring(start) else raw
        return json.parseToJsonElement(clean).jsonObject
    }

    private fun JsonElement.jsonObjectOrNull(): JsonObject? = this as? JsonObject
    private fun JsonElement.jsonArrayOrNull(): JsonArray? = this as? JsonArray

    private fun JsonObject.stringField(key: String): String {
        val elem = this[key] ?: return ""
        return (elem as? JsonPrimitive)?.contentOrNull.orEmpty()
    }

    private fun JsonObject.intField(key: String): Int? {
        val elem = this[key] ?: return null
        val prim = elem as? JsonPrimitive ?: return null
        return prim.intOrNull ?: prim.contentOrNull?.trim()?.toIntOrNull()
    }

    private data class IkanbotCategorySpec(
        val id: Int,
        val label: String,
        val kind: String,
        val tag: String
    ) {
        fun toCategory() = OnlineMovieCategory(id = id, name = label, parentId = 0)
    }

    companion object {
        private const val PREFS_NAME = "online_movie_prefs"
        private const val KEY_SELECTED_SOURCE_ID = "selected_source_id_v2"
        private const val KEY_CUSTOM_API_URL = "custom_api_url"
        private const val KEY_CUSTOM_SOURCE_NAME = "custom_source_name"
        private const val KEY_WATCH_HISTORY = "watch_history_v1"
        private const val KEY_FAVORITES = "online_movie_favorites_v1"
        private const val CUSTOM_SOURCE_ID = "custom"
        const val IKANBOT_SOURCE_ID = "ikanbot"
        private const val MAX_WATCH_HISTORY = 100
        private const val AGGREGATE_SEARCH_TIMEOUT_MS = 6_000L

        private val IKANBOT_PLAY_ID_REGEX = Regex("""/play/(\d+)""")
        private val TRAILING_YEAR_REGEX = Regex("""\s+((?:19|20)\d{2})$""")
        private val SEARCH_TITLE_SEPARATORS = Regex("""[().,!?;:#&|/~\\。，、！？；：＃＆｜／＼～〜…]""")
        private val PURE_YEAR_REGEX = Regex("""^(?:19|20)\d{2}$""")

        private fun normalizeSearchTitle(title: String): String {
            return title
                .replace('\uFF08', '(')
                .replace('\uFF09', ')')
                .trim()
                .replace(Regex("""\s+"""), " ")
                .replace(Regex("""\s*([()])\s*"""), "$1")
                .lowercase()
        }

        private fun extractMainTitle(title: String): String {
            val normalized = title
                .replace('\uFF08', '(')
                .replace('\uFF09', ')')
                .trim()
                .replace(Regex("""\s+"""), " ")
            var longest = ""
            for (fragment in normalized.split(SEARCH_TITLE_SEPARATORS)) {
                val candidate = fragment.trim()
                if (candidate.isEmpty() || PURE_YEAR_REGEX.matches(candidate)) continue
                if (candidate.length > longest.length) {
                    longest = candidate
                }
            }
            return longest.ifBlank { normalized }
        }

        /**
         * Returns a simplified main title when [query] contains brackets/subtitles/years
         * (e.g. `三体(2024)` -> `三体`, `名侦探柯南：黑铁的鱼影` -> `名侦探柯南`), or null if unchanged.
         */
        fun getFallbackSearchQuery(query: String): String? {
            val original = query
                .replace('\uFF08', '(')
                .replace('\uFF09', ')')
                .trim()
                .replace(Regex("""\s+"""), " ")
            val main = extractMainTitle(original)
            return main.takeIf { it.isNotBlank() && it != original }
        }

        private val JSON_HEADERS = mapOf(
            "Accept" to "application/json, text/plain, */*"
        )

        private val BLOCKED_CATEGORY_KEYWORDS = listOf(
            "伦理", "理论", "福利", "里番", "写真", "午夜",
            "成人", "三级", "情色", "av", "无码", "有码",
            "偷拍", "少妇", "主播", "激情", "色情"
        )

        private val IKANBOT_CATEGORIES = listOf(
            IkanbotCategorySpec(0, "热门电影", "movie", "热门"),
            IkanbotCategorySpec(1, "热门剧集", "tv", "热门"),
            IkanbotCategorySpec(2, "最新电影", "movie", "最新"),
            IkanbotCategorySpec(3, "豆瓣高分", "movie", "豆瓣高分"),
            IkanbotCategorySpec(4, "Top250", "movie", "豆瓣top250"),
            IkanbotCategorySpec(5, "国产剧", "tv", "国产剧"),
            IkanbotCategorySpec(6, "美剧", "tv", "美剧"),
            IkanbotCategorySpec(7, "韩剧", "tv", "韩剧"),
            IkanbotCategorySpec(8, "日剧", "tv", "日剧"),
            IkanbotCategorySpec(9, "日本动画", "tv", "日本动画"),
            IkanbotCategorySpec(10, "综艺", "tv", "综艺"),
            IkanbotCategorySpec(11, "纪录片", "tv", "纪录片"),
            IkanbotCategorySpec(12, "华语电影", "movie", "华语"),
            IkanbotCategorySpec(13, "欧美电影", "movie", "欧美"),
            IkanbotCategorySpec(14, "科幻", "movie", "科幻"),
            IkanbotCategorySpec(15, "动作", "movie", "动作"),
            IkanbotCategorySpec(16, "喜剧", "movie", "喜剧"),
            IkanbotCategorySpec(17, "悬疑", "movie", "悬疑"),
            IkanbotCategorySpec(18, "恐怖", "movie", "恐怖"),
            IkanbotCategorySpec(19, "港剧", "tv", "港剧"),
            IkanbotCategorySpec(20, "英剧", "tv", "英剧")
        )

        val BUILTIN_SOURCES = listOf(
            OnlineMovieSource(
                id = IKANBOT_SOURCE_ID,
                name = "爱看机器人",
                apiUrl = "https://www.ikanbot.com",
                type = OnlineMovieSourceType.IKANBOT
            ),
            OnlineMovieSource(
                id = "hongniu",
                name = "红牛影视",
                apiUrl = "https://www.hongniuzy2.com/api.php/provide/vod/"
            ),
            OnlineMovieSource(
                id = "jinying",
                name = "金鹰影视",
                apiUrl = "https://jyzyapi.com/provide/vod/from/jinyingm3u8/at/json"
            ),
            OnlineMovieSource(
                id = "modu_direct",
                name = "魔都影视",
                apiUrl = "https://caiji.moduapi.cc/api.php/provide/vod/"
            ),
            OnlineMovieSource(
                id = "uku88",
                name = "U酷影视",
                apiUrl = "https://api.ukuapi88.com/api.php/provide/vod/"
            ),
            OnlineMovieSource(
                id = "huya",
                name = "虎牙影视",
                apiUrl = "https://www.huyaapi.com/api.php/provide/vod/"
            ),
            OnlineMovieSource(
                id = "haohua",
                name = "豪华影视",
                apiUrl = "https://hhzyapi.com/api.php/provide/vod/"
            ),
            OnlineMovieSource(
                id = "iqiyizy",
                name = "爱奇艺源",
                apiUrl = "https://iqiyizyapi.com/api.php/provide/vod/"
            )
        )
    }
}
