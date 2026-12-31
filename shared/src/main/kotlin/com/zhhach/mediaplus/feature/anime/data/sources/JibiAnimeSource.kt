package com.zhhach.mediaplus.feature.anime.data.sources

import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.feature.anime.data.AnimeSource
import com.zhhach.mediaplus.feature.anime.model.AnimeDetail
import com.zhhach.mediaplus.feature.anime.model.AnimeEpisode
import com.zhhach.mediaplus.feature.anime.model.AnimeItem
import com.zhhach.mediaplus.feature.anime.model.AnimeSection
import com.zhhach.mediaplus.feature.anime.model.AnimeSourceId
import com.zhhach.mediaplus.feature.anime.model.AnimeVideoStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64

/**
 * 叽哔动漫 (from open-ani/animeko creamycake subscription).
 * Domestic direct access with pure HTTP M3U8 playback (no WebView sniffing required).
 */
class JibiAnimeSource : AnimeSource {

    override val id: AnimeSourceId = AnimeSourceId.JIBI
    override var baseUrl: String = id.defaultDomain

    private val json = Json { ignoreUnknownKeys = true }
    private val playerRegex = Regex("""player_aaaa\s*=\s*(\{.*?\})\s*</script>""", RegexOption.DOT_MATCHES_ALL)

    override suspend fun getHomeData(): List<AnimeSection> {
        val html = HttpClient.getString(baseUrl)
        val doc = Jsoup.parse(html)
        val sections = mutableListOf<AnimeSection>()

        doc.select("div.module").forEach { module ->
            val rawTitle = module.select("h2.module-title").firstOrNull()?.ownText()?.trim()
                .orEmpty()
                .ifBlank { module.select("h2.module-title").text().trim() }
            val cleanTitle = rawTitle.replace(Regex("""[A-Za-z]+$"""), "").trim()
            val moreUrl = module.select("a.more").attr("href")
            val animes = parsePosterItems(module)
            if (cleanTitle.isNotBlank() && animes.isNotEmpty()) {
                sections.add(AnimeSection(title = cleanTitle, moreUrl = moreUrl, animes = animes))
            }
        }
        return sections
    }

    override suspend fun getWeekData(): Map<Int, List<AnimeItem>> = emptyMap()

    override suspend fun getSearchData(query: String, page: Int): List<AnimeItem> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = if (page <= 1) {
            "${baseUrl.trimEnd('/')}/index.php/vod/search.html?wd=$encoded"
        } else {
            "${baseUrl.trimEnd('/')}/index.php/vod/search/page/$page/wd/$encoded.html"
        }
        val html = HttpClient.getString(url)
        val doc = Jsoup.parse(html)
        return doc.select("div.module-card-item").mapNotNull { card ->
            val titleAnchor = card.select("div.module-card-item-title a").firstOrNull()
                ?: card.select("a.module-card-item-poster").firstOrNull()
                ?: return@mapNotNull null
            val title = titleAnchor.text().trim()
                .ifBlank { card.select("img").attr("alt").trim() }
            val href = titleAnchor.attr("href")
                .ifBlank { card.select("a.module-card-item-poster").attr("href") }
            val rawImg = card.select("img").let {
                it.attr("data-original").ifBlank { it.attr("data-src") }.ifBlank { it.attr("src") }
            }
            val epInfo = card.select(".module-item-note").text().trim()
            if (title.isBlank() || href.isBlank()) null
            else AnimeItem(
                title = title,
                imgUrl = cleanImageUrl(rawImg),
                detailUrl = href,
                episodeInfo = epInfo
            )
        }
    }

    override suspend fun getAnimeDetail(detailUrl: String): AnimeDetail {
        val html = HttpClient.getString(resolveUrl(detailUrl))
        val doc = Jsoup.parse(html)
        val title = doc.select("h1").firstOrNull()?.text()?.trim().orEmpty()
        val rawImg = doc.select(".module-info-poster img").let {
            it.attr("data-original").ifBlank { it.attr("data-src") }.ifBlank { it.attr("src") }
        }
        val desc = doc.select(".module-info-introduction-content").text().trim()
        val tags = doc.select(".module-info-tag-link a")
            .map { it.text().trim() }
            .filter { it.isNotBlank() }

        val channels = mutableMapOf<Int, List<AnimeEpisode>>()
        doc.select(".module-play-list-content").forEachIndexed { idx, container ->
            val eps = container.select("a").mapNotNull { a ->
                val epName = a.text().trim()
                val epUrl = a.attr("href")
                if (epName.isBlank() || epUrl.isBlank()) null
                else AnimeEpisode(epName, epUrl)
            }
            if (eps.isNotEmpty()) channels[idx] = eps
        }

        val related = parsePosterItems(doc).take(12)
        return AnimeDetail(
            title = title,
            imgUrl = cleanImageUrl(rawImg),
            description = desc,
            tags = tags,
            channels = channels,
            relatedAnimes = related
        )
    }

    override suspend fun getVideoStream(episodeUrl: String): AnimeVideoStream {
        val html = HttpClient.getString(resolveUrl(episodeUrl))
        val match = playerRegex.find(html)
            ?: throw IOException("未在叽哔动漫页面找到播放配置")
        val obj = runCatching { json.parseToJsonElement(match.groupValues[1]).jsonObject }
            .getOrElse { throw IOException("解析叽哔动漫播放配置失败") }

        val rawUrl = obj["url"]?.jsonPrimitive?.content?.replace("\\/", "/").orEmpty()
        if (rawUrl.isBlank()) throw IOException("未找到有效视频地址")
        val encrypt = obj["encrypt"]?.jsonPrimitive?.intOrNull ?: 0

        val decoded = when (encrypt) {
            1 -> URLDecoder.decode(rawUrl, "UTF-8")
            2 -> runCatching {
                val bytes = Base64.getDecoder().decode(rawUrl)
                URLDecoder.decode(String(bytes, Charsets.UTF_8), "UTF-8")
            }.getOrDefault(rawUrl)

            else -> rawUrl
        }
        if (!decoded.startsWith("http://", ignoreCase = true) &&
            !decoded.startsWith("https://", ignoreCase = true)
        ) {
            throw IOException("当前线路暂不支持直接播放，请切换其他线路")
        }
        return AnimeVideoStream(url = decoded)
    }

    private fun parsePosterItems(root: Element): List<AnimeItem> {
        return root.select("a.module-poster-item").mapNotNull { a ->
            val title = a.attr("title").trim()
                .ifBlank { a.select(".module-poster-item-title").text().trim() }
            val href = a.attr("href")
            val rawImg = a.select("img").let {
                it.attr("data-original").ifBlank { it.attr("data-src") }.ifBlank { it.attr("src") }
            }
            val epInfo = a.select(".module-item-note").text().trim()
            if (title.isBlank() || href.isBlank()) null
            else AnimeItem(
                title = title,
                imgUrl = cleanImageUrl(rawImg),
                detailUrl = href,
                episodeInfo = epInfo
            )
        }
    }

    private fun cleanImageUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank() || trimmed.endsWith("load.gif", ignoreCase = true)) return ""
        return resolveUrl(trimmed)
    }
}
