package com.zhhach.mediaplus.feature.movie.model

import kotlinx.serialization.Serializable

enum class OnlineMovieSourceType {
    MACCMS_JSON,
    IKANBOT
}

data class OnlineMovieSource(
    val id: String,
    val name: String,
    val apiUrl: String,
    val isCustom: Boolean = false,
    val type: OnlineMovieSourceType = OnlineMovieSourceType.MACCMS_JSON
)

data class OnlineMovieCategory(
    val id: Int,
    val name: String,
    val parentId: Int = 0
) {
    companion object {
        val LATEST = OnlineMovieCategory(id = 0, name = "最新更新", parentId = 0)
    }
}

data class OnlineMovieEpisode(
    val name: String,
    val url: String,
    val isM3u8: Boolean = true
)

data class OnlineMoviePlayLine(
    val name: String,
    val episodes: List<OnlineMovieEpisode>
)

data class OnlineMovieItem(
    val id: String,
    val sourceId: String,
    val sourceName: String,
    val title: String,
    val coverUrl: String = "",
    val remarks: String = "",
    val typeName: String = "",
    val year: String = "",
    val area: String = "",
    val score: String = "",
    val actor: String = "",
    val director: String = "",
    val description: String = "",
    val updateTime: String = "",
    val playLines: List<OnlineMoviePlayLine> = emptyList()
) {
    val uniqueKey: String get() = "$sourceId:$id"
}

data class OnlineMoviePageResult(
    val items: List<OnlineMovieItem>,
    val page: Int,
    val pageCount: Int,
    val total: Int
)

@Serializable
data class OnlineMovieWatchRecord(
    val uniqueKey: String,
    val sourceId: String,
    val vodId: String,
    val title: String,
    val episodeName: String,
    val lineIndex: Int = 0,
    val episodeIndex: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
)
