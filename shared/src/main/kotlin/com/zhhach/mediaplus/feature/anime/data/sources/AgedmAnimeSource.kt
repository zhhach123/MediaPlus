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
 * Ported from lanlinju/Animius AgedmSource.
 */
class AgedmAnimeSource(
    private val sniffer: VideoStreamSniffer
) : AnimeSource {

    override val id: AnimeSourceId = AnimeSourceId.AGEDM
    override var baseUrl: String = id.defaultDomain

    override fun onExit() {
        sniffer.destroy()
    }

    override suspend fun getHomeData(): List<AnimeSection> {
        val html = HttpClient.getString(baseUrl)
        val doc = Jsoup.parse(html)
        val sections = mutableListOf<AnimeSection>()
        doc.select("div.container").select("div.video_list_box").forEach { element ->
            val title = element.select("h6").text().replace("更多 »", "").trim()
            val moreUrl = element.select("a").attr("href")
            val animes = parseAnimeList(element.select("div.video_item"))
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
        doc.select("div.text_list_box").select("div.tab-pane").forEachIndexed { index, element ->
            val dayList = element.select("li").mapNotNull { el ->
                val a = el.select("a").firstOrNull() ?: return@mapNotNull null
                val title = a.text().trim()
                val href = a.attr("href")
                val epName = el.select("div.title_sub").text().trim()
                if (title.isBlank() || href.isBlank()) null
                else AnimeItem(title = title, imgUrl = "", detailUrl = href, episodeInfo = epName)
            }
            weekMap[index] = dayList
        }
        return weekMap
    }

    override suspend fun getSearchData(query: String, page: Int): List<AnimeItem> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "${baseUrl.trimEnd('/')}/search?query=$encoded&page=$page"
        val html = HttpClient.getString(url)
        val doc = Jsoup.parse(html)
        return doc.select("div.card").mapNotNull { el ->
            val title = el.select("h5").text().trim()
            val href = el.select("h5 > a").attr("href")
            val img = el.select("img").attr("data-original").ifBlank { el.select("img").attr("src") }
            if (title.isBlank() || href.isBlank()) null
            else AnimeItem(title = title, imgUrl = resolveUrl(img), detailUrl = href)
        }
    }

    override suspend fun getAnimeDetail(detailUrl: String): AnimeDetail {
        val targetUrl = resolveUrl(detailUrl).replace(Regex("^http:"), "https:")
        val html = HttpClient.getString(targetUrl)
        val doc = Jsoup.parse(html)
        val right = doc.select("div.video_detail_right")
        val title = right.select("h2").text().trim()
        val desc = right.select("div.video_detail_desc").text().trim()
        val img = doc.select("div.video_detail_cover > img").let {
            it.attr("data-original").ifBlank { it.attr("src") }
        }

        val detailBoxList = doc.select("div.video_detail_box").select("li")
        val tags = mutableListOf<String>()
        listOf(9, 0, 1).forEach { idx ->
            detailBoxList.getOrNull(idx)?.text()?.substringAfter("：", "")
                ?.split(" ")
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                ?.let { tags.addAll(it) }
        }

        val channels = mutableMapOf<Int, List<AnimeEpisode>>()
        doc.select("div.tab-content").select("div.tab-pane").forEachIndexed { i, pane ->
            val eps = pane.select("li").mapNotNull { li ->
                val epName = li.text().trim()
                val epUrl = li.select("a").attr("href")
                if (epName.isBlank() || epUrl.isBlank()) null
                else AnimeEpisode(epName, epUrl)
            }
            if (eps.isNotEmpty()) channels[i] = eps
        }

        val related = parseAnimeList(doc.select("div.video_list_box").select("div.video_item"))
        return AnimeDetail(
            title = title,
            imgUrl = if (img.isNotBlank()) resolveUrl(img) else "",
            description = desc,
            tags = tags.distinct(),
            channels = channels,
            relatedAnimes = related
        )
    }

    override suspend fun getVideoStream(episodeUrl: String): AnimeVideoStream {
        val html = HttpClient.getString(resolveUrl(episodeUrl))
        val doc = Jsoup.parse(html)
        val iframeSrc = doc.select("#iframeForVideo").attr("src")
        if (iframeSrc.isBlank()) {
            throw IOException("未找到 AGE 播放 iframe 地址")
        }
        val sniffed = sniffer.sniffMediaUrl(
            pageUrl = resolveUrl(iframeSrc),
            regexPattern = "\\.mp4|\\.m3u8|video|playurl|hsl|obj|bili"
        )
        return AnimeVideoStream(url = sniffed, headers = mapOf("Referer" to baseUrl))
    }

    private fun parseAnimeList(elements: Elements): List<AnimeItem> {
        return elements.mapNotNull { el ->
            val a = el.select("a").firstOrNull() ?: return@mapNotNull null
            val title = a.text().trim().ifBlank { el.select("div.video_item-title").text().trim() }
            val href = a.attr("href")
            val img = el.select("img").attr("data-original").ifBlank { el.select("img").attr("src") }
            val epInfo = el.select("span.video_item--info").text().trim()
            if (title.isBlank() || href.isBlank()) null
            else AnimeItem(
                title = title,
                imgUrl = if (img.isNotBlank()) resolveUrl(img) else "",
                detailUrl = href,
                episodeInfo = epInfo
            )
        }
    }
}
