package com.zhhach.mediaplus.feature.music.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zhhach.mediaplus.MediaPlusApp
import com.zhhach.mediaplus.core.download.DownloadedMusicItem
import com.zhhach.mediaplus.core.download.MusicDownloadStatus
import com.zhhach.mediaplus.feature.music.data.ImportInputPreview
import com.zhhach.mediaplus.feature.music.data.PlaylistImportManager
import com.zhhach.mediaplus.feature.music.data.PlaylistImportProgress
import com.zhhach.mediaplus.feature.music.model.MusicCollectionInfo
import com.zhhach.mediaplus.feature.music.model.MusicPlatform
import com.zhhach.mediaplus.feature.music.model.MusicPlaylist
import com.zhhach.mediaplus.feature.music.model.MusicQuality
import com.zhhach.mediaplus.feature.music.model.MusicSong
import com.zhhach.mediaplus.feature.music.model.PlaylistTrack
import com.zhhach.mediaplus.feature.music.model.fromDownloadedItem
import com.zhhach.mediaplus.feature.music.model.QuarkShareResult
import kotlinx.coroutines.CancellationException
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
    val playlistImport: PlaylistImportUiState = PlaylistImportUiState(),
    // Local device music state
    val localTracks: List<PlaylistTrack> = emptyList(),
    val localFilterQuery: String = "",
    val isLocalScanning: Boolean = false,
    // Downloaded local music state
    val downloadedItems: List<DownloadedMusicItem> = emptyList(),
    val isDownloadsLoading: Boolean = false,
    val downloadDirPath: String = "",
    // Batch playlist download progress
    val batchDownload: BatchDownloadProgress? = null
)

data class BatchDownloadProgress(
    val playlistName: String,
    val processed: Int,
    val total: Int,
    val enqueued: Int,
    val skipped: Int,
    val failed: Int,
    val currentSongName: String = ""
)

data class PlaylistImportCompleted(
    val playlistId: String,
    val playlistName: String,
    val sourceLabel: String,
    val addedCount: Int,
    val matchedCount: Int,
    val downloadedCount: Int = 0,
    val reusedLocalCount: Int = 0,
    val unmatchedLabels: List<String>
)

data class PlaylistImportUiState(
    val visible: Boolean = false,
    val inputText: String = "",
    val targetPlaylistId: String? = null,
    val customPlaylistName: String = "",
    val preferredPlatform: MusicPlatform = MusicPlatform.MYHKW_WY,
    val preferLossless: Boolean = false,
    val isImporting: Boolean = false,
    val progress: PlaylistImportProgress? = null,
    val errorMessage: String? = null,
    val completed: PlaylistImportCompleted? = null
)

class MusicViewModel : ViewModel() {

    private val app = MediaPlusApp.getInstance()
    private val repository = app.musicRepository
    private val playlistRepository = app.musicPlaylistRepository
    private val playlistImportManager = PlaylistImportManager(repository)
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
    private var playlistImportJob: Job? = null
    private var batchDownloadJob: Job? = null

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

    // ---------- Playlist Text / Link Import ----------

    fun inspectPlaylistImportInput(raw: String): ImportInputPreview {
        return playlistImportManager.inspectInput(raw)
    }

    fun openPlaylistImport(targetPlaylistId: String? = null) {
        _uiState.update { state ->
            state.copy(
                playlistImport = PlaylistImportUiState(
                    visible = true,
                    targetPlaylistId = targetPlaylistId,
                    preferredPlatform = state.playlistImport.preferredPlatform
                )
            )
        }
    }

    fun dismissPlaylistImport() {
        if (_uiState.value.playlistImport.isImporting) {
            playlistImportJob?.cancel()
            playlistImportJob = null
        }
        _uiState.update {
            it.copy(playlistImport = it.playlistImport.copy(visible = false, isImporting = false, progress = null))
        }
    }

    fun updatePlaylistImportInput(text: String) {
        _uiState.update {
            it.copy(
                playlistImport = it.playlistImport.copy(
                    inputText = text,
                    errorMessage = null,
                    completed = null
                )
            )
        }
    }

    fun updatePlaylistImportTarget(playlistId: String?) {
        _uiState.update {
            it.copy(playlistImport = it.playlistImport.copy(targetPlaylistId = playlistId))
        }
    }

    fun updatePlaylistImportName(name: String) {
        _uiState.update {
            it.copy(playlistImport = it.playlistImport.copy(customPlaylistName = name))
        }
    }

    fun updatePlaylistImportPlatform(platform: MusicPlatform) {
        _uiState.update {
            it.copy(playlistImport = it.playlistImport.copy(preferredPlatform = platform))
        }
    }

    fun updatePlaylistImportPreferLossless(preferLossless: Boolean) {
        _uiState.update {
            it.copy(playlistImport = it.playlistImport.copy(preferLossless = preferLossless))
        }
    }

    fun cancelPlaylistImport() {
        playlistImportJob?.cancel()
        playlistImportJob = null
        _uiState.update {
            it.copy(
                playlistImport = it.playlistImport.copy(
                    isImporting = false,
                    progress = null,
                    errorMessage = "已取消导入"
                )
            )
        }
    }

    fun startPlaylistImport() {
        val currentImport = _uiState.value.playlistImport
        if (currentImport.isImporting) return
        val raw = currentImport.inputText.trim()
        if (raw.isEmpty()) {
            _uiState.update {
                it.copy(playlistImport = it.playlistImport.copy(errorMessage = "请先粘贴歌单链接或歌曲文字"))
            }
            return
        }

        playlistImportJob?.cancel()
        playlistImportJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    playlistImport = it.playlistImport.copy(
                        isImporting = true,
                        errorMessage = null,
                        completed = null,
                        progress = PlaylistImportProgress(
                            stage = "正在解析歌单内容...",
                            processed = 0,
                            total = 0,
                            matched = 0
                        )
                    )
                )
            }

            try {
                val parsed = playlistImportManager.resolveInput(raw)
                val result = playlistImportManager.matchAndBuildTracks(
                    parsed = parsed,
                    preferredPlatform = currentImport.preferredPlatform,
                    onProgress = { progress ->
                        _uiState.update { state ->
                            state.copy(playlistImport = state.playlistImport.copy(progress = progress))
                        }
                    }
                )

                if (result.matchedTracks.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            playlistImport = it.playlistImport.copy(
                                isImporting = false,
                                progress = null,
                                errorMessage = "未能匹配到可下载歌曲，请检查格式或切换匹配线路后重试"
                            )
                        )
                    }
                    return@launch
                }

                // Download all matched songs to local storage first; only downloaded local files enter the playlist
                val existingDownloadedByKey = runCatching { downloader.getDownloadedMusicList() }
                    .getOrDefault(emptyList())
                    .filter { it.status == MusicDownloadStatus.COMPLETED && it.playableUri.isNotBlank() }
                    .associateBy { item ->
                        normalizeDownloadKey(item.record.songName, item.record.artist)
                    }
                    .toMutableMap()

                val localTracksToAdd = mutableListOf<PlaylistTrack>()
                val failedDownloadLabels = mutableListOf<String>()
                var newlyDownloadedCount = 0
                var reusedLocalCount = 0
                val totalMatched = result.matchedTracks.size

                for ((idx, track) in result.matchedTracks.withIndex()) {
                    _uiState.update { state ->
                        state.copy(
                            playlistImport = state.playlistImport.copy(
                                progress = PlaylistImportProgress(
                                    stage = "正在下载到本地",
                                    processed = idx,
                                    total = totalMatched,
                                    matched = localTracksToAdd.size,
                                    currentSongLabel = track.name
                                )
                            )
                        )
                    }

                    val dedupKey = normalizeDownloadKey(track.name, track.artist)
                    val existingLocal = existingDownloadedByKey[dedupKey]
                    if (existingLocal != null) {
                        val localTrack = PlaylistTrack.fromDownloadedItem(existingLocal).let { lt ->
                            if (lt.picUrl.isBlank() && track.picUrl.isNotBlank()) lt.copy(picUrl = track.picUrl) else lt
                        }
                        localTracksToAdd.add(localTrack)
                        reusedLocalCount++
                    } else {
                        if (newlyDownloadedCount > 0) {
                            delay(250L)
                        }
                        val resolved = resolveTrackForDownload(track, currentImport.preferLossless)
                        if (resolved != null) {
                            val song = resolved.song
                            val downloadedItem = downloader.downloadMusicAndAwait(
                                url = resolved.url,
                                songName = song.name.ifBlank { track.name },
                                artist = song.artist.ifBlank { track.artist },
                                albumName = song.albumName.ifBlank { track.albumName },
                                picUrl = song.picUrl.ifBlank { track.picUrl },
                                displayTitle = song.displayFileName,
                                extension = resolved.extension,
                                qualityBadge = resolved.qualityBadge
                            )
                            if (downloadedItem != null) {
                                existingDownloadedByKey[dedupKey] = downloadedItem
                                localTracksToAdd.add(PlaylistTrack.fromDownloadedItem(downloadedItem))
                                newlyDownloadedCount++
                            } else {
                                failedDownloadLabels.add("${track.name}${if (track.artist.isNotBlank()) " - ${track.artist}" else ""}（下载失败）")
                            }
                        } else {
                            failedDownloadLabels.add("${track.name}${if (track.artist.isNotBlank()) " - ${track.artist}" else ""}（无可用下载地址）")
                        }
                    }

                    _uiState.update { state ->
                        state.copy(
                            playlistImport = state.playlistImport.copy(
                                progress = PlaylistImportProgress(
                                    stage = "正在下载到本地",
                                    processed = idx + 1,
                                    total = totalMatched,
                                    matched = localTracksToAdd.size,
                                    currentSongLabel = track.name
                                )
                            )
                        )
                    }
                }

                if (localTracksToAdd.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            playlistImport = it.playlistImport.copy(
                                isImporting = false,
                                progress = null,
                                errorMessage = "已匹配 $totalMatched 首歌曲，但均未能下载到本地，未生成歌单"
                            )
                        )
                    }
                    return@launch
                }

                val targetId = currentImport.targetPlaylistId
                val finalPlaylist: MusicPlaylist = if (targetId != null && _uiState.value.playlists.any { it.id == targetId }) {
                    _uiState.value.playlists.first { it.id == targetId }
                } else {
                    val chosenName = currentImport.customPlaylistName.trim()
                        .ifBlank { result.suggestedName.ifBlank { "导入歌单" } }
                    playlistRepository.createPlaylist(chosenName)
                }

                val added = playlistRepository.addTracksToPlaylist(finalPlaylist.id, localTracksToAdd)
                refreshDownloads(showLoading = false)
                scanLocalMusic()

                val allFailedOrUnmatched = result.unmatchedLabels + failedDownloadLabels
                _uiState.update { state ->
                    state.copy(
                        toastMessage = "已下载并导入 $added 首本地歌曲到「${finalPlaylist.name}」",
                        playlistImport = state.playlistImport.copy(
                            isImporting = false,
                            progress = null,
                            errorMessage = null,
                            completed = PlaylistImportCompleted(
                                playlistId = finalPlaylist.id,
                                playlistName = finalPlaylist.name,
                                sourceLabel = result.sourceLabel,
                                addedCount = added,
                                matchedCount = totalMatched,
                                downloadedCount = newlyDownloadedCount,
                                reusedLocalCount = reusedLocalCount,
                                unmatchedLabels = allFailedOrUnmatched
                            )
                        )
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        playlistImport = it.playlistImport.copy(
                            isImporting = false,
                            progress = null,
                            errorMessage = t.localizedMessage ?: "歌单解析失败，请稍后重试"
                        )
                    )
                }
            }
        }
    }

    fun openImportedPlaylist(playlistId: String) {
        _uiState.update {
            it.copy(
                activeTab = MusicSubTab.PLAYLISTS,
                selectedPlaylistId = playlistId,
                playlistImport = it.playlistImport.copy(visible = false)
            )
        }
    }

    fun downloadImportedPlaylist(playlistId: String, preferLossless: Boolean = false) {
        _uiState.update {
            it.copy(
                activeTab = MusicSubTab.PLAYLISTS,
                selectedPlaylistId = playlistId,
                playlistImport = it.playlistImport.copy(visible = false)
            )
        }
        downloadPlaylist(playlistId, preferLossless = preferLossless)
    }

    fun cancelBatchDownload() {
        batchDownloadJob?.cancel()
        batchDownloadJob = null
        _uiState.update {
            it.copy(
                batchDownload = null,
                toastMessage = "已停止剩余歌曲的批量下载"
            )
        }
        refreshDownloads(showLoading = false)
    }

    fun downloadSinglePlaylistTrack(track: PlaylistTrack, preferLossless: Boolean = false) {
        if (track.isLocal || track.platform == "local") {
            _uiState.update { it.copy(toastMessage = "该歌曲已是本地音频") }
            return
        }
        if (track.platform == "quark") {
            _uiState.update { it.copy(toastMessage = "网盘歌曲请在搜索页打开夸克链接下载") }
            return
        }
        _uiState.update { it.copy(resolvingMessage = "正在解析下载链接：${track.name}...") }
        viewModelScope.launch {
            val resolved = resolveTrackForDownload(track, preferLossless)
            if (resolved != null) {
                runCatching {
                    val song = resolved.song
                    downloader.enqueueMusicDownload(
                        url = resolved.url,
                        songName = song.name.ifBlank { track.name },
                        artist = song.artist.ifBlank { track.artist },
                        albumName = song.albumName.ifBlank { track.albumName },
                        picUrl = song.picUrl.ifBlank { track.picUrl },
                        displayTitle = song.displayFileName,
                        extension = resolved.extension,
                        qualityBadge = resolved.qualityBadge
                    )
                }.onSuccess {
                    _uiState.update {
                        it.copy(
                            resolvingMessage = null,
                            toastMessage = "已开始下载 (${resolved.qualityBadge})：${track.name}"
                        )
                    }
                    refreshDownloads(showLoading = false)
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(
                            resolvingMessage = null,
                            toastMessage = "下载失败：${err.localizedMessage ?: "未知错误"}"
                        )
                    }
                }
            } else {
                _uiState.update {
                    it.copy(
                        resolvingMessage = null,
                        toastMessage = "未能获取到「${track.name}」的可用下载链接"
                    )
                }
            }
        }
    }

    fun downloadPlaylist(playlistId: String, preferLossless: Boolean = false) {
        val playlist = _uiState.value.playlists.firstOrNull { it.id == playlistId } ?: return
        val onlineTracks = playlist.tracks.filter {
            !it.isLocal && it.platform != "local" && it.platform != "quark"
        }
        if (onlineTracks.isEmpty()) {
            _uiState.update { it.copy(toastMessage = "该歌单没有可下载的在线歌曲") }
            return
        }
        if (batchDownloadJob?.isActive == true) {
            _uiState.update { it.copy(toastMessage = "已有批量下载任务正在进行中") }
            return
        }

        batchDownloadJob = viewModelScope.launch {
            val existingDownloadedKeys = runCatching { downloader.getDownloadedMusicList() }
                .getOrDefault(emptyList())
                .filter { it.status == MusicDownloadStatus.COMPLETED || it.status == MusicDownloadStatus.DOWNLOADING }
                .mapTo(HashSet()) { item ->
                    normalizeDownloadKey(item.record.songName, item.record.artist)
                }

            val total = onlineTracks.size
            var processed = 0
            var enqueued = 0
            var skipped = 0
            var failed = 0

            _uiState.update {
                it.copy(
                    batchDownload = BatchDownloadProgress(
                        playlistName = playlist.name,
                        processed = 0,
                        total = total,
                        enqueued = 0,
                        skipped = 0,
                        failed = 0,
                        currentSongName = onlineTracks.first().name
                    )
                )
            }

            try {
                for ((idx, track) in onlineTracks.withIndex()) {
                    _uiState.update {
                        it.copy(
                            batchDownload = BatchDownloadProgress(
                                playlistName = playlist.name,
                                processed = processed,
                                total = total,
                                enqueued = enqueued,
                                skipped = skipped,
                                failed = failed,
                                currentSongName = track.name
                            )
                        )
                    }

                    val dedupKey = normalizeDownloadKey(track.name, track.artist)
                    if (dedupKey in existingDownloadedKeys) {
                        skipped++
                        processed++
                        continue
                    }

                    if (idx > 0) {
                        delay(300L)
                    }

                    val resolved = resolveTrackForDownload(track, preferLossless)
                    if (resolved != null) {
                        val enqOk = runCatching {
                            val song = resolved.song
                            downloader.enqueueMusicDownload(
                                url = resolved.url,
                                songName = song.name.ifBlank { track.name },
                                artist = song.artist.ifBlank { track.artist },
                                albumName = song.albumName.ifBlank { track.albumName },
                                picUrl = song.picUrl.ifBlank { track.picUrl },
                                displayTitle = song.displayFileName,
                                extension = resolved.extension,
                                qualityBadge = resolved.qualityBadge
                            )
                        }.isSuccess
                        if (enqOk) {
                            existingDownloadedKeys.add(dedupKey)
                            enqueued++
                        } else {
                            failed++
                        }
                    } else {
                        failed++
                    }

                    processed++
                    _uiState.update {
                        it.copy(
                            batchDownload = BatchDownloadProgress(
                                playlistName = playlist.name,
                                processed = processed,
                                total = total,
                                enqueued = enqueued,
                                skipped = skipped,
                                failed = failed,
                                currentSongName = track.name
                            )
                        )
                    }
                    if (enqueued == 1 || processed % 3 == 0) {
                        refreshDownloads(showLoading = false)
                    }
                }

                val summaryParts = buildList {
                    if (enqueued > 0) add("已加入下载 $enqueued 首")
                    if (skipped > 0) add("已存在跳过 $skipped 首")
                    if (failed > 0) add("失败 $failed 首")
                }.joinToString("，").ifBlank { "无新增下载" }

                _uiState.update {
                    it.copy(
                        batchDownload = null,
                        toastMessage = "「${playlist.name}」$summaryParts"
                    )
                }
                refreshDownloads(showLoading = false)
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                if (_uiState.value.batchDownload != null) {
                    _uiState.update { it.copy(batchDownload = null) }
                }
            }
        }
    }

    private data class ResolvedDownloadPayload(
        val song: MusicSong,
        val url: String,
        val extension: String,
        val qualityBadge: String
    )

    private suspend fun resolveTrackForDownload(
        track: PlaylistTrack,
        preferLossless: Boolean
    ): ResolvedDownloadPayload? {
        val baseSong = track.toMusicSong()
        val basePlatform = MusicPlatform.entries.firstOrNull { it.id == track.platform }
            ?: if (track.platform == "myhkw") MusicPlatform.MYHKW_WY else MusicPlatform.KUWO

        val preferredQualities = if (preferLossless) {
            listOf(
                MusicQuality("flac", "2000", ""),
                MusicQuality("mp3", "320", ""),
                MusicQuality("mp3", "128", "")
            )
        } else {
            listOf(
                MusicQuality("mp3", "320", ""),
                MusicQuality("mp3", "128", "")
            )
        }

        // 1. Try direct resolution using saved track metadata
        if (track.songId.isNotBlank()) {
            for (q in preferredQualities) {
                if (q.format.equals("flac", ignoreCase = true) && basePlatform != MusicPlatform.KUWO) continue
                val url = runCatching {
                    repository.resolveAudioUrl(
                        song = baseSong,
                        quality = q,
                        activePlatform = basePlatform,
                        allowFallback = !q.format.equals("flac", ignoreCase = true)
                    )
                }.getOrNull()
                if (!url.isNullOrBlank()) {
                    val ext = detectAudioExtension(url, q.fileExtension)
                    val badge = if (ext == "flac") "FLAC" else q.badge
                    return ResolvedDownloadPayload(baseSong, url, ext, badge)
                }
            }
        }

        // 2. Fallback: fresh search by song name + artist across online sources
        val keyword = listOf(track.name, track.artist)
            .filter { it.isNotBlank() && it != "未知歌手" && it != "本地音乐" }
            .joinToString(" ")
            .trim()
        if (keyword.isBlank()) return null

        val fallbackPlatforms = if (preferLossless) {
            listOf(MusicPlatform.KUWO, MusicPlatform.MYHKW_WY, MusicPlatform.MYHKW_KW)
        } else {
            listOf(basePlatform, MusicPlatform.MYHKW_WY, MusicPlatform.KUWO, MusicPlatform.MYHKW_KW)
        }.distinct().filter { it != MusicPlatform.QUARK }

        for (candidatePlatform in fallbackPlatforms) {
            val found = runCatching {
                repository.search(keyword, candidatePlatform, page = 1, size = 5).list
            }.getOrDefault(emptyList())
            val best = found.firstOrNull { it.name.equals(track.name, ignoreCase = true) }
                ?: found.firstOrNull()
                ?: continue

            val candidateQuality = if (preferLossless) {
                best.qualities.firstOrNull { it.format.equals("flac", ignoreCase = true) }
                    ?: best.bestPreviewQuality
                    ?: MusicQuality("mp3", "320", "")
            } else {
                best.bestPreviewQuality ?: MusicQuality("mp3", "320", "")
            }
            val url = runCatching {
                repository.resolveAudioUrl(
                    song = best,
                    quality = candidateQuality,
                    activePlatform = candidatePlatform,
                    allowFallback = true
                )
            }.getOrNull()
            if (!url.isNullOrBlank()) {
                val ext = detectAudioExtension(url, candidateQuality.fileExtension)
                val badge = if (ext == "flac") "FLAC" else candidateQuality.badge
                return ResolvedDownloadPayload(best, url, ext, badge)
            }
        }
        return null
    }

    private fun detectAudioExtension(url: String, fallbackExt: String): String {
        val path = url.substringBefore('?').lowercase()
        return when {
            path.endsWith(".flac") -> "flac"
            path.endsWith(".m4a") -> "m4a"
            path.endsWith(".aac") -> "aac"
            path.endsWith(".ogg") -> "ogg"
            path.endsWith(".wav") -> "wav"
            path.endsWith(".mp3") -> "mp3"
            else -> fallbackExt.lowercase().ifBlank { "mp3" }
        }
    }

    private fun normalizeDownloadKey(songName: String, artist: String): String {
        val n = songName.trim().lowercase().replace(Regex("\\s+"), "")
        val a = artist.trim().lowercase().replace(Regex("\\s+"), "")
        return "$n|$a"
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
