package com.zhhach.mediaplus.feature.catalog.model

import java.net.URLEncoder

enum class CatalogSortOrder(val label: String, val orderBySql: String) {
    DATE_DESC("日期 ↓", "v.release_date DESC, v.id DESC"),
    DATE_ASC("日期 ↑", "v.release_date ASC, v.id DESC"),
    SCORE_DESC("评分 ↓", "v.score DESC, v.id DESC"),
    SCORE_ASC("评分 ↑", "v.score ASC, v.id DESC")
}

enum class CatalogActorGenderTab(val label: String, val dbValue: String?) {
    FEMALE("女演员", "f"),
    MALE("男演员", "m"),
    UNKNOWN("未知", null)
}

enum class CatalogMatchMode(val label: String) {
    ALL("同时满足"),
    ANY("满足任一")
}

data class CatalogStats(
    val videoCount: Int = 0,
    val categoryCount: Int = 0,
    val actorCount: Int = 0,
    val listCount: Int = 0
)

data class CatalogFacet(
    val name: String,
    val count: Int,
    val gender: String? = null
)

data class CatalogItem(
    val id: Long,
    val javdbId: String,
    val code: String,
    val title: String,
    val coverUrl: String,
    val releaseDate: String,
    val duration: String,
    val score: Double?,
    val scoreCount: Int?,
    val detailUrl: String,
    val hasMagnet: Boolean,
    val hasEd2k: Boolean
)

data class CatalogActorRef(
    val name: String,
    val gender: String?
)

data class CatalogListRef(
    val id: String,
    val name: String
)

data class CatalogDetail(
    val item: CatalogItem,
    val categories: List<String>,
    val actors: List<CatalogActorRef>,
    val lists: List<CatalogListRef>,
    val downloadLinks: List<String>
)

data class CatalogPageResult(
    val items: List<CatalogItem>,
    val totalCount: Int,
    val page: Int,
    val totalPages: Int
)

object CatalogCoverUrlHelper {
    private val codePattern = Regex("""^([A-Za-z]{2,8})-?(\d{2,6})""")

    fun buildCandidates(rawCoverUrl: String, code: String, highRes: Boolean = false): List<String> {
        val urls = LinkedHashSet<String>()
        val cleanCover = rawCoverUrl.trim()
        val width = if (highRes) 960 else 440
        val quality = if (highRes) 84 else 76

        if (cleanCover.startsWith("http://") || cleanCover.startsWith("https://")) {
            val stripped = cleanCover.removePrefix("https://").removePrefix("http://")
            val encoded = runCatching { URLEncoder.encode(stripped, "UTF-8") }.getOrDefault(stripped)
            urls.add("https://wsrv.nl/?url=$encoded&w=$width&q=$quality&output=webp")
            urls.add("https://images.weserv.nl/?url=$encoded&w=$width&q=$quality&output=webp")
            urls.add(cleanCover)
        }

        val match = codePattern.find(code.trim())
        if (match != null) {
            val prefix = match.groupValues[1].lowercase()
            val numInt = match.groupValues[2].toIntOrNull()
            if (numInt != null) {
                val num5 = numInt.toString().padStart(5, '0')
                val num3 = numInt.toString().padStart(3, '0')
                urls.add("https://pics.dmm.co.jp/digital/video/$prefix$num5/$prefix${num5}pl.jpg")
                urls.add("https://pics.dmm.co.jp/mono/movie/adult/$prefix$num3/$prefix${num3}pl.jpg")
            }
        }

        return urls.toList()
    }
}
