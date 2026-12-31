package com.zhhach.mediaplus.feature.movie.data

import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.core.storage.KeyValueStore
import com.zhhach.mediaplus.core.storage.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.IOException
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

enum class DoubanWatchStatus(val key: String, val label: String) {
    WISH("wish", "想看"),
    DO("do", "在看"),
    COLLECT("collect", "看过");

    companion object {
        fun fromKey(key: String): DoubanWatchStatus =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: WISH
    }
}

@Serializable
data class DoubanWatchItem(
    val subjectId: String,
    val title: String,
    val year: String = "",
    val status: String = "wish",
    val coverUrl: String = "",
    val markedDate: String = "",
    val intro: String = ""
)

@Serializable
data class DoubanWatchlistCache(
    val userId: String = "",
    val rawInput: String = "",
    val nickname: String = "",
    val syncedAtMs: Long = 0L,
    val selectedStatuses: List<String> = listOf("wish", "do"),
    val items: List<DoubanWatchItem> = emptyList()
)

class DoubanWatchlistRepository(private val prefs: KeyValueStore) {

    companion object {
        const val PREFS_NAME = "douban_watchlist_prefs"
        private const val KEY_CACHE_JSON = "cache_json_v1"

        private const val DOUBAN_MOVIE_ORIGIN = "https://movie.douban.com"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        private val URL_IN_TEXT_REGEX = Regex("""(?:https?://|douban://)\S+""", RegexOption.IGNORE_CASE)
        private val DOUC_SHORT_REGEX = Regex("""https?://(?:www\.)?douc\.cc/[A-Za-z0-9_-]{1,32}""", RegexOption.IGNORE_CASE)
        private val PEOPLE_PATH_REGEX = Regex("""/(?:people|user)/([A-Za-z0-9._-]{1,80})""", RegexOption.IGNORE_CASE)
        private val VALID_UID_REGEX = Regex("""^[A-Za-z0-9._-]{1,80}$""")
        private val SUBJECT_ID_REGEX = Regex("""/subject/(\d+)/""")
        private val YEAR_REGEX = Regex("""(?<!\d)((?:19|20)\d{2})(?!\d)""")
        private val PAGE_DELAY_MS = 500L
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }

    private val noRedirectClient by lazy {
        HttpClient.client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    fun loadCache(): DoubanWatchlistCache {
        val raw = prefs.getString(KEY_CACHE_JSON, "")
        if (raw.isBlank()) return DoubanWatchlistCache()
        return runCatching { json.decodeFromString<DoubanWatchlistCache>(raw) }
            .getOrDefault(DoubanWatchlistCache())
    }

    fun saveCache(cache: DoubanWatchlistCache) {
        runCatching {
            prefs.edit { putString(KEY_CACHE_JSON, json.encodeToString(cache)) }
        }
    }

    fun clearCache() {
        prefs.edit { remove(KEY_CACHE_JSON) }
    }

    /**
     * Resolves a Douban user ID from a plain UID, profile URL, App share text,
     * `doubanapp/dispatch?uri=...`, `douban://`, or `douc.cc` short link.
     */
    suspend fun extractDoubanUserId(rawInput: String): String = withContext(Dispatchers.IO) {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) {
            throw IllegalArgumentException("请输入豆瓣用户 ID 或粘贴主页分享链接")
        }

        // 1. Expand douc.cc short link if present anywhere in pasted share text
        val shortMatch = DOUC_SHORT_REGEX.find(trimmed)?.value
        val candidateText = if (shortMatch != null) {
            expandDoucShortUrl(shortMatch)
        } else {
            URL_IN_TEXT_REGEX.find(trimmed)?.value?.trimEnd(')', ']', '>', '"', '\'', '，', '。', '！', ' ')
                ?: trimmed
        }

        parseUidFromCandidate(candidateText)
            ?: throw IllegalArgumentException("无法识别豆瓣用户 ID，请粘贴豆瓣主页链接（如 douban.com/people/xxxx）或直接输入数字/自定义 ID")
    }

    private fun expandDoucShortUrl(shortUrl: String): String {
        val req = Request.Builder()
            .url(shortUrl)
            .header("User-Agent", DESKTOP_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .get()
            .build()
        noRedirectClient.newCall(req).execute().use { resp ->
            if (resp.code in 300..399) {
                val location = resp.header("Location").orEmpty().trim()
                val parsed = location.toHttpUrlOrNull()
                val host = parsed?.host?.lowercase().orEmpty()
                if (host == "douban.com" || host.endsWith(".douban.com") || location.startsWith("douban://", ignoreCase = true)) {
                    return location
                }
            }
            throw IOException("展开豆瓣短链接失败（HTTP ${resp.code}），请尝试直接粘贴主页链接或用户 ID")
        }
    }

    private fun parseUidFromCandidate(candidate: String): String? {
        val cleaned = candidate.trim()
        if (cleaned.isBlank()) return null

        // Direct douban:// scheme
        if (cleaned.startsWith("douban://", ignoreCase = true)) {
            val match = PEOPLE_PATH_REGEX.find(cleaned)
            if (match != null) return match.groupValues[1]
        }

        // HTTP/HTTPS URL
        val httpUrl = cleaned.toHttpUrlOrNull()
        if (httpUrl != null) {
            val host = httpUrl.host.lowercase()
            if (host == "douban.com" || host.endsWith(".douban.com")) {
                // Mobile dispatch link: /doubanapp/dispatch?uri=/user/123456
                val uriParam = httpUrl.queryParameter("uri")
                if (!uriParam.isNullOrBlank()) {
                    val decoded = runCatching { URLDecoder.decode(uriParam, "UTF-8") }.getOrDefault(uriParam)
                    val m = PEOPLE_PATH_REGEX.find(decoded)
                    if (m != null) return m.groupValues[1]
                }
                val direct = PEOPLE_PATH_REGEX.find(httpUrl.encodedPath)
                if (direct != null) return direct.groupValues[1]
            }
        }

        // Regex fallback for partial URLs like "movie.douban.com/people/abc/wish"
        PEOPLE_PATH_REGEX.find(cleaned)?.let { return it.groupValues[1] }

        // Plain UID (e.g. "12345678" or "ahbei")
        if (VALID_UID_REGEX.matches(cleaned)) return cleaned
        return null
    }

    /**
     * Fetches public Douban movie watchlist pages for the chosen statuses and persists them locally.
     */
    suspend fun syncWatchlist(
        rawInput: String,
        statuses: List<DoubanWatchStatus>,
        maxPagesPerStatus: Int = 8,
        onProgress: (String) -> Unit = {}
    ): DoubanWatchlistCache = withContext(Dispatchers.IO) {
        val effectiveStatuses = statuses.ifEmpty { listOf(DoubanWatchStatus.WISH) }
        onProgress("正在解析豆瓣账号...")
        val uid = extractDoubanUserId(rawInput)

        val collected = mutableListOf<DoubanWatchItem>()
        val seenKeys = LinkedHashSet<String>()
        var nickname = ""
        var requestCount = 0

        for (status in effectiveStatuses) {
            var nextUrl: String? = "$DOUBAN_MOVIE_ORIGIN/people/$uid/${status.key}"
            var pageNum = 0

            while (nextUrl != null && pageNum < maxPagesPerStatus) {
                if (requestCount > 0) {
                    delay(PAGE_DELAY_MS)
                }
                pageNum++
                requestCount++
                onProgress("正在同步「${status.label}」第 $pageNum 页（已获取 ${collected.size} 部）...")

                val html = fetchPublicPage(nextUrl)
                val doc = Jsoup.parse(html, DOUBAN_MOVIE_ORIGIN)

                if (nickname.isBlank()) {
                    nickname = extractNickname(doc.title(), doc.selectFirst(".info h1")?.text().orEmpty())
                }

                val rows = doc.select(".grid-view .item, .list-view .item")
                if (rows.isEmpty()) break

                var addedOnPage = 0
                for (row in rows) {
                    val item = parseItemElement(row, status.key) ?: continue
                    val dedupKey = "${item.subjectId}:${item.status}"
                    if (seenKeys.add(dedupKey)) {
                        collected.add(item)
                        addedOnPage++
                    }
                }
                if (addedOnPage == 0) break

                val nextHref = doc.selectFirst(".next a[href], a[rel=next][href]")
                    ?.absUrl("href")
                    ?.trim()
                    .orEmpty()
                nextUrl = nextHref.takeIf { it.startsWith("http") && it != nextUrl }
            }
        }

        val cache = DoubanWatchlistCache(
            userId = uid,
            rawInput = rawInput.trim(),
            nickname = nickname.ifBlank { uid },
            syncedAtMs = System.currentTimeMillis(),
            selectedStatuses = effectiveStatuses.map { it.key },
            items = collected
        )
        saveCache(cache)
        cache
    }

    private fun fetchPublicPage(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            .header("Referer", "$DOUBAN_MOVIE_ORIGIN/")
            .get()
            .build()

        noRedirectClient.newCall(req).execute().use { resp ->
            val code = resp.code
            if (code in 300..399) {
                val loc = resp.header("Location").orEmpty().lowercase()
                when {
                    "sec.douban.com" in loc || "captcha" in loc || "misc/sorry" in loc ->
                        throw IOException("豆瓣触发频控/人机验证，请稍候几分钟再试")
                    "accounts.douban.com" in loc || "/login" in loc ->
                        throw IOException("该豆瓣片单未公开（需要登录），请先在豆瓣隐私设置中公开主页")
                    else -> {
                        val absLoc = resp.header("Location").orEmpty()
                        if (absLoc.startsWith("https://movie.douban.com/")) {
                            return fetchPublicPage(absLoc)
                        }
                        throw IOException("豆瓣返回重定向（HTTP $code），无法读取公开片单")
                    }
                }
            }
            if (code == 404) {
                throw IOException("未找到该豆瓣用户，请检查用户 ID 或主页链接是否正确")
            }
            if (code == 403 || code == 418 || code == 429) {
                throw IOException("豆瓣暂时限制了访问（HTTP $code），请稍后再试")
            }
            if (!resp.isSuccessful) {
                throw IOException("豆瓣请求失败（HTTP $code）")
            }
            val body = resp.body?.string().orEmpty()
            val lower = body.lowercase()
            if ("sec.douban.com" in lower && "captcha" in lower) {
                throw IOException("豆瓣触发人机验证，请稍后再试")
            }
            return body
        }
    }

    private fun extractNickname(docTitle: String, headerText: String): String {
        val candidate = headerText.ifBlank { docTitle }.trim()
        val suffixes = listOf(
            "想看的电影", "在看的电影", "看过的电影",
            "想看的影视", "在看的影视", "看过的影视",
            "的电影", " - 豆瓣电影"
        )
        var out = candidate
        for (suffix in suffixes) {
            val idx = out.indexOf(suffix)
            if (idx > 0) {
                out = out.substring(0, idx).trim()
                break
            }
        }
        return out.removeSuffix("的").trim()
    }

    private fun parseItemElement(row: org.jsoup.nodes.Element, statusKey: String): DoubanWatchItem? {
        val link = row.selectFirst("a[href*=/subject/]") ?: return null
        val href = link.attr("href")
        val subjectId = SUBJECT_ID_REGEX.find(href)?.groupValues?.getOrNull(1) ?: return null

        val rawTitle = row.selectFirst(".title a, .info .title")?.text()?.trim()
            ?.ifBlank { link.text().trim() }
            .orEmpty()
        val primaryTitle = rawTitle.split(" / ").firstOrNull()?.trim().orEmpty()
            .ifBlank { rawTitle }
        if (primaryTitle.isBlank()) return null

        val intro = row.selectFirst(".intro")?.text()?.trim().orEmpty()
        val year = YEAR_REGEX.find(intro)?.groupValues?.getOrNull(1).orEmpty()
        val markedDate = row.selectFirst(".date")?.text()?.trim().orEmpty()

        val rawPoster = row.selectFirst(".pic img")?.attr("src")?.trim().orEmpty()
        val highResPoster = rawPoster
            .replace("/s_ratio_poster/", "/m_ratio_poster/")
            .replace("/ipst/", "/lpst/")

        return DoubanWatchItem(
            subjectId = subjectId,
            title = primaryTitle,
            year = year,
            status = statusKey,
            coverUrl = highResPoster,
            markedDate = markedDate,
            intro = intro
        )
    }
}
