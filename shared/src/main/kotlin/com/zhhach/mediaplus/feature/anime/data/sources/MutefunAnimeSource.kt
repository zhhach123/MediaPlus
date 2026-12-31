package com.zhhach.mediaplus.feature.anime.data.sources

import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.core.util.VideoStreamSniffer
import com.zhhach.mediaplus.feature.anime.data.AnimeSource
import com.zhhach.mediaplus.feature.anime.model.AnimeDetail
import com.zhhach.mediaplus.feature.anime.model.AnimeEpisode
import com.zhhach.mediaplus.feature.anime.model.AnimeItem
import com.zhhach.mediaplus.feature.anime.model.AnimeSection
import com.zhhach.mediaplus.feature.anime.model.AnimeSourceId
import com.zhhach.mediaplus.feature.anime.model.AnimeVideoStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URLEncoder

/**
 * MuteFun / 2K动漫 (from open-ani/animeko creamycake subscription).
 */
class MutefunAnimeSource(
    private val sniffer: VideoStreamSniffer
) : AnimeSource {

    override val id: AnimeSourceId = AnimeSourceId.MUTEFUN
    override var baseUrl: String = id.defaultDomain

    private val json = Json { ignoreUnknownKeys = true }

    override fun onExit() {
        sniffer.destroy()
    }

    override suspend fun getHomeData(): List<AnimeSection> {
        val html = HttpClient.getString(baseUrl)
        val doc = Jsoup.parse(html)
        val sections = mutableListOf<AnimeSection>()

        doc.select("div.module").forEach { module ->
            val rawTitle = module.select("h2.module-title").firstOrNull()?.ownText()?.trim()
                .orEmpty()
                .ifBlank { module.select("h2.module-title").text().trim() }
            val cleanTitle = rawTitle.replace(Regex("""[A-Za-z]+$"""), "").trim()
            if (cleanTitle.contains("周表")) return@forEach
            val moreUrl = module.select("a.more").attr("href")
            val animes = parsePosterItems(module)
            if (cleanTitle.isNotBlank() && animes.isNotEmpty()) {
                sections.add(AnimeSection(title = cleanTitle, moreUrl = moreUrl, animes = animes))
            }
        }
        return sections
    }

    override suspend fun getWeekData(): Map<Int, List<AnimeItem>> {
        val html = HttpClient.getString(baseUrl)
        val doc = Jsoup.parse(html)
        val weekModule = doc.select("div.module").firstOrNull { module ->
            module.select("h2.module-title").text().contains("周表")
        } ?: return emptyMap()

        val weekMap = mutableMapOf<Int, List<AnimeItem>>()
        weekModule.select("div.module-list").take(7).forEachIndexed { idx, listEl ->
            val items = parsePosterItems(listEl)
            if (items.isNotEmpty()) {
                weekMap[idx] = items
            }
        }
        return weekMap
    }

    override suspend fun getSearchData(query: String, page: Int): List<AnimeItem> {
        if (page > 1) return emptyList()
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "${baseUrl.trimEnd('/')}/index.php/ajax/suggest?mid=1&wd=$encoded"
        val raw = HttpClient.getString(url)
        val root = json.parseToJsonElement(raw).jsonObject
        val list = root["list"]?.jsonArray ?: return emptyList()
        return list.mapNotNull { el ->
            val obj = el.jsonObject
            val idVal = obj["id"]?.jsonPrimitive?.content?.trim().orEmpty()
            val name = obj["name"]?.jsonPrimitive?.content?.trim().orEmpty()
            val pic = obj["pic"]?.jsonPrimitive?.content?.trim().orEmpty()
            if (idVal.isBlank() || name.isBlank()) null
            else AnimeItem(
                title = name,
                imgUrl = cleanImageUrl(pic),
                detailUrl = "/voddetail/$idVal.html"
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
        val url = sniffer.sniffMediaUrl(
            pageUrl = resolveUrl(episodeUrl),
            regexPattern = "bytetos|byteimg|tos-cn|mcloud\\.139|^(?!.*url=).*?(\\.mp4|\\.m3u8).*$"
        )
        return AnimeVideoStream(url = url, headers = mapOf("Referer" to baseUrl))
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
