package com.zhhach.mediaplus.desktop.core

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.WString
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import com.sun.jna.win32.StdCallLibrary
import com.zhhach.mediaplus.core.network.HttpClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import uk.co.caprica.vlcj.binding.support.runtime.RuntimeUtil
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.factory.discovery.NativeDiscovery
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer
import uk.co.caprica.vlcj.player.embedded.videosurface.CallbackVideoSurface
import uk.co.caprica.vlcj.player.embedded.videosurface.VideoSurfaceAdapters
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormatCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.RenderCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.format.RV32BufferFormat
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

private interface WinKernel32DllDir : StdCallLibrary {
    fun SetDllDirectoryW(lpPathName: WString?): Boolean
}

object DesktopVlcSupport {
    private val checked = AtomicBoolean(false)
    @Volatile
    private var available: Boolean = false
    @Volatile
    private var archMismatch: Boolean = false
    @Volatile
    private var detectedDir: String? = null
    @Volatile
    private var statusMessage: String = "尚未检测 libVLC"

    fun isAvailable(): Boolean {
        ensureDiscovered()
        return available
    }

    fun isArchMismatch(): Boolean {
        ensureDiscovered()
        return archMismatch
    }

    fun getStatusMessage(): String {
        ensureDiscovered()
        return statusMessage
    }

    fun getDownloadUrl(): String = when {
        DesktopPlatform.isWindows -> "https://download.videolan.org/pub/videolan/vlc/last/win64/"
        else -> "https://www.videolan.org/vlc/"
    }

    @Synchronized
    fun refresh(): Boolean {
        checked.set(false)
        available = false
        archMismatch = false
        detectedDir = null
        return ensureDiscovered()
    }

    fun createFactory(vararg libvlcArgs: String): MediaPlayerFactory {
        ensureDiscovered()
        // Pass null NativeDiscovery to avoid vlcj's slow recursive directory scan on Windows
        return MediaPlayerFactory(null as NativeDiscovery?, *libvlcArgs)
    }

    private fun readWindowsPeMachine(dllFile: File): Int? = runCatching {
        RandomAccessFile(dllFile, "r").use { raf ->
            if (raf.length() < 0x44) return@use null
            raf.seek(0x3C)
            val b0 = raf.read()
            val b1 = raf.read()
            val b2 = raf.read()
            val b3 = raf.read()
            val peOffset = (b0 and 0xFF) or ((b1 and 0xFF) shl 8) or ((b2 and 0xFF) shl 16) or ((b3 and 0xFF) shl 24)
            if (peOffset < 0 || peOffset + 6L > raf.length()) return@use null
            raf.seek(peOffset.toLong())
            if (raf.read() != 'P'.code || raf.read() != 'E'.code || raf.read() != 0 || raf.read() != 0) {
                return@use null
            }
            val m0 = raf.read()
            val m1 = raf.read()
            (m0 and 0xFF) or ((m1 and 0xFF) shl 8)
        }
    }.getOrNull()

    private fun expectedWindowsPeMachine(): Int {
        val arch = System.getProperty("os.arch").orEmpty().lowercase()
        return when {
            "aarch64" in arch || "arm64" in arch -> 0xAA64
            "64" in arch -> 0x8664
            else -> 0x014C
        }
    }

    private fun readWinRegistryVlcDir(keyPath: String): String? = runCatching {
        if (Advapi32Util.registryValueExists(WinReg.HKEY_LOCAL_MACHINE, keyPath, "InstallDir")) {
            Advapi32Util.registryGetStringValue(WinReg.HKEY_LOCAL_MACHINE, keyPath, "InstallDir")
                ?.trim()?.trimEnd('\\', '/')?.takeIf { it.isNotBlank() }
        } else null
    }.getOrNull()

    @Synchronized
    fun ensureDiscovered(): Boolean {
        if (checked.get()) return available
        checked.set(true)

        val libFileName = when {
            DesktopPlatform.isWindows -> "libvlc.dll"
            DesktopPlatform.isMac -> "libvlc.dylib"
            else -> "libvlc.so"
        }

        // Fast O(1) direct path & Windows Registry check — NEVER call vlcj's NativeDiscovery().discover(),
        // which recursively scans large directories on Windows and can stall startup for minutes.
        val candidateDirs = buildList {
            System.getenv("VLC_PATH")?.takeIf { it.isNotBlank() }?.let { add(it) }
            if (DesktopPlatform.isWindows) {
                readWinRegistryVlcDir("SOFTWARE\\VideoLAN\\VLC")?.let { add(it) }
                val pf = System.getenv("ProgramFiles") ?: "C:\\Program Files"
                add("$pf\\VideoLAN\\VLC")
                add("C:\\Program Files\\VideoLAN\\VLC")
                add("D:\\Program Files\\VideoLAN\\VLC")
                add("D:\\VideoLAN\\VLC")
                add("D:\\VLC")
                add("E:\\Program Files\\VideoLAN\\VLC")
                add("E:\\VLC")
                readWinRegistryVlcDir("SOFTWARE\\WOW6432Node\\VideoLAN\\VLC")?.let { add(it) }
                val pf86 = System.getenv("ProgramFiles(x86)") ?: "C:\\Program Files (x86)"
                add("$pf86\\VideoLAN\\VLC")
                add("C:\\Program Files (x86)\\VideoLAN\\VLC")
            } else if (DesktopPlatform.isMac) {
                add("/Applications/VLC.app/Contents/MacOS/lib")
                add("/opt/homebrew/lib")
                add("/usr/local/lib")
            } else {
                add("/usr/lib")
                add("/usr/lib/x86_64-linux-gnu")
                add("/usr/lib64")
            }
        }.distinct()

        var matchedDir: String? = null
        var mismatchDir: String? = null
        val expectedMachine = if (DesktopPlatform.isWindows) expectedWindowsPeMachine() else 0

        for (dirPath in candidateDirs) {
            val dir = File(dirPath)
            if (!dir.isDirectory) continue
            val libFile = File(dir, libFileName)
            val exists = libFile.isFile ||
                (DesktopPlatform.isLinux && dir.list()?.any { it.startsWith("libvlc.so") } == true)
            if (!exists) continue

            if (DesktopPlatform.isWindows) {
                val machine = readWindowsPeMachine(libFile)
                if (machine != null && machine != expectedMachine) {
                    if (mismatchDir == null) mismatchDir = dirPath
                    continue
                }
            }
            matchedDir = dirPath
            break
        }

        if (matchedDir != null) {
            runCatching {
                NativeLibrary.addSearchPath(RuntimeUtil.getLibVlcLibraryName(), matchedDir)
                NativeLibrary.addSearchPath(RuntimeUtil.getLibVlcCoreLibraryName(), matchedDir)
                if (DesktopPlatform.isWindows) {
                    // Add VLC dir to Windows DLL search path so libvlc.dll can resolve libvlccore.dll and plugins
                    runCatching {
                        Native.load("kernel32", WinKernel32DllDir::class.java)
                            .SetDllDirectoryW(WString(matchedDir))
                    }
                    val prev = System.getProperty("jna.library.path").orEmpty()
                    val combined = if (prev.isBlank()) matchedDir else "$matchedDir${File.pathSeparator}$prev"
                    System.setProperty("jna.library.path", combined)
                }
            }
            detectedDir = matchedDir
            available = true
            archMismatch = false
            statusMessage = "已就绪 (内置 64 位 libVLC 渲染引擎 · $matchedDir)"
        } else if (mismatchDir != null) {
            available = false
            archMismatch = true
            statusMessage = "检测到 32 位 VLC（$mismatchDir），MediaPlus PC 为 64 位程序无法加载 32 位运行库，请安装 64 位版 VLC（win64）"
        } else {
            available = false
            archMismatch = false
            statusMessage = "未检测到 64 位 VLC 运行库（安装 64 位 VLC 后自动启用窗口内嵌播放，也可直接使用外部播放器）"
        }
        return available
    }
}

data class DesktopVideoState(
    val isVlcAvailable: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val bufferingPercent: Float = 0f,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val volume: Int = 85,
    val isMuted: Boolean = false,
    val playbackRate: Float = 1.0f,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val isEnded: Boolean = false,
    val error: String? = null
)

/**
 * Composable-friendly embedded video controller using vlcj's [CallbackVideoSurface].
 * Renders decoded RV32 frames into Compose [ImageBitmap]s so Compose controls, source drawer,
 * speed-test badges, and dialogs render cleanly on top without AWT/Swing heavyweight clipping.
 */
class DesktopVideoController {
    private val _frame = MutableStateFlow<ImageBitmap?>(null)
    val frame: StateFlow<ImageBitmap?> = _frame.asStateFlow()

    private val _state = MutableStateFlow(
        DesktopVideoState(isVlcAvailable = DesktopVlcSupport.isAvailable())
    )
    val state: StateFlow<DesktopVideoState> = _state.asStateFlow()

    private var factory: MediaPlayerFactory? = null
    private var mediaPlayer: EmbeddedMediaPlayer? = null
    private val renderLock = Any()
    private var byteArrayBuffer: ByteArray = ByteArray(0)
    private var currentWidth = 0
    private var currentHeight = 0
    @Volatile
    private var pendingSeekMs: Long = 0L
    private val released = AtomicBoolean(false)

    init {
        if (DesktopVlcSupport.isAvailable()) {
            initVlc()
        }
    }

    fun retryInit(): Boolean {
        if (mediaPlayer != null) return true
        if (!DesktopVlcSupport.refresh()) {
            _state.update {
                it.copy(isVlcAvailable = false, error = DesktopVlcSupport.getStatusMessage())
            }
            return false
        }
        initVlc()
        return mediaPlayer != null
    }

    private fun initVlc() {
        runCatching {
            val f = DesktopVlcSupport.createFactory(
                "--no-video-title-show",
                "--no-snapshot-preview",
                "--quiet",
                "--network-caching=1500"
            )
            val mp = f.mediaPlayers().newEmbeddedMediaPlayer()
            val surface = CallbackVideoSurface(
                object : BufferFormatCallback {
                    override fun getBufferFormat(sourceWidth: Int, sourceHeight: Int): BufferFormat {
                        val w = sourceWidth.coerceAtLeast(2)
                        val h = sourceHeight.coerceAtLeast(2)
                        synchronized(renderLock) {
                            currentWidth = w
                            currentHeight = h
                            byteArrayBuffer = ByteArray(w * h * 4)
                        }
                        _state.update { it.copy(videoWidth = w, videoHeight = h) }
                        return RV32BufferFormat(w, h)
                    }

                    override fun newFormatSize(
                        bufferWidth: Int,
                        bufferHeight: Int,
                        displayWidth: Int,
                        displayHeight: Int
                    ) = Unit

                    override fun allocatedBuffers(buffers: Array<out ByteBuffer>) = Unit
                },
                object : RenderCallback {
                    override fun lock(mediaPlayer: MediaPlayer) = Unit
                    override fun unlock(mediaPlayer: MediaPlayer) = Unit
                    override fun display(
                        mediaPlayer: MediaPlayer,
                        nativeBuffers: Array<out ByteBuffer>,
                        bufferFormat: BufferFormat,
                        displayWidth: Int,
                        displayHeight: Int
                    ) {
                        if (released.get()) return
                        val buf = nativeBuffers.firstOrNull() ?: return
                        synchronized(renderLock) {
                            val w = currentWidth
                            val h = currentHeight
                            val needed = w * h * 4
                            if (w <= 0 || h <= 0 || byteArrayBuffer.size < needed || buf.remaining() < needed) {
                                return
                            }
                            buf.duplicate().get(byteArrayBuffer, 0, needed)
                            val bmp = Bitmap()
                            val info = ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
                            bmp.allocPixels(info)
                            bmp.installPixels(info, byteArrayBuffer.copyOf(), w * 4)
                            _frame.value = bmp.asComposeImageBitmap()
                        }
                    }
                },
                true,
                VideoSurfaceAdapters.getVideoSurfaceAdapter()
            )
            mp.videoSurface().set(surface)
            mp.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
                override fun playing(mediaPlayer: MediaPlayer) {
                    val seekTarget = pendingSeekMs
                    if (seekTarget > 0L) {
                        pendingSeekMs = 0L
                        runCatching { mediaPlayer.controls().setTime(seekTarget) }
                    }
                    _state.update {
                        it.copy(isPlaying = true, isBuffering = false, isEnded = false, error = null)
                    }
                }

                override fun paused(mediaPlayer: MediaPlayer) {
                    _state.update { it.copy(isPlaying = false) }
                }

                override fun stopped(mediaPlayer: MediaPlayer) {
                    _state.update { it.copy(isPlaying = false, isBuffering = false) }
                }

                override fun buffering(mediaPlayer: MediaPlayer, newCache: Float) {
                    _state.update {
                        it.copy(isBuffering = newCache < 99.5f, bufferingPercent = newCache)
                    }
                }

                override fun timeChanged(mediaPlayer: MediaPlayer, newTime: Long) {
                    _state.update { it.copy(positionMs = newTime.coerceAtLeast(0L)) }
                }

                override fun lengthChanged(mediaPlayer: MediaPlayer, newLength: Long) {
                    _state.update { it.copy(durationMs = newLength.coerceAtLeast(0L)) }
                }

                override fun finished(mediaPlayer: MediaPlayer) {
                    _state.update { it.copy(isPlaying = false, isEnded = true) }
                }

                override fun error(mediaPlayer: MediaPlayer) {
                    _state.update {
                        it.copy(
                            isPlaying = false,
                            isBuffering = false,
                            error = "内置播放器解码失败，请尝试切换其他线路或点击「外部播放」"
                        )
                    }
                }
            })
            factory = f
            mediaPlayer = mp
            _state.update { it.copy(isVlcAvailable = true) }
        }.onFailure { err ->
            _state.update {
                it.copy(
                    isVlcAvailable = false,
                    error = "初始化 libVLC 失败：${err.message ?: "请确认已安装 VLC 或使用外部播放器"}"
                )
            }
        }
    }

    fun play(
        url: String,
        headers: Map<String, String> = emptyMap(),
        startPositionMs: Long = 0L
    ) {
        val mp = mediaPlayer
        if (mp == null) {
            _state.update {
                it.copy(
                    isVlcAvailable = false,
                    error = DesktopVlcSupport.getStatusMessage()
                )
            }
            return
        }
        pendingSeekMs = startPositionMs.coerceAtLeast(0L)
        _state.update {
            it.copy(
                isBuffering = true,
                isEnded = false,
                error = null,
                positionMs = startPositionMs.coerceAtLeast(0L)
            )
        }
        val options = buildList {
            val ua = headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
                ?: HttpClient.DEFAULT_USER_AGENT
            add(":http-user-agent=$ua")
            headers.entries.firstOrNull { it.key.equals("Referer", true) }?.value
                ?.takeIf { it.isNotBlank() }
                ?.let { add(":http-referrer=$it") }
            add(":network-caching=1500")
        }
        runCatching {
            mp.media().play(url, *options.toTypedArray())
            mp.audio().setVolume(_state.value.volume)
            mp.controls().setRate(_state.value.playbackRate)
        }.onFailure { err ->
            _state.update {
                it.copy(isBuffering = false, error = "播放启动失败：${err.message}")
            }
        }
    }

    fun togglePlayPause() {
        val mp = mediaPlayer ?: return
        if (_state.value.isPlaying) {
            mp.controls().pause()
        } else {
            mp.controls().play()
        }
    }

    fun pause() {
        mediaPlayer?.controls()?.pause()
    }

    fun seekTo(positionMs: Long) {
        val target = positionMs.coerceAtLeast(0L)
        mediaPlayer?.controls()?.setTime(target)
        _state.update { it.copy(positionMs = target) }
    }

    fun seekBy(deltaMs: Long) {
        val cur = _state.value.positionMs
        val dur = _state.value.durationMs
        val next = (cur + deltaMs).coerceIn(0L, if (dur > 0L) dur else Long.MAX_VALUE)
        seekTo(next)
    }

    fun setVolume(volume: Int) {
        val clamped = volume.coerceIn(0, 100)
        mediaPlayer?.audio()?.setVolume(clamped)
        _state.update { it.copy(volume = clamped, isMuted = clamped == 0) }
    }

    fun toggleMute() {
        val mp = mediaPlayer ?: return
        val nextMuted = !_state.value.isMuted
        mp.audio().isMute = nextMuted
        _state.update { it.copy(isMuted = nextMuted) }
    }

    fun setPlaybackRate(rate: Float) {
        val clamped = rate.coerceIn(0.5f, 3.0f)
        mediaPlayer?.controls()?.setRate(clamped)
        _state.update { it.copy(playbackRate = clamped) }
    }

    fun stop() {
        runCatching { mediaPlayer?.controls()?.stop() }
        _state.update { it.copy(isPlaying = false, isBuffering = false) }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        runCatching { mediaPlayer?.controls()?.stop() }
        runCatching { mediaPlayer?.release() }
        runCatching { factory?.release() }
        mediaPlayer = null
        factory = null
        _frame.value = null
    }
}
