package com.zhhach.mediaplus.feature.movie.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zhhach.mediaplus.MediaPlusApp
import com.zhhach.mediaplus.core.cloud.P115AccountState
import com.zhhach.mediaplus.core.cloud.P115CloudManager
import com.zhhach.mediaplus.core.download.VideoCacheTask
import com.zhhach.mediaplus.feature.movie.data.DoubanWatchItem
import com.zhhach.mediaplus.feature.movie.data.DoubanWatchStatus
import com.zhhach.mediaplus.feature.movie.data.DoubanWatchlistCache
import com.zhhach.mediaplus.feature.movie.model.LibvioCategory
import com.zhhach.mediaplus.feature.movie.model.LibvioDetail
import com.zhhach.mediaplus.feature.movie.model.LibvioItem
import com.zhhach.mediaplus.feature.movie.model.LibvioResolvedCloudLink
import com.zhhach.mediaplus.feature.movie.model.LibvioResourceEntry
import com.zhhach.mediaplus.feature.movie.model.MagnetItem
import com.zhhach.mediaplus.feature.movie.model.MagnetSortMode
import com.zhhach.mediaplus.feature.movie.model.MagnetSourceId
import com.zhhach.mediaplus.feature.movie.model.OnlineMovieCategory
import com.zhhach.mediaplus.feature.movie.model.OnlineMovieFavorite
import com.zhhach.mediaplus.feature.movie.model.OnlineMovieItem
import com.zhhach.mediaplus.feature.movie.model.OnlineMovieSource
import com.zhhach.mediaplus.feature.movie.model.OnlineMovieWatchRecord
import com.zhhach.mediaplus.feature.movie.model.TorrentTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class MovieSubTab(val label: String) {
    ONLINE("在线影视"),
    LIBVIO("LIBVIO"),
    SEARCH("磁力搜索"),
    TASKS("下载/缓存")
}

enum class OnlineMovieSection(val label: String) {
    BROWSE("片库"),
    FAVORITES("收藏"),
    HISTORY("播放记录")
}

data class MovieUiState(
    val activeTab: MovieSubTab = MovieSubTab.ONLINE,
    // Online M3U8 streaming state
    val onlineSection: OnlineMovieSection = OnlineMovieSection.BROWSE,
    val onlineSources: List<OnlineMovieSource> = emptyList(),
    val activeOnlineSource: OnlineMovieSource? = null,
    val onlineCategories: List<OnlineMovieCategory> = listOf(OnlineMovieCategory.LATEST),
    val selectedOnlineCategory: OnlineMovieCategory = OnlineMovieCategory.LATEST,
    val onlineQuery: String = "",
    val isOnlineSearchMode: Boolean = false,
    val onlineSearchAllSources: Boolean = true,
    val onlinePage: Int = 1,
    val onlinePageCount: Int = 1,
    val onlineItems: List<OnlineMovieItem> = emptyList(),
    val isOnlineLoading: Boolean = false,
    val isOnlineLoadingMore: Boolean = false,
    val onlineError: String? = null,
    val selectedOnlineItem: OnlineMovieItem? = null,
    val isOnlineDetailLoading: Boolean = false,
    val onlineDetailError: String? = null,
    val onlineWatchRecord: OnlineMovieWatchRecord? = null,
    val onlineWatchHistory: List<OnlineMovieWatchRecord> = emptyList(),
    val onlineFavorites: List<OnlineMovieFavorite> = emptyList(),
    // Magnet search state
    val query: String = "",
    val selectedSource: MagnetSourceId = MagnetSourceId.ALL,
    val magnetSortMode: MagnetSortMode = MagnetSortMode.SMART,
    val allowAdultSources: Boolean = true,
    val results: List<MagnetItem> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val bufferingHash: String? = null,
    // 115 Cloud offline state
    val submitting115Hash: String? = null,
    val require115LoginPrompt: Boolean = false,
    // Douban watchlist state
    val doubanCache: DoubanWatchlistCache = DoubanWatchlistCache(),
    val isDoubanLoading: Boolean = false,
    val doubanProgressText: String = "",
    val doubanError: String? = null,
    // LIBVIO cloud drive state
    val libvioBaseUrl: String = "",
    val libvioCategory: LibvioCategory = LibvioCategory.HOME,
    val libvioQuery: String = "",
    val isLibvioSearchMode: Boolean = false,
    val libvioPage: Int = 1,
    val libvioItems: List<LibvioItem> = emptyList(),
    val isLibvioLoading: Boolean = false,
    val isLibvioLoadingMore: Boolean = false,
    val libvioError: String? = null,
    val selectedLibvioItem: LibvioItem? = null,
    val libvioDetail: LibvioDetail? = null,
    val isLibvioDetailLoading: Boolean = false,
    val libvioDetailError: String? = null,
    val resolvingLibvioEntryName: String? = null,
    val lastResolvedCloudLink: LibvioResolvedCloudLink? = null,
    // Shared toast
    val toastMessage: String? = null
)

class MovieViewModel : ViewModel() {

    private val app = MediaPlusApp.getInstance()
    private val onlineMovieRepo = app.onlineMovieRepository
    private val searchRepo = app.magnetSearchRepository
    private val doubanRepo = app.doubanWatchlistRepository
    private val p115Manager = app.p115CloudManager
    private val libvioRepo = app.libvioRepository
    private val torrentEngine = app.torrentEngine
    private val videoCacheManager = app.videoCacheDownloadManager

    private var onlineLoadJob: Job? = null
    private var pending115Item: MagnetItem? = null

    private val _uiState = MutableStateFlow(
        MovieUiState(
            onlineSources = onlineMovieRepo.getSources(),
            activeOnlineSource = onlineMovieRepo.getSelectedSource(),
            onlineWatchHistory = onlineMovieRepo.watchHistory.value,
            onlineFavorites = onlineMovieRepo.favorites.value,
            libvioBaseUrl = libvioRepo.getBaseUrl(),
            allowAdultSources = searchRepo.isAllowAdultSources(),
            doubanCache = doubanRepo.loadCache()
        )
    )
    val uiState: StateFlow<MovieUiState> = _uiState.asStateFlow()

    val torrentTasks: StateFlow<List<TorrentTask>> = torrentEngine.tasks
    val videoCacheTasks: StateFlow<List<VideoCacheTask>> = videoCacheManager.tasks
    val p115AccountState: StateFlow<P115AccountState> = p115Manager.accountState

    fun getP115Manager(): P115CloudManager = p115Manager

    fun getVideoCacheDisplayPath(): String = videoCacheManager.getDisplayPath()

    fun cacheOnlineEpisode(title: String, url: String, referer: String = "") {
        val existing = videoCacheManager.findTaskBySourceUrl(url)
        if (existing != null) {
            _uiState.update { it.copy(toastMessage = "「$title」已在缓存队列中（${existing.status.label}）") }
            return
        }
        videoCacheManager.enqueueDownload(title = title, url = url, referer = referer)
        _uiState.update {
            it.copy(toastMessage = "已加入离线缓存：$title → ${videoCacheManager.getDisplayPath()}")
        }
    }

    fun retryVideoCache(taskId: String) {
        videoCacheManager.retryTask(taskId)
    }

    fun cancelVideoCache(taskId: String) {
        videoCacheManager.cancelTask(taskId)
    }

    fun deleteVideoCache(taskId: String) {
        viewModelScope.launch {
            videoCacheManager.deleteTask(taskId, deleteFile = true)
            _uiState.update { it.copy(toastMessage = "已删除离线缓存视频") }
        }
    }

    init {
        viewModelScope.launch {
            onlineMovieRepo.watchHistory.collect { history ->
                _uiState.update { it.copy(onlineWatchHistory = history) }
            }
        }
        viewModelScope.launch {
            onlineMovieRepo.favorites.collect { favs ->
                _uiState.update { it.copy(onlineFavorites = favs) }
            }
        }
        loadOnlineSourceData()
    }

    fun selectOnlineSection(section: OnlineMovieSection) {
        _uiState.update { it.copy(onlineSection = section) }
    }

    fun toggleOnlineFavorite(item: OnlineMovieItem) {
        val added = onlineMovieRepo.toggleFavorite(item)
        _uiState.update {
            it.copy(toastMessage = if (added) "已收藏「${item.title}」" else "已取消收藏「${item.title}」")
        }
    }

    fun removeOnlineFavorite(uniqueKey: String) {
        onlineMovieRepo.removeFavorite(uniqueKey)
        _uiState.update { it.copy(toastMessage = "已移出收藏") }
    }

    fun removeOnlineWatchRecord(uniqueKey: String) {
        onlineMovieRepo.removeWatchRecord(uniqueKey)
    }

    fun clearOnlineWatchHistory() {
        onlineMovieRepo.clearWatchHistory()
        _uiState.update { it.copy(toastMessage = "已清空播放记录") }
    }

    fun openOnlineWatchRecord(record: OnlineMovieWatchRecord) {
        openOnlineMovieDetail(record.toOnlineMovieItem())
    }

    fun openOnlineFavorite(fav: OnlineMovieFavorite) {
        openOnlineMovieDetail(fav.toOnlineMovieItem())
    }

    fun selectTab(tab: MovieSubTab) {
        _uiState.update { it.copy(activeTab = tab) }
        when (tab) {
            MovieSubTab.ONLINE -> {
                if (_uiState.value.onlineItems.isEmpty() && !_uiState.value.isOnlineLoading) {
                    loadOnlineSourceData()
                }
            }
            MovieSubTab.LIBVIO -> {
                if (_uiState.value.libvioItems.isEmpty() && !_uiState.value.isLibvioLoading) {
                    loadLibvioCategory(_uiState.value.libvioCategory)
                }
            }
            else -> Unit
        }
    }

    // ==================== 在线影视 (M3U8 直连) ====================

    fun onOnlineQueryChange(q: String) {
        _uiState.update { it.copy(onlineQuery = q) }
    }

    fun toggleOnlineSearchAllSources() {
        val next = !_uiState.value.onlineSearchAllSources
        _uiState.update {
            it.copy(
                onlineSearchAllSources = next,
                toastMessage = if (next) "已开启全源聚合搜索" else "已切换为仅搜索当前源"
            )
        }
        if (_uiState.value.isOnlineSearchMode && _uiState.value.onlineQuery.isNotBlank()) {
            searchOnlineMovies()
        }
    }

    fun selectOnlineSource(source: OnlineMovieSource) {
        onlineMovieRepo.setSelectedSourceId(source.id)
        _uiState.update {
            it.copy(
                activeOnlineSource = source,
                selectedOnlineCategory = OnlineMovieCategory.LATEST,
                onlineCategories = listOf(OnlineMovieCategory.LATEST),
                isOnlineSearchMode = false,
                onlineQuery = "",
                onlinePage = 1,
                onlinePageCount = 1,
                onlineItems = emptyList(),
                onlineError = null
            )
        }
        loadOnlineSourceData(forceRefreshCategories = false)
    }

    fun selectOnlineCategory(category: OnlineMovieCategory) {
        _uiState.update {
            it.copy(
                selectedOnlineCategory = category,
                isOnlineSearchMode = false,
                onlineQuery = "",
                onlinePage = 1,
                onlinePageCount = 1
            )
        }
        loadOnlineList(category = category, page = 1, append = false)
    }

    fun loadOnlineSourceData(forceRefreshCategories: Boolean = false) {
        val source = _uiState.value.activeOnlineSource ?: onlineMovieRepo.getSelectedSource()
        onlineLoadJob?.cancel()
        _uiState.update {
            it.copy(
                activeOnlineSource = source,
                isOnlineLoading = true,
                onlineError = null
            )
        }
        onlineLoadJob = viewModelScope.launch {
            val allowAdult = _uiState.value.allowAdultSources
            val categoriesResult = runCatching {
                onlineMovieRepo.fetchCategories(
                    source = source,
                    forceRefresh = forceRefreshCategories,
                    allowAdult = allowAdult
                )
            }.getOrDefault(listOf(OnlineMovieCategory.LATEST))

            _uiState.update { it.copy(onlineCategories = categoriesResult) }

            runCatching {
                onlineMovieRepo.fetchList(
                    source = source,
                    categoryId = _uiState.value.selectedOnlineCategory.id,
                    page = 1,
                    allowAdult = allowAdult
                )
            }.onSuccess { result ->
                _uiState.update {
                    it.copy(
                        isOnlineLoading = false,
                        onlinePage = result.page,
                        onlinePageCount = result.pageCount,
                        onlineItems = result.items,
                        onlineError = if (result.items.isEmpty()) {
                            "「${source.name}」暂无可播资源，请尝试切换其他影视源"
                        } else null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isOnlineLoading = false,
                        onlineError = "加载「${source.name}」失败: ${err.localizedMessage ?: "网络超时，请切换影视源重试"}"
                    )
                }
            }
        }
    }

    fun loadOnlineList(
        category: OnlineMovieCategory = _uiState.value.selectedOnlineCategory,
        page: Int = 1,
        append: Boolean = false
    ) {
        val source = _uiState.value.activeOnlineSource ?: onlineMovieRepo.getSelectedSource()
        if (!append) {
            onlineLoadJob?.cancel()
        }
        _uiState.update {
            if (append) {
                it.copy(isOnlineLoadingMore = true, onlineError = null)
            } else {
                it.copy(
                    selectedOnlineCategory = category,
                    isOnlineSearchMode = false,
                    isOnlineLoading = true,
                    onlineError = null,
                    onlinePage = page
                )
            }
        }
        onlineLoadJob = viewModelScope.launch {
            runCatching {
                onlineMovieRepo.fetchList(
                    source = source,
                    categoryId = category.id,
                    page = page,
                    allowAdult = _uiState.value.allowAdultSources
                )
            }.onSuccess { result ->
                _uiState.update { cur ->
                    val merged = if (append) {
                        (cur.onlineItems + result.items).distinctBy { it.uniqueKey }
                    } else {
                        result.items
                    }
                    cur.copy(
                        isOnlineLoading = false,
                        isOnlineLoadingMore = false,
                        onlinePage = result.page,
                        onlinePageCount = result.pageCount,
                        onlineItems = merged,
                        onlineError = if (merged.isEmpty()) {
                            "该分类暂无可播资源，可切换其他分类或影视源"
                        } else null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isOnlineLoading = false,
                        isOnlineLoadingMore = false,
                        onlineError = "加载失败: ${err.localizedMessage ?: "网络超时，请重试或切换源"}"
                    )
                }
            }
        }
    }

    fun loadMoreOnlineMovies() {
        val cur = _uiState.value
        if (cur.isOnlineLoading || cur.isOnlineLoadingMore) return
        if (cur.isOnlineSearchMode && cur.onlineSearchAllSources) return
        if (cur.onlinePage >= cur.onlinePageCount) return
        val nextPage = cur.onlinePage + 1
        if (cur.isOnlineSearchMode) {
            val source = cur.activeOnlineSource ?: onlineMovieRepo.getSelectedSource()
            _uiState.update { it.copy(isOnlineLoadingMore = true) }
            viewModelScope.launch {
                runCatching {
                    onlineMovieRepo.searchSource(
                        source = source,
                        keyword = cur.onlineQuery,
                        page = nextPage,
                        allowAdult = _uiState.value.allowAdultSources
                    )
                }.onSuccess { result ->
                    _uiState.update { state ->
                        state.copy(
                            isOnlineLoadingMore = false,
                            onlinePage = result.page,
                            onlinePageCount = result.pageCount,
                            onlineItems = (state.onlineItems + result.items).distinctBy { it.uniqueKey }
                        )
                    }
                }.onFailure {
                    _uiState.update { it.copy(isOnlineLoadingMore = false) }
                }
            }
        } else {
            loadOnlineList(category = cur.selectedOnlineCategory, page = nextPage, append = true)
        }
    }

    fun searchOnlineMovies(customQuery: String? = null) {
        val keyword = (customQuery ?: _uiState.value.onlineQuery).trim()
        if (keyword.isEmpty()) {
            selectOnlineCategory(_uiState.value.selectedOnlineCategory)
            return
        }
        val searchAll = _uiState.value.onlineSearchAllSources
        val source = _uiState.value.activeOnlineSource ?: onlineMovieRepo.getSelectedSource()
        onlineLoadJob?.cancel()
        _uiState.update {
            it.copy(
                onlineQuery = keyword,
                isOnlineSearchMode = true,
                isOnlineLoading = true,
                onlineError = null,
                onlinePage = 1,
                onlinePageCount = 1
            )
        }
        onlineLoadJob = viewModelScope.launch {
            val allowAdult = _uiState.value.allowAdultSources
            if (searchAll) {
                runCatching { onlineMovieRepo.searchAllSources(keyword, allowAdult = allowAdult) }
                    .onSuccess { list ->
                        _uiState.update {
                            it.copy(
                                isOnlineLoading = false,
                                onlineItems = list,
                                onlinePage = 1,
                                onlinePageCount = 1,
                                onlineError = if (list.isEmpty()) {
                                    "全源未搜索到「$keyword」，可换简短片名或试试磁力搜索"
                                } else null
                            )
                        }
                    }
                    .onFailure { err ->
                        _uiState.update {
                            it.copy(
                                isOnlineLoading = false,
                                onlineError = "搜索失败: ${err.localizedMessage ?: "网络超时"}"
                            )
                        }
                    }
            } else {
                runCatching { onlineMovieRepo.searchSource(source, keyword, page = 1, allowAdult = allowAdult) }
                    .onSuccess { result ->
                        _uiState.update {
                            it.copy(
                                isOnlineLoading = false,
                                onlineItems = result.items,
                                onlinePage = result.page,
                                onlinePageCount = result.pageCount,
                                onlineError = if (result.items.isEmpty()) {
                                    "「${source.name}」未搜索到「$keyword」，可开启全源搜索或换源重试"
                                } else null
                            )
                        }
                    }
                    .onFailure { err ->
                        _uiState.update {
                            it.copy(
                                isOnlineLoading = false,
                                onlineError = "搜索失败: ${err.localizedMessage ?: "网络超时"}"
                            )
                        }
                    }
            }
        }
    }

    fun refreshOnlineMovies() {
        val cur = _uiState.value
        if (cur.isOnlineSearchMode && cur.onlineQuery.isNotBlank()) {
            searchOnlineMovies()
        } else {
            loadOnlineSourceData(forceRefreshCategories = true)
        }
    }

    fun openOnlineMovieDetail(item: OnlineMovieItem) {
        val record = onlineMovieRepo.getWatchRecord(item.uniqueKey)
        val needsFetch = item.playLines.isEmpty()
        _uiState.update {
            it.copy(
                selectedOnlineItem = item,
                isOnlineDetailLoading = needsFetch,
                onlineDetailError = null,
                onlineWatchRecord = record
            )
        }
        if (needsFetch) {
            val source = onlineMovieRepo.getSources().firstOrNull { it.id == item.sourceId }
            if (source == null) {
                _uiState.update {
                    it.copy(isOnlineDetailLoading = false, onlineDetailError = "未找到对应影视源")
                }
                return
            }
            viewModelScope.launch {
                runCatching {
                    onlineMovieRepo.fetchDetail(
                        source = source,
                        vodId = item.id,
                        existingItem = item,
                        allowAdult = _uiState.value.allowAdultSources
                    )
                }.onSuccess { full ->
                    _uiState.update { cur ->
                        if (cur.selectedOnlineItem?.uniqueKey == item.uniqueKey) {
                            cur.copy(
                                selectedOnlineItem = full ?: item,
                                isOnlineDetailLoading = false,
                                onlineDetailError = if (full == null || full.playLines.isEmpty()) {
                                    "暂未解析到可直连播放的 M3U8 线路，请重试或换其他影视源"
                                } else null
                            )
                        } else cur
                    }
                }.onFailure { err ->
                    _uiState.update { cur ->
                        if (cur.selectedOnlineItem?.uniqueKey == item.uniqueKey) {
                            cur.copy(
                                isOnlineDetailLoading = false,
                                onlineDetailError = "获取播放线路失败: ${err.localizedMessage ?: "网络超时，请重试"}"
                            )
                        } else cur
                    }
                }
            }
        }
    }

    fun closeOnlineMovieDetail() {
        _uiState.update {
            it.copy(
                selectedOnlineItem = null,
                isOnlineDetailLoading = false,
                onlineDetailError = null,
                onlineWatchRecord = null
            )
        }
    }

    fun recordOnlineWatch(
        item: OnlineMovieItem,
        episodeName: String,
        lineIndex: Int,
        episodeIndex: Int
    ) {
        val record = OnlineMovieWatchRecord(
            uniqueKey = item.uniqueKey,
            sourceId = item.sourceId,
            sourceName = item.sourceName,
            vodId = item.id,
            title = item.title,
            coverUrl = item.coverUrl,
            remarks = item.remarks,
            typeName = item.typeName,
            year = item.year,
            episodeName = episodeName,
            lineIndex = lineIndex,
            episodeIndex = episodeIndex
        )
        onlineMovieRepo.saveWatchRecord(record)
        _uiState.update { cur ->
            if (cur.selectedOnlineItem?.uniqueKey == item.uniqueKey) {
                cur.copy(onlineWatchRecord = record)
            } else cur
        }
    }

    fun syncOnlineSourcesAndReload() {
        val sources = onlineMovieRepo.getSources()
        val selected = onlineMovieRepo.getSelectedSource()
        _uiState.update {
            it.copy(
                onlineSources = sources,
                activeOnlineSource = selected,
                selectedOnlineCategory = OnlineMovieCategory.LATEST,
                isOnlineSearchMode = false,
                onlineQuery = ""
            )
        }
        loadOnlineSourceData(forceRefreshCategories = true)
    }

    // ==================== LIBVIO 云盘 ====================

    fun onLibvioQueryChange(q: String) {
        _uiState.update { it.copy(libvioQuery = q) }
    }

    fun selectLibvioCategory(category: LibvioCategory) {
        _uiState.update {
            it.copy(
                libvioCategory = category,
                isLibvioSearchMode = false,
                libvioQuery = "",
                libvioPage = 1
            )
        }
        loadLibvioCategory(category, page = 1, append = false)
    }

    fun loadLibvioCategory(
        category: LibvioCategory = _uiState.value.libvioCategory,
        page: Int = 1,
        append: Boolean = false
    ) {
        _uiState.update {
            if (append) {
                it.copy(isLibvioLoadingMore = true, libvioError = null)
            } else {
                it.copy(
                    libvioCategory = category,
                    isLibvioSearchMode = false,
                    isLibvioLoading = true,
                    libvioError = null,
                    libvioPage = page
                )
            }
        }
        viewModelScope.launch {
            runCatching { libvioRepo.fetchCategory(category, page) }
                .onSuccess { fetched ->
                    _uiState.update { cur ->
                        val merged = if (append) {
                            (cur.libvioItems + fetched).distinctBy { it.detailUrl }
                        } else {
                            fetched
                        }
                        cur.copy(
                            isLibvioLoading = false,
                            isLibvioLoadingMore = false,
                            libvioPage = page,
                            libvioItems = merged,
                            libvioError = if (merged.isEmpty()) {
                                "未获取到 LIBVIO 列表，可能站点正在验证或域名已变更，请重试或切换镜像域名"
                            } else null
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLibvioLoading = false,
                            isLibvioLoadingMore = false,
                            libvioError = err.localizedMessage ?: "加载 LIBVIO 失败，请重试或切换域名"
                        )
                    }
                }
        }
    }

    fun loadMoreLibvio() {
        val cur = _uiState.value
        if (cur.isLibvioSearchMode || cur.libvioCategory == LibvioCategory.HOME || cur.isLibvioLoadingMore) return
        loadLibvioCategory(cur.libvioCategory, page = cur.libvioPage + 1, append = true)
    }

    fun searchLibvio(customQuery: String? = null) {
        val keyword = (customQuery ?: _uiState.value.libvioQuery).trim()
        if (keyword.isEmpty()) {
            loadLibvioCategory(_uiState.value.libvioCategory)
            return
        }
        _uiState.update {
            it.copy(
                libvioQuery = keyword,
                isLibvioSearchMode = true,
                isLibvioLoading = true,
                libvioError = null
            )
        }
        viewModelScope.launch {
            runCatching { libvioRepo.search(keyword) }
                .onSuccess { list ->
                    _uiState.update {
                        it.copy(
                            isLibvioLoading = false,
                            libvioItems = list,
                            libvioError = if (list.isEmpty()) {
                                "LIBVIO 未搜索到「$keyword」，可换简短关键词或切换磁力搜索"
                            } else null
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLibvioLoading = false,
                            libvioError = "LIBVIO 搜索失败: ${err.localizedMessage ?: "网络或验证受限"}"
                        )
                    }
                }
        }
    }

    fun openLibvioDetail(item: LibvioItem) {
        _uiState.update {
            it.copy(
                selectedLibvioItem = item,
                libvioDetail = null,
                isLibvioDetailLoading = true,
                libvioDetailError = null,
                lastResolvedCloudLink = null
            )
        }
        viewModelScope.launch {
            runCatching { libvioRepo.fetchDetail(item) }
                .onSuccess { detail ->
                    _uiState.update {
                        it.copy(
                            libvioDetail = detail,
                            isLibvioDetailLoading = false
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLibvioDetailLoading = false,
                            libvioDetailError = err.localizedMessage ?: "获取影视详情失败"
                        )
                    }
                }
        }
    }

    fun closeLibvioDetail() {
        _uiState.update {
            it.copy(
                selectedLibvioItem = null,
                libvioDetail = null,
                libvioDetailError = null,
                resolvingLibvioEntryName = null,
                lastResolvedCloudLink = null
            )
        }
    }

    fun resolveAndOpenLibvioEntry(
        entry: LibvioResourceEntry,
        lineName: String,
        onResolved: (LibvioResolvedCloudLink) -> Unit
    ) {
        _uiState.update { it.copy(resolvingLibvioEntryName = entry.name) }
        viewModelScope.launch {
            runCatching { libvioRepo.resolveCloudLink(entry, lineName) }
                .onSuccess { resolved ->
                    _uiState.update {
                        it.copy(
                            resolvingLibvioEntryName = null,
                            lastResolvedCloudLink = resolved
                        )
                    }
                    onResolved(resolved)
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            resolvingLibvioEntryName = null,
                            toastMessage = "解析云盘地址失败: ${err.localizedMessage ?: "请尝试直接打开原网页"}"
                        )
                    }
                }
        }
    }

    fun updateLibvioBaseUrl(newUrl: String) {
        libvioRepo.setBaseUrl(newUrl)
        syncLibvioDomainAndReload(showToast = true)
    }

    fun syncLibvioDomainAndReload(showToast: Boolean = false) {
        val effective = libvioRepo.getBaseUrl()
        _uiState.update {
            it.copy(
                libvioBaseUrl = effective,
                toastMessage = if (showToast) "已切换 LIBVIO 域名: $effective" else it.toastMessage
            )
        }
        if (_uiState.value.isLibvioSearchMode && _uiState.value.libvioQuery.isNotBlank()) {
            searchLibvio()
        } else {
            loadLibvioCategory(_uiState.value.libvioCategory)
        }
    }

    // ==================== 磁力搜索 & BT 任务 ====================

    fun onQueryChange(q: String) {
        _uiState.update { it.copy(query = q) }
    }

    fun selectSource(source: MagnetSourceId) {
        if (source.isAdult && !_uiState.value.allowAdultSources) {
            searchRepo.setAllowAdultSources(true)
            _uiState.update { it.copy(allowAdultSources = true, selectedSource = source) }
        } else {
            _uiState.update { it.copy(selectedSource = source) }
        }
        if (_uiState.value.query.isNotBlank()) {
            search()
        }
    }

    fun syncAllowAdultSources() {
        val allow = searchRepo.isAllowAdultSources()
        onlineMovieRepo.clearCategoryCache()
        _uiState.update { cur ->
            val adjustedSource = if (!allow && cur.selectedSource.isAdult) {
                MagnetSourceId.ALL
            } else {
                cur.selectedSource
            }
            cur.copy(
                allowAdultSources = allow,
                selectedSource = adjustedSource,
                selectedOnlineCategory = OnlineMovieCategory.LATEST
            )
        }
        loadOnlineSourceData(forceRefreshCategories = true)
        if (_uiState.value.query.isNotBlank()) {
            search()
        }
    }

    fun search(customQuery: String? = null) {
        val keyword = (customQuery ?: _uiState.value.query).trim()
        if (keyword.isEmpty()) {
            _uiState.update { it.copy(toastMessage = "请输入影片名称或粘贴 magnet:// 磁力链接") }
            return
        }
        val source = _uiState.value.selectedSource
        val allowAdult = _uiState.value.allowAdultSources
        _uiState.update {
            it.copy(
                activeTab = MovieSubTab.SEARCH,
                query = keyword,
                isLoading = true,
                errorMessage = null
            )
        }
        viewModelScope.launch {
            runCatching { searchRepo.search(keyword, source, allowAdult) }
                .onSuccess { list ->
                    val sorted = sortMagnetResults(list, _uiState.value.magnetSortMode)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            results = sorted,
                            errorMessage = if (sorted.isEmpty()) {
                                "未搜索到磁力资源，可尝试英文/日文片名或切换 Cue 4K / Knaben / Nyaa / 蜜柑计划 / 动漫花园"
                            } else null
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = "磁力搜索失败: ${err.localizedMessage ?: "网络超时，请切换磁力源重试"}"
                        )
                    }
                }
        }
    }

    fun selectMagnetSortMode(mode: MagnetSortMode) {
        _uiState.update { cur ->
            cur.copy(
                magnetSortMode = mode,
                results = sortMagnetResults(cur.results, mode)
            )
        }
    }

    private fun sortMagnetResults(items: List<MagnetItem>, mode: MagnetSortMode): List<MagnetItem> {
        return when (mode) {
            MagnetSortMode.SMART -> items.sortedWith(
                compareByDescending<MagnetItem> { it.qualityScore }
                    .thenByDescending { it.seeders }
            )
            MagnetSortMode.QUALITY_4K -> items.sortedWith(
                compareByDescending<MagnetItem> { if ("4K" in it.qualityTags) 1 else 0 }
                    .thenByDescending { it.qualityScore }
                    .thenByDescending { it.sizeBytes }
            )
            MagnetSortMode.SEEDERS -> items.sortedWith(
                compareByDescending<MagnetItem> { it.seeders }
                    .thenByDescending { it.qualityScore }
            )
        }
    }

    // ==================== 115 网盘离线秒存 ====================

    fun submitMagnetTo115(item: MagnetItem) {
        if (!p115Manager.isLoggedIn()) {
            pending115Item = item
            _uiState.update {
                it.copy(
                    require115LoginPrompt = true,
                    toastMessage = "请先扫码绑定 115 网盘账号"
                )
            }
            return
        }
        val key = item.infoHash.ifBlank { item.title }
        if (_uiState.value.submitting115Hash == key) return
        _uiState.update { it.copy(submitting115Hash = key) }
        viewModelScope.launch {
            val res = p115Manager.submitMagnet(item.magnetUri)
            _uiState.update { cur ->
                cur.copy(
                    submitting115Hash = if (cur.submitting115Hash == key) null else cur.submitting115Hash,
                    require115LoginPrompt = if (res.authExpired) true else cur.require115LoginPrompt,
                    toastMessage = res.message
                )
            }
            if (res.authExpired) {
                pending115Item = item
            }
        }
    }

    fun onP115LoginSucceeded() {
        val pending = pending115Item
        pending115Item = null
        _uiState.update { it.copy(require115LoginPrompt = false) }
        if (pending != null) {
            submitMagnetTo115(pending)
        }
    }

    fun consume115LoginPrompt() {
        _uiState.update { it.copy(require115LoginPrompt = false) }
    }

    // ==================== 豆瓣片单同步 ====================

    fun syncDoubanWatchlist(rawInput: String, statuses: List<DoubanWatchStatus>) {
        if (_uiState.value.isDoubanLoading) return
        _uiState.update {
            it.copy(
                isDoubanLoading = true,
                doubanError = null,
                doubanProgressText = "正在连接豆瓣..."
            )
        }
        viewModelScope.launch {
            runCatching {
                doubanRepo.syncWatchlist(
                    rawInput = rawInput,
                    statuses = statuses,
                    onProgress = { msg ->
                        _uiState.update { it.copy(doubanProgressText = msg) }
                    }
                )
            }.onSuccess { cache ->
                _uiState.update {
                    it.copy(
                        isDoubanLoading = false,
                        doubanProgressText = "",
                        doubanCache = cache,
                        doubanError = if (cache.items.isEmpty()) "未获取到公开影片，请确认该豆瓣片单有记录且已公开" else null,
                        toastMessage = if (cache.items.isNotEmpty()) {
                            "已同步豆瓣片单：${cache.items.size} 部影片"
                        } else null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isDoubanLoading = false,
                        doubanProgressText = "",
                        doubanError = err.localizedMessage ?: "同步豆瓣片单失败"
                    )
                }
            }
        }
    }

    fun clearDoubanWatchlist() {
        doubanRepo.clearCache()
        _uiState.update {
            it.copy(
                doubanCache = DoubanWatchlistCache(),
                doubanError = null,
                toastMessage = "已清空本地豆瓣片单"
            )
        }
    }

    fun searchOnlineFromDouban(item: DoubanWatchItem) {
        _uiState.update {
            it.copy(
                activeTab = MovieSubTab.ONLINE,
                onlineSection = OnlineMovieSection.BROWSE,
                onlineSearchAllSources = true,
                onlineQuery = item.title
            )
        }
        searchOnlineMovies(item.title)
    }

    fun searchMagnetFromDouban(item: DoubanWatchItem) {
        _uiState.update {
            it.copy(
                activeTab = MovieSubTab.SEARCH,
                query = item.title
            )
        }
        search(item.title)
    }

    fun startOnlineStream(magnetUri: String, title: String) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    torrentEngine.startMagnet(magnetUri = magnetUri, title = title, streamMode = true)
                }
            }.onSuccess { hash ->
                _uiState.update { it.copy(bufferingHash = hash) }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(toastMessage = "启动磁力边下边播失败: ${err.localizedMessage ?: "未知错误"}")
                }
            }
        }
    }

    fun startDownload(magnetUri: String, title: String) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    torrentEngine.startMagnet(magnetUri = magnetUri, title = title, streamMode = false)
                }
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        activeTab = MovieSubTab.TASKS,
                        toastMessage = "已添加离线下载任务: $title"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(toastMessage = "添加下载任务失败: ${err.localizedMessage ?: "未知错误"}")
                }
            }
        }
    }

    fun dismissBufferingDialog() {
        _uiState.update { it.copy(bufferingHash = null) }
    }

    fun togglePause(infoHash: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { torrentEngine.togglePause(infoHash) }
        }
    }

    fun getActiveTrackerCount(): Int = torrentEngine.getActiveTrackerCount()

    fun boostTorrentTask(infoHash: String) {
        _uiState.update { it.copy(toastMessage = "正在更新高速 Tracker 并重新宣告节点...") }
        viewModelScope.launch {
            runCatching { torrentEngine.boostTask(infoHash) }
                .onSuccess { count ->
                    _uiState.update {
                        it.copy(toastMessage = "已注入 $count 个高速 Tracker 并触发 DHT/节点重连")
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(toastMessage = "加速重连失败：${err.localizedMessage ?: "未知错误"}")
                    }
                }
        }
    }

    fun removeTask(infoHash: String, deleteFiles: Boolean = true) {
        if (_uiState.value.bufferingHash.equals(infoHash, ignoreCase = true)) {
            _uiState.update { it.copy(bufferingHash = null) }
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { torrentEngine.removeTask(infoHash, deleteFiles) }
        }
    }

    fun exportTaskToDownloads(infoHash: String) {
        val targetPath = torrentEngine.getExportDisplayPath()
        _uiState.update { it.copy(toastMessage = "正在导出视频到 $targetPath...") }
        viewModelScope.launch {
            torrentEngine.exportVideoToPublicDownloads(infoHash)
                .onSuccess { dest ->
                    _uiState.update { it.copy(toastMessage = "导出成功：$dest") }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(toastMessage = "导出失败：${err.localizedMessage ?: "未知错误"}")
                    }
                }
        }
    }

    fun consumeToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }
}
