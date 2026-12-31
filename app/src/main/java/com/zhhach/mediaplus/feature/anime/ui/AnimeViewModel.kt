package com.zhhach.mediaplus.feature.anime.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zhhach.mediaplus.MediaPlusApp
import com.zhhach.mediaplus.feature.anime.model.AnimeDetail
import com.zhhach.mediaplus.feature.anime.model.AnimeEpisode
import com.zhhach.mediaplus.feature.anime.model.AnimeFavorite
import com.zhhach.mediaplus.feature.anime.model.AnimeHistoryItem
import com.zhhach.mediaplus.feature.anime.model.AnimeItem
import com.zhhach.mediaplus.feature.anime.model.AnimeSection
import com.zhhach.mediaplus.feature.anime.model.AnimeSourceId
import com.zhhach.mediaplus.feature.player.ResolvedVideoSource
import com.zhhach.mediaplus.feature.player.VideoPlayRequest
import com.zhhach.mediaplus.feature.player.VideoSourceOption
import com.zhhach.mediaplus.feature.player.matchEpisodeIndex
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar

enum class AnimeSubTab(val label: String) {
    HOME("推荐"),
    SCHEDULE("追番表"),
    SEARCH("搜索"),
    FAVORITES("收藏"),
    HISTORY("记录")
}

data class AnimeUiState(
    val activeTab: AnimeSubTab = AnimeSubTab.HOME,
    val activeSource: AnimeSourceId = AnimeSourceId.SILISILI,
    val sections: List<AnimeSection> = emptyList(),
    val isHomeLoading: Boolean = false,
    val homeError: String? = null,
    val weekData: Map<Int, List<AnimeItem>> = emptyMap(),
    val selectedDayIndex: Int = defaultTodayIndex(),
    val isWeekLoading: Boolean = false,
    val weekError: String? = null,
    val searchQuery: String = "",
    val searchResults: List<AnimeItem> = emptyList(),
    val isSearchLoading: Boolean = false,
    val searchError: String? = null,
    val selectedAnimeItem: AnimeItem? = null,
    val selectedAnimeSource: AnimeSourceId = AnimeSourceId.SILISILI,
    val animeDetail: AnimeDetail? = null,
    val isDetailLoading: Boolean = false,
    val detailError: String? = null,
    val resolvingEpisodeName: String? = null,
    val toastMessage: String? = null
) {
    companion object {
        private fun defaultTodayIndex(): Int {
            val day = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
            return when (day) {
                Calendar.MONDAY -> 0
                Calendar.TUESDAY -> 1
                Calendar.WEDNESDAY -> 2
                Calendar.THURSDAY -> 3
                Calendar.FRIDAY -> 4
                Calendar.SATURDAY -> 5
                else -> 6
            }
        }
    }
}

class AnimeViewModel : ViewModel() {

    private val repository = MediaPlusApp.getInstance().animeRepository

    private val _uiState = MutableStateFlow(
        AnimeUiState(
            activeSource = repository.activeSourceId.value,
            selectedAnimeSource = repository.activeSourceId.value
        )
    )
    val uiState: StateFlow<AnimeUiState> = _uiState.asStateFlow()

    val favorites: StateFlow<List<AnimeFavorite>> = repository.favorites
    val history: StateFlow<List<AnimeHistoryItem>> = repository.history

    init {
        loadHome()
    }

    fun selectTab(tab: AnimeSubTab) {
        _uiState.update { it.copy(activeTab = tab) }
        when (tab) {
            AnimeSubTab.HOME -> if (_uiState.value.sections.isEmpty() && !_uiState.value.isHomeLoading) loadHome()
            AnimeSubTab.SCHEDULE -> if (_uiState.value.weekData.isEmpty() && !_uiState.value.isWeekLoading) loadWeekData()
            AnimeSubTab.SEARCH, AnimeSubTab.FAVORITES, AnimeSubTab.HISTORY -> Unit
        }
    }

    fun switchSource(sourceId: AnimeSourceId) {
        repository.switchSource(sourceId)
        _uiState.update {
            it.copy(
                activeSource = sourceId,
                sections = emptyList(),
                homeError = null,
                weekData = emptyMap(),
                weekError = null,
                searchResults = emptyList(),
                searchError = null
            )
        }
        when (_uiState.value.activeTab) {
            AnimeSubTab.HOME -> loadHome()
            AnimeSubTab.SCHEDULE -> loadWeekData()
            AnimeSubTab.SEARCH -> if (_uiState.value.searchQuery.isNotBlank()) search()
            AnimeSubTab.FAVORITES, AnimeSubTab.HISTORY -> Unit
        }
    }

    fun getDomainFor(sourceId: AnimeSourceId): String = repository.getCustomDomain(sourceId)

    fun updateDomain(sourceId: AnimeSourceId, newDomain: String) {
        repository.updateCustomDomain(sourceId, newDomain)
        _uiState.update { it.copy(toastMessage = "已更新 ${sourceId.displayName} 域名") }
        if (sourceId == _uiState.value.activeSource) {
            loadHome()
        }
    }

    fun loadHome() {
        _uiState.update { it.copy(isHomeLoading = true, homeError = null) }
        viewModelScope.launch {
            runCatching { repository.getHomeData() }
                .onSuccess { list ->
                    _uiState.update {
                        it.copy(
                            isHomeLoading = false,
                            sections = list,
                            homeError = if (list.isEmpty()) "当前源暂未返回数据，可尝试切换其他动漫源" else null
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isHomeLoading = false,
                            homeError = "加载失败 (${_uiState.value.activeSource.displayName}): ${err.localizedMessage ?: "网络异常"}"
                        )
                    }
                }
        }
    }

    fun loadWeekData() {
        _uiState.update { it.copy(isWeekLoading = true, weekError = null) }
        viewModelScope.launch {
            runCatching { repository.getWeekData() }
                .onSuccess { map ->
                    _uiState.update {
                        it.copy(
                            isWeekLoading = false,
                            weekData = map,
                            weekError = if (map.isEmpty()) "当前源未获取到追番表，可切换其他动漫源" else null
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isWeekLoading = false,
                            weekError = "获取追番表失败: ${err.localizedMessage ?: "网络异常"}"
                        )
                    }
                }
        }
    }

    fun selectDay(index: Int) {
        _uiState.update { it.copy(selectedDayIndex = index.coerceIn(0, 6)) }
    }

    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun search(customQuery: String? = null) {
        val q = (customQuery ?: _uiState.value.searchQuery).trim()
        if (q.isEmpty()) return
        _uiState.update {
            it.copy(
                activeTab = AnimeSubTab.SEARCH,
                searchQuery = q,
                isSearchLoading = true,
                searchError = null
            )
        }
        viewModelScope.launch {
            runCatching { repository.getSearchData(q, page = 1) }
                .onSuccess { results ->
                    _uiState.update {
                        it.copy(
                            isSearchLoading = false,
                            searchResults = results,
                            searchError = if (results.isEmpty()) "未找到与「$q」相关的动漫，可切换其他源重试" else null
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isSearchLoading = false,
                            searchError = err.localizedMessage ?: "搜索失败"
                        )
                    }
                }
        }
    }

    fun openDetail(item: AnimeItem, sourceId: AnimeSourceId = _uiState.value.activeSource) {
        _uiState.update {
            it.copy(
                selectedAnimeItem = item,
                selectedAnimeSource = sourceId,
                animeDetail = null,
                isDetailLoading = true,
                detailError = null
            )
        }
        viewModelScope.launch {
            runCatching { repository.getAnimeDetail(item.detailUrl, sourceId) }
                .onSuccess { detail ->
                    _uiState.update {
                        it.copy(isDetailLoading = false, animeDetail = detail)
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isDetailLoading = false,
                            detailError = "获取详情失败: ${err.localizedMessage ?: "请重试"}"
                        )
                    }
                }
        }
    }

    fun closeDetail() {
        _uiState.update {
            it.copy(
                selectedAnimeItem = null,
                animeDetail = null,
                isDetailLoading = false,
                detailError = null,
                resolvingEpisodeName = null
            )
        }
    }

    // ==================== 收藏与播放记录 ====================

    fun toggleFavorite(item: AnimeItem, detail: AnimeDetail? = null) {
        val sourceId = _uiState.value.selectedAnimeSource
        val enrichedItem = item.copy(
            title = detail?.title?.ifBlank { item.title } ?: item.title,
            imgUrl = detail?.imgUrl?.ifBlank { item.imgUrl } ?: item.imgUrl
        )
        val added = repository.toggleFavorite(sourceId, enrichedItem)
        _uiState.update {
            it.copy(toastMessage = if (added) "已加入收藏" else "已取消收藏")
        }
    }

    fun removeFavorite(fav: AnimeFavorite) {
        repository.removeFavorite(fav.sourceId, fav.detailUrl)
        _uiState.update { it.copy(toastMessage = "已取消收藏：${fav.title}") }
    }

    fun removeHistory(entry: AnimeHistoryItem) {
        repository.removeHistory(entry.sourceId, entry.detailUrl)
    }

    fun clearHistory() {
        repository.clearHistory()
        _uiState.update { it.copy(toastMessage = "已清空播放记录") }
    }

    fun playEpisode(
        animeItem: AnimeItem,
        animeTitle: String,
        episode: AnimeEpisode,
        sourceId: AnimeSourceId = _uiState.value.selectedAnimeSource,
        detail: AnimeDetail? = _uiState.value.animeDetail?.takeIf {
            _uiState.value.selectedAnimeItem?.detailUrl == animeItem.detailUrl
        },
        onReadyToPlay: (VideoPlayRequest) -> Unit
    ) {
        _uiState.update { it.copy(resolvingEpisodeName = episode.name) }
        viewModelScope.launch {
            runCatching { repository.getVideoStream(episode.url, sourceId) }
                .onSuccess { stream ->
                    repository.recordHistory(
                        sourceId = sourceId,
                        item = animeItem.copy(title = animeTitle),
                        episode = episode
                    )
                    val initialReferer = stream.headers["Referer"].orEmpty()
                    val (sourceOptions, initialSourceIndex) = buildAnimeSourceOptions(
                        animeItem = animeItem,
                        animeTitle = animeTitle,
                        episode = episode,
                        sourceId = sourceId,
                        detail = detail,
                        initialStreamUrl = stream.url,
                        initialReferer = initialReferer
                    )
                    _uiState.update { it.copy(resolvingEpisodeName = null) }
                    onReadyToPlay(
                        VideoPlayRequest(
                            title = "$animeTitle · ${episode.name}",
                            url = stream.url,
                            referer = initialReferer,
                            sources = sourceOptions,
                            initialSourceIndex = initialSourceIndex
                        )
                    )
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            resolvingEpisodeName = null,
                            toastMessage = "解析播放地址失败: ${err.localizedMessage ?: "请尝试切换线路或动漫源"}"
                        )
                    }
                }
        }
    }

    private fun buildAnimeSourceOptions(
        animeItem: AnimeItem,
        animeTitle: String,
        episode: AnimeEpisode,
        sourceId: AnimeSourceId,
        detail: AnimeDetail?,
        initialStreamUrl: String,
        initialReferer: String
    ): Pair<List<VideoSourceOption>, Int> {
        val channels = detail?.channels?.entries?.sortedBy { it.key }.orEmpty()
        if (channels.size <= 1) return emptyList<VideoSourceOption>() to 0

        val currentChannelEntry = channels.firstOrNull { (_, eps) ->
            eps.any { it.url == episode.url }
        } ?: channels.firstOrNull { (_, eps) ->
            eps.any { it.name == episode.name }
        }
        val currentChannelKey = currentChannelEntry?.key
        val currentChannelEps = currentChannelEntry?.value.orEmpty()
        val currentEpIdx = currentChannelEps.indexOfFirst { it.url == episode.url }
            .takeIf { it >= 0 }
            ?: currentChannelEps.indexOfFirst { it.name == episode.name }.coerceAtLeast(0)
        val currentCount = currentChannelEps.size.coerceAtLeast(1)

        val options = mutableListOf<VideoSourceOption>()
        var initialIdx = 0

        channels.forEach { (channelKey, eps) ->
            if (channelKey == currentChannelKey) {
                initialIdx = options.size
                options += VideoSourceOption(
                    id = "${sourceId.name}:$channelKey:${episode.url}",
                    label = "播放线路 ${channelKey + 1}",
                    subtitle = episode.name,
                    url = initialStreamUrl,
                    referer = initialReferer
                )
            } else {
                val matchedIdx = matchEpisodeIndex(
                    targetName = episode.name,
                    targetIndex = currentEpIdx,
                    targetCount = currentCount,
                    candidateNames = eps.map { it.name }
                )
                val matchedEp = matchedIdx?.let { eps.getOrNull(it) }
                if (matchedEp != null) {
                    options += VideoSourceOption(
                        id = "${sourceId.name}:$channelKey:${matchedEp.url}",
                        label = "播放线路 ${channelKey + 1}",
                        subtitle = matchedEp.name,
                        resolver = {
                            val resolved = repository.getVideoStream(matchedEp.url, sourceId)
                            repository.recordHistory(
                                sourceId = sourceId,
                                item = animeItem.copy(title = animeTitle),
                                episode = matchedEp
                            )
                            ResolvedVideoSource(
                                url = resolved.url,
                                referer = resolved.headers["Referer"].orEmpty(),
                                title = "$animeTitle · ${matchedEp.name}"
                            )
                        }
                    )
                }
            }
        }
        return if (options.size > 1) options to initialIdx else emptyList<VideoSourceOption>() to 0
    }

    fun resumeHistory(
        entry: AnimeHistoryItem,
        onReadyToPlay: (VideoPlayRequest) -> Unit
    ) {
        val sourceId = entry.resolveSource()
        playEpisode(
            animeItem = entry.toAnimeItem(),
            animeTitle = entry.title,
            episode = AnimeEpisode(name = entry.lastEpisodeName, url = entry.lastEpisodeUrl),
            sourceId = sourceId,
            onReadyToPlay = onReadyToPlay
        )
    }

    fun consumeToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }
}
