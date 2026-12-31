package com.zhhach.mediaplus.desktop.core

import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.core.storage.KeyValueStore
import com.zhhach.mediaplus.core.storage.edit
import com.zhhach.mediaplus.feature.movie.model.CloudDriveType
import com.zhhach.mediaplus.feature.movie.model.LibvioCategory
import com.zhhach.mediaplus.feature.movie.model.LibvioDetail
import com.zhhach.mediaplus.feature.movie.model.LibvioItem
import com.zhhach.mediaplus.feature.movie.model.LibvioLine
import com.zhhach.mediaplus.feature.movie.model.LibvioResolvedCloudLink
import com.zhhach.mediaplus.feature.movie.model.LibvioResourceEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Pure-JVM Desktop implementation of LIBVIO parser with built-in SHA-256 `__cdn_pow` solver.
 */
class DesktopLibvioRepository(
    private val prefs: KeyValueStore = DesktopPaths.prefs("libvio_prefs")
) {
    companion object {
        const val DEFAULT_BASE_URL = "https://www.libvio.to"
        val PRESET_MIRRORS = listOf(
            "https://www.libvio.to",
            "https://www.libvio.pw",
            "https://www.libvio.cc",
            "https://www.libvio.site"
        )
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

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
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
                    return cookieStore[url.host]?.values?.toList().orEmpty()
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
        val html = fetchRawWithBypass(url)
        val items = parseVodCards(Jsoup.parse(html, base), base)
        if (items.isNotEmpty() || category == LibvioCategory.HOME) return items
        val fallbackUrl = if (page <= 1) "$base/type/${category.typeId}.html" else "$base/type/${category.typeId}-$page.html"
        return parseVodCards(Jsoup.parse(fetchRawWithBypass(fallbackUrl), base), base)
    }

    suspend fun search(keyword: String): List<LibvioItem> {
        val base = getBaseUrl()
        val encoded = withContext(Dispatchers.IO) { URLEncoder.encode(keyword.trim(), "UTF-8") }

        val suggestItems = runCatching {
            val suggestUrl = "$base/index.php/ajax/suggest?mid=1&wd=$encoded&limit=50"
            parseSuggestJson(fetchRawWithBypass(suggestUrl), base)
        }.getOrDefault(emptyList())

        val htmlItems = runCatching {
            val html = fetchRawWithBypass("$base/search/-------------.html?wd=$encoded&submit=")
            val parsed = parseVodCards(Jsoup.parse(html, base), base)
            if (parsed.isNotEmpty()) parsed
            else parseVodCards(Jsoup.parse(fetchRawWithBypass("$base/search/${encoded}-------------.html"), base), base)
        }.getOrDefault(emptyList())

        val combined = LinkedHashMap<String, LibvioItem>()
        htmlItems.forEach { combined[it.detailUrl] = it }
        suggestItems.forEach { combined.putIfAbsent(it.detailUrl, it) }
        return combined.values.toList()
    }

    suspend fun fetchDetail(item: LibvioItem): LibvioDetail {
        val base = getBaseUrl()
        val detailUrl = absolutizeUrl(item.detailUrl, base)
        val html = fetchRawWithBypass(detailUrl)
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
        val directLinks = extractCloudLinksFromText(html, title)
        val lines = parseDetailLines(doc, base).sortedByDescending { it.isCloudLine }

        return LibvioDetail(
            id = item.id.ifBlank { DETAIL_ID_REGEX.find(detailUrl)?.groupValues?.getOrNull(1).orEmpty() },
            title = title,
            detailUrl = detailUrl,
            coverUrl = cover,
            metaLines = metaLines,
            description = desc,
            directCloudLinks = directLinks,
            lines = lines
        )
    }

    suspend fun resolveCloudLink(entry: LibvioResourceEntry, lineName: String = ""): LibvioResolvedCloudLink {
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
        val html = fetchRawWithBypass(playUrl)

        PLAYER_AAAA_REGEX.find(html)?.let { match ->
            runCatching {
                val obj = json.parseToJsonElement(match.groupValues[1]).jsonObject
                val encrypt = obj["encrypt"].asIntOrZero()
                val decoded = decodeMacCmsUrl(obj["url"].asStr(), encrypt)
                val from = obj["from"].asStr()
                if ((decoded.startsWith("http://") || decoded.startsWith("https://")) && CloudDriveType.isCloudUrl(decoded)) {
                    val code = extractPwdFromUrl(decoded).ifBlank {
                        EXTRACT_CODE_REGEX.find(html)?.groupValues?.getOrNull(1).orEmpty()
                    }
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

        val scanned = extractCloudLinksFromText(html, entry.name)
        if (scanned.isNotEmpty()) {
            val first = scanned.first()
            return LibvioResolvedCloudLink(
                title = entry.name,
                url = first.directCloudUrl,
                driveType = first.driveType,
                extractCode = first.extractCode,
                isDirectCloud = true
            )
        }
        return LibvioResolvedCloudLink(
            title = entry.name,
            url = playUrl,
            driveType = CloudDriveType.detect(lineName),
            extractCode = "",
            isDirectCloud = false
        )
    }

    private suspend fun fetchRawWithBypass(url: String): String {
        val first = executeOkHttpGet(url)
        if (first.code in 200..299 && !looksLikeChallengePage(first.body, first.hasChallengeHeader)) {
            return first.body
        }
        if (first.body.isNotBlank() && trySolveCdnPow(url, first.body)) {
            val second = executeOkHttpGet(url)
            if (second.code in 200..299 && !looksLikeChallengePage(second.body, second.hasChallengeHeader)) {
                return second.body
            }
        }
        throw IOException("LIBVIO 访问受限 (HTTP ${first.code})，请切换备用域名或点击在浏览器打开")
    }

    private data class RawHttpResult(val code: Int, val body: String, val hasChallengeHeader: Boolean)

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
            RawHttpResult(
                code = resp.code,
                body = runCatching { resp.body.string() }.getOrDefault(""),
                hasChallengeHeader = resp.header("x-cdn-challenge") != null
            )
        }
    }

    private fun looksLikeChallengePage(body: String, hasChallengeHeader: Boolean): Boolean {
        if (hasChallengeHeader || body.isBlank()) return true
        val lower = body.lowercase()
        return "__cdn_pow" in lower || "x-cdn-challenge" in lower ||
            "cf-browser-verification" in lower || "just a moment" in lower ||
            "checking your browser" in lower
    }

    private suspend fun trySolveCdnPow(url: String, challengeHtml: String): Boolean = withContext(Dispatchers.Default) {
        if (!challengeHtml.contains("__cdn_pow", ignoreCase = true)) return@withContext false
        val sig = extractJsStringVar(challengeHtml, "SIG") ?: return@withContext false
        val diff = extractJsStringVar(challengeHtml, "DIFF") ?: "0000"
        val ts = extractJsStringVar(challengeHtml, "TS") ?: return@withContext false
        val mode = extractJsStringVar(challengeHtml, "MODE") ?: "pow"

        val md = MessageDigest.getInstance("SHA-256")
        var solvedNonce = -1L
        for (nonce in 0L..2_000_000L) {
            md.reset()
            if (hexStartsWith(md.digest("$sig$nonce".toByteArray(Charsets.UTF_8)), diff)) {
                solvedNonce = nonce
                break
            }
        }
        if (solvedNonce < 0L) return@withContext false
        val httpUrl = url.toHttpUrlOrNull() ?: return@withContext false
        cookieStore.getOrPut(httpUrl.host) { ConcurrentHashMap() }["__cdn_pow"] = Cookie.Builder()
            .name("__cdn_pow")
            .value("${ts}_${mode}_${solvedNonce}_$sig")
            .domain(httpUrl.host)
            .path("/")
            .build()
        true
    }

    private fun extractJsStringVar(html: String, varName: String): String? {
        return Regex("""(?:const|let|var)\s+$varName\s*=\s*['"]([^'"]+)['"]""").find(html)?.groupValues?.getOrNull(1)
    }

    private fun hexStartsWith(bytes: ByteArray, prefix: String): Boolean {
        val lower = prefix.lowercase()
        val hex = "0123456789abcdef"
        var idx = 0
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            if (idx < lower.length && hex[v ushr 4] != lower[idx]) return false
            if (++idx >= lower.length) return true
            if (hex[v and 0x0F] != lower[idx]) return false
            if (++idx >= lower.length) return true
        }
        return true
    }

    private fun parseDetailLines(doc: Document, base: String): List<LibvioLine> {
        val result = mutableListOf<LibvioLine>()
        val seen = HashSet<String>()
        for (block in doc.select(".stui-vodlist__head, .stui-pannel, .stui-pannel-box")) {
            val ul = block.selectFirst("ul.stui-content__playlist") ?: continue
            if (!seen.add(ul.html().hashCode().toString())) continue
            val heading = block.selectFirst(".stui-pannel__head h3, h3.title, h3")?.text()?.trim()
                .orEmpty().ifBlank { "线路 ${result.size + 1}" }
            val entries = parsePlaylistUl(ul, base, heading)
            if (entries.isNotEmpty()) {
                val isCloud = isCloudLineName(heading) || entries.any { it.directCloudUrl.isNotBlank() }
                result.add(LibvioLine(heading, isCloud, CloudDriveType.detect(heading), entries))
            }
        }
        return result
    }

    private fun parsePlaylistUl(ul: org.jsoup.nodes.Element, base: String, lineName: String): List<LibvioResourceEntry> {
        return ul.select("li a").mapNotNull { a ->
            val href = a.attr("href").trim()
            if (href.isBlank() || href.startsWith("javascript:")) return@mapNotNull null
            val fullUrl = absolutizeUrl(href, base)
            val isDirect = CloudDriveType.isCloudUrl(fullUrl)
            val text = a.text().trim().ifBlank { a.attr("title").trim() }.ifBlank { "查看资源" }
            LibvioResourceEntry(
                name = text,
                playPageUrl = if (isDirect) "" else fullUrl,
                directCloudUrl = if (isDirect) fullUrl else "",
                extractCode = if (isDirect) extractPwdFromUrl(fullUrl) else "",
                driveType = CloudDriveType.detect("$fullUrl $lineName $text")
            )
        }
    }

    private fun parseVodCards(doc: Document, base: String): List<LibvioItem> {
        val items = LinkedHashMap<String, LibvioItem>()
        for (card in doc.select("ul.stui-vodlist li, .stui-vodlist__box")) {
            val linkEl = card.selectFirst("a.stui-vodlist__thumb, a[href*=/detail/]") ?: continue
            val href = linkEl.attr("href").trim()
            if (!href.contains("/detail/")) continue
            val fullUrl = absolutizeUrl(href, base)
            if (items.containsKey(fullUrl)) continue
            val title = card.selectFirst(".stui-vodlist__detail .title a, h4 a, h4")?.text()?.trim()
                ?.takeIf { it.isNotBlank() } ?: linkEl.attr("title").trim()
            if (title.isBlank()) continue
            val coverRaw = linkEl.attr("data-original")
                .ifBlank { linkEl.selectFirst("img")?.attr("data-original").orEmpty() }
                .ifBlank { linkEl.selectFirst("img")?.attr("src").orEmpty() }
            items[fullUrl] = LibvioItem(
                id = DETAIL_ID_REGEX.find(fullUrl)?.groupValues?.getOrNull(1).orEmpty(),
                title = title,
                detailUrl = fullUrl,
                coverUrl = absolutizeUrl(coverRaw, base),
                badge = linkEl.selectFirst(".pic-text, .pic-tag")?.text()?.trim().orEmpty(),
                subtitle = card.selectFirst(".stui-vodlist__detail .text")?.text()?.trim().orEmpty()
            )
        }
        return items.values.toList()
    }

    private fun parseSuggestJson(raw: String, base: String): List<LibvioItem> {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{")) return emptyList()
        val list = json.parseToJsonElement(trimmed).jsonObject["list"]?.jsonArray ?: return emptyList()
        return list.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj["id"].asStr()
            val name = obj["name"].asStr()
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            LibvioItem(
                id = id,
                title = name,
                detailUrl = "$base/detail/$id.html",
                coverUrl = absolutizeUrl(obj["pic"].asStr(), base),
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
                val nearby = text.substring((match.range.first - 40).coerceAtLeast(0), (match.range.last + 60).coerceAtMost(text.length))
                val pwd = extractPwdFromUrl(cleanUrl).ifBlank {
                    EXTRACT_CODE_REGEX.find(nearby)?.groupValues?.getOrNull(1).orEmpty()
                }
                val type = CloudDriveType.detect(cleanUrl)
                results.add(LibvioResourceEntry("${type.displayName} · $defaultTitle", "", cleanUrl, pwd, type))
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
        val query = runCatching { URI(url).rawQuery }.getOrNull().orEmpty()
        return query.split("&").firstOrNull { it.startsWith("pwd=", true) }?.substringAfter("=")?.trim().orEmpty()
    }

    private fun decodeMacCmsUrl(raw: String, encrypt: Int): String {
        val cleaned = raw.trim()
        return when (encrypt) {
            1 -> jsUnescape(cleaned)
            2 -> runCatching { jsUnescape(String(Base64.getDecoder().decode(cleaned), Charsets.UTF_8)) }.getOrDefault(cleaned)
            else -> cleaned
        }
    }

    private fun jsUnescape(input: String): String {
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            if (input[i] == '%' && i + 5 < input.length && (input[i + 1] == 'u' || input[i + 1] == 'U')) {
                val code = input.substring(i + 2, i + 6).toIntOrNull(16)
                if (code != null) {
                    sb.append(code.toChar())
                    i += 6
                    continue
                }
            }
            sb.append(input[i++])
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

    private fun JsonElement?.asStr(): String = (this as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    private fun JsonElement?.asIntOrZero(): Int = (this as? JsonPrimitive)?.intOrNull ?: 0
}
