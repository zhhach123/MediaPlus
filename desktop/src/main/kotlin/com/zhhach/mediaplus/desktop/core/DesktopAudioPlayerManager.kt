package com.zhhach.mediaplus.desktop.core

import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.feature.music.data.MusicRepository
import com.zhhach.mediaplus.feature.music.model.LrcLine
import com.zhhach.mediaplus.feature.music.model.LrcParser
import com.zhhach.mediaplus.feature.music.model.MusicPlatform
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
import okhttp3.Request
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import java.io.BufferedInputStream
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.FloatControl
import javax.sound.sampled.SourceDataLine
import kotlin.math.log10
import kotlin.random.Random

enum class DesktopAudioPlayMode(val label: String) {
    ORDER("列表循环"),
    REPEAT_ONE("单曲循环"),
    SHUFFLE("随机播放")
}

data class DesktopAudioState(
    val queue: List<PlaylistTrack> = emptyList(),
    val currentIndex: Int = -1,
    val currentTrack: PlaylistTrack? = null,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val volume: Int = 80,
    val playMode: DesktopAudioPlayMode = DesktopAudioPlayMode.ORDER,
    val lyrics: List<LrcLine> = emptyList(),
    val rawLyric: String = "",
    val error: String? = null
)

/**
 * Full-featured PC audio player with:
 * - Primary engine: libVLC headless audio (supports FLAC / MP3 / M4A / AAC / WAV / OGG / HTTP streams + seeking).
 * - Automatic fallback engine: pure-JVM `javax.sound.sampled` + `mp3spi` + `jflac` when libVLC is absent.
 * - Full queue management, play modes, volume, synced LRC lyrics (online + local `.lrc` sidecar).
 */
class DesktopAudioPlayerManager(
    private val musicRepository: MusicRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(DesktopAudioState())
    val state: StateFlow<DesktopAudioState> = _state.asStateFlow()

    private var vlcFactory: MediaPlayerFactory? = null
    private var vlcPlayer: MediaPlayer? = null

    private var fallbackJob: Job? = null
    @Volatile
    private var fallbackLine: SourceDataLine? = null
    private val fallbackPaused = AtomicBoolean(false)
    private var loadJob: Job? = null

    private val vlcInitLock = Any()
    @Volatile
    private var vlcInitAttempted = false

    private fun ensureVlcAudioPlayer(): MediaPlayer? {
        if (vlcInitAttempted) return vlcPlayer
        synchronized(vlcInitLock) {
            if (vlcInitAttempted) return vlcPlayer
            vlcInitAttempted = true
            if (DesktopVlcSupport.isAvailable()) {
                runCatching {
                    val f = DesktopVlcSupport.createFactory("--no-video", "--quiet")
                    val mp = f.mediaPlayers().newMediaPlayer()
                    mp.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
                        override fun playing(mediaPlayer: MediaPlayer) {
                            _state.update { it.copy(isPlaying = true, isLoading = false, error = null) }
                        }

                        override fun paused(mediaPlayer: MediaPlayer) {
                            _state.update { it.copy(isPlaying = false) }
                        }

                        override fun stopped(mediaPlayer: MediaPlayer) {
                            _state.update { it.copy(isPlaying = false) }
                        }

                        override fun timeChanged(mediaPlayer: MediaPlayer, newTime: Long) {
                            _state.update { it.copy(positionMs = newTime.coerceAtLeast(0L)) }
                        }

                        override fun lengthChanged(mediaPlayer: MediaPlayer, newLength: Long) {
                            _state.update { it.copy(durationMs = newLength.coerceAtLeast(0L)) }
                        }

                        override fun finished(mediaPlayer: MediaPlayer) {
                            scope.launch { onTrackCompleted() }
                        }

                        override fun error(mediaPlayer: MediaPlayer) {
                            _state.update {
                                it.copy(isPlaying = false, isLoading = false, error = "音频播放失败，尝试切换下一首或换平台搜索")
                            }
                        }
                    })
                    vlcFactory = f
                    vlcPlayer = mp
                }
            }
            return vlcPlayer
        }
    }

    fun playQueue(tracks: List<PlaylistTrack>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        val idx = startIndex.coerceIn(0, tracks.lastIndex)
        _state.update {
            it.copy(queue = tracks, currentIndex = idx, currentTrack = tracks[idx], error = null)
        }
        startTrack(tracks[idx])
    }

    fun playSingle(track: PlaylistTrack) {
        val currentQueue = _state.value.queue.toMutableList()
        val existingIdx = currentQueue.indexOfFirst { it.id == track.id }
        if (existingIdx >= 0) {
            currentQueue[existingIdx] = track
            playQueue(currentQueue, existingIdx)
        } else {
            currentQueue.add(0, track)
            playQueue(currentQueue, 0)
        }
    }

    fun playAtIndex(index: Int) {
        val queue = _state.value.queue
        if (index !in queue.indices) return
        _state.update { it.copy(currentIndex = index, currentTrack = queue[index], error = null) }
        startTrack(queue[index])
    }

    fun togglePlayPause() {
        val mp = vlcPlayer
        if (mp != null) {
            if (_state.value.isPlaying) mp.controls().pause() else mp.controls().play()
        } else {
            val paused = !fallbackPaused.get()
            fallbackPaused.set(paused)
            _state.update { it.copy(isPlaying = !paused) }
        }
    }

    fun pause() {
        vlcPlayer?.controls()?.pause()
        fallbackPaused.set(true)
        _state.update { it.copy(isPlaying = false) }
    }

    fun seekTo(positionMs: Long) {
        val target = positionMs.coerceAtLeast(0L)
        vlcPlayer?.controls()?.setTime(target)
        _state.update { it.copy(positionMs = target) }
    }

    fun setVolume(volume: Int) {
        val clamped = volume.coerceIn(0, 100)
        vlcPlayer?.audio()?.setVolume(clamped)
        applyFallbackVolume(clamped)
        _state.update { it.copy(volume = clamped) }
    }

    fun cyclePlayMode() {
        val modes = DesktopAudioPlayMode.entries
        val next = modes[(modes.indexOf(_state.value.playMode) + 1) % modes.size]
        _state.update { it.copy(playMode = next) }
    }

    fun nextTrack() {
        val s = _state.value
        if (s.queue.isEmpty()) return
        val nextIdx = when (s.playMode) {
            DesktopAudioPlayMode.SHUFFLE -> {
                if (s.queue.size <= 1) 0 else Random.nextInt(s.queue.size)
            }
            else -> (s.currentIndex + 1) % s.queue.size
        }
        playAtIndex(nextIdx)
    }

    fun previousTrack() {
        val s = _state.value
        if (s.queue.isEmpty()) return
        val prevIdx = if (s.currentIndex <= 0) s.queue.lastIndex else s.currentIndex - 1
        playAtIndex(prevIdx)
    }

    fun removeFromQueue(index: Int) {
        val s = _state.value
        if (index !in s.queue.indices) return
        val updated = s.queue.toMutableList().apply { removeAt(index) }
        if (updated.isEmpty()) {
            stop()
            _state.update { it.copy(queue = emptyList(), currentIndex = -1, currentTrack = null) }
            return
        }
        val newIndex = when {
            index < s.currentIndex -> s.currentIndex - 1
            index == s.currentIndex -> s.currentIndex.coerceAtMost(updated.lastIndex)
            else -> s.currentIndex
        }
        _state.update { it.copy(queue = updated, currentIndex = newIndex, currentTrack = updated[newIndex]) }
        if (index == s.currentIndex) {
            startTrack(updated[newIndex])
        }
    }

    fun stop() {
        loadJob?.cancel()
        fallbackJob?.cancel()
        runCatching { fallbackLine?.stop(); fallbackLine?.close() }
        fallbackLine = null
        runCatching { vlcPlayer?.controls()?.stop() }
        _state.update { it.copy(isPlaying = false, isLoading = false, positionMs = 0L) }
    }

    private fun onTrackCompleted() {
        val s = _state.value
        if (s.queue.isEmpty()) return
        when (s.playMode) {
            DesktopAudioPlayMode.REPEAT_ONE -> s.currentTrack?.let { startTrack(it) }
            else -> nextTrack()
        }
    }

    private fun startTrack(track: PlaylistTrack) {
        loadJob?.cancel()
        fallbackJob?.cancel()
        runCatching { fallbackLine?.stop(); fallbackLine?.close() }
        fallbackLine = null
        fallbackPaused.set(false)

        _state.update {
            it.copy(
                currentTrack = track,
                isLoading = true,
                isPlaying = false,
                positionMs = 0L,
                durationMs = track.durationMs,
                lyrics = emptyList(),
                rawLyric = "",
                error = null
            )
        }

        // Load lyrics in parallel
        scope.launch { loadLyricsForTrack(track) }

        loadJob = scope.launch {
            val resolvedUrl = resolvePlayableSource(track)
            if (resolvedUrl.isNullOrBlank()) {
                _state.update {
                    it.copy(isLoading = false, isPlaying = false, error = "未能解析到可播放音频地址")
                }
                return@launch
            }

            val mp = ensureVlcAudioPlayer()
            if (mp != null) {
                runCatching {
                    mp.media().play(resolvedUrl, ":http-user-agent=${HttpClient.DEFAULT_USER_AGENT}")
                    mp.audio().setVolume(_state.value.volume)
                }.onFailure { err ->
                    _state.update { it.copy(isLoading = false, error = "播放失败：${err.message}") }
                }
            } else {
                startJavaSoundFallback(resolvedUrl)
            }
        }
    }

    private suspend fun resolvePlayableSource(track: PlaylistTrack): String? {
        if (track.uri.isNotBlank()) {
            val localFile = File(track.uri)
            if (localFile.isFile) return localFile.absolutePath
            if (track.uri.startsWith("http://", true) || track.uri.startsWith("https://", true)) {
                return track.uri
            }
        }
        if (track.isLocal) return null
        val song = track.toMusicSong()
        val platform = MusicPlatform.entries.firstOrNull { it.id == track.platform } ?: MusicPlatform.KUWO
        val quality = song.bestPreviewQuality ?: song.qualities.firstOrNull()
            ?: com.zhhach.mediaplus.feature.music.model.MusicQuality(format = "mp3", bitrate = "320", size = "")
        return runCatching {
            musicRepository.resolveAudioUrl(song, quality, platform)
        }.getOrNull()
    }

    private suspend fun loadLyricsForTrack(track: PlaylistTrack) {
        // 1. Check local sidecar `.lrc`
        if (track.uri.isNotBlank()) {
            val audioFile = File(track.uri)
            if (audioFile.isFile) {
                val lrcFile = File(audioFile.parentFile, audioFile.nameWithoutExtension + ".lrc")
                if (lrcFile.isFile) {
                    val raw = runCatching { lrcFile.readText(Charsets.UTF_8) }.getOrDefault("")
                    if (raw.isNotBlank()) {
                        _state.update { it.copy(rawLyric = raw, lyrics = LrcParser.parse(raw)) }
                        return
                    }
                }
            }
        }
        // 2. Fetch online lyric if online song
        if (!track.isLocal && track.platform != "local") {
            val platform = MusicPlatform.entries.firstOrNull { it.id == track.platform } ?: MusicPlatform.KUWO
            val raw = runCatching {
                musicRepository.getLyric(track.toMusicSong(), platform)
            }.getOrDefault("")
            if (raw.isNotBlank() && _state.value.currentTrack?.id == track.id) {
                _state.update { it.copy(rawLyric = raw, lyrics = LrcParser.parse(raw)) }
            }
        }
    }

    private fun startJavaSoundFallback(source: String) {
        fallbackJob = scope.launch {
            runCatching {
                val inputStream = if (source.startsWith("http://", true) || source.startsWith("https://", true)) {
                    val req = Request.Builder()
                        .url(source)
                        .header("User-Agent", HttpClient.DEFAULT_USER_AGENT)
                        .build()
                    val resp = HttpClient.client.newCall(req).execute()
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    BufferedInputStream(resp.body!!.byteStream())
                } else {
                    BufferedInputStream(File(source).inputStream())
                }

                inputStream.use { rawIn ->
                    val audioIn = AudioSystem.getAudioInputStream(rawIn)
                    val baseFormat = audioIn.format
                    val decodedFormat = AudioFormat(
                        AudioFormat.Encoding.PCM_SIGNED,
                        baseFormat.sampleRate,
                        16,
                        baseFormat.channels,
                        baseFormat.channels * 2,
                        baseFormat.sampleRate,
                        false
                    )
                    AudioSystem.getAudioInputStream(decodedFormat, audioIn).use { decodedIn ->
                        val info = DataLine.Info(SourceDataLine::class.java, decodedFormat)
                        val line = AudioSystem.getLine(info) as SourceDataLine
                        line.open(decodedFormat)
                        fallbackLine = line
                        applyFallbackVolume(_state.value.volume)
                        line.start()
                        _state.update { it.copy(isLoading = false, isPlaying = true, error = null) }

                        val buf = ByteArray(8192)
                        var totalBytes = 0L
                        val bytesPerMs = (decodedFormat.sampleRate * decodedFormat.frameSize / 1000.0).coerceAtLeast(1.0)
                        while (isActive) {
                            if (fallbackPaused.get()) {
                                delay(80)
                                continue
                            }
                            val read = decodedIn.read(buf, 0, buf.size)
                            if (read < 0) break
                            if (read > 0) {
                                line.write(buf, 0, read)
                                totalBytes += read
                                _state.update { it.copy(positionMs = (totalBytes / bytesPerMs).toLong()) }
                            }
                        }
                        line.drain()
                        line.stop()
                        line.close()
                        fallbackLine = null
                        if (isActive) onTrackCompleted()
                    }
                }
            }.onFailure { err ->
                if (isActive) {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            isPlaying = false,
                            error = "内置音频解码不支持该格式（${err.message}），安装 VLC 后支持全格式无损播放"
                        )
                    }
                }
            }
        }
    }

    private fun applyFallbackVolume(volume: Int) {
        val line = fallbackLine ?: return
        runCatching {
            if (line.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                val ctrl = line.getControl(FloatControl.Type.MASTER_GAIN) as FloatControl
                val fraction = (volume / 100f).coerceIn(0.0001f, 1f)
                val db = (20.0 * log10(fraction.toDouble())).toFloat()
                    .coerceIn(ctrl.minimum, ctrl.maximum)
                ctrl.value = db
            }
        }
    }

    fun release() {
        stop()
        runCatching { vlcPlayer?.release() }
        runCatching { vlcFactory?.release() }
        vlcPlayer = null
        vlcFactory = null
    }
}
