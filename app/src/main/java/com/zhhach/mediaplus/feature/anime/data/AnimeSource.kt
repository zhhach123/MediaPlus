package com.zhhach.mediaplus.feature.anime.data

import com.zhhach.mediaplus.feature.anime.model.AnimeDetail
import com.zhhach.mediaplus.feature.anime.model.AnimeItem
import com.zhhach.mediaplus.feature.anime.model.AnimeSection
import com.zhhach.mediaplus.feature.anime.model.AnimeSourceId
import com.zhhach.mediaplus.feature.anime.model.AnimeVideoStream

interface AnimeSource {
    val id: AnimeSourceId
    var baseUrl: String

    suspend fun getHomeData(): List<AnimeSection>
    suspend fun getWeekData(): Map<Int, List<AnimeItem>>
    suspend fun getSearchData(query: String, page: Int = 1): List<AnimeItem>
    suspend fun getAnimeDetail(detailUrl: String): AnimeDetail
    suspend fun getVideoStream(episodeUrl: String): AnimeVideoStream

    fun onExit() {}

    fun resolveUrl(path: String): String {
        val cleanPath = path.trim()
        val cleanBase = baseUrl.trimEnd('/')
        return when {
            cleanPath.startsWith("http://") || cleanPath.startsWith("https://") -> cleanPath
            cleanPath.startsWith("//") -> "https:$cleanPath"
            cleanPath.startsWith("/") -> "$cleanBase$cleanPath"
            cleanPath.isBlank() -> cleanBase
            else -> "$cleanBase/$cleanPath"
        }
    }
}
