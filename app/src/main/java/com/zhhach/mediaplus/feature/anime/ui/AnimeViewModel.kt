package com.zhhach.mediaplus.feature.anime.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zhhach.mediaplus.MediaPlusApp
import com.zhhach.mediaplus.feature.anime.model.AnimeDetail
import com.zhhach.mediaplus.feature.anime.model.AnimeEpisode
import com.zhhach.mediaplus.feature.anime.model.AnimeItem
import com.zhhach.mediaplus.feature.anime.model.AnimeSection
import com.zhhach.mediaplus.feature.anime.model.AnimeSourceId
import com.zhhach.mediaplus.feature.player.VideoPlayRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar

enum class AnimeSubTab(val label: String) {
    HOME("推荐"),
    SCHEDULE("追番表"),
    SEARCH("搜索")
}

data class AnimeUiState(
    val activeTab: AnimeSubTab = AnimeSubTab.HOME,
    val activeSource: AnimeSourceId = AnimeSourceId.GIRIGIRI,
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
        AnimeUiState(activeSource = repository.activeSourceId.value)
    )
    val uiState: StateFlow<AnimeUiState> = _uiState.asStateFlow()

    init {
        loadHome()
    }

    fun selectTab(tab: AnimeSubTab) {
        _uiState.update { it.copy(activeTab = tab) }
        when (tab) {
            AnimeSubTab.HOME -> if (_uiState.value.sections.isEmpty() && !_uiState.value.isHomeLoading) loadHome()
            AnimeSubTab.SCHEDULE -> if (_uiState.value.weekData.isEmpty() && !_uiState.value.isWeekLoading) loadWeekData()
            AnimeSubTab.SEARCH -> Unit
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

    fun openDetail(item: AnimeItem) {
        _uiState.update {
            it.copy(
                selectedAnimeItem = item,
                animeDetail = null,
                isDetailLoading = true,
                detailError = null
            )
        }
        viewModelScope.launch {
            runCatching { repository.getAnimeDetail(item.detailUrl) }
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

    fun playEpisode(
        animeTitle: String,
        episode: AnimeEpisode,
        onReadyToPlay: (VideoPlayRequest) -> Unit
    ) {
        _uiState.update { it.copy(resolvingEpisodeName = episode.name) }
        viewModelScope.launch {
            runCatching { repository.getVideoStream(episode.url) }
                .onSuccess { stream ->
                    _uiState.update { it.copy(resolvingEpisodeName = null) }
                    onReadyToPlay(
                        VideoPlayRequest(
                            title = "$animeTitle · ${episode.name}",
                            url = stream.url,
                            referer = stream.headers["Referer"].orEmpty()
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

    fun consumeToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }
}
