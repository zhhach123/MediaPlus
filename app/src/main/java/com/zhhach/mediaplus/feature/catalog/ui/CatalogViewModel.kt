package com.zhhach.mediaplus.feature.catalog.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zhhach.mediaplus.MediaPlusApp
import com.zhhach.mediaplus.feature.catalog.model.CatalogDetail
import com.zhhach.mediaplus.feature.catalog.model.CatalogFacet
import com.zhhach.mediaplus.feature.catalog.model.CatalogItem
import com.zhhach.mediaplus.feature.catalog.model.CatalogMatchMode
import com.zhhach.mediaplus.feature.catalog.model.CatalogSortOrder
import com.zhhach.mediaplus.feature.catalog.model.CatalogStats
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CatalogUiState(
    val isInitializing: Boolean = true,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val errorMessage: String? = null,
    val stats: CatalogStats = CatalogStats(),
    val query: String = "",
    val selectedCategories: List<String> = emptyList(),
    val selectedActors: List<String> = emptyList(),
    val matchMode: CatalogMatchMode = CatalogMatchMode.ALL,
    val sortOrder: CatalogSortOrder = CatalogSortOrder.DATE_DESC,
    val onlyWithLinks: Boolean = false,
    val onlyFavorites: Boolean = false,
    val favoriteIds: Set<String> = emptySet(),
    val items: List<CatalogItem> = emptyList(),
    val totalCount: Int = 0,
    val currentPage: Int = 1,
    val totalPages: Int = 1,
    val allCategories: List<CatalogFacet> = emptyList(),
    val allActors: List<CatalogFacet> = emptyList(),
    val isLoadingDetail: Boolean = false,
    val selectedDetail: CatalogDetail? = null
)

class CatalogViewModel : ViewModel() {

    private val repo = MediaPlusApp.getInstance().catalogRepository

    private val _uiState = MutableStateFlow(
        CatalogUiState(favoriteIds = repo.getFavoriteIds())
    )
    val uiState: StateFlow<CatalogUiState> = _uiState.asStateFlow()

    private var initialized = false
    private var queryJob: Job? = null
    private var detailJob: Job? = null

    fun ensureInitialized() {
        if (initialized) return
        initialized = true
        viewModelScope.launch {
            _uiState.update { it.copy(isInitializing = true, errorMessage = null) }
            runCatching {
                val stats = repo.getStats()
                val categories = repo.getCategories()
                val actors = repo.getActors()
                val firstPage = repo.queryItems(
                    query = "",
                    categories = emptyList(),
                    actors = emptyList(),
                    matchMode = _uiState.value.matchMode,
                    sortOrder = _uiState.value.sortOrder,
                    onlyWithLinks = _uiState.value.onlyWithLinks,
                    onlyFavorites = _uiState.value.onlyFavorites,
                    favoriteIds = _uiState.value.favoriteIds,
                    page = 1
                )
                Triple(stats, categories to actors, firstPage)
            }.onSuccess { (stats, facets, pageResult) ->
                _uiState.update {
                    it.copy(
                        isInitializing = false,
                        isLoading = false,
                        stats = stats,
                        allCategories = facets.first,
                        allActors = facets.second,
                        items = pageResult.items,
                        totalCount = pageResult.totalCount,
                        currentPage = pageResult.page,
                        totalPages = pageResult.totalPages
                    )
                }
            }.onFailure { err ->
                initialized = false
                _uiState.update {
                    it.copy(
                        isInitializing = false,
                        isLoading = false,
                        errorMessage = "初始化本地索引库失败：${err.localizedMessage ?: "未知错误"}"
                    )
                }
            }
        }
    }

    fun onQueryChange(newQuery: String) {
        _uiState.update { it.copy(query = newQuery) }
    }

    fun submitSearch() {
        reloadFromFirstPage()
    }

    fun clearSearch() {
        if (_uiState.value.query.isNotEmpty()) {
            _uiState.update { it.copy(query = "") }
            reloadFromFirstPage()
        }
    }

    fun setSortOrder(order: CatalogSortOrder) {
        if (_uiState.value.sortOrder == order) return
        _uiState.update { it.copy(sortOrder = order) }
        reloadFromFirstPage()
    }

    fun setMatchMode(mode: CatalogMatchMode) {
        if (_uiState.value.matchMode == mode) return
        _uiState.update { it.copy(matchMode = mode) }
        if (_uiState.value.selectedCategories.size > 1 || _uiState.value.selectedActors.size > 1) {
            reloadFromFirstPage()
        }
    }

    fun toggleOnlyWithLinks() {
        _uiState.update { it.copy(onlyWithLinks = !it.onlyWithLinks) }
        reloadFromFirstPage()
    }

    fun toggleOnlyFavorites() {
        _uiState.update { it.copy(onlyFavorites = !it.onlyFavorites) }
        reloadFromFirstPage()
    }

    fun toggleCategory(name: String) {
        _uiState.update { state ->
            val updated = if (name in state.selectedCategories) {
                state.selectedCategories - name
            } else {
                state.selectedCategories + name
            }
            state.copy(selectedCategories = updated)
        }
        reloadFromFirstPage()
    }

    fun toggleActor(name: String) {
        _uiState.update { state ->
            val updated = if (name in state.selectedActors) {
                state.selectedActors - name
            } else {
                state.selectedActors + name
            }
            state.copy(selectedActors = updated)
        }
        reloadFromFirstPage()
    }

    fun filterBySingleCategory(name: String) {
        _uiState.update {
            it.copy(
                selectedCategories = listOf(name),
                selectedActors = emptyList(),
                query = "",
                onlyFavorites = false,
                selectedDetail = null
            )
        }
        reloadFromFirstPage()
    }

    fun filterBySingleActor(name: String) {
        _uiState.update {
            it.copy(
                selectedActors = listOf(name),
                selectedCategories = emptyList(),
                query = "",
                onlyFavorites = false,
                selectedDetail = null
            )
        }
        reloadFromFirstPage()
    }

    fun clearAllFilters() {
        _uiState.update {
            it.copy(
                query = "",
                selectedCategories = emptyList(),
                selectedActors = emptyList(),
                onlyWithLinks = false,
                onlyFavorites = false
            )
        }
        reloadFromFirstPage()
    }

    fun toggleFavorite(javdbId: String) {
        val updated = repo.toggleFavorite(javdbId)
        _uiState.update { it.copy(favoriteIds = updated) }
        if (_uiState.value.onlyFavorites) {
            reloadFromFirstPage()
        }
    }

    fun openDetail(javdbId: String) {
        detailJob?.cancel()
        detailJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingDetail = true) }
            runCatching { repo.getDetail(javdbId) }
                .onSuccess { detail ->
                    _uiState.update { it.copy(isLoadingDetail = false, selectedDetail = detail) }
                }
                .onFailure {
                    _uiState.update { it.copy(isLoadingDetail = false) }
                }
        }
    }

    fun closeDetail() {
        detailJob?.cancel()
        _uiState.update { it.copy(isLoadingDetail = false, selectedDetail = null) }
    }

    fun loadNextPage() {
        val cur = _uiState.value
        if (cur.isInitializing || cur.isLoading || cur.isLoadingMore || cur.currentPage >= cur.totalPages) {
            return
        }
        val nextPage = cur.currentPage + 1
        _uiState.update { it.copy(isLoadingMore = true) }
        viewModelScope.launch {
            runCatching {
                repo.queryItems(
                    query = cur.query,
                    categories = cur.selectedCategories,
                    actors = cur.selectedActors,
                    matchMode = cur.matchMode,
                    sortOrder = cur.sortOrder,
                    onlyWithLinks = cur.onlyWithLinks,
                    onlyFavorites = cur.onlyFavorites,
                    favoriteIds = cur.favoriteIds,
                    page = nextPage
                )
            }.onSuccess { result ->
                _uiState.update { state ->
                    val merged = (state.items + result.items).distinctBy { it.javdbId }
                    state.copy(
                        isLoadingMore = false,
                        items = merged,
                        totalCount = result.totalCount,
                        currentPage = result.page,
                        totalPages = result.totalPages
                    )
                }
            }.onFailure {
                _uiState.update { it.copy(isLoadingMore = false) }
            }
        }
    }

    private fun reloadFromFirstPage() {
        queryJob?.cancel()
        val cur = _uiState.value
        queryJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            runCatching {
                repo.queryItems(
                    query = cur.query,
                    categories = cur.selectedCategories,
                    actors = cur.selectedActors,
                    matchMode = cur.matchMode,
                    sortOrder = cur.sortOrder,
                    onlyWithLinks = cur.onlyWithLinks,
                    onlyFavorites = cur.onlyFavorites,
                    favoriteIds = cur.favoriteIds,
                    page = 1
                )
            }.onSuccess { result ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isLoadingMore = false,
                        items = result.items,
                        totalCount = result.totalCount,
                        currentPage = result.page,
                        totalPages = result.totalPages
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "查询失败：${err.localizedMessage ?: "未知错误"}"
                    )
                }
            }
        }
    }
}
