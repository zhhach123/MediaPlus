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
import org.jsoup.select.Elements
import java.io.IOException
import java.net.URLEncoder

/**
 * Ported from lanlinju/Animius NtdmSource.
 */
class NtdmAnimeSource : AnimeSource {

    companion object {
        private const val BASE_M3U8_PARSER = "https://danmu.yhdmjx.com/m3u8.php?url="
        private const val AES_KEY = "57A891D97E332A9D"
    }

    override val id: AnimeSourceId = AnimeSourceId.NTDM
    override var baseUrl: String = id.defaultDomain

    override suspend fun getHomeData(): List<AnimeSection> {
        val html = HttpClient.getString(baseUrl)
        val doc = Jsoup.parse(html)
        val sections = mutableListOf<AnimeSection>()
        val content = doc.select("div.div_left.baseblock")
        content.select("div.blockcontent")
            .zip(content.select("div.blocktitle"))
            .forEach { (block, titleElem) ->
                val title = titleElem.select("a").text().trim()
                val animes = parseAnimeList(block.select("li"))
                if (title.isNotBlank() && animes.isNotEmpty()) {
                    sections.add(AnimeSection(title = title, animes = animes))
                }
            }
        return sections
    }

    override suspend fun getWeekData(): Map<Int, List<AnimeItem>> {
        val html = HttpClient.getString(baseUrl)
        val doc = Jsoup.parse(html)
        val weekMap = mutableMapOf<Int, List<AnimeItem>>()
        doc.select("div#content").select("div.mod").forEachIndexed { idx, mod ->
            val items = mod.select("li").mapNotNull { li ->
                val links = li.select("a")
                val first = links.firstOrNull() ?: return@mapNotNull null
                val title = first.text().trim()
                val href = first.attr("href")
                val ep = links.lastOrNull()?.text()?.trim().orEmpty()
                if (title.isBlank() || href.isBlank()) null
                else AnimeItem(title, "", href, ep)
            }
            weekMap[idx] = items
        }
        return weekMap
    }

    override suspend fun getSearchData(query: String, page: Int): List<AnimeItem> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "${baseUrl.trimEnd('/')}/search/-------------.html?wd=$encoded&page=$page"
        val html = HttpClient.getString(url)
        val doc = Jsoup.parse(html)
        return doc.select("div.cell.blockdif2").mapNotNull { el ->
            val title = el.select("div.cell_imform a").firstOrNull()?.text()?.trim().orEmpty()
            val href = el.select("a").firstOrNull()?.attr("href").orEmpty()
            val img = el.select("img").attr("src")
            if (title.isBlank() || href.isBlank()) null
            else AnimeItem(title, if (img.isNotBlank()) resolveUrl(img) else "", href)
        }
    }

    override suspend fun getAnimeDetail(detailUrl: String): AnimeDetail {
        val html = HttpClient.getString(resolveUrl(detailUrl))
        val doc = Jsoup.parse(html)
        val info = doc.select("div.div_right")
        val title = info.select("h4").text().trim()
        val desc = info.select("div.baseblock p").text().trim()
        val left = doc.select("div.div_left")
        val img = left.select("img").attr("src")
        val tags = left.select("li.detail_imform_kv").lastOrNull()?.select("a")
            ?.map { it.text().trim() }
            ?.filter { it.isNotBlank() }
            ?: emptyList()

        val channels = mutableMapOf<Int, List<AnimeEpisode>>()
        doc.select("div#content").select("div.movurl").forEachIndexed { idx, movUrl ->
            val eps = movUrl.select("a").mapNotNull { a ->
                val epName = a.text().trim()
                val epUrl = a.attr("href")
                if (epName.isBlank() || epUrl.isBlank()) null
                else AnimeEpisode(epName, epUrl)
            }
            if (eps.isNotEmpty()) channels[idx] = eps
        }

        val related = parseAnimeList(info.select("div#recommend_block li"))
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
        val html = HttpClient.getString(resolveUrl(episodeUrl))
        val doc = Jsoup.parse(html)
        val scriptData = doc.select("div#ageframediv > script").firstOrNull()?.data()
            ?: doc.select("script").firstOrNull { it.data().contains("player_aaaa") }?.data()
            ?: throw IOException("未找到 NT 动漫播放脚本")

        val rawUrl = """"url":"(.*?)","url_next"""".toRegex()
            .find(scriptData)?.groupValues?.getOrNull(1)
            ?: throw IOException("未提取到 NT 动漫加密参数")

        val parserDoc = Jsoup.parse(HttpClient.getString(BASE_M3U8_PARSER + rawUrl))
        val headScripts = parserDoc.select("head > script").joinToString("\n") { it.data() }
        val iv = """var bt_token = "(.*?)"""".toRegex()
            .find(headScripts)?.groupValues?.getOrNull(1)
            ?: throw IOException("未解析到 bt_token")

        val bodyScripts = parserDoc.select("body > script").joinToString("\n") { it.data() }
        val encryptedVideoUrl = """getVideoInfo\("(.*?)"""".toRegex()
            .find(bodyScripts)?.groupValues?.getOrNull(1)
            ?: throw IOException("未解析到加密视频地址")

        val decrypted = CryptoUtil.decryptAesCbcBase64(encryptedVideoUrl, AES_KEY, iv)
        return AnimeVideoStream(url = decrypted, headers = mapOf("Referer" to baseUrl))
    }

    private fun parseAnimeList(elements: Elements): List<AnimeItem> {
        return elements.mapNotNull { el ->
            val a = el.select("a").lastOrNull() ?: return@mapNotNull null
            val title = a.text().trim()
            val href = a.attr("href")
            val img = el.select("img").attr("src")
            if (title.isBlank() || href.isBlank()) null
            else AnimeItem(title, if (img.isNotBlank()) resolveUrl(img) else "", href)
        }
    }
}
