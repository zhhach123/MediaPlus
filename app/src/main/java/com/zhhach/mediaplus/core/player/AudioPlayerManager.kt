package com.zhhach.mediaplus.core.player

import android.content.ComponentName
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.zhhach.mediaplus.MediaPlusApp
import com.zhhach.mediaplus.feature.music.model.LrcLine
import com.zhhach.mediaplus.feature.music.model.LrcParser
import com.zhhach.mediaplus.feature.music.model.MusicPlatform
import com.zhhach.mediaplus.feature.music.model.MusicSong
import com.zhhach.mediaplus.feature.music.model.PlaylistTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

enum class AudioPlayMode(val label: String) {
    SEQUENTIAL("顺序播放"),
    REPEAT_ALL("列表循环"),
    REPEAT_ONE("单曲循环"),
    SHUFFLE("随机播放");

    fun next(): AudioPlayMode {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

data class AudioPlaybackState(
    val currentSong: MusicSong? = null,
    val currentTrack: PlaylistTrack? = null,
    val streamUrl: String = "",
    val queue: List<PlaylistTrack> = emptyList(),
    val currentIndex: Int = -1,
    val queueTitle: String = "",
    val playMode: AudioPlayMode = AudioPlayMode.REPEAT_ALL,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val lyrics: List<LrcLine> = emptyList(),
    val error: String? = null
)

class AudioPlayerManager(private val appContext: Context) {

    companion object {
        private const val PREFS_NAME = "audio_player_prefs"
        private const val KEY_PLAY_MODE = "play_mode"
    }

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val shuffleHistory = ArrayDeque<Int>()
    private var loadTrackJob: Job? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null

    private val savedMode = run {
        val raw = prefs.getString(KEY_PLAY_MODE, AudioPlayMode.REPEAT_ALL.name)
        AudioPlayMode.entries.firstOrNull { it.name == raw } ?: AudioPlayMode.REPEAT_ALL
    }

    private val _state = MutableStateFlow(AudioPlaybackState(playMode = savedMode))
    val state: StateFlow<AudioPlaybackState> = _state.asStateFlow()

    val player: ExoPlayer = ExoPlayer.Builder(appContext)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            /* handleAudioFocus = */ true
        )
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build()
        .apply {
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    _state.update { it.copy(isPlaying = isPlaying) }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    _state.update {
                        it.copy(
                            isBuffering = playbackState == Player.STATE_BUFFERING,
                            durationMs = duration.coerceAtLeast(0L)
                        )
                    }
                    if (playbackState == Player.STATE_ENDED) {
                        handleTrackEnded()
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    _state.update {
                        it.copy(
                            isPlaying = false,
                            isBuffering = false,
                            error = "音频播放失败: ${error.localizedMessage ?: error.errorCodeName}"
                        )
                    }
                }
            })
        }

    init {
        scope.launch {
            while (isActive) {
                if (player.isPlaying) {
                    _state.update {
                        it.copy(
                            positionMs = player.currentPosition.coerceAtLeast(0L),
                            durationMs = player.duration.coerceAtLeast(0L)
                        )
                    }
                }
                delay(400)
            }
        }
    }

    /**
     * Binds to [MediaPlaybackService] via Media3 [MediaController] so the service runs as a
     * foreground `mediaPlayback` service with notification bar & lockscreen controls and background keep-alive.
     */
    private fun ensureMediaSessionServiceConnected() {
        if (controllerFuture != null) return
        runCatching {
            val token = SessionToken(appContext, ComponentName(appContext, MediaPlaybackService::class.java))
            val future = MediaController.Builder(appContext, token).buildAsync()
            controllerFuture = future
            future.addListener({
                runCatching { future.get() }.onFailure {
                    controllerFuture = null
                }
            }, ContextCompat.getMainExecutor(appContext))
        }.onFailure {
            controllerFuture = null
        }
    }

    fun playSong(song: MusicSong, url: String, rawLrc: String = "") {
        val track = PlaylistTrack.fromMusicSong(song, resolvedUri = url)
        playQueue(
            tracks = listOf(track),
            startIndex = 0,
            queueTitle = "单曲播放",
            initialLrc = rawLrc
        )
    }

    fun playQueue(
        tracks: List<PlaylistTrack>,
        startIndex: Int = 0,
        queueTitle: String = "播放列表",
        initialLrc: String = ""
    ) {
        if (tracks.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        shuffleHistory.clear()
        _state.update {
            it.copy(
                queue = tracks,
                currentIndex = safeIndex,
                queueTitle = queueTitle,
                error = null
            )
        }
        playIndexInternal(safeIndex, recordHistory = false, initialLrc = initialLrc)
    }

    fun playQueueIndex(index: Int) {
        val queue = _state.value.queue
        if (index !in queue.indices) return
        playIndexInternal(index, recordHistory = true)
    }

    fun removeFromQueue(index: Int) {
        val current = _state.value
        val queue = current.queue
        if (index !in queue.indices) return
        val updated = queue.toMutableList().apply { removeAt(index) }
        if (updated.isEmpty()) {
            stopAndClear()
            return
        }
        when {
            index < current.currentIndex -> {
                _state.update { it.copy(queue = updated, currentIndex = current.currentIndex - 1) }
            }

            index == current.currentIndex -> {
                val nextIdx = index.coerceAtMost(updated.lastIndex)
                _state.update { it.copy(queue = updated, currentIndex = nextIdx) }
                playIndexInternal(nextIdx, recordHistory = false)
            }

            else -> {
                _state.update { it.copy(queue = updated) }
            }
        }
    }

    fun cyclePlayMode(): AudioPlayMode {
        val next = _state.value.playMode.next()
        setPlayMode(next)
        return next
    }

    fun setPlayMode(mode: AudioPlayMode) {
        prefs.edit { putString(KEY_PLAY_MODE, mode.name) }
        _state.update { it.copy(playMode = mode) }
    }

    fun canSkipNext(): Boolean {
        val current = _state.value
        if (current.queue.isEmpty()) return false
        return when (current.playMode) {
            AudioPlayMode.SEQUENTIAL -> current.currentIndex in 0 until current.queue.lastIndex
            AudioPlayMode.REPEAT_ALL, AudioPlayMode.REPEAT_ONE, AudioPlayMode.SHUFFLE -> current.queue.isNotEmpty()
        }
    }

    fun canSkipPrevious(): Boolean {
        return _state.value.queue.isNotEmpty()
    }

    fun skipToNext(userInitiated: Boolean = true) {
        scope.launch {
            val current = _state.value
            val queue = current.queue
            if (queue.isEmpty()) return@launch

            val nextIndex = when (current.playMode) {
                AudioPlayMode.REPEAT_ONE -> {
                    if (userInitiated && queue.size > 1) {
                        (current.currentIndex + 1) % queue.size
                    } else {
                        current.currentIndex.coerceIn(0, queue.lastIndex)
                    }
                }

                AudioPlayMode.SEQUENTIAL -> {
                    val candidate = current.currentIndex + 1
                    if (candidate in queue.indices) {
                        candidate
                    } else if (userInitiated) {
                        0
                    } else {
                        return@launch
                    }
                }

                AudioPlayMode.REPEAT_ALL -> {
                    (current.currentIndex + 1) % queue.size
                }

                AudioPlayMode.SHUFFLE -> {
                    pickNextShuffleIndex(queue.size, current.currentIndex)
                }
            }
            playIndexInternal(nextIndex, recordHistory = true)
        }
    }

    fun skipToPrevious() {
        scope.launch {
            val current = _state.value
            val queue = current.queue
            if (queue.isEmpty()) return@launch

            // If more than 5 seconds in, restart current song when queue has only 1 track
            if (queue.size == 1) {
                player.seekTo(0L)
                player.play()
                return@launch
            }

            val prevIndex = if (current.playMode == AudioPlayMode.SHUFFLE && shuffleHistory.isNotEmpty()) {
                shuffleHistory.removeLast().coerceIn(0, queue.lastIndex)
            } else {
                val candidate = current.currentIndex - 1
                if (candidate >= 0) candidate else queue.lastIndex
            }
            playIndexInternal(prevIndex, recordHistory = false)
        }
    }

    private fun handleTrackEnded() {
        val current = _state.value
        val queue = current.queue
        if (queue.isEmpty()) return

        when (current.playMode) {
            AudioPlayMode.REPEAT_ONE -> {
                player.seekTo(0L)
                player.play()
            }

            AudioPlayMode.SEQUENTIAL -> {
                val next = current.currentIndex + 1
                if (next in queue.indices) {
                    playIndexInternal(next, recordHistory = true)
                } else {
                    _state.update { it.copy(isPlaying = false, positionMs = it.durationMs) }
                }
            }

            AudioPlayMode.REPEAT_ALL -> {
                val next = (current.currentIndex + 1) % queue.size
                playIndexInternal(next, recordHistory = true)
            }

            AudioPlayMode.SHUFFLE -> {
                val next = pickNextShuffleIndex(queue.size, current.currentIndex)
                playIndexInternal(next, recordHistory = true)
            }
        }
    }

    private fun pickNextShuffleIndex(size: Int, currentIndex: Int): Int {
        if (size <= 1) return 0
        var candidate = Random.nextInt(size)
        if (candidate == currentIndex) {
            candidate = (candidate + 1 + Random.nextInt(size - 1)) % size
        }
        return candidate
    }

    private fun playIndexInternal(
        index: Int,
        recordHistory: Boolean,
        initialLrc: String = ""
    ) {
        val current = _state.value
        val queue = current.queue
        if (index !in queue.indices) return
        if (recordHistory && current.currentIndex in queue.indices && current.currentIndex != index) {
            shuffleHistory.addLast(current.currentIndex)
            while (shuffleHistory.size > 30) shuffleHistory.removeFirst()
        }

        val track = queue[index]
        val song = track.toMusicSong()

        loadTrackJob?.cancel()
        loadTrackJob = scope.launch {
            ensureMediaSessionServiceConnected()
            val initialLyrics = if (initialLrc.isNotBlank()) LrcParser.parse(initialLrc) else emptyList()
            _state.update {
                it.copy(
                    currentSong = song,
                    currentTrack = track,
                    currentIndex = index,
                    streamUrl = track.uri,
                    isBuffering = true,
                    positionMs = 0L,
                    durationMs = track.durationMs.coerceAtLeast(0L),
                    lyrics = initialLyrics,
                    error = null
                )
            }

            val resolvedUrl = resolvePlayableUri(track, song)
            if (resolvedUrl.isNullOrBlank()) {
                _state.update {
                    it.copy(
                        isBuffering = false,
                        isPlaying = false,
                        error = "无法解析「${track.name}」的播放地址"
                    )
                }
                return@launch
            }

            val metadata = MediaMetadata.Builder()
                .setTitle(track.name)
                .setArtist(track.artist.ifBlank { if (track.isLocal) "本地音乐" else "MediaPlus" })
                .setAlbumTitle(track.albumName.ifBlank { current.queueTitle })
                .apply {
                    if (track.picUrl.isNotBlank()) {
                        runCatching { setArtworkUri(track.picUrl.toUri()) }
                    }
                }
                .build()

            val mediaItem = MediaItem.Builder()
                .setMediaId(track.id)
                .setUri(resolvedUrl)
                .setMediaMetadata(metadata)
                .build()

            _state.update { it.copy(streamUrl = resolvedUrl) }
            player.setMediaItem(mediaItem)
            player.prepare()
            player.playWhenReady = true

            // Load lyrics asynchronously if not already provided
            if (initialLrc.isBlank()) {
                launch {
                    val lrcText = fetchLyricsForTrack(track, song)
                    if (lrcText.isNotBlank()) {
                        updateLyrics(song.requestSongId, lrcText)
                    }
                }
            }
        }
    }

    private suspend fun resolvePlayableUri(track: PlaylistTrack, song: MusicSong): String? {
        if (track.uri.isNotBlank()) return track.uri
        if (track.isLocal) return null
        return withContext(Dispatchers.IO) {
            val repo = MediaPlusApp.getInstance().musicRepository
            val platform = MusicPlatform.entries.firstOrNull { it.id == track.platform }
                ?: if (track.platform == "myhkw") MusicPlatform.MYHKW_WY else MusicPlatform.KUWO
            val quality = song.bestPreviewQuality

            // 1. Try direct resolution with saved songId/sign
            if (track.songId.isNotBlank() && quality != null) {
                val direct = runCatching {
                    repo.resolveAudioUrl(song, quality, platform, allowFallback = true)
                }.getOrNull()
                if (!direct.isNullOrBlank()) return@withContext direct
            }

            // 2. Fallback: re-search by song name + artist (handles expired sign/time on saved playlists)
            val keyword = listOf(track.name, track.artist)
                .filter { it.isNotBlank() && it != "未知歌手" && it != "本地音乐" }
                .joinToString(" ")
                .trim()
            if (keyword.isBlank()) return@withContext null

            val fallbackPlatforms = listOf(platform, MusicPlatform.MYHKW_WY, MusicPlatform.KUWO, MusicPlatform.MYHKW_KW)
                .distinct()
                .filter { it != MusicPlatform.QUARK }

            for (candidatePlatform in fallbackPlatforms) {
                val found = runCatching {
                    repo.search(keyword, candidatePlatform, page = 1, size = 5).list
                }.getOrDefault(emptyList())
                val best = found.firstOrNull {
                    it.name.equals(track.name, ignoreCase = true)
                } ?: found.firstOrNull() ?: continue
                val bestQuality = best.bestPreviewQuality ?: continue
                val resolved = runCatching {
                    repo.resolveAudioUrl(best, bestQuality, candidatePlatform, allowFallback = true)
                }.getOrNull()
                if (!resolved.isNullOrBlank()) return@withContext resolved
            }
            null
        }
    }

    private suspend fun fetchLyricsForTrack(track: PlaylistTrack, song: MusicSong): String {
        return withContext(Dispatchers.IO) {
            if (track.isLocal) {
                val fileName = track.fileName.ifBlank { track.name }
                runCatching {
                    MediaPlusApp.getInstance().appDownloadManager.readLocalLyricFor(fileName)
                }.getOrDefault("")
            } else {
                val repo = MediaPlusApp.getInstance().musicRepository
                val platform = MusicPlatform.entries.firstOrNull { it.id == track.platform }
                    ?: if (track.platform == "myhkw") MusicPlatform.MYHKW_WY else MusicPlatform.KUWO
                runCatching { repo.getLyric(song, platform) }.getOrDefault("")
            }
        }
    }

    fun updateLyrics(songId: String, rawLrc: String) {
        if (_state.value.currentSong?.requestSongId == songId) {
            _state.update { it.copy(lyrics = LrcParser.parse(rawLrc)) }
        }
    }

    fun togglePlayPause() {
        scope.launch {
            ensureMediaSessionServiceConnected()
            if (player.isPlaying) {
                player.pause()
            } else {
                if (player.playbackState == Player.STATE_ENDED) {
                    player.seekTo(0)
                }
                player.play()
            }
        }
    }

    fun pause() {
        scope.launch { player.pause() }
    }

    fun seekTo(positionMs: Long) {
        scope.launch {
            player.seekTo(positionMs.coerceAtLeast(0L))
            _state.update { it.copy(positionMs = positionMs.coerceAtLeast(0L)) }
        }
    }

    fun stopAndClear() {
        loadTrackJob?.cancel()
        shuffleHistory.clear()
        scope.launch {
            player.stop()
            player.clearMediaItems()
            _state.update {
                AudioPlaybackState(playMode = it.playMode)
            }
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    fun release() {
        loadTrackJob?.cancel()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        player.release()
    }
}
