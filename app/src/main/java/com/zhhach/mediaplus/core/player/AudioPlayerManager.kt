package com.zhhach.mediaplus.core.player

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.zhhach.mediaplus.feature.music.model.LrcLine
import com.zhhach.mediaplus.feature.music.model.LrcParser
import com.zhhach.mediaplus.feature.music.model.MusicSong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class AudioPlaybackState(
    val currentSong: MusicSong? = null,
    val streamUrl: String = "",
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val lyrics: List<LrcLine> = emptyList(),
    val error: String? = null
)

class AudioPlayerManager(appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val player: ExoPlayer = ExoPlayer.Builder(appContext).build().apply {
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

    private val _state = MutableStateFlow(AudioPlaybackState())
    val state: StateFlow<AudioPlaybackState> = _state.asStateFlow()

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

    fun playSong(song: MusicSong, url: String, rawLrc: String = "") {
        scope.launch {
            val parsedLyrics = if (rawLrc.isNotBlank()) LrcParser.parse(rawLrc) else emptyList()
            _state.update {
                it.copy(
                    currentSong = song,
                    streamUrl = url,
                    isBuffering = true,
                    positionMs = 0L,
                    durationMs = 0L,
                    lyrics = parsedLyrics,
                    error = null
                )
            }
            player.setMediaItem(MediaItem.fromUri(url))
            player.prepare()
            player.playWhenReady = true
        }
    }

    fun updateLyrics(songId: String, rawLrc: String) {
        if (_state.value.currentSong?.requestSongId == songId) {
            _state.update { it.copy(lyrics = LrcParser.parse(rawLrc)) }
        }
    }

    fun togglePlayPause() {
        scope.launch {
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
        scope.launch {
            player.stop()
            player.clearMediaItems()
            _state.value = AudioPlaybackState()
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    fun release() {
        player.release()
    }
}
