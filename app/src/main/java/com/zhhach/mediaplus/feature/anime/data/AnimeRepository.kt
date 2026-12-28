package com.zhhach.mediaplus.feature.anime.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.zhhach.mediaplus.core.util.WebViewSniffer
import com.zhhach.mediaplus.feature.anime.data.sources.AgedmAnimeSource
import com.zhhach.mediaplus.feature.anime.data.sources.CycanimeAnimeSource
import com.zhhach.mediaplus.feature.anime.data.sources.GirigiriAnimeSource
import com.zhhach.mediaplus.feature.anime.data.sources.JibiAnimeSource
import com.zhhach.mediaplus.feature.anime.data.sources.MutefunAnimeSource
import com.zhhach.mediaplus.feature.anime.data.sources.NtdmAnimeSource
import com.zhhach.mediaplus.feature.anime.data.sources.SilisiliAnimeSource
import com.zhhach.mediaplus.feature.anime.data.sources.XifanAnimeSource
import com.zhhach.mediaplus.feature.anime.model.AnimeDetail
import com.zhhach.mediaplus.feature.anime.model.AnimeEpisode
import com.zhhach.mediaplus.feature.anime.model.AnimeFavorite
import com.zhhach.mediaplus.feature.anime.model.AnimeHistoryItem
import com.zhhach.mediaplus.feature.anime.model.AnimeItem
import com.zhhach.mediaplus.feature.anime.model.AnimeSection
import com.zhhach.mediaplus.feature.anime.model.AnimeSourceId
import com.zhhach.mediaplus.feature.anime.model.AnimeVideoStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

class AnimeRepository(appContext: Context) {

    companion object {
        private const val PREF_NAME = "anime_source_prefs"
        // v2 switches existing installs to SILISILI as the default source
        private const val KEY_ACTIVE_SOURCE = "active_source_v2"
        private const val KEY_DOMAIN_PREFIX = "domain_"
        private const val KEY_FAVORITES = "anime_favorites_json"
        private const val KEY_HISTORY = "anime_history_json"
        private const val MAX_HISTORY_SIZE = 100
    }

    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val sniffer = WebViewSniffer(appContext)

    private val sources: Map<AnimeSourceId, AnimeSource> = mapOf(
        AnimeSourceId.SILISILI to SilisiliAnimeSource(),
        AnimeSourceId.XIFAN to XifanAnimeSource(),
        AnimeSourceId.JIBI to JibiAnimeSource(),
        AnimeSourceId.MUTEFUN to MutefunAnimeSource(sniffer),
        AnimeSourceId.GIRIGIRI to GirigiriAnimeSource(),
        AnimeSourceId.AGEDM to AgedmAnimeSource(sniffer),
        AnimeSourceId.CYCANIME to CycanimeAnimeSource(sniffer),
        AnimeSourceId.NTDM to NtdmAnimeSource()
    ).also { map ->
        map.forEach { (id, source) ->
            source.baseUrl = getCustomDomain(id)
        }
    }

    private val _activeSourceId = MutableStateFlow(loadSavedSourceId())
    val activeSourceId: StateFlow<AnimeSourceId> = _activeSourceId.asStateFlow()

    private val _favorites = MutableStateFlow(loadFavorites())
    val favorites: StateFlow<List<AnimeFavorite>> = _favorites.asStateFlow()

    private val _history = MutableStateFlow(loadHistory())
    val history: StateFlow<List<AnimeHistoryItem>> = _history.asStateFlow()

    val currentSource: AnimeSource
        get() = sources.getValue(_activeSourceId.value)

    private fun loadSavedSourceId(): AnimeSourceId {
        val savedName = prefs.getString(KEY_ACTIVE_SOURCE, AnimeSourceId.SILISILI.name)
        return AnimeSourceId.entries.firstOrNull { it.name == savedName } ?: AnimeSourceId.SILISILI
    }

    private fun loadFavorites(): List<AnimeFavorite> {
        val raw = prefs.getString(KEY_FAVORITES, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<AnimeFavorite>>(raw)
                .sortedByDescending { it.addedAt }
        }.getOrDefault(emptyList())
    }

    private fun saveFavorites(list: List<AnimeFavorite>) {
        _favorites.value = list
        runCatching {
            prefs.edit { putString(KEY_FAVORITES, json.encodeToString(list)) }
        }
    }

    private fun loadHistory(): List<AnimeHistoryItem> {
        val raw = prefs.getString(KEY_HISTORY, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<AnimeHistoryItem>>(raw)
                .sortedByDescending { it.watchedAt }
        }.getOrDefault(emptyList())
    }

    private fun saveHistory(list: List<AnimeHistoryItem>) {
        _history.value = list
        runCatching {
            prefs.edit { putString(KEY_HISTORY, json.encodeToString(list)) }
        }
    }

    fun switchSource(sourceId: AnimeSourceId) {
        if (_activeSourceId.value != sourceId) {
            sources[_activeSourceId.value]?.onExit()
            _activeSourceId.value = sourceId
            prefs.edit { putString(KEY_ACTIVE_SOURCE, sourceId.name) }
        }
    }

    fun getCustomDomain(sourceId: AnimeSourceId): String {
        return prefs.getString("$KEY_DOMAIN_PREFIX${sourceId.name}", sourceId.defaultDomain)
            ?.takeIf { it.isNotBlank() }
            ?: sourceId.defaultDomain
    }

    fun updateCustomDomain(sourceId: AnimeSourceId, newDomain: String) {
        val clean = newDomain.trim().trimEnd('/').ifBlank { sourceId.defaultDomain }
        prefs.edit { putString("$KEY_DOMAIN_PREFIX${sourceId.name}", clean) }
        sources[sourceId]?.baseUrl = clean
    }

    // ==================== 收藏与播放记录 ====================

    fun isFavorite(sourceId: AnimeSourceId, detailUrl: String): Boolean {
        return _favorites.value.any { it.sourceId == sourceId.name && it.detailUrl == detailUrl }
    }

    /**
     * Toggles favorite state and returns `true` if now favorited, `false` if removed.
     */
    fun toggleFavorite(sourceId: AnimeSourceId, item: AnimeItem): Boolean {
        val current = _favorites.value.toMutableList()
        val existingIdx = current.indexOfFirst {
            it.sourceId == sourceId.name && it.detailUrl == item.detailUrl
        }
        return if (existingIdx >= 0) {
            current.removeAt(existingIdx)
            saveFavorites(current)
            false
        } else {
            val fav = AnimeFavorite(
                sourceId = sourceId.name,
                title = item.title,
                imgUrl = item.imgUrl,
                detailUrl = item.detailUrl,
                episodeInfo = item.episodeInfo,
                addedAt = System.currentTimeMillis()
            )
            current.add(0, fav)
            saveFavorites(current)
            true
        }
    }

    fun removeFavorite(sourceId: String, detailUrl: String) {
        val updated = _favorites.value.filterNot {
            it.sourceId == sourceId && it.detailUrl == detailUrl
        }
        saveFavorites(updated)
    }

    fun recordHistory(sourceId: AnimeSourceId, item: AnimeItem, episode: AnimeEpisode) {
        val current = _history.value.filterNot {
            it.sourceId == sourceId.name && it.detailUrl == item.detailUrl
        }.toMutableList()
        current.add(
            0,
            AnimeHistoryItem(
                sourceId = sourceId.name,
                title = item.title,
                imgUrl = item.imgUrl,
                detailUrl = item.detailUrl,
                lastEpisodeName = episode.name,
                lastEpisodeUrl = episode.url,
                watchedAt = System.currentTimeMillis()
            )
        )
        saveHistory(current.take(MAX_HISTORY_SIZE))
    }

    fun removeHistory(sourceId: String, detailUrl: String) {
        val updated = _history.value.filterNot {
            it.sourceId == sourceId && it.detailUrl == detailUrl
        }
        saveHistory(updated)
    }

    fun clearHistory() {
        saveHistory(emptyList())
    }

    // ==================== 番剧抓取 ====================

    suspend fun getHomeData(): List<AnimeSection> = currentSource.getHomeData()

    suspend fun getWeekData(): Map<Int, List<AnimeItem>> = currentSource.getWeekData()

    suspend fun getSearchData(query: String, page: Int = 1): List<AnimeItem> =
        currentSource.getSearchData(query, page)

    suspend fun getAnimeDetail(
        detailUrl: String,
        sourceId: AnimeSourceId = _activeSourceId.value
    ): AnimeDetail = sources.getValue(sourceId).getAnimeDetail(detailUrl)

    suspend fun getVideoStream(
        episodeUrl: String,
        sourceId: AnimeSourceId = _activeSourceId.value
    ): AnimeVideoStream = sources.getValue(sourceId).getVideoStream(episodeUrl)
}
