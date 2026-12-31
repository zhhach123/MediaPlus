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
import org.jsoup.Jsoup
import org.jsoup.select.Elements
import java.io.IOException
import java.net.URLEncoder

/**
 * Ported from lanlinju/Animius CycanimeSource.
 */
class CycanimeAnimeSource(
    private val sniffer: VideoStreamSniffer
) : AnimeSource {

    override val id: AnimeSourceId = AnimeSourceId.CYCANIME
    override var baseUrl: String = id.defaultDomain

    override fun onExit() {
        sniffer.destroy()
    }

    override suspend fun getHomeData(): List<AnimeSection> {
        val html = HttpClient.getString(baseUrl)
        val doc = Jsoup.parse(html)
        val sections = mutableListOf<AnimeSection>()
        doc.select("div.box-width.wow").takeLast(3).forEach { element ->
            val title = element.select("h4").text().trim()
            val moreUrl = element.select("a.button").attr("href")
            val animes = parseAnimeList(element.select("div.public-list-box"))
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
        doc.select("div#week-module-box").select("div.public-r").forEachIndexed { idx, el ->
            weekMap[idx] = parseAnimeList(el.select("div.public-list-box"))
        }
        return weekMap
    }

    override suspend fun getSearchData(query: String, page: Int): List<AnimeItem> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "${baseUrl.trimEnd('/')}/search/wd/$encoded/page/$page.html"
        val html = HttpClient.getString(url)
        val doc = Jsoup.parse(html)
        val hasCaptcha = doc.select("button.verify-submit").isNotEmpty() &&
            doc.select("input[name=verify]").isNotEmpty()
        if (hasCaptcha) {
            throw IOException("次元城搜索触发验证码，请切换其他动漫源")
        }
        return doc.select("div.vod-detail").mapNotNull { el ->
            val a = el.select("a").firstOrNull() ?: return@mapNotNull null
            val title = a.text().trim()
            val href = a.attr("href")
            val img = el.select("img").attr("data-src").ifBlank { el.select("img").attr("src") }
            if (title.isBlank() || href.isBlank()) null
            else AnimeItem(title, if (img.isNotBlank()) resolveUrl(img) else "", href)
        }
    }

    override suspend fun getAnimeDetail(detailUrl: String): AnimeDetail {
        val html = HttpClient.getString(resolveUrl(detailUrl))
        val doc = Jsoup.parse(html)
        val detailInfo = doc.select("div.detail-info")
        val title = detailInfo.select("h3").text().trim()
        val desc = doc.select("div#height_limit").text().trim()
        val img = doc.select("div.detail-pic > img").let {
            it.attr("data-src").ifBlank { it.attr("src") }
        }
        val tags = detailInfo.select("span.slide-info-remarks")
            .map { it.text().trim() }
            .filter { it.isNotBlank() }

        val channels = mutableMapOf<Int, List<AnimeEpisode>>()
        doc.select("div.anthology-list").select("ul").forEachIndexed { idx, ul ->
            val eps = ul.select("li").mapNotNull { li ->
                val epName = li.text().trim()
                val epUrl = li.select("a").attr("href")
                if (epName.isBlank() || epUrl.isBlank()) null
                else AnimeEpisode(epName, epUrl)
            }
            if (eps.isNotEmpty()) channels[idx] = eps
        }

        val related = parseAnimeList(doc.select("div.box-width.wow").select("div.public-list-box"))
        return AnimeDetail(
            title = title,
            imgUrl = if (img.isNotBlank()) resolveUrl(img) else "",
            description = desc,
            tags = tags,
            channels = channels,
            relatedAnimes = related
        )
    }

    override suspend fun getVideoStream(episodeUrl: String): AnimeVideoStream {
        val url = sniffer.sniffMediaUrl(
            pageUrl = resolveUrl(episodeUrl),
            regexPattern = "bytetos|byteimg|^(?!.*url=).*?(\\.mp4|\\.m3u8|obj).*$"
        )
        return AnimeVideoStream(url = url, headers = mapOf("Referer" to baseUrl))
    }

    private fun parseAnimeList(elements: Elements): List<AnimeItem> {
        return elements.mapNotNull { el ->
            val a = el.select("div.public-list-button > a").firstOrNull() ?: return@mapNotNull null
            val title = a.text().trim()
            val href = a.attr("href")
            val img = el.select("img").attr("data-src").ifBlank { el.select("img").attr("src") }
            val epInfo = el.select("div.public-list-subtitle").text().trim()
            if (title.isBlank() || href.isBlank()) null
            else AnimeItem(title, if (img.isNotBlank()) resolveUrl(img) else "", href, epInfo)
        }
    }
}
