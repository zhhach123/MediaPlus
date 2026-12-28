package com.zhhach.mediaplus.feature.anime.model

import kotlinx.serialization.Serializable

enum class AnimeSourceId(
    val displayName: String,
    val defaultDomain: String
) {
    SILISILI("嘶哩嘶哩", "https://www.silisili.link"),
    XIFAN("稀饭动漫", "https://supa.xifanacg.com"),
    JIBI("叽哔动漫", "https://www.jibi.cc"),
    MUTEFUN("MuteFun动漫", "https://www.mutefun.tv"),
    GIRIGIRI("Girigiri爱动漫", "https://ani.girigirilove.com"),
    AGEDM("AGE动漫", "https://www.agedm.io"),
    CYCANIME("次元城", "https://www.cycani.org"),
    NTDM("NT动漫", "https://www.ntdm8.com");
}

data class AnimeItem(
    val title: String,
    val imgUrl: String,
    val detailUrl: String,
    val episodeInfo: String = ""
)

data class AnimeSection(
    val title: String,
    val moreUrl: String = "",
    val animes: List<AnimeItem>
)

data class AnimeEpisode(
    val name: String,
    val url: String
)

data class AnimeDetail(
    val title: String,
    val imgUrl: String,
    val description: String,
    val tags: List<String>,
    val channels: Map<Int, List<AnimeEpisode>>,
    val relatedAnimes: List<AnimeItem>
)

data class AnimeVideoStream(
    val url: String,
    val headers: Map<String, String> = emptyMap()
)

@Serializable
data class AnimeFavorite(
    val sourceId: String,
    val title: String,
    val imgUrl: String,
    val detailUrl: String,
    val episodeInfo: String = "",
    val addedAt: Long = System.currentTimeMillis()
) {
    fun resolveSource(): AnimeSourceId =
        AnimeSourceId.entries.firstOrNull { it.name == sourceId } ?: AnimeSourceId.SILISILI

    fun toAnimeItem(): AnimeItem = AnimeItem(
        title = title,
        imgUrl = imgUrl,
        detailUrl = detailUrl,
        episodeInfo = episodeInfo
    )
}

@Serializable
data class AnimeHistoryItem(
    val sourceId: String,
    val title: String,
    val imgUrl: String,
    val detailUrl: String,
    val lastEpisodeName: String,
    val lastEpisodeUrl: String,
    val watchedAt: Long = System.currentTimeMillis()
) {
    fun resolveSource(): AnimeSourceId =
        AnimeSourceId.entries.firstOrNull { it.name == sourceId } ?: AnimeSourceId.SILISILI

    fun toAnimeItem(): AnimeItem = AnimeItem(
        title = title,
        imgUrl = imgUrl,
        detailUrl = detailUrl,
        episodeInfo = "看到 $lastEpisodeName"
    )
}
