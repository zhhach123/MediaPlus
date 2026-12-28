package com.zhhach.mediaplus.feature.movie.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zhhach.mediaplus.MediaPlusApp
import com.zhhach.mediaplus.feature.movie.model.LibvioCategory
import com.zhhach.mediaplus.feature.movie.model.LibvioDetail
import com.zhhach.mediaplus.feature.movie.model.LibvioItem
import com.zhhach.mediaplus.feature.movie.model.LibvioResolvedCloudLink
import com.zhhach.mediaplus.feature.movie.model.LibvioResourceEntry
import com.zhhach.mediaplus.feature.movie.model.MagnetItem
import com.zhhach.mediaplus.feature.movie.model.MagnetSourceId
import com.zhhach.mediaplus.feature.movie.model.TorrentTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class MovieSubTab(val label: String) {
    LIBVIO("LIBVIO云盘"),
    SEARCH("磁力搜索"),
    TASKS("BT任务")
}

data class MovieUiState(
    val activeTab: MovieSubTab = MovieSubTab.LIBVIO,
    // Magnet search state
    val query: String = "",
    val selectedSource: MagnetSourceId = MagnetSourceId.ALL,
    val results: List<MagnetItem> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val bufferingHash: String? = null,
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
    private val searchRepo = app.magnetSearchRepository
    private val libvioRepo = app.libvioRepository
    private val torrentEngine = app.torrentEngine

    private val _uiState = MutableStateFlow(
        MovieUiState(libvioBaseUrl = libvioRepo.getBaseUrl())
    )
    val uiState: StateFlow<MovieUiState> = _uiState.asStateFlow()

    val torrentTasks: StateFlow<List<TorrentTask>> = torrentEngine.tasks

    init {
        loadLibvioCategory(LibvioCategory.HOME)
    }

    fun selectTab(tab: MovieSubTab) {
        _uiState.update { it.copy(activeTab = tab) }
        if (tab == MovieSubTab.LIBVIO && _uiState.value.libvioItems.isEmpty() && !_uiState.value.isLibvioLoading) {
            loadLibvioCategory(_uiState.value.libvioCategory)
        }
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
        _uiState.update { it.copy(selectedSource = source) }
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
        _uiState.update {
            it.copy(
                activeTab = MovieSubTab.SEARCH,
                query = keyword,
                isLoading = true,
                errorMessage = null
            )
        }
        viewModelScope.launch {
            runCatching { searchRepo.search(keyword, source) }
                .onSuccess { list ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            results = list,
                            errorMessage = if (list.isEmpty()) {
                                "未搜索到磁力资源，可尝试英文片名或切换 BitSearch / ApiBay / YTS / BT4G"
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

    fun removeTask(infoHash: String, deleteFiles: Boolean = true) {
        if (_uiState.value.bufferingHash.equals(infoHash, ignoreCase = true)) {
            _uiState.update { it.copy(bufferingHash = null) }
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { torrentEngine.removeTask(infoHash, deleteFiles) }
        }
    }

    fun exportTaskToDownloads(infoHash: String) {
        _uiState.update { it.copy(toastMessage = "正在导出视频到系统 Download/MediaPlus...") }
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
