package com.zhhach.mediaplus.feature.anime.data

import android.content.Context
import android.content.SharedPreferences
import com.zhhach.mediaplus.core.util.WebViewSniffer
import com.zhhach.mediaplus.feature.anime.data.sources.AgedmAnimeSource
import com.zhhach.mediaplus.feature.anime.data.sources.CycanimeAnimeSource
import com.zhhach.mediaplus.feature.anime.data.sources.GirigiriAnimeSource
import com.zhhach.mediaplus.feature.anime.data.sources.NtdmAnimeSource
import com.zhhach.mediaplus.feature.anime.data.sources.SilisiliAnimeSource
import com.zhhach.mediaplus.feature.anime.model.AnimeDetail
import com.zhhach.mediaplus.feature.anime.model.AnimeItem
import com.zhhach.mediaplus.feature.anime.model.AnimeSection
import com.zhhach.mediaplus.feature.anime.model.AnimeSourceId
import com.zhhach.mediaplus.feature.anime.model.AnimeVideoStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AnimeRepository(appContext: Context) {

    companion object {
        private const val PREF_NAME = "anime_source_prefs"
        private const val KEY_ACTIVE_SOURCE = "active_source"
        private const val KEY_DOMAIN_PREFIX = "domain_"
    }

    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    private val sniffer = WebViewSniffer(appContext)

    private val sources: Map<AnimeSourceId, AnimeSource> = mapOf(
        AnimeSourceId.GIRIGIRI to GirigiriAnimeSource(),
        AnimeSourceId.AGEDM to AgedmAnimeSource(sniffer),
        AnimeSourceId.SILISILI to SilisiliAnimeSource(),
        AnimeSourceId.CYCANIME to CycanimeAnimeSource(sniffer),
        AnimeSourceId.NTDM to NtdmAnimeSource()
    ).also { map ->
        map.forEach { (id, source) ->
            source.baseUrl = getCustomDomain(id)
        }
    }

    private val _activeSourceId = MutableStateFlow(loadSavedSourceId())
    val activeSourceId: StateFlow<AnimeSourceId> = _activeSourceId.asStateFlow()

    val currentSource: AnimeSource
        get() = sources.getValue(_activeSourceId.value)

    private fun loadSavedSourceId(): AnimeSourceId {
        val savedName = prefs.getString(KEY_ACTIVE_SOURCE, AnimeSourceId.GIRIGIRI.name)
        return AnimeSourceId.entries.firstOrNull { it.name == savedName } ?: AnimeSourceId.GIRIGIRI
    }

    fun switchSource(sourceId: AnimeSourceId) {
        if (_activeSourceId.value != sourceId) {
            sources[_activeSourceId.value]?.onExit()
            _activeSourceId.value = sourceId
            prefs.edit().putString(KEY_ACTIVE_SOURCE, sourceId.name).apply()
        }
    }

    fun getCustomDomain(sourceId: AnimeSourceId): String {
        return prefs.getString("$KEY_DOMAIN_PREFIX${sourceId.name}", sourceId.defaultDomain)
            ?.takeIf { it.isNotBlank() }
            ?: sourceId.defaultDomain
    }

    fun updateCustomDomain(sourceId: AnimeSourceId, newDomain: String) {
        val clean = newDomain.trim().trimEnd('/').ifBlank { sourceId.defaultDomain }
        prefs.edit().putString("$KEY_DOMAIN_PREFIX${sourceId.name}", clean).apply()
        sources[sourceId]?.baseUrl = clean
    }

    suspend fun getHomeData(): List<AnimeSection> = currentSource.getHomeData()

    suspend fun getWeekData(): Map<Int, List<AnimeItem>> = currentSource.getWeekData()

    suspend fun getSearchData(query: String, page: Int = 1): List<AnimeItem> =
        currentSource.getSearchData(query, page)

    suspend fun getAnimeDetail(detailUrl: String): AnimeDetail =
        currentSource.getAnimeDetail(detailUrl)

    suspend fun getVideoStream(episodeUrl: String): AnimeVideoStream =
        currentSource.getVideoStream(episodeUrl)
}
