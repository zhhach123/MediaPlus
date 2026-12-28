package com.zhhach.mediaplus.feature.anime.data.sources

import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.core.util.CryptoUtil
import com.zhhach.mediaplus.feature.anime.data.AnimeSource
import com.zhhach.mediaplus.feature.anime.model.AnimeDetail
import com.zhhach.mediaplus.feature.anime.model.AnimeEpisode
import com.zhhach.mediaplus.feature.anime.model.AnimeItem
import com.zhhach.mediaplus.feature.anime.model.AnimeSection
import com.zhhach.mediaplus.feature.anime.model.AnimeSourceId
import com.zhhach.mediaplus.feature.anime.model.AnimeVideoStream
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException
import java.net.URLEncoder

/**
 * Ported from lanlinju/Animius SilisiliSource.
 */
class SilisiliAnimeSource : AnimeSource {

    override val id: AnimeSourceId = AnimeSourceId.SILISILI
    override var baseUrl: String = id.defaultDomain

    private val cookieHeaders = mapOf(
        "Cookie" to "silisili=on;path=/;max-age=86400",
        "Sec-Ch-Ua-Mobile" to "?0",
        "Sec-Ch-Ua-Platform" to "\"Windows\""
    )

    override suspend fun getHomeData(): List<AnimeSection> {
        val html = HttpClient.getString(baseUrl, cookieHeaders)
        val doc = Jsoup.parse(html)
        val sections = mutableListOf<AnimeSection>()

        val todayList = doc.select("div.index_slide_r > div.sliderlist > div.sliderli").mapNotNull { el ->
            val title = el.select("div.list-body").text().trim()
            val href = el.select("a").attr("href")
            val img = extractBgUrl(el.select("i.thumb").attr("style"))
            val ep = el.select("time.d-inline-block").text().trim()
            if (title.isBlank() || href.isBlank()) null
            else AnimeItem(title, img, href, ep)
        }
        if (todayList.isNotEmpty()) sections.add(AnimeSection("今日更新", "", todayList))

        val hotList = doc.select("div.list-box").mapNotNull { el ->
            val rawTitle = el.select("span.card-right-avatar-name").text().trim()
            val href = el.select("a").attr("href")
            val img = el.select("img").attr("data-url").ifBlank { el.select("img").attr("src") }
            val parts = rawTitle.split("|")
            val title = parts.firstOrNull()?.trim().orEmpty()
            val ep = parts.getOrNull(1)?.trim().orEmpty()
            if (title.isBlank() || href.isBlank()) null
            else AnimeItem(title, img, href, ep)
        }
        if (hotList.isNotEmpty()) sections.add(AnimeSection("热门推荐", "", hotList))

        val latestList = parseStaggeredGrid(doc)
        if (latestList.isNotEmpty()) sections.add(AnimeSection("最新动态", "", latestList))

        return sections
    }

    override suspend fun getWeekData(): Map<Int, List<AnimeItem>> {
        val html = HttpClient.getString(baseUrl, cookieHeaders)
        val doc = Jsoup.parse(html)
        val weekMap = mutableMapOf<Int, MutableList<AnimeItem>>()
        val dayElements = doc.select("div.week_item").select("ul.tab-content").toMutableList()
        if (dayElements.size >= 14) {
            val sun1 = dayElements.removeAt(0)
            dayElements.add(6, sun1)
            val sun2 = dayElements.removeAt(7)
            dayElements.add(13, sun2)
        }
        dayElements.forEachIndexed { idx, ul ->
            val items = ul.select("li").mapNotNull { li ->
                val a = li.select("a.item-cover")
                val title = a.attr("title").trim()
                val href = a.attr("href")
                val img = extractBgUrl(li.select("span[style]").attr("style"))
                val ep = li.select("p.num").text().trim()
                if (title.isBlank() || href.isBlank()) null
                else AnimeItem(title, img, href, ep)
            }
            val bucket = weekMap.getOrPut(idx % 7) { mutableListOf() }
            bucket.addAll(items)
        }
        return weekMap
    }

    override suspend fun getSearchData(query: String, page: Int): List<AnimeItem> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "${baseUrl.trimEnd('/')}/vodsearch$encoded/page/$page/"
        val html = HttpClient.getString(url, cookieHeaders)
        val doc = Jsoup.parse(html)
        return doc.select("article.post-list").mapNotNull { el ->
            val a = el.select("div.search-image a").firstOrNull() ?: return@mapNotNull null
            val title = a.attr("title").trim()
            val href = a.attr("href")
            val img = el.select("div.search-image img").let {
                it.attr("srcset").ifBlank { it.attr("src") }
            }
            if (title.isBlank() || href.isBlank()) null
            else AnimeItem(title, img, href)
        }
    }

    override suspend fun getAnimeDetail(detailUrl: String): AnimeDetail {
        val html = HttpClient.getString(resolveUrl(detailUrl), cookieHeaders)
        val doc = Jsoup.parse(html)
        val title = doc.select("h1.entry-title").text().trim().substringBefore(" ")
        val img = doc.select("div.v_sd_l > img").attr("src")
        val tags = doc.select("p.data a")
            .map { it.text().trim().uppercase() }
            .filter { it.isNotBlank() }

        val descElem = doc.select("div.v_cont").clone()
        descElem.select("div.v_sd").remove()
        descElem.select("span").remove()
        val desc = descElem.text().trim()

        val channels = mutableMapOf<Int, List<AnimeEpisode>>()
        doc.select("div.play-pannel-list").forEachIndexed { idx, panel ->
            val eps = panel.select("li > a").mapNotNull { a ->
                val name = a.text().trim()
                val href = a.attr("href")
                if (name.isBlank() || href.isBlank()) null
                else AnimeEpisode(name, href)
            }
            if (eps.isNotEmpty()) channels[idx] = eps
        }

        val related = doc.select("div.vod_hl_list a").mapNotNull { a ->
            val rTitle = a.select("div.list-body").text().trim()
            val rImg = extractBgUrl(a.select("i.thumb").attr("style"))
            val rHref = a.attr("href")
            if (rTitle.isBlank() || rHref.isBlank()) null
            else AnimeItem(rTitle, rImg, rHref)
        }

        return AnimeDetail(title, img, desc, tags, channels, related)
    }

    override suspend fun getVideoStream(episodeUrl: String): AnimeVideoStream {
        val targetUrl = resolveUrl(episodeUrl)
        val encrypted = HttpClient.postForm(
            url = targetUrl,
            params = mapOf("player" to "sili"),
            headers = cookieHeaders
        ).trim()
        if (encrypted.length <= 9) {
            throw IOException("嘶哩嘶哩视频地址响应异常")
        }
        val params1 = encrypted.substring(0, 9)
        val params2 = encrypted.substring(9)
        val ivAndKey = CryptoUtil.md5Hex(params1)
        val iv = ivAndKey.substring(0, 16)
        val key = ivAndKey.substring(16)
        val decrypted = CryptoUtil.decryptAesCbcBase64(params2, key, iv)
        val urlRegex = """"url":"(.*?)",""".toRegex()
        val videoUrl = urlRegex.find(decrypted)?.groupValues?.getOrNull(1)?.replace("\\", "")
            ?: throw IOException("无法解密嘶哩嘶哩视频链接")
        return AnimeVideoStream(url = videoUrl, headers = mapOf("Referer" to baseUrl))
    }

    private fun parseStaggeredGrid(doc: Document): List<AnimeItem> {
        return doc.select("article.article").mapNotNull { el ->
            val header = el.select("header").clone()
            header.select("span").remove()
            val title = header.text().trim()
            val href = el.select("div.entry-media > a").attr("href")
            val img = el.select("div.entry-media > a > img").attr("src")
            val desc = el.select("div.entry-summary > p").text().trim()
            if (title.isBlank() || href.isBlank()) null
            else AnimeItem(title, img, href, desc)
        }
    }

    private fun extractBgUrl(style: String): String {
        val match = """url\((.*?)\)""".toRegex().find(style)
        return match?.groupValues?.getOrNull(1)?.trim('\'', '"', ' ') ?: ""
    }
}
