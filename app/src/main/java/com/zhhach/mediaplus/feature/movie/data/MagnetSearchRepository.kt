package com.zhhach.mediaplus.feature.movie.data

import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.core.util.FormatUtil
import com.zhhach.mediaplus.feature.movie.model.MagnetItem
import com.zhhach.mediaplus.feature.movie.model.MagnetSourceId
import com.zhhach.mediaplus.feature.movie.model.MagnetUtils
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MagnetSearchRepository {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun search(query: String, source: MagnetSourceId): List<MagnetItem> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        // If user pasted a magnet link directly, turn it into an immediate actionable item.
        if (trimmed.startsWith("magnet:?", ignoreCase = true)) {
            val hash = MagnetUtils.extractInfoHash(trimmed)
            if (hash.isNotBlank()) {
                val dn = Regex("""dn=([^&]+)""").find(trimmed)?.groupValues?.getOrNull(1)
                    ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
                    ?: "磁力任务 ${hash.take(8)}"
                return listOf(
                    MagnetItem(
                        title = dn,
                        infoHash = hash,
                        magnetUri = MagnetUtils.enrichMagnetWithTrackers(trimmed),
                        sizeText = "解析后显示",
                        seeders = 0,
                        leechers = 0,
                        dateText = "直接磁力",
                        sourceName = "自定义磁力",
                        qualityTags = MagnetUtils.extractQualityTags(dn)
                    )
                )
            }
        }

        return when (source) {
            MagnetSourceId.ALL -> searchAll(trimmed)
            MagnetSourceId.BITSEARCH -> searchBitSearch(trimmed)
            MagnetSourceId.APIBAY -> searchApiBay(trimmed)
            MagnetSourceId.YTS -> searchYts(trimmed)
            MagnetSourceId.BT4G -> searchBt4g(trimmed)
        }
    }

    private suspend fun searchAll(query: String): List<MagnetItem> = coroutineScope {
        val tasks = listOf(
            async { runCatching { searchApiBay(query) }.getOrDefault(emptyList()) },
            async { runCatching { searchBitSearch(query) }.getOrDefault(emptyList()) },
            async { runCatching { searchYts(query) }.getOrDefault(emptyList()) },
            async { runCatching { searchBt4g(query) }.getOrDefault(emptyList()) }
        )
        val merged = tasks.awaitAll().flatten()
        val seenHashes = LinkedHashSet<String>()
        merged
            .sortedByDescending { it.seeders }
            .filter { item ->
                val key = item.infoHash.lowercase().ifBlank { item.title }
                seenHashes.add(key)
            }
    }

    private suspend fun searchApiBay(query: String): List<MagnetItem> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        // cat=200 filters to Video (movies, TV shows, anime)
        val body = HttpClient.getString("https://apibay.org/q.php?q=$encoded&cat=200")
        val arr = json.parseToJsonElement(body).jsonArray
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val hash = obj["info_hash"].asStr()
            val name = obj["name"].asStr()
            if (hash.isBlank() || hash.all { it == '0' } || name.equals("No results returned", true)) {
                return@mapNotNull null
            }
            val sizeBytes = obj["size"].asLong()
            val seeders = obj["seeders"].asInt()
            val leechers = obj["leechers"].asInt()
            val addedSec = obj["added"].asLong()
            val dateText = if (addedSec > 0L) dateFormat.format(Date(addedSec * 1000L)) else ""
            MagnetItem(
                title = name,
                infoHash = hash.lowercase(),
                magnetUri = MagnetUtils.buildMagnetUri(hash, name),
                sizeText = FormatUtil.formatFileSize(sizeBytes),
                seeders = seeders,
                leechers = leechers,
                dateText = dateText,
                sourceName = "ApiBay",
                qualityTags = MagnetUtils.extractQualityTags(name)
            )
        }
    }

    private suspend fun searchYts(query: String): List<MagnetItem> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val body = HttpClient.getString(
            "https://yts.mx/api/v2/list_movies.json?query_term=$encoded&limit=20&sort_by=seeds"
        )
        val root = json.parseToJsonElement(body).jsonObject
        val data = root["data"] as? JsonObject ?: return emptyList()
        val movies = data["movies"] as? JsonArray ?: return emptyList()
        val results = mutableListOf<MagnetItem>()
        movies.forEach { mElem ->
            val movie = mElem as? JsonObject ?: return@forEach
            val title = movie["title_long"].asStr().ifBlank { movie["title"].asStr() }
            val poster = movie["medium_cover_image"].asStr()
            val torrents = movie["torrents"] as? JsonArray ?: return@forEach
            torrents.forEach { tElem ->
                val tObj = tElem as? JsonObject ?: return@forEach
                val hash = tObj["hash"].asStr()
                if (hash.isBlank()) return@forEach
                val quality = tObj["quality"].asStr()
                val type = tObj["type"].asStr()
                val fullTitle = "$title [$quality $type]".trim()
                results.add(
                    MagnetItem(
                        title = fullTitle,
                        infoHash = hash.lowercase(),
                        magnetUri = MagnetUtils.buildMagnetUri(hash, fullTitle),
                        sizeText = tObj["size"].asStr().ifBlank {
                            FormatUtil.formatFileSize(tObj["size_bytes"].asLong())
                        },
                        seeders = tObj["seeds"].asInt(),
                        leechers = tObj["peers"].asInt(),
                        dateText = tObj["date_uploaded"].asStr().substringBefore(" "),
                        sourceName = "YTS",
                        posterUrl = poster,
                        qualityTags = listOfNotNull(
                            quality.takeIf { it.isNotBlank() },
                            type.takeIf { it.isNotBlank() }?.uppercase()
                        )
                    )
                )
            }
        }
        return results
    }

    private suspend fun searchBitSearch(query: String): List<MagnetItem> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val html = HttpClient.getString("https://bitsearch.to/search?q=$encoded&sort=seeders")
        val doc = Jsoup.parse(html)
        return doc.select("li.card.search-result").mapNotNull { card ->
            val title = card.select("h5.title a").text().trim()
            val magnetHref = card.select("a.dl-magnet").attr("href")
                .ifBlank { card.select("a[href^=magnet:]").attr("href") }
            val hash = MagnetUtils.extractInfoHash(magnetHref)
            if (title.isBlank() || hash.isBlank()) return@mapNotNull null

            val stats = card.select("div.stats div")
            val sizeText = stats.getOrNull(1)?.text()?.trim().orEmpty()
            val seeders = stats.getOrNull(2)?.text()?.trim()?.replace(",", "")?.toIntOrNull() ?: 0
            val leechers = stats.getOrNull(3)?.text()?.trim()?.replace(",", "")?.toIntOrNull() ?: 0
            val dateText = stats.getOrNull(4)?.text()?.trim().orEmpty()

            MagnetItem(
                title = title,
                infoHash = hash,
                magnetUri = MagnetUtils.enrichMagnetWithTrackers(magnetHref),
                sizeText = sizeText.ifBlank { "未知大小" },
                seeders = seeders,
                leechers = leechers,
                dateText = dateText,
                sourceName = "BitSearch",
                qualityTags = MagnetUtils.extractQualityTags(title)
            )
        }
    }

    private suspend fun searchBt4g(query: String): List<MagnetItem> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val html = HttpClient.getString("https://bt4gprx.com/search?q=$encoded&orderby=seeders")
        val doc = Jsoup.parse(html)
        return doc.select("div.list-group-item.result-item").mapNotNull { item ->
            val titleLink = item.select("h5 a").firstOrNull() ?: return@mapNotNull null
            val title = titleLink.text().trim()
            val href = titleLink.attr("href")
            val hash = Regex("/magnet/([a-fA-F0-9]{40})").find(href)?.groupValues?.getOrNull(1)
                ?: MagnetUtils.extractInfoHash(item.select("a[href^=magnet:]").attr("href"))
            if (title.isBlank() || hash.isBlank()) return@mapNotNull null

            val sizeText = item.select("b.cpill").firstOrNull()?.text()?.trim().orEmpty()
            val seeders = item.select("b#seeders").text().trim().toIntOrNull() ?: 0
            val leechers = item.select("b#leechers").text().trim().toIntOrNull() ?: 0
            val dateText = item.select("span").firstOrNull { it.text().contains("Creation Time") }
                ?.text()?.substringAfter(":")?.trim().orEmpty()

            MagnetItem(
                title = title,
                infoHash = hash.lowercase(),
                magnetUri = MagnetUtils.buildMagnetUri(hash, title),
                sizeText = sizeText.ifBlank { "未知大小" },
                seeders = seeders,
                leechers = leechers,
                dateText = dateText,
                sourceName = "BT4G",
                qualityTags = MagnetUtils.extractQualityTags(title)
            )
        }
    }

    private fun kotlinx.serialization.json.JsonElement?.asStr(): String =
        (this as? JsonPrimitive)?.contentOrNull ?: ""

    private fun kotlinx.serialization.json.JsonElement?.asInt(): Int =
        (this as? JsonPrimitive)?.intOrNull ?: (this as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0

    private fun kotlinx.serialization.json.JsonElement?.asLong(): Long =
        (this as? JsonPrimitive)?.longOrNull ?: (this as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: 0L
}
