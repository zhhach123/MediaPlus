package com.zhhach.mediaplus.feature.anime.data.sources

import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.feature.anime.data.AnimeSource
import com.zhhach.mediaplus.feature.anime.model.AnimeDetail
import com.zhhach.mediaplus.feature.anime.model.AnimeEpisode
import com.zhhach.mediaplus.feature.anime.model.AnimeItem
import com.zhhach.mediaplus.feature.anime.model.AnimeSection
import com.zhhach.mediaplus.feature.anime.model.AnimeSourceId
import com.zhhach.mediaplus.feature.anime.model.AnimeVideoStream
import org.jsoup.Jsoup
import org.jsoup.select.Elements
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64

/**
 * Ported from lanlinju/Animius GirigiriSource.
 */
class GirigiriAnimeSource : AnimeSource {

    override val id: AnimeSourceId = AnimeSourceId.GIRIGIRI
    override var baseUrl: String = id.defaultDomain

    override suspend fun getHomeData(): List<AnimeSection> {
        val html = HttpClient.getString(baseUrl)
        val doc = Jsoup.parse(html)
        val elements = doc.select("div.wow").toMutableList()
        if (elements.isNotEmpty()) elements.removeAt(0)
        val sections = mutableListOf<AnimeSection>()
        elements.forEachIndexed { index, el ->
            if (index == 1 || index == elements.lastIndex) return@forEachIndexed
            val title = el.select("div.title-left > h4").text().trim()
            val moreUrl = el.select("div.title-right > a").attr("href")
            val animes = parseAnimeList(el.select("div.public-list-box"))
            if (title.isNotBlank() && animes.isNotEmpty()) {
                sections.add(AnimeSection(title = title, moreUrl = moreUrl, animes = animes))
            }
        }
        return sections
    }

    override suspend fun getWeekData(): Map<Int, List<AnimeItem>> {
        val html = HttpClient.getString(baseUrl)
        val doc = Jsoup.parse(html)
        val weekMap = mutableMapOf<Int, List<AnimeItem>>()
        val weekContainer = doc.select("div.wow").firstOrNull()?.select("div#week-module-box")
            ?: doc.select("div#week-module-box")
        weekContainer.select("div.public-r").forEachIndexed { index, element ->
            weekMap[index] = parseAnimeList(element.select("div.public-list-box"))
        }
        return weekMap
    }

    override suspend fun getSearchData(query: String, page: Int): List<AnimeItem> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "${baseUrl.trimEnd('/')}/search/$encoded----------$page---/"
        val html = HttpClient.getString(url)
        val doc = Jsoup.parse(html)
        val hasCaptcha = doc.select("button.verify-submit").isNotEmpty() &&
            doc.select("input[name=verify]").isNotEmpty()
        if (hasCaptcha) {
            throw IOException("Girigiri 搜索触发网站验证码，请尝试切换 AGE动漫 / 嘶哩嘶哩 / NT动漫 源")
        }
        return doc.select("div.search-list").mapNotNull { el ->
            val title = el.select("h3").text().trim()
            val href = el.select("a").firstOrNull()?.attr("href") ?: ""
            val img = resolveUrl(el.select("img").attr("data-src").ifBlank { el.select("img").attr("src") })
            if (title.isBlank() || href.isBlank()) null
            else AnimeItem(title = title, imgUrl = img, detailUrl = href)
        }
    }

    override suspend fun getAnimeDetail(detailUrl: String): AnimeDetail {
        val html = HttpClient.getString(resolveUrl(detailUrl))
        val doc = Jsoup.parse(html)
        val main = doc.select("div.vod-detail")
        val title = main.select("h3").text().trim()
        val desc = main.select("div#height_limit").text().trim()
        val img = resolveUrl(main.select("img").attr("data-src").ifBlank { main.select("img").attr("src") })
        val tags = main.select("div.slide-info").lastOrNull()?.select("a")
            ?.map { it.text().trim() }
            ?.filter { it.isNotBlank() }
            ?.dropLast(1)
            ?: emptyList()

        val channels = mutableMapOf<Int, List<AnimeEpisode>>()
        doc.select("div.anthology-list").select("ul").forEachIndexed { idx, ul ->
            val eps = ul.select("li a").mapNotNull { a ->
                val epName = a.text().trim()
                val epUrl = a.attr("href")
                if (epName.isBlank() || epUrl.isBlank()) null
                else AnimeEpisode(epName, epUrl)
            }
            if (eps.isNotEmpty()) channels[idx] = eps
        }

        val related = parseAnimeList(doc.select("div.public-pic-b"))
        return AnimeDetail(
            title = title,
            imgUrl = img,
            description = desc,
            tags = tags,
            channels = channels,
            relatedAnimes = related
        )
    }

    override suspend fun getVideoStream(episodeUrl: String): AnimeVideoStream {
        val html = HttpClient.getString(resolveUrl(episodeUrl))
        val doc = Jsoup.parse(html)
        val scriptData = doc.select("div.player-box > div.player-left > script").firstOrNull()?.data()
            ?: doc.select("script").firstOrNull { it.data().contains("player_aaaa") }?.data()
            ?: throw IOException("未找到播放脚本数据")

        val regex = """"url":"(.*?)","url_next"""".toRegex()
        val rawUrl = regex.find(scriptData)?.groupValues?.getOrNull(1)
            ?: throw IOException("未解析到视频地址")

        val decoded = runCatching {
            val bytes = Base64.getDecoder().decode(rawUrl)
            URLDecoder.decode(String(bytes, Charsets.UTF_8), "UTF-8")
        }.getOrElse {
            rawUrl.replace("\\/", "/")
        }

        return AnimeVideoStream(
            url = decoded,
            headers = mapOf("Referer" to baseUrl)
        )
    }

    private fun parseAnimeList(elements: Elements): List<AnimeItem> {
        return elements.mapNotNull { el ->
            val a = el.select("div.public-list-div > a").firstOrNull() ?: return@mapNotNull null
            val title = a.attr("title").ifBlank { el.select("div.public-list-button > a").text() }.trim()
            val href = a.attr("href")
            val rawImg = a.select("img").attr("data-src").ifBlank { a.select("img").attr("src") }
            val epInfo = a.select("span.public-list-prb").text().trim()
            if (title.isBlank() || href.isBlank()) null
            else AnimeItem(
                title = title,
                imgUrl = if (rawImg.isNotBlank()) resolveUrl(rawImg) else "",
                detailUrl = href,
                episodeInfo = epInfo
            )
        }
    }
}
