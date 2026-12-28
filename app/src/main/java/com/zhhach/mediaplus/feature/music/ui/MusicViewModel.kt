package com.zhhach.mediaplus.feature.music.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zhhach.mediaplus.MediaPlusApp
import com.zhhach.mediaplus.feature.music.model.MusicCollectionInfo
import com.zhhach.mediaplus.feature.music.model.MusicPlatform
import com.zhhach.mediaplus.feature.music.model.MusicQuality
import com.zhhach.mediaplus.feature.music.model.MusicSong
import com.zhhach.mediaplus.feature.music.model.QuarkShareResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MusicUiState(
    val query: String = "",
    val selectedPlatform: MusicPlatform = MusicPlatform.KUWO,
    val songs: List<MusicSong> = emptyList(),
    val total: Int? = null,
    val page: Int = 0,
    val hasMore: Boolean = false,
    val collectionInfo: MusicCollectionInfo? = null,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val resolvingMessage: String? = null,
    val toastMessage: String? = null,
    val errorMessage: String? = null,
    val downloadSheetSong: MusicSong? = null,
    val quarkSong: MusicSong? = null,
    val quarkShare: QuarkShareResult? = null,
    val isQuarkLoading: Boolean = false,
    val quarkError: String? = null
)

class MusicViewModel : ViewModel() {

    private val app = MediaPlusApp.getInstance()
    private val repository = app.musicRepository
    private val audioPlayer = app.audioPlayerManager
    private val downloader = app.appDownloadManager

    private val _uiState = MutableStateFlow(MusicUiState())
    val uiState: StateFlow<MusicUiState> = _uiState.asStateFlow()

    val playbackState = audioPlayer.state

    fun onQueryChange(value: String) {
        _uiState.update { it.copy(query = value) }
    }

    fun selectPlatform(platform: MusicPlatform) {
        _uiState.update { it.copy(selectedPlatform = platform) }
        if (_uiState.value.query.isNotBlank()) {
            search()
        }
    }

    fun search(customQuery: String? = null) {
        val keyword = (customQuery ?: _uiState.value.query).trim()
        if (keyword.isEmpty()) {
            _uiState.update { it.copy(toastMessage = "请输入歌名、歌手或歌曲/专辑链接") }
            return
        }
        val platform = _uiState.value.selectedPlatform
        _uiState.update {
            it.copy(
                query = keyword,
                isLoading = true,
                errorMessage = null,
                collectionInfo = null,
                page = 0
            )
        }
        viewModelScope.launch {
            runCatching {
                repository.search(keyword, platform, page = 1)
            }.onSuccess { result ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        songs = result.list,
                        total = result.total,
                        page = 1,
                        hasMore = result.hasMore,
                        collectionInfo = result.collectionInfo
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = err.localizedMessage ?: "音乐搜索失败，请稍后重试"
                    )
                }
            }
        }
    }

    fun loadMore() {
        val state = _uiState.value
        if (state.isLoading || state.isLoadingMore || !state.hasMore || state.query.isBlank()) return
        val nextPage = state.page + 1
        _uiState.update { it.copy(isLoadingMore = true) }
        viewModelScope.launch {
            runCatching {
                repository.search(state.query, state.selectedPlatform, page = nextPage)
            }.onSuccess { result ->
                _uiState.update {
                    it.copy(
                        isLoadingMore = false,
                        songs = it.songs + result.list,
                        page = nextPage,
                        hasMore = result.hasMore && result.list.isNotEmpty()
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingMore = false,
                        toastMessage = err.localizedMessage ?: "加载更多失败"
                    )
                }
            }
        }
    }

    fun openAlbum(song: MusicSong) {
        if (song.platform == "quark") {
            search(song.albumName)
            return
        }
        if (song.albumId.isBlank()) return
        _uiState.update { it.copy(isLoading = true, errorMessage = null, query = song.albumName) }
        viewModelScope.launch {
            runCatching {
                repository.getAlbum(song.albumId, song.platform.ifBlank { _uiState.value.selectedPlatform.id })
            }.onSuccess { res ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        songs = res.list,
                        total = res.total,
                        page = 1,
                        hasMore = false,
                        collectionInfo = res.collectionInfo
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isLoading = false, toastMessage = err.localizedMessage ?: "获取专辑失败")
                }
            }
        }
    }

    fun previewSong(song: MusicSong) {
        if (song.platform == "quark") {
            openQuarkShare(song)
            return
        }
        val quality = song.bestPreviewQuality
        if (quality == null) {
            _uiState.update { it.copy(toastMessage = "该歌曲暂无可试听音质") }
            return
        }
        val activePlatform = _uiState.value.selectedPlatform
        _uiState.update { it.copy(resolvingMessage = "正在解析试听地址...") }
        viewModelScope.launch {
            runCatching {
                repository.resolveAudioUrl(song, quality, activePlatform)
            }.onSuccess { url ->
                _uiState.update { it.copy(resolvingMessage = null) }
                audioPlayer.playSong(song, url)
                // Fetch LRC lyrics asynchronously
                launch {
                    runCatching { repository.getLyric(song, activePlatform) }
                        .onSuccess { lrc -> audioPlayer.updateLyrics(song.requestSongId, lrc) }
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        resolvingMessage = null,
                        toastMessage = err.localizedMessage ?: "解析试听地址失败"
                    )
                }
            }
        }
    }

    fun openDownloadSheet(song: MusicSong) {
        if (song.platform == "quark") {
            openQuarkShare(song)
        } else {
            _uiState.update { it.copy(downloadSheetSong = song) }
        }
    }

    fun dismissDownloadSheet() {
        _uiState.update { it.copy(downloadSheetSong = null) }
    }

    fun downloadSong(song: MusicSong, quality: MusicQuality) {
        val activePlatform = _uiState.value.selectedPlatform
        _uiState.update { it.copy(downloadSheetSong = null, resolvingMessage = "正在获取 ${quality.badge} 下载链接...") }
        viewModelScope.launch {
            runCatching {
                val url = repository.resolveAudioUrl(song, quality, activePlatform)
                downloader.enqueueMediaDownload(
                    url = url,
                    title = song.displayFileName,
                    extension = quality.fileExtension
                )
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        resolvingMessage = null,
                        toastMessage = "已加入系统下载队列 (${downloader.getMusicDownloadDisplayPath()}): ${song.displayFileName}.${quality.fileExtension}"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        resolvingMessage = null,
                        toastMessage = err.localizedMessage ?: "获取下载链接失败"
                    )
                }
            }
        }
    }

    fun downloadLyric(song: MusicSong) {
        val activePlatform = _uiState.value.selectedPlatform
        _uiState.update { it.copy(downloadSheetSong = null, resolvingMessage = "正在获取歌词...") }
        viewModelScope.launch {
            runCatching {
                val lrc = repository.getLyric(song, activePlatform)
                if (lrc.isBlank()) throw IllegalStateException("该歌曲暂无歌词")
                downloader.saveTextToDownloads(song.displayFileName, "lrc", lrc)
            }.onSuccess { savedPath ->
                _uiState.update {
                    it.copy(resolvingMessage = null, toastMessage = "歌词已保存到 $savedPath")
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(resolvingMessage = null, toastMessage = err.localizedMessage ?: "下载歌词失败")
                }
            }
        }
    }

    fun openQuarkShare(song: MusicSong, code: String = "") {
        _uiState.update {
            it.copy(
                quarkSong = song,
                isQuarkLoading = true,
                quarkError = null,
                quarkShare = null
            )
        }
        viewModelScope.launch {
            runCatching {
                repository.getQuarkShare(song, code)
            }.onSuccess { share ->
                _uiState.update { it.copy(isQuarkLoading = false, quarkShare = share) }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isQuarkLoading = false, quarkError = err.localizedMessage ?: "获取夸克分享失败")
                }
            }
        }
    }

    fun dismissQuarkDialog() {
        _uiState.update { it.copy(quarkSong = null, quarkShare = null, quarkError = null) }
    }

    fun consumeToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }
}
