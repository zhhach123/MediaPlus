package com.zhhach.mediaplus.feature.movie.data

import android.annotation.SuppressLint
import android.content.Context
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.content.edit
import androidx.core.net.toUri
import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.feature.movie.model.CloudDriveType
import com.zhhach.mediaplus.feature.movie.model.LibvioCategory
import com.zhhach.mediaplus.feature.movie.model.LibvioDetail
import com.zhhach.mediaplus.feature.movie.model.LibvioItem
import com.zhhach.mediaplus.feature.movie.model.LibvioLine
import com.zhhach.mediaplus.feature.movie.model.LibvioResolvedCloudLink
import com.zhhach.mediaplus.feature.movie.model.LibvioResourceEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * LIBVIO (https://www.libvio.to/) 影视与云盘资源解析仓库。
 *
 * 特性：
 * 1. 基于 MacCMS v10 (stui 模板) 解析首页、分类、搜索（HTML + AJAX 联想双通道）、详情与云盘播放页；
 * 2. 内置双通道反 403 / PoW 验证绕过：优先原生 SHA-256 求解 `__cdn_pow`，若站点升级验证则自动退回到无头 WebView 执行网页 JS 并同步 Cookie；
 * 3. 提取夸克/UC/百度/迅雷/阿里等云盘地址及提取码，供跳转系统浏览器打开。
 */
class LibvioRepository(private val appContext: Context) {

    companion object {
        const val DEFAULT_BASE_URL = "https://www.libvio.to"
        val PRESET_MIRRORS = listOf(
            "https://www.libvio.to",
            "https://www.libvio.pw",
            "https://www.libvio.cc",
            "https://www.libvio.site"
        )

        private const val PREFS_NAME = "libvio_prefs"
        private const val KEY_BASE_URL = "base_url"

        private val CLOUD_URL_REGEX = Regex(
            """https?://(?:pan\.quark\.cn|drive\.uc\.cn|pan\.baidu\.com|yun\.baidu\.com|pan\.xunlei\.com|(?:www\.)?alipan\.com|(?:www\.)?aliyundrive\.com|cloud\.189\.cn|(?:www\.)?123(?:pan|684|865|912)\.com|(?:www\.)?115(?:cdn)?\.com)/[^\s"'<>\\]+""",
            RegexOption.IGNORE_CASE
        )
        private val EXTRACT_CODE_REGEX = Regex(
            """(?:提取码|密码|访问码|pwd)\s*[:：=]?\s*([a-zA-Z0-9]{4})""",
            RegexOption.IGNORE_CASE
        )
        private val PLAYER_AAAA_REGEX = Regex("""var\s+player_aaaa\s*=\s*(\{[\s\S]*?\})\s*(?:;|</script>)""")
        private val DETAIL_ID_REGEX = Regex("""/detail/(\w+)\.html""")
    }

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val webViewMutex = Mutex()

    private val cookieStore = ConcurrentHashMap<String, MutableMap<String, Cookie>>()

    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .cookieJar(object : CookieJar {
                override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                    val hostMap = cookieStore.getOrPut(url.host) { ConcurrentHashMap() }
                    cookies.forEach { hostMap[it.name] = it }
                }

                override fun loadForRequest(url: HttpUrl): List<Cookie> {
                    val merged = LinkedHashMap<String, Cookie>()
                    // Sync cookies obtained from WebView CookieManager if present
                    runCatching {
                        val rawCookie = CookieManager.getInstance().getCookie(url.toString())
                        if (!rawCookie.isNullOrBlank()) {
                            rawCookie.split(";").forEach { pair ->
                                val idx = pair.indexOf('=')
                                if (idx > 0) {
                                    val name = pair.substring(0, idx).trim()
                                    val value = pair.substring(idx + 1).trim()
                                    merged[name] = Cookie.Builder()
                                        .name(name)
                                        .value(value)
                                        .domain(url.host)
                                        .path("/")
                                        .build()
                                }
                            }
                        }
                    }
                    cookieStore[url.host]?.values?.forEach { merged[it.name] = it }
                    return merged.values.toList()
                }
            })
            .build()
    }

    fun getBaseUrl(): String {
        val saved = prefs.getString(KEY_BASE_URL, "")?.trim().orEmpty()
        return (if (saved.startsWith("http")) saved else DEFAULT_BASE_URL).trimEnd('/')
    }

    fun setBaseUrl(url: String) {
        val cleaned = url.trim().trimEnd('/')
        if (cleaned.startsWith("http://") || cleaned.startsWith("https://")) {
            prefs.edit { putString(KEY_BASE_URL, cleaned) }
        }
    }

    suspend fun fetchCategory(category: LibvioCategory, page: Int = 1): List<LibvioItem> {
        val base = getBaseUrl()
        val url = when {
            category == LibvioCategory.HOME -> "$base/"
            page <= 1 -> "$base/show/${category.typeId}-----------.html"
            else -> "$base/show/${category.typeId}--------$page---.html"
        }
        val html = fetchPageHtml(url, expectSelectorHint = "stui-vodlist")
        val items = parseVodCards(Jsoup.parse(html, base), base)
        if (items.isNotEmpty() || category == LibvioCategory.HOME) {
            return items
        }
        // Fallback MacCMS category route
        val fallbackUrl = if (page <= 1) "$base/type/${category.typeId}.html" else "$base/type/${category.typeId}-$page.html"
        val fallbackHtml = fetchPageHtml(fallbackUrl, expectSelectorHint = "stui-vodlist")
        return parseVodCards(Jsoup.parse(fallbackHtml, base), base)
    }

    suspend fun search(keyword: String): List<LibvioItem> {
        val base = getBaseUrl()
        val encoded = withContext(Dispatchers.IO) { URLEncoder.encode(keyword.trim(), "UTF-8") }

        // 1. Try MacCMS AJAX suggest API first (fast, lightweight, bypasses disabled HTML search on some mirrors)
        val suggestItems = runCatching {
            val suggestUrl = "$base/index.php/ajax/suggest?mid=1&wd=$encoded&limit=50"
            val raw = fetchRawWithBypass(suggestUrl, isJson = true)
            parseSuggestJson(raw, base)
        }.getOrDefault(emptyList())

        // 2. Also try HTML search pages for richer metadata/badges
        val htmlItems = runCatching {
            val htmlSearchUrl = "$base/search/-------------.html?wd=$encoded&submit="
            val html = fetchPageHtml(htmlSearchUrl, expectSelectorHint = "stui-vodlist")
            val parsed = parseVodCards(Jsoup.parse(html, base), base)
            if (parsed.isNotEmpty()) {
                parsed
            } else {
                val altUrl = "$base/search/${encoded}-------------.html"
                val altHtml = fetchPageHtml(altUrl, expectSelectorHint = "stui-vodlist")
                parseVodCards(Jsoup.parse(altHtml, base), base)
            }
        }.getOrDefault(emptyList())

        val combined = LinkedHashMap<String, LibvioItem>()
        htmlItems.forEach { combined[it.detailUrl] = it }
        suggestItems.forEach { item ->
            combined.putIfAbsent(item.detailUrl, item)
        }
        return combined.values.toList()
    }

    suspend fun fetchDetail(item: LibvioItem): LibvioDetail {
        val base = getBaseUrl()
        val detailUrl = absolutizeUrl(item.detailUrl, base)
        val html = fetchPageHtml(detailUrl, expectSelectorHint = "stui-content")
        val doc = Jsoup.parse(html, base)

        val title = doc.selectFirst(".stui-content__detail h1, h1.title, h1")?.text()?.trim()
            ?.takeIf { it.isNotBlank() } ?: item.title

        val cover = doc.selectFirst(".stui-content__thumb img, a.pic img, .stui-vodlist__thumb")?.let { el ->
            el.attr("data-original").ifBlank { el.attr("src") }
        }?.let { absolutizeUrl(it, base) }?.takeIf { it.isNotBlank() } ?: item.coverUrl

        val metaLines = doc.select(".stui-content__detail p.data, .stui-content__detail p")
            .map { it.text().trim() }
            .filter { it.isNotBlank() && !it.startsWith("简介") }
            .distinct()
            .take(6)

        val desc = doc.selectFirst(".detail-content, .stui-content__desc, span.detail-sketch")
            ?.text()?.trim().orEmpty()

        // Extract any direct cloud links exposed straight in detail HTML
        val directLinks = extractCloudLinksFromText(html, title)

        // Pair playlist headers with ul.stui-content__playlist containers
        val lines = parseDetailLines(doc, base)

        // Sort cloud lines first so Quark / UC / Baidu / Xunlei appear at the top
        val sortedLines = lines.sortedByDescending { it.isCloudLine }

        return LibvioDetail(
            id = item.id.ifBlank { DETAIL_ID_REGEX.find(detailUrl)?.groupValues?.getOrNull(1).orEmpty() },
            title = title,
            detailUrl = detailUrl,
            coverUrl = cover,
            metaLines = metaLines,
            description = desc,
            directCloudLinks = directLinks,
            lines = sortedLines
        )
    }

    /**
     * Resolves a resource entry (either already a direct cloud URL or a LIBVIO `/play/...html` page)
     * into a cloud drive URL suitable for launching in the system browser.
     */
    suspend fun resolveCloudLink(
        entry: LibvioResourceEntry,
        lineName: String = ""
    ): LibvioResolvedCloudLink {
        if (entry.directCloudUrl.isNotBlank()) {
            return LibvioResolvedCloudLink(
                title = entry.name,
                url = entry.directCloudUrl,
                driveType = CloudDriveType.detect("${entry.directCloudUrl} $lineName"),
                extractCode = entry.extractCode.ifBlank { extractPwdFromUrl(entry.directCloudUrl) },
                isDirectCloud = true
            )
        }

        val base = getBaseUrl()
        val playUrl = absolutizeUrl(entry.playPageUrl, base)
        val html = fetchPageHtml(playUrl, expectSelectorHint = "player_aaaa")

        // 1. Parse MacCMS player_aaaa JSON object
        val playerMatch = PLAYER_AAAA_REGEX.find(html)
        if (playerMatch != null) {
            val rawJson = playerMatch.groupValues[1]
            runCatching {
                val obj = json.parseToJsonElement(rawJson).jsonObject
                val encrypt = obj["encrypt"].asIntOrZero()
                val rawUrl = obj["url"].asStr()
                val from = obj["from"].asStr()
                val decoded = decodeMacCmsUrl(rawUrl, encrypt)

                if (decoded.startsWith("http://") || decoded.startsWith("https://")) {
                    val isCloud = CloudDriveType.isCloudUrl(decoded)
                    val code = extractPwdFromUrl(decoded).ifBlank {
                        EXTRACT_CODE_REGEX.find(html)?.groupValues?.getOrNull(1).orEmpty()
                    }
                    if (isCloud) {
                        return LibvioResolvedCloudLink(
                            title = entry.name,
                            url = decoded,
                            driveType = CloudDriveType.detect("$decoded $from $lineName"),
                            extractCode = code,
                            isDirectCloud = true
                        )
                    }
                }
            }
        }

        // 2. Scan play page HTML directly for cloud drive share URLs
        val scannedLinks = extractCloudLinksFromText(html, entry.name)
        if (scannedLinks.isNotEmpty()) {
            val first = scannedLinks.first()
            return LibvioResolvedCloudLink(
                title = entry.name,
                url = first.directCloudUrl,
                driveType = first.driveType,
                extractCode = first.extractCode,
                isDirectCloud = true
            )
        }

        // 3. Fallback: open the LIBVIO play page itself in system browser
        return LibvioResolvedCloudLink(
            title = entry.name,
            url = playUrl,
            driveType = CloudDriveType.detect(lineName),
            extractCode = "",
            isDirectCloud = false
        )
    }

    private fun parseDetailLines(doc: Document, base: String): List<LibvioLine> {
        val result = mutableListOf<LibvioLine>()

        // Strategy A: Iterate stui-vodlist__head / stui-pannel blocks that contain both heading and playlist
        val blocks = doc.select(".stui-vodlist__head, .stui-pannel, .stui-pannel-box")
        val seenPlaylists = HashSet<String>()

        for (block in blocks) {
            val playlistUl = block.selectFirst("ul.stui-content__playlist") ?: continue
            val signature = playlistUl.html().hashCode().toString()
            if (!seenPlaylists.add(signature)) continue

            val heading = block.selectFirst(".stui-pannel__head h3, h3.title, h3")
                ?.text()?.trim().orEmpty()
                .ifBlank { "线路 ${result.size + 1}" }

            val entries = parsePlaylistUl(playlistUl, base, heading)
            if (entries.isNotEmpty()) {
                val isCloud = isCloudLineName(heading) || entries.any { it.directCloudUrl.isNotBlank() }
                result.add(
                    LibvioLine(
                        name = heading,
                        isCloudLine = isCloud,
                        driveHint = CloudDriveType.detect(heading),
                        entries = entries
                    )
                )
            }
        }

        // Strategy B: Fallback pairing all h3 headings with ul.stui-content__playlist by index
        if (result.isEmpty()) {
            val headings = doc.select(".stui-vodlist__head h3, .stui-pannel__head h3").map { it.text().trim() }
            val playlists = doc.select("ul.stui-content__playlist")
            playlists.forEachIndexed { idx, ul ->
                val heading = headings.getOrNull(idx)?.takeIf { it.isNotBlank() } ?: "线路 ${idx + 1}"
                val entries = parsePlaylistUl(ul, base, heading)
                if (entries.isNotEmpty()) {
                    val isCloud = isCloudLineName(heading) || entries.any { it.directCloudUrl.isNotBlank() }
                    result.add(
                        LibvioLine(
                            name = heading,
                            isCloudLine = isCloud,
                            driveHint = CloudDriveType.detect(heading),
                            entries = entries
                        )
                    )
                }
            }
        }

        return result
    }

    private fun parsePlaylistUl(ul: org.jsoup.nodes.Element, base: String, lineName: String): List<LibvioResourceEntry> {
        val entries = mutableListOf<LibvioResourceEntry>()
        for (a in ul.select("li a")) {
            val text = a.text().trim().ifBlank { a.attr("title").trim() }
            val href = a.attr("href").trim()
            if (href.isBlank() || href.startsWith("javascript:")) continue
            val fullUrl = absolutizeUrl(href, base)
            val isDirectCloud = CloudDriveType.isCloudUrl(fullUrl)
            entries.add(
                LibvioResourceEntry(
                    name = text.ifBlank { "查看资源" },
                    playPageUrl = if (isDirectCloud) "" else fullUrl,
                    directCloudUrl = if (isDirectCloud) fullUrl else "",
                    extractCode = if (isDirectCloud) extractPwdFromUrl(fullUrl) else "",
                    driveType = CloudDriveType.detect("$fullUrl $lineName $text")
                )
            )
        }
        return entries
    }

    private fun parseVodCards(doc: Document, base: String): List<LibvioItem> {
        val items = LinkedHashMap<String, LibvioItem>()
        val cards = doc.select("ul.stui-vodlist li, .stui-vodlist__box")
        for (card in cards) {
            val linkEl = card.selectFirst("a.stui-vodlist__thumb, a[href*=/detail/]") ?: continue
            val href = linkEl.attr("href").trim()
            if (!href.contains("/detail/")) continue
            val fullUrl = absolutizeUrl(href, base)
            if (items.containsKey(fullUrl)) continue

            val title = card.selectFirst(".stui-vodlist__detail .title a, h4 a, h4")
                ?.text()?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: linkEl.attr("title").trim()
            if (title.isBlank()) continue

            val coverRaw = linkEl.attr("data-original")
                .ifBlank { linkEl.selectFirst("img")?.attr("data-original").orEmpty() }
                .ifBlank { linkEl.selectFirst("img")?.attr("src").orEmpty() }
            val badge = linkEl.selectFirst(".pic-text, .pic-tag")?.text()?.trim().orEmpty()
            val subtitle = card.selectFirst(".stui-vodlist__detail .text")?.text()?.trim().orEmpty()
            val id = DETAIL_ID_REGEX.find(fullUrl)?.groupValues?.getOrNull(1).orEmpty()

            items[fullUrl] = LibvioItem(
                id = id,
                title = title,
                detailUrl = fullUrl,
                coverUrl = absolutizeUrl(coverRaw, base),
                badge = badge,
                subtitle = subtitle
            )
        }
        return items.values.toList()
    }

    private fun parseSuggestJson(raw: String, base: String): List<LibvioItem> {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{")) return emptyList()
        val root = json.parseToJsonElement(trimmed).jsonObject
        val list = root["list"]?.jsonArray ?: return emptyList()
        return list.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj["id"].asStr()
            val name = obj["name"].asStr()
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            val pic = obj["pic"].asStr()
            LibvioItem(
                id = id,
                title = name,
                detailUrl = "$base/detail/$id.html",
                coverUrl = absolutizeUrl(pic, base),
                badge = "站内匹配"
            )
        }
    }

    private fun extractCloudLinksFromText(text: String, defaultTitle: String): List<LibvioResourceEntry> {
        val seen = LinkedHashSet<String>()
        val results = mutableListOf<LibvioResourceEntry>()
        CLOUD_URL_REGEX.findAll(text).forEach { match ->
            val cleanUrl = match.value.trimEnd('"', '\'', ')', ']', '}', ',', ';', '\\')
            if (seen.add(cleanUrl)) {
                val windowStart = (match.range.first - 40).coerceAtLeast(0)
                val windowEnd = (match.range.last + 60).coerceAtMost(text.length)
                val nearby = text.substring(windowStart, windowEnd)
                val pwd = extractPwdFromUrl(cleanUrl).ifBlank {
                    EXTRACT_CODE_REGEX.find(nearby)?.groupValues?.getOrNull(1).orEmpty()
                }
                val type = CloudDriveType.detect(cleanUrl)
                results.add(
                    LibvioResourceEntry(
                        name = "${type.displayName} · $defaultTitle",
                        playPageUrl = "",
                        directCloudUrl = cleanUrl,
                        extractCode = pwd,
                        driveType = type
                    )
                )
            }
        }
        return results
    }

    private fun isCloudLineName(name: String): Boolean {
        val lower = name.lowercase()
        return listOf("夸克", "quark", "uc", "百度", "baidu", "迅雷", "xunlei", "阿里", "云盘", "网盘", "下载", "123", "115", "天翼")
            .any { it in lower }
    }

    private fun extractPwdFromUrl(url: String): String {
        return runCatching { url.toUri().getQueryParameter("pwd").orEmpty() }.getOrDefault("")
    }

    private fun decodeMacCmsUrl(raw: String, encrypt: Int): String {
        val cleaned = raw.trim()
        if (cleaned.isBlank()) return ""
        return when (encrypt) {
            1 -> jsUnescape(cleaned)
            2 -> runCatching {
                val decodedBytes = Base64.decode(cleaned, Base64.DEFAULT)
                jsUnescape(String(decodedBytes, Charsets.UTF_8))
            }.getOrDefault(cleaned)
            else -> cleaned
        }
    }

    private fun jsUnescape(input: String): String {
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            if (input[i] == '%' && i + 5 < input.length && (input[i + 1] == 'u' || input[i + 1] == 'U')) {
                val hex = input.substring(i + 2, i + 6)
                val code = hex.toIntOrNull(16)
                if (code != null) {
                    sb.append(code.toChar())
                    i += 6
                    continue
                }
            }
            sb.append(input[i])
            i++
        }
        return runCatching { URLDecoder.decode(sb.toString(), "UTF-8") }.getOrDefault(sb.toString())
    }

    private fun absolutizeUrl(raw: String, base: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        return when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> "$base$trimmed"
            else -> "$base/$trimmed"
        }
    }

    /**
     * Fetches an HTML page from LIBVIO. Handles HTTP 403 / CDN PoW challenge automatically via:
     * 1) Fast OkHttp + native SHA-256 `__cdn_pow` solver;
     * 2) Automatic headless WebView JS execution & cookie sync fallback.
     */
    private suspend fun fetchPageHtml(url: String, expectSelectorHint: String): String {
        return fetchRawWithBypass(url = url, isJson = false, expectHint = expectSelectorHint)
    }

    private suspend fun fetchRawWithBypass(
        url: String,
        isJson: Boolean,
        expectHint: String = ""
    ): String {
        val firstAttempt = executeOkHttpGet(url)
        if (firstAttempt.code in 200..299 && !looksLikeChallengePage(firstAttempt.body, firstAttempt.hasChallengeHeader)) {
            return firstAttempt.body
        }

        // Attempt 1: Native SHA-256 PoW solver for LIBVIO's `__cdn_pow` challenge
        if (firstAttempt.body.isNotBlank() && trySolveCdnPow(url, firstAttempt.body)) {
            val secondAttempt = executeOkHttpGet(url)
            if (secondAttempt.code in 200..299 && !looksLikeChallengePage(secondAttempt.body, secondAttempt.hasChallengeHeader)) {
                return secondAttempt.body
            }
        }

        // Attempt 2: Headless WebView executes the real challenge JS and syncs verified cookies
        val webHtml = fetchViaHeadlessWebView(url, isJson = isJson, expectHint = expectHint)
        if (webHtml.isNotBlank() && !looksLikeChallengePage(webHtml, false)) {
            return webHtml
        }

        // After WebView solved the challenge cookies, retry OkHttp once more (especially useful for JSON suggest API)
        val afterWebView = executeOkHttpGet(url)
        if (afterWebView.code in 200..299 && !looksLikeChallengePage(afterWebView.body, afterWebView.hasChallengeHeader)) {
            return afterWebView.body
        }

        throw IOException("LIBVIO 站点访问受限 (HTTP ${afterWebView.code})，可在右上角切换备用域名或在浏览器打开")
    }

    private data class RawHttpResult(
        val code: Int,
        val body: String,
        val hasChallengeHeader: Boolean
    )

    private suspend fun executeOkHttpGet(url: String): RawHttpResult = withContext(Dispatchers.IO) {
        val base = getBaseUrl()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", HttpClient.DEFAULT_USER_AGENT)
            .header("Referer", "$base/")
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,application/json,*/*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            .build()
        okHttpClient.newCall(request).execute().use { resp ->
            val body = runCatching { resp.body.string() }.getOrDefault("")
            val hasChallenge = resp.header("x-cdn-challenge") != null
            RawHttpResult(resp.code, body, hasChallenge)
        }
    }

    private fun looksLikeChallengePage(body: String, hasChallengeHeader: Boolean): Boolean {
        if (hasChallengeHeader) return true
        if (body.isBlank()) return true
        val lower = body.lowercase()
        if ("__cdn_pow" in lower || "x-cdn-challenge" in lower) return true
        if ("cf-browser-verification" in lower || "just a moment" in lower) return true
        if ("checking your browser" in lower || "security check" in lower) return true
        return false
    }

    /**
     * Solves LIBVIO's open hashcash PoW challenge (`sha256(SIG + nonce)` starts with `DIFF`)
     * and writes `__cdn_pow=${TS}_${MODE}_${nonce}_${SIG}` to the cookie jar.
     */
    private suspend fun trySolveCdnPow(url: String, challengeHtml: String): Boolean = withContext(Dispatchers.Default) {
        if (!challengeHtml.contains("__cdn_pow", ignoreCase = true)) return@withContext false

        val sig = extractJsStringVar(challengeHtml, "SIG") ?: return@withContext false
        val diff = extractJsStringVar(challengeHtml, "DIFF") ?: "0000"
        val ts = extractJsStringVar(challengeHtml, "TS") ?: return@withContext false
        val mode = extractJsStringVar(challengeHtml, "MODE") ?: "pow"

        val md = MessageDigest.getInstance("SHA-256")
        var solvedNonce = -1L
        val maxIterations = 2_000_000L
        for (nonce in 0L..maxIterations) {
            md.reset()
            val digest = md.digest("$sig$nonce".toByteArray(Charsets.UTF_8))
            if (hexStartsWith(digest, diff)) {
                solvedNonce = nonce
                break
            }
        }
        if (solvedNonce < 0L) return@withContext false

        val httpUrl = url.toHttpUrlOrNull() ?: return@withContext false
        val cookieValue = "${ts}_${mode}_${solvedNonce}_$sig"
        val powCookie = Cookie.Builder()
            .name("__cdn_pow")
            .value(cookieValue)
            .domain(httpUrl.host)
            .path("/")
            .build()
        cookieStore.getOrPut(httpUrl.host) { ConcurrentHashMap() }["__cdn_pow"] = powCookie
        runCatching {
            CookieManager.getInstance().setCookie(httpUrl.toString(), "__cdn_pow=$cookieValue; path=/")
        }
        true
    }

    private fun extractJsStringVar(html: String, varName: String): String? {
        val pattern = Regex("""(?:const|let|var)\s+$varName\s*=\s*['"]([^'"]+)['"]""")
        return pattern.find(html)?.groupValues?.getOrNull(1)
    }

    private fun hexStartsWith(bytes: ByteArray, prefix: String): Boolean {
        val lowerPrefix = prefix.lowercase()
        val hexChars = "0123456789abcdef"
        var idx = 0
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            if (idx < lowerPrefix.length && hexChars[v ushr 4] != lowerPrefix[idx]) return false
            idx++
            if (idx >= lowerPrefix.length) return true
            if (idx < lowerPrefix.length && hexChars[v and 0x0F] != lowerPrefix[idx]) return false
            idx++
            if (idx >= lowerPrefix.length) return true
        }
        return true
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun fetchViaHeadlessWebView(
        url: String,
        isJson: Boolean,
        expectHint: String,
        timeoutMs: Long = 15_000L
    ): String = webViewMutex.withLock {
        withContext(Dispatchers.Main) {
            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)

            var finishedContent = ""
            var wv: WebView? = null
            try {
                val emptyImage = WebResourceResponse(
                    "text/plain",
                    "utf-8",
                    ByteArrayInputStream(ByteArray(0))
                )
                val blockedExts = listOf(".jpg", ".jpeg", ".png", ".webp", ".gif", ".woff", ".woff2", ".mp4", ".m3u8")

                wv = WebView(appContext).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.userAgentString = HttpClient.DEFAULT_USER_AGENT
                    settings.loadsImagesAutomatically = false
                    settings.blockNetworkImage = true
                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): WebResourceResponse? {
                            val reqUrl = request?.url?.toString()?.lowercase().orEmpty()
                            return if (blockedExts.any { reqUrl.endsWith(it) }) emptyImage else null
                        }
                    }
                }
                cookieManager.setAcceptThirdPartyCookies(wv, true)
                wv.loadUrl(url)

                withTimeoutOrNull(timeoutMs) {
                    while (true) {
                        delay(450)
                        val evalScript = if (isJson) {
                            "(function(){ return document.body ? document.body.innerText : ''; })();"
                        } else {
                            "(function(){ return document.documentElement ? document.documentElement.outerHTML : ''; })();"
                        }
                        val snapshot = evaluateJsSuspend(wv, evalScript)
                        val ready = if (isJson) {
                            snapshot.trim().startsWith("{")
                        } else {
                            snapshot.length > 800 &&
                                !looksLikeChallengePage(snapshot, false) &&
                                (expectHint.isBlank() || snapshot.contains(expectHint, ignoreCase = true) || snapshot.contains("libvio", ignoreCase = true))
                        }
                        if (ready) {
                            finishedContent = snapshot
                            break
                        }
                    }
                }
                cookieManager.flush()
            } finally {
                wv?.stopLoading()
                wv?.destroy()
            }
            finishedContent
        }
    }

    private suspend fun evaluateJsSuspend(webView: WebView, script: String): String {
        var resultText: String? = null
        webView.evaluateJavascript(script) { value ->
            resultText = decodeJsEvalString(value)
        }
        val deadline = System.currentTimeMillis() + 1_500L
        while (resultText == null && System.currentTimeMillis() < deadline) {
            delay(40)
        }
        return resultText.orEmpty()
    }

    private fun decodeJsEvalString(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return runCatching {
            (json.parseToJsonElement(raw) as? JsonPrimitive)?.contentOrNull.orEmpty()
        }.getOrDefault(raw.trim('"'))
    }

    private fun JsonElement?.asStr(): String = (this as? JsonPrimitive)?.contentOrNull ?: ""
    private fun JsonElement?.asIntOrZero(): Int =
        (this as? JsonPrimitive)?.intOrNull ?: (this as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0
}
