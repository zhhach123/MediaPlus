package com.zhhach.mediaplus.feature.music.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zhhach.mediaplus.MediaPlusApp
import com.zhhach.mediaplus.core.download.DownloadedMusicItem
import com.zhhach.mediaplus.core.download.MusicDownloadStatus
import com.zhhach.mediaplus.feature.music.model.MusicCollectionInfo
import com.zhhach.mediaplus.feature.music.model.MusicPlatform
import com.zhhach.mediaplus.feature.music.model.MusicPlaylist
import com.zhhach.mediaplus.feature.music.model.MusicQuality
import com.zhhach.mediaplus.feature.music.model.MusicSong
import com.zhhach.mediaplus.feature.music.model.PlaylistTrack
import com.zhhach.mediaplus.feature.music.model.QuarkShareResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class MusicSubTab(val label: String) {
    PLAYLISTS("播放列表"),
    LOCAL("本地"),
    SEARCH("搜索"),
    DOWNLOADS("已下载")
}

data class MusicUiState(
    val activeTab: MusicSubTab = MusicSubTab.PLAYLISTS,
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
    val quarkError: String? = null,
    // Playlists state
    val playlists: List<MusicPlaylist> = emptyList(),
    val selectedPlaylistId: String? = null,
    val pendingAddTracks: List<PlaylistTrack>? = null,
    // Local device music state
    val localTracks: List<PlaylistTrack> = emptyList(),
    val localFilterQuery: String = "",
    val isLocalScanning: Boolean = false,
    // Downloaded local music state
    val downloadedItems: List<DownloadedMusicItem> = emptyList(),
    val isDownloadsLoading: Boolean = false,
    val downloadDirPath: String = ""
)

class MusicViewModel : ViewModel() {

    private val app = MediaPlusApp.getInstance()
    private val repository = app.musicRepository
    private val playlistRepository = app.musicPlaylistRepository
    private val audioPlayer = app.audioPlayerManager
    private val downloader = app.appDownloadManager

    private val _uiState = MutableStateFlow(
        MusicUiState(
            playlists = playlistRepository.playlists.value,
            downloadDirPath = downloader.getMusicDownloadDisplayPath()
        )
    )
    val uiState: StateFlow<MusicUiState> = _uiState.asStateFlow()

    val playbackState = audioPlayer.state

    private var downloadPollJob: Job? = null

    init {
        viewModelScope.launch {
            playlistRepository.playlists.collect { list ->
                _uiState.update { state ->
                    val validSelected = state.selectedPlaylistId?.takeIf { id -> list.any { it.id == id } }
                    state.copy(playlists = list, selectedPlaylistId = validSelected)
                }
            }
        }
        refreshDownloads(showLoading = false)
        scanLocalMusic(showLoading = false)
    }

    fun selectTab(tab: MusicSubTab) {
        _uiState.update {
            it.copy(
                activeTab = tab,
                downloadDirPath = downloader.getMusicDownloadDisplayPath()
            )
        }
        when (tab) {
            MusicSubTab.DOWNLOADS -> {
                refreshDownloads(showLoading = _uiState.value.downloadedItems.isEmpty())
            }

            MusicSubTab.LOCAL -> {
                if (_uiState.value.localTracks.isEmpty()) {
                    scanLocalMusic(showLoading = true)
                }
            }

            else -> Unit
        }
    }

    // ---------- Playlists ----------

    fun openPlaylist(playlistId: String?) {
        _uiState.update { it.copy(selectedPlaylistId = playlistId) }
    }

    fun createPlaylist(name: String) {
        val created = playlistRepository.createPlaylist(name)
        _uiState.update { it.copy(toastMessage = "已创建播放列表：${created.name}") }
    }

    fun renamePlaylist(playlistId: String, newName: String) {
        playlistRepository.renamePlaylist(playlistId, newName)
        _uiState.update { it.copy(toastMessage = "已重命名为：$newName") }
    }

    fun deletePlaylist(playlistId: String) {
        playlistRepository.deletePlaylist(playlistId)
        _uiState.update { it.copy(toastMessage = "已删除播放列表") }
    }

    fun requestAddToPlaylist(tracks: List<PlaylistTrack>) {
        if (tracks.isEmpty()) {
            _uiState.update { it.copy(toastMessage = "没有可添加的歌曲") }
            return
        }
        _uiState.update { it.copy(pendingAddTracks = tracks) }
    }

    fun dismissAddToPlaylist() {
        _uiState.update { it.copy(pendingAddTracks = null) }
    }

    fun addPendingTracksToPlaylist(playlistId: String) {
        val pending = _uiState.value.pendingAddTracks.orEmpty()
        val targetName = _uiState.value.playlists.firstOrNull { it.id == playlistId }?.name ?: "播放列表"
        val added = playlistRepository.addTracksToPlaylist(playlistId, pending)
        val msg = when {
            added > 0 -> "已添加 $added 首歌曲到「$targetName」"
            else -> "歌曲已在「$targetName」中"
        }
        _uiState.update { it.copy(pendingAddTracks = null, toastMessage = msg) }
    }

    fun createPlaylistAndAddPending(name: String) {
        val pending = _uiState.value.pendingAddTracks.orEmpty()
        val created = playlistRepository.createPlaylist(name)
        val added = playlistRepository.addTracksToPlaylist(created.id, pending)
        _uiState.update {
            it.copy(
                pendingAddTracks = null,
                toastMessage = "已创建「${created.name}」并添加 $added 首歌曲"
            )
        }
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        playlistRepository.removeTrackFromPlaylist(playlistId, trackId)
        _uiState.update { it.copy(toastMessage = "已从播放列表移除") }
    }

    fun playPlaylist(playlist: MusicPlaylist, startIndex: Int = 0) {
        if (playlist.tracks.isEmpty()) {
            _uiState.update { it.copy(toastMessage = "该播放列表暂无歌曲") }
            return
        }
        audioPlayer.playQueue(
            tracks = playlist.tracks,
            startIndex = startIndex,
            queueTitle = playlist.name
        )
    }

    // ---------- Local Device Music ----------

    fun onLocalFilterChange(query: String) {
        _uiState.update { it.copy(localFilterQuery = query) }
    }

    fun scanLocalMusic(showLoading: Boolean = true) {
        if (showLoading) {
            _uiState.update { it.copy(isLocalScanning = true) }
        }
        viewModelScope.launch {
            val deviceTracks = runCatching { playlistRepository.scanDeviceLocalMusic() }
                .getOrDefault(emptyList())
            val downloadedCompleted = runCatching { downloader.getDownloadedMusicList() }
                .getOrDefault(emptyList())
                .filter { it.status == MusicDownloadStatus.COMPLETED && it.playableUri.isNotBlank() }
                .map { PlaylistTrack.fromDownloadedItem(it) }

            val merged = LinkedHashMap<String, PlaylistTrack>()
            (deviceTracks + downloadedCompleted).forEach { track ->
                val dedupKey = track.uri.ifBlank { track.id }
                if (!merged.containsKey(dedupKey)) {
                    merged[dedupKey] = track
                }
            }
            _uiState.update {
                it.copy(
                    localTracks = merged.values.toList(),
                    isLocalScanning = false
                )
            }
        }
    }

    fun importLocalFiles(uris: List<Uri>, targetPlaylistId: String? = null) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val imported = runCatching { playlistRepository.importLocalAudioUris(uris) }
                .getOrDefault(emptyList())
            if (imported.isEmpty()) {
                _uiState.update { it.copy(toastMessage = "未导入任何音频文件") }
                return@launch
            }
            if (targetPlaylistId != null) {
                val added = playlistRepository.addTracksToPlaylist(targetPlaylistId, imported)
                val targetName = _uiState.value.playlists.firstOrNull { it.id == targetPlaylistId }?.name ?: "播放列表"
                _uiState.update {
                    it.copy(toastMessage = "已导入 ${imported.size} 首本地歌曲（新增 $added 首到「$targetName」）")
                }
            } else {
                _uiState.update { it.copy(toastMessage = "已导入 ${imported.size} 首本地歌曲") }
            }
            scanLocalMusic(showLoading = false)
        }
    }

    fun playLocalTracks(tracks: List<PlaylistTrack>, startIndex: Int, title: String = "本地音乐") {
        if (tracks.isEmpty()) return
        audioPlayer.playQueue(
            tracks = tracks,
            startIndex = startIndex,
            queueTitle = title
        )
    }

    fun cyclePlayMode() {
        val next = audioPlayer.cyclePlayMode()
        _uiState.update { it.copy(toastMessage = "播放模式：${next.label}") }
    }

    // ---------- Downloaded Music ----------

    fun refreshDownloads(showLoading: Boolean = true) {
        if (showLoading) {
            _uiState.update { it.copy(isDownloadsLoading = true) }
        }
        viewModelScope.launch {
            val list = runCatching { downloader.getDownloadedMusicList() }.getOrDefault(emptyList())
            _uiState.update {
                it.copy(
                    downloadedItems = list,
                    isDownloadsLoading = false,
                    downloadDirPath = downloader.getMusicDownloadDisplayPath()
                )
            }
            if (list.any { it.status == MusicDownloadStatus.DOWNLOADING }) {
                ensureDownloadPolling()
            }
        }
    }

    private fun ensureDownloadPolling() {
        if (downloadPollJob?.isActive == true) return
        downloadPollJob = viewModelScope.launch {
            while (isActive) {
                delay(1500)
                val list = runCatching { downloader.getDownloadedMusicList() }.getOrDefault(emptyList())
                _uiState.update {
                    it.copy(
                        downloadedItems = list,
                        downloadDirPath = downloader.getMusicDownloadDisplayPath()
                    )
                }
                if (list.none { it.status == MusicDownloadStatus.DOWNLOADING }) {
                    break
                }
            }
        }
    }

    fun playDownloadedItem(item: DownloadedMusicItem) {
        if (item.status == MusicDownloadStatus.DOWNLOADING) {
            val pct = (item.progress * 100).toInt()
            _uiState.update { it.copy(toastMessage = "歌曲正在下载中 ($pct%)，请稍候...") }
            return
        }
        if (item.status == MusicDownloadStatus.FAILED || item.playableUri.isBlank()) {
            _uiState.update { it.copy(toastMessage = "该文件不可播放，请重新下载") }
            return
        }
        val completed = _uiState.value.downloadedItems
            .filter { it.status == MusicDownloadStatus.COMPLETED && it.playableUri.isNotBlank() }
        val queue = completed.map { PlaylistTrack.fromDownloadedItem(it) }
        val startIdx = completed.indexOfFirst { it.record.id == item.record.id }.coerceAtLeast(0)
        if (queue.isNotEmpty()) {
            audioPlayer.playQueue(queue, startIndex = startIdx, queueTitle = "已下载音乐")
        }
    }

    fun playAllDownloaded() {
        val completed = _uiState.value.downloadedItems
            .filter { it.status == MusicDownloadStatus.COMPLETED && it.playableUri.isNotBlank() }
            .map { PlaylistTrack.fromDownloadedItem(it) }
        if (completed.isEmpty()) {
            _uiState.update { it.copy(toastMessage = "暂无可播放的已下载歌曲") }
            return
        }
        audioPlayer.playQueue(completed, startIndex = 0, queueTitle = "已下载音乐")
    }

    fun deleteDownloadedItem(item: DownloadedMusicItem) {
        viewModelScope.launch {
            runCatching { downloader.deleteDownloadedMusic(item) }
                .onSuccess {
                    if (audioPlayer.state.value.currentSong?.requestSongId == item.record.id) {
                        audioPlayer.stopAndClear()
                    }
                    _uiState.update { it.copy(toastMessage = "已删除：${item.record.songName}") }
                    refreshDownloads(showLoading = false)
                    scanLocalMusic(showLoading = false)
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(toastMessage = "删除失败：${err.localizedMessage ?: "未知错误"}")
                    }
                }
        }
    }

    // ---------- Online Search ----------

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
                activeTab = MusicSubTab.SEARCH,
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
        _uiState.update { it.copy(resolvingMessage = "正在解析并校验试听地址...") }
        viewModelScope.launch {
            runCatching {
                repository.resolveAudioUrl(
                    song = song,
                    quality = quality,
                    activePlatform = activePlatform,
                    allowFallback = true
                )
            }.onSuccess { url ->
                _uiState.update { it.copy(resolvingMessage = null) }
                val playableList = _uiState.value.songs.filter { it.platform != "quark" }
                val queue = playableList.map { s ->
                    PlaylistTrack.fromMusicSong(
                        song = s,
                        resolvedUri = if (s.requestSongId == song.requestSongId) url else ""
                    )
                }
                val startIdx = playableList.indexOfFirst { it.requestSongId == song.requestSongId }.coerceAtLeast(0)
                if (queue.isNotEmpty()) {
                    audioPlayer.playQueue(
                        tracks = queue,
                        startIndex = startIdx,
                        queueTitle = _uiState.value.collectionInfo?.name?.ifBlank { "在线试听" } ?: "在线试听"
                    )
                } else {
                    audioPlayer.playSong(song, url)
                }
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
                downloader.enqueueMusicDownload(
                    url = url,
                    songName = song.name,
                    artist = song.artist,
                    albumName = song.albumName,
                    picUrl = song.picUrl,
                    displayTitle = song.displayFileName,
                    extension = quality.fileExtension,
                    qualityBadge = quality.badge
                )
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        resolvingMessage = null,
                        toastMessage = "已开始下载 (${downloader.getMusicDownloadDisplayPath()}): ${song.displayFileName}.${quality.fileExtension}"
                    )
                }
                refreshDownloads(showLoading = false)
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
