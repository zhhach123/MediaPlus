package com.zhhach.mediaplus.feature.player

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.ScreenShare
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.zhhach.mediaplus.MediaPlusApp
import com.zhhach.mediaplus.core.cast.DlnaCastState
import com.zhhach.mediaplus.core.cast.DlnaDevice
import com.zhhach.mediaplus.core.download.VideoCacheStatus
import com.zhhach.mediaplus.core.download.VideoCacheTask
import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.core.player.AdFilteringHlsPlaylistParserFactory
import com.zhhach.mediaplus.core.player.M3u8AdFilterPrefs
import com.zhhach.mediaplus.core.player.M3u8AdFilterResult
import com.zhhach.mediaplus.core.util.FormatUtil
import com.zhhach.mediaplus.ui.theme.LocalIsTv
import com.zhhach.mediaplus.ui.theme.tvFocusRing
import com.zhhach.mediaplus.feature.movie.model.TorrentTask
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

data class VideoPlayRequest(
    val title: String,
    val url: String,
    val referer: String = "",
    val torrentInfoHash: String? = null
)

@OptIn(UnstableApi::class)
private enum class VideoResizeMode(
    val label: String,
    val description: String,
    val mode: Int
) {
    FIT("适应", "等比完整显示", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    ZOOM("铺满", "等比放大无黑边", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
    FILL("拉伸", "全屏拉伸填充", AspectRatioFrameLayout.RESIZE_MODE_FILL);

    fun next(): VideoResizeMode {
        val list = entries
        return list[(ordinal + 1) % list.size]
    }
}

private enum class GestureTrackMode {
    NONE, SEEK, BRIGHTNESS, VOLUME
}

private sealed interface PlayerHudState {
    data class Seek(
        val targetMs: Long,
        val durationMs: Long,
        val deltaSeconds: Long
    ) : PlayerHudState

    data class Brightness(val fraction: Float) : PlayerHudState
    data class Volume(val fraction: Float) : PlayerHudState
    data class FlashMessage(val text: String, val isPauseIcon: Boolean? = null) : PlayerHudState
}

private const val PLAYER_PREFS_NAME = "video_player_prefs"
private const val KEY_RESIZE_MODE = "video_resize_mode"

@kotlin.OptIn(ExperimentalLayoutApi::class)
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    request: VideoPlayRequest,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val density = LocalDensity.current
    val app = MediaPlusApp.getInstance()
    val dlnaCastManager = app.dlnaCastManager
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    val playerPrefs = remember(context) {
        context.getSharedPreferences(PLAYER_PREFS_NAME, Context.MODE_PRIVATE)
    }

    val isTv = LocalIsTv.current
    val rootFocusRequester = remember { FocusRequester() }
    val playPauseFocusRequester = remember { FocusRequester() }

    var isFullscreen by remember { mutableStateOf(isTv) }
    var isLocked by remember { mutableStateOf(false) }
    var showControls by remember { mutableStateOf(true) }
    var controlsTick by remember { mutableIntStateOf(0) }
    var resizeMode by remember {
        val saved = playerPrefs.getString(KEY_RESIZE_MODE, VideoResizeMode.FIT.name)
        val initial = VideoResizeMode.entries.firstOrNull { it.name == saved } ?: VideoResizeMode.FIT
        mutableStateOf(initial)
    }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var showSpeedMenu by remember { mutableStateOf(false) }
    var showCastDialog by remember { mutableStateOf(false) }

    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var currentPosMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isSliderScrubbing by remember { mutableStateOf(false) }
    var sliderScrubPosMs by remember { mutableFloatStateOf(0f) }

    var activeHud by remember { mutableStateOf<PlayerHudState?>(null) }
    var flashNonce by remember { mutableIntStateOf(0) }

    var errorMessage by remember { mutableStateOf<String?>(null) }
    var adFilterEnabled by remember { mutableStateOf(M3u8AdFilterPrefs.isEnabled(context)) }
    var filteredAdResult by remember(request.url, adFilterEnabled) {
        mutableStateOf<M3u8AdFilterResult?>(null)
    }

    val isHlsStream = remember(request.url) {
        request.url.contains(".m3u8", ignoreCase = true)
    }
    val canOfflineCache = remember(request.url, request.torrentInfoHash) {
        request.torrentInfoHash == null &&
            (request.url.startsWith("http://") || request.url.startsWith("https://")) &&
            !request.url.startsWith("http://127.0.0.1") &&
            !request.url.startsWith("http://localhost")
    }

    val castState by dlnaCastManager.state.collectAsState()
    val torrentTasks by app.torrentEngine.tasks.collectAsState()
    val videoCacheTasks by app.videoCacheDownloadManager.tasks.collectAsState()
    val activeCacheTask: VideoCacheTask? = remember(videoCacheTasks, request.url) {
        videoCacheTasks.firstOrNull {
            it.sourceUrl == request.url && it.status != VideoCacheStatus.CANCELED
        }
    }
    val activeTorrent: TorrentTask? = remember(torrentTasks, request.torrentInfoHash) {
        request.torrentInfoHash?.let { hash ->
            torrentTasks.firstOrNull { it.infoHash.equals(hash, ignoreCase = true) }
        }
    }

    fun showFlashMessage(text: String, isPauseIcon: Boolean? = null) {
        activeHud = PlayerHudState.FlashMessage(text, isPauseIcon)
        flashNonce++
    }

    fun cycleResizeMode() {
        val next = resizeMode.next()
        resizeMode = next
        playerPrefs.edit { putString(KEY_RESIZE_MODE, next.name) }
        controlsTick++
        showFlashMessage("画面：${next.label}（${next.description}）")
    }

    // Press system back in fullscreen -> exit fullscreen first
    BackHandler(enabled = isFullscreen) {
        isLocked = false
        isFullscreen = false
    }

    LaunchedEffect(Unit) {
        app.audioPlayerManager.pause()
    }

    // Auto-dismiss transient flash HUD (play/pause & aspect ratio banner)
    LaunchedEffect(flashNonce) {
        if (flashNonce > 0) {
            delay(1150L)
            if (activeHud is PlayerHudState.FlashMessage) {
                activeHud = null
            }
        }
    }

    // Auto-hide controls overlay after 4s of inactivity while playing
    LaunchedEffect(showControls, controlsTick, isPlaying, isSliderScrubbing, showSpeedMenu, showCastDialog) {
        if (showControls && isPlaying && !isSliderScrubbing && !showSpeedMenu && !showCastDialog) {
            delay(4000L)
            showControls = false
        }
    }

    // Capture original bar appearance BEFORE fullscreen effect modifies it, then restore on exit
    DisposableEffect(Unit) {
        val window = activity?.window
        val origController = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val origLightStatus = origController?.isAppearanceLightStatusBars
        val origLightNav = origController?.isAppearanceLightNavigationBars
        onDispose {
            if (activity != null) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                val win = activity.window
                val attrs = win.attributes
                attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                win.attributes = attrs
                val controller = WindowCompat.getInsetsController(win, win.decorView)
                if (origLightStatus != null) controller.isAppearanceLightStatusBars = origLightStatus
                if (origLightNav != null) controller.isAppearanceLightNavigationBars = origLightNav
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Manage orientation, display cutout mode & immersive system bars
    DisposableEffect(isFullscreen) {
        val window = activity?.window
        val originalCutoutMode = window?.attributes?.layoutInDisplayCutoutMode
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
            if (isFullscreen) {
                if (!isTv) {
                    activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
                WindowCompat.setDecorFitsSystemWindows(window, false)
                val attrs = window.attributes
                attrs.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                window.attributes = attrs
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                isLocked = false
                if (!isTv) {
                    // Actively return to portrait on phones so exiting fullscreen never stalls in landscape
                    activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (window != null && originalCutoutMode != null && isFullscreen) {
                val attrs = window.attributes
                attrs.layoutInDisplayCutoutMode = originalCutoutMode
                window.attributes = attrs
            }
        }
    }

    // Re-hide system bars whenever controls auto-hide in fullscreen
    LaunchedEffect(isFullscreen, showControls) {
        if (isFullscreen && !showControls && activity != null) {
            val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    val exoPlayer = remember(request.url, request.referer, adFilterEnabled) {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(HttpClient.DEFAULT_USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(20_000)
            .setReadTimeoutMs(30_000)
            .apply {
                if (request.referer.isNotBlank()) {
                    setDefaultRequestProperties(mapOf("Referer" to request.referer))
                }
            }
        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
        val mediaItem = MediaItem.fromUri(request.url)

        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .apply {
                addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(playing: Boolean) {
                        isPlaying = playing
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        isBuffering = playbackState == Player.STATE_BUFFERING
                        if (duration > 0L) {
                            durationMs = duration
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        isBuffering = false
                        errorMessage = "视频播放出错: ${error.localizedMessage ?: error.errorCodeName}"
                    }
                })
                if (isHlsStream && adFilterEnabled) {
                    val hlsFactory = HlsMediaSource.Factory(dataSourceFactory)
                        .setPlaylistParserFactory(
                            AdFilteringHlsPlaylistParserFactory(
                                isEnabled = { adFilterEnabled },
                                onAdsFiltered = { res -> filteredAdResult = res }
                            )
                        )
                    setMediaSource(hlsFactory.createMediaSource(mediaItem))
                } else {
                    setMediaItem(mediaItem)
                }
                prepare()
                playWhenReady = true
            }
    }

    // Poll playback position smoothly for bottom progress bar
    LaunchedEffect(exoPlayer) {
        while (isActive) {
            if (!isSliderScrubbing) {
                currentPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            }
            val dur = exoPlayer.duration
            if (dur > 0L) {
                durationMs = dur
            }
            isPlaying = exoPlayer.isPlaying
            delay(350L)
        }
    }

    // Pause local player automatically while casting to TV
    LaunchedEffect(castState.isCasting, castState.isConnecting) {
        if (castState.isCasting || castState.isConnecting) {
            exoPlayer.pause()
        }
    }

    LaunchedEffect(playbackSpeed) {
        exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed)
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            exoPlayer.release()
        }
    }

    val sideEdgeGuardPx = with(density) { 22.dp.toPx() }
    val topBottomEdgeGuardPx = with(density) { (if (isFullscreen) 30.dp else 16.dp).toPx() }
    val dragSlopPx = with(density) { 10.dp.toPx() }

    LaunchedEffect(showControls, isTv) {
        if (!showControls) {
            runCatching { rootFocusRequester.requestFocus() }
        } else if (isTv && !isLocked && !castState.isCasting && !castState.isConnecting) {
            delay(80)
            runCatching { playPauseFocusRequester.requestFocus() }
        }
    }

    fun seekByRemote(deltaMs: Long) {
        val total = exoPlayer.duration.takeIf { it > 0L } ?: durationMs
        val target = (exoPlayer.currentPosition + deltaMs).coerceIn(0L, total.coerceAtLeast(0L))
        exoPlayer.seekTo(target)
        currentPosMs = target
        activeHud = PlayerHudState.Seek(
            targetMs = target,
            durationMs = total,
            deltaSeconds = deltaMs / 1000L
        )
        flashNonce++
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (showCastDialog || showSpeedMenu || castState.isCasting) return@onPreviewKeyEvent false
                when (keyEvent.key) {
                    Key.MediaPlayPause, Key.Spacebar -> {
                        if (exoPlayer.isPlaying) {
                            exoPlayer.pause()
                            showFlashMessage("已暂停", isPauseIcon = true)
                        } else {
                            exoPlayer.play()
                            showFlashMessage("继续播放", isPauseIcon = false)
                        }
                        controlsTick++
                        true
                    }

                    Key.MediaPlay -> {
                        exoPlayer.play()
                        showFlashMessage("继续播放", isPauseIcon = false)
                        controlsTick++
                        true
                    }

                    Key.MediaPause -> {
                        exoPlayer.pause()
                        showFlashMessage("已暂停", isPauseIcon = true)
                        controlsTick++
                        true
                    }

                    Key.MediaRewind -> {
                        seekByRemote(-10_000L)
                        true
                    }

                    Key.MediaFastForward -> {
                        seekByRemote(10_000L)
                        true
                    }

                    Key.DirectionLeft -> {
                        if (!showControls || isLocked) {
                            seekByRemote(-10_000L)
                            true
                        } else {
                            controlsTick++
                            false
                        }
                    }

                    Key.DirectionRight -> {
                        if (!showControls || isLocked) {
                            seekByRemote(10_000L)
                            true
                        } else {
                            controlsTick++
                            false
                        }
                    }

                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        if (!showControls) {
                            if (exoPlayer.isPlaying) {
                                exoPlayer.pause()
                                showFlashMessage("已暂停", isPauseIcon = true)
                            } else {
                                exoPlayer.play()
                                showFlashMessage("继续播放", isPauseIcon = false)
                            }
                            showControls = true
                            controlsTick++
                            true
                        } else {
                            controlsTick++
                            false
                        }
                    }

                    Key.DirectionUp, Key.DirectionDown, Key.Menu -> {
                        if (!showControls) {
                            showControls = true
                            controlsTick++
                            true
                        } else {
                            controlsTick++
                            false
                        }
                    }

                    else -> false
                }
            }
    ) {
        // Bound non-fullscreen height strictly to viewport height so landscape/split-screen/rotation frames
        // never overflow above y = 0 or clip the top/bottom control bars.
        val portraitVideoHeight = (maxWidth * 9f / 16f)
            .coerceAtMost(maxHeight * 0.56f)
            .coerceAtLeast(180.dp)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (!isFullscreen) Modifier.statusBarsPadding() else Modifier)
        ) {
            // Video viewport — full-bleed in fullscreen, bounded 16:9 in portrait; controls overlay on top and auto-hide
            Box(
                modifier = (if (isFullscreen) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier
                        .fillMaxWidth()
                        .height(portraitVideoHeight)
                }).clipToBounds(),
                contentAlignment = Alignment.Center
            ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = false
                        keepScreenOn = true
                        this.resizeMode = resizeMode.mode
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                },
                update = { view ->
                    view.player = exoPlayer
                    view.useController = false
                    if (view.resizeMode != resizeMode.mode) {
                        view.resizeMode = resizeMode.mode
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            // Gesture layer: single-tap controls toggle, double-tap play/pause,
            // horizontal swipe seek, left-side vertical brightness, right-side vertical volume
            if (!castState.isCasting && !castState.isConnecting && errorMessage == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(exoPlayer, isLocked) {
                            detectTapGestures(
                                onTap = {
                                    showControls = !showControls
                                    if (showControls) controlsTick++
                                },
                                onDoubleTap = {
                                    if (isLocked) {
                                        showControls = true
                                        controlsTick++
                                        return@detectTapGestures
                                    }
                                    if (exoPlayer.isPlaying) {
                                        exoPlayer.pause()
                                        showFlashMessage("已暂停", isPauseIcon = true)
                                    } else {
                                        exoPlayer.play()
                                        showFlashMessage("继续播放", isPauseIcon = false)
                                    }
                                }
                            )
                        }
                        .pointerInput(exoPlayer, isLocked, isFullscreen) {
                            if (isLocked) return@pointerInput

                            var mode = GestureTrackMode.NONE
                            var ignoreGesture = false
                            var startX = 0f
                            var accDx = 0f
                            var accDy = 0f
                            var seekOriginMs = 0L
                            var seekDurationMs = 0L
                            var seekTargetMs = -1L
                            var currentBrightness = 0.5f
                            var currentVolumeFraction = 0.5f
                            var maxVolume = 15

                            detectDragGestures(
                                onDragStart = { offset ->
                                    mode = GestureTrackMode.NONE
                                    startX = offset.x
                                    accDx = 0f
                                    accDy = 0f
                                    seekTargetMs = -1L
                                    ignoreGesture =
                                        offset.x < sideEdgeGuardPx ||
                                        offset.x > size.width - sideEdgeGuardPx ||
                                        offset.y < topBottomEdgeGuardPx ||
                                        offset.y > size.height - topBottomEdgeGuardPx
                                },
                                onDrag = { change, dragAmount ->
                                    if (ignoreGesture) return@detectDragGestures
                                    change.consume()
                                    accDx += dragAmount.x
                                    accDy += dragAmount.y

                                    if (mode == GestureTrackMode.NONE) {
                                        if (abs(accDx) < dragSlopPx && abs(accDy) < dragSlopPx) {
                                            return@detectDragGestures
                                        }
                                        if (abs(accDx) > abs(accDy)) {
                                            val dur = exoPlayer.duration
                                            if (dur > 0L) {
                                                mode = GestureTrackMode.SEEK
                                                seekOriginMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                                                seekDurationMs = dur
                                                seekTargetMs = seekOriginMs
                                            } else {
                                                ignoreGesture = true
                                                return@detectDragGestures
                                            }
                                        } else if (startX < size.width / 2f) {
                                            mode = GestureTrackMode.BRIGHTNESS
                                            currentBrightness = readCurrentBrightness(activity, context)
                                        } else {
                                            mode = GestureTrackMode.VOLUME
                                            maxVolume = audioManager
                                                .getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                                .coerceAtLeast(1)
                                            val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                            currentVolumeFraction = (curVol.toFloat() / maxVolume).coerceIn(0f, 1f)
                                        }
                                    }

                                    when (mode) {
                                        GestureTrackMode.SEEK -> {
                                            val widthF = size.width.coerceAtLeast(1).toFloat()
                                            val spanMs = (seekDurationMs * 0.28f).coerceIn(60_000f, 180_000f)
                                            val deltaMs = (accDx / widthF * spanMs).toLong()
                                            val target = (seekOriginMs + deltaMs).coerceIn(0L, seekDurationMs)
                                            seekTargetMs = target
                                            activeHud = PlayerHudState.Seek(
                                                targetMs = target,
                                                durationMs = seekDurationMs,
                                                deltaSeconds = (target - seekOriginMs) / 1000L
                                            )
                                        }

                                        GestureTrackMode.BRIGHTNESS -> {
                                            val heightF = (size.height.coerceAtLeast(1) * 0.68f)
                                            val delta = -dragAmount.y / heightF
                                            currentBrightness = (currentBrightness + delta).coerceIn(0.02f, 1f)
                                            activity?.window?.let { win ->
                                                val attrs = win.attributes
                                                attrs.screenBrightness = currentBrightness
                                                win.attributes = attrs
                                            }
                                            activeHud = PlayerHudState.Brightness(currentBrightness)
                                        }

                                        GestureTrackMode.VOLUME -> {
                                            val heightF = (size.height.coerceAtLeast(1) * 0.68f)
                                            val delta = -dragAmount.y / heightF
                                            currentVolumeFraction = (currentVolumeFraction + delta).coerceIn(0f, 1f)
                                            val targetStep = (currentVolumeFraction * maxVolume)
                                                .roundToInt()
                                                .coerceIn(0, maxVolume)
                                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetStep, 0)
                                            activeHud = PlayerHudState.Volume(currentVolumeFraction)
                                        }

                                        GestureTrackMode.NONE -> Unit
                                    }
                                },
                                onDragEnd = {
                                    if (mode == GestureTrackMode.SEEK && seekTargetMs >= 0L) {
                                        exoPlayer.seekTo(seekTargetMs)
                                        currentPosMs = seekTargetMs
                                    }
                                    if (activeHud !is PlayerHudState.FlashMessage) {
                                        activeHud = null
                                    }
                                    mode = GestureTrackMode.NONE
                                },
                                onDragCancel = {
                                    if (activeHud !is PlayerHudState.FlashMessage) {
                                        activeHud = null
                                    }
                                    mode = GestureTrackMode.NONE
                                }
                            )
                        }
                )
            }

            // Center gesture / flash HUD (seek / brightness / volume / aspect mode)
            activeHud?.let { hud ->
                PlayerGestureHud(hud = hud)
            }

            // Auto-hiding Top Control Overlay
            androidx.compose.animation.AnimatedVisibility(
                visible = showControls && !isLocked && !castState.isCasting && !castState.isConnecting,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent)
                            )
                        )
                        .then(if (isFullscreen) Modifier.displayCutoutPadding() else Modifier)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            if (isFullscreen && !isTv) isFullscreen = false else onBack()
                        },
                        modifier = Modifier.tvFocusRing(
                            shape = CircleShape,
                            focusBorderColor = Color.White,
                            includeChildFocus = true
                        )
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回",
                            tint = Color.White
                        )
                    }
                    Text(
                        text = request.title,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    // Aspect ratio / screen fill switcher
                    Surface(
                        color = Color.White.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .padding(horizontal = 2.dp)
                            .tvFocusRing(shape = RoundedCornerShape(8.dp), focusBorderColor = Color.White)
                            .clickable { cycleResizeMode() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AspectRatio,
                                contentDescription = "画面比例",
                                tint = Color.White,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = resizeMode.label,
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            controlsTick++
                            showCastDialog = true
                            dlnaCastManager.startDiscovery()
                        },
                        modifier = Modifier.tvFocusRing(
                            shape = CircleShape,
                            focusBorderColor = Color.White,
                            includeChildFocus = true
                        )
                    ) {
                        Icon(
                            imageVector = if (castState.isCasting) {
                                Icons.Rounded.CastConnected
                            } else {
                                Icons.Rounded.Cast
                            },
                            contentDescription = "投屏到电视",
                            tint = if (castState.isCasting) MaterialTheme.colorScheme.primary else Color.White
                        )
                    }
                    Box {
                        IconButton(
                            onClick = {
                                controlsTick++
                                showSpeedMenu = true
                            },
                            modifier = Modifier.tvFocusRing(
                                shape = CircleShape,
                                focusBorderColor = Color.White,
                                includeChildFocus = true
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = "倍速",
                                tint = Color.White
                            )
                        }
                        DropdownMenu(
                            expanded = showSpeedMenu,
                            onDismissRequest = { showSpeedMenu = false }
                        ) {
                            listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { speed ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = "${speed}x",
                                            fontWeight = if (speed == playbackSpeed) FontWeight.Bold else FontWeight.Normal,
                                            color = if (speed == playbackSpeed) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            }
                                        )
                                    },
                                    onClick = {
                                        playbackSpeed = speed
                                        showSpeedMenu = false
                                        controlsTick++
                                        showFlashMessage("倍速：${speed}x")
                                    }
                                )
                            }
                        }
                    }
                    IconButton(onClick = {
                        runCatching {
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(request.url.toUri(), "video/*")
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        }
                    }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = "外部播放器",
                            tint = Color.White
                        )
                    }
                }
            }

            // Screen lock button on left edge in fullscreen
            androidx.compose.animation.AnimatedVisibility(
                visible = isFullscreen && showControls && !castState.isCasting && !castState.isConnecting,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .displayCutoutPadding()
                    .padding(start = 14.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.55f),
                    modifier = Modifier.clickable {
                        isLocked = !isLocked
                        controlsTick++
                        showFlashMessage(if (isLocked) "已锁定屏幕手势" else "已解锁屏幕手势")
                    }
                ) {
                    Icon(
                        imageVector = if (isLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                        contentDescription = if (isLocked) "解锁" else "锁屏",
                        tint = Color.White,
                        modifier = Modifier
                            .padding(10.dp)
                            .size(20.dp)
                    )
                }
            }

            // Auto-hiding Bottom Control Overlay (Play/Pause, Progress Slider, Time, Fullscreen)
            androidx.compose.animation.AnimatedVisibility(
                visible = showControls && !isLocked && !castState.isCasting && !castState.isConnecting,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f))
                            )
                        )
                        .then(if (isFullscreen) Modifier.displayCutoutPadding() else Modifier)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            controlsTick++
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        },
                        modifier = Modifier
                            .focusRequester(playPauseFocusRequester)
                            .tvFocusRing(
                                shape = CircleShape,
                                focusBorderColor = Color.White,
                                includeChildFocus = true
                            )
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "暂停" else "播放",
                            tint = Color.White
                        )
                    }

                    val displayPos = if (isSliderScrubbing) sliderScrubPosMs.toLong() else currentPosMs
                    Text(
                        text = formatTimeMs(displayPos),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall
                    )

                    Slider(
                        value = if (durationMs > 0L) {
                            displayPos.coerceIn(0L, durationMs).toFloat()
                        } else {
                            0f
                        },
                        onValueChange = { value ->
                            isSliderScrubbing = true
                            sliderScrubPosMs = value
                            controlsTick++
                        },
                        onValueChangeFinished = {
                            val target = sliderScrubPosMs.toLong().coerceIn(0L, durationMs.coerceAtLeast(0L))
                            exoPlayer.seekTo(target)
                            currentPosMs = target
                            isSliderScrubbing = false
                            controlsTick++
                        },
                        valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
                        enabled = durationMs > 0L,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = Color.White.copy(alpha = 0.35f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 6.dp)
                            .height(28.dp)
                    )

                    Text(
                        text = formatTimeMs(durationMs),
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.labelSmall
                    )

                    IconButton(
                        onClick = {
                            controlsTick++
                            isFullscreen = !isFullscreen
                        },
                        modifier = Modifier.tvFocusRing(
                            shape = CircleShape,
                            focusBorderColor = Color.White,
                            includeChildFocus = true
                        )
                    ) {
                        Icon(
                            imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                            contentDescription = if (isFullscreen) "退出全屏" else "全屏",
                            tint = Color.White
                        )
                    }
                }
            }

            // DLNA Connecting / Casting / Buffering / Error overlays
            if (castState.isConnecting) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.85f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(color = Color.White)
                        Text(
                            text = castState.statusMessage ?: "正在推送到电视...",
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            } else if (castState.isCasting && castState.activeDevice != null) {
                DlnaCastingOverlay(
                    castState = castState,
                    onTogglePlayPause = {
                        if (castState.isPlaying) dlnaCastManager.pause() else dlnaCastManager.play()
                    },
                    onSeekBy = { deltaMs -> dlnaCastManager.seekBy(deltaMs) },
                    onSeekTo = { targetMs -> dlnaCastManager.seekTo(targetMs) },
                    onSwitchDevice = {
                        showCastDialog = true
                        dlnaCastManager.startDiscovery()
                    },
                    onExitCast = {
                        val resumePos = castState.positionMs
                        dlnaCastManager.stopCasting()
                        if (resumePos > 0L) {
                            exoPlayer.seekTo(resumePos)
                        }
                        exoPlayer.play()
                    }
                )
            } else if (isBuffering && errorMessage == null && activeHud == null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color.White)
                    if (activeTorrent != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            color = Color.Black.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = "边下边播缓冲中 · ${FormatUtil.formatSpeed(activeTorrent.downloadRateBps)} · ${activeTorrent.numPeers} 节点",
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            if (!castState.isCasting && !castState.isConnecting) {
                errorMessage?.let { err ->
                    Surface(
                        color = Color.Black.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(err, color = Color(0xFFFF8A80), style = MaterialTheme.typography.bodyMedium)
                            Spacer(modifier = Modifier.height(12.dp))
                            AssistChip(
                                onClick = {
                                    errorMessage = null
                                    isBuffering = true
                                    exoPlayer.prepare()
                                    exoPlayer.play()
                                },
                                label = { Text("重新加载", color = Color.White) },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = MaterialTheme.colorScheme.primary
                                )
                            )
                        }
                    }
                }
            }
        }

        // Info panel below player when in portrait mode
        if (!isFullscreen) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(MaterialTheme.colorScheme.background)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = request.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AssistChip(
                        onClick = { cycleResizeMode() },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.AspectRatio,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        label = { Text("画面: ${resizeMode.label}") }
                    )
                    AssistChip(
                        onClick = {
                            showCastDialog = true
                            dlnaCastManager.startDiscovery()
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (castState.isCasting) Icons.Rounded.CastConnected else Icons.Rounded.Tv,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        label = {
                            Text(
                                if (castState.isCasting && castState.activeDevice != null) {
                                    "已投屏: ${castState.activeDevice!!.friendlyName}"
                                } else {
                                    "投屏到电视 (DLNA)"
                                }
                            )
                        }
                    )
                    if (canOfflineCache) {
                        val cacheStatus = activeCacheTask?.status
                        AssistChip(
                            onClick = {
                                when (cacheStatus) {
                                    VideoCacheStatus.COMPLETED -> {
                                        Toast.makeText(
                                            context,
                                            "已缓存至：${activeCacheTask.displayPath}",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }

                                    VideoCacheStatus.PARSING,
                                    VideoCacheStatus.DOWNLOADING,
                                    VideoCacheStatus.MERGING -> {
                                        Toast.makeText(
                                            context,
                                            "正在后台缓存中 (${(activeCacheTask.progress * 100).toInt()}%)，可在「影视 → 下载/缓存」查看",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }

                                    else -> {
                                        app.videoCacheDownloadManager.enqueueDownload(
                                            title = request.title,
                                            url = request.url,
                                            referer = request.referer
                                        )
                                        Toast.makeText(
                                            context,
                                            "开始离线缓存，保存至：${app.videoCacheDownloadManager.getDisplayPath()}",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (cacheStatus == VideoCacheStatus.COMPLETED) {
                                        Icons.Rounded.CheckCircle
                                    } else {
                                        Icons.Rounded.Download
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            label = {
                                Text(
                                    when (cacheStatus) {
                                        VideoCacheStatus.PARSING -> "解析缓存中..."
                                        VideoCacheStatus.DOWNLOADING -> "缓存 ${(activeCacheTask.progress * 100).toInt()}%"
                                        VideoCacheStatus.MERGING -> "合并保存中..."
                                        VideoCacheStatus.COMPLETED -> "已缓存"
                                        VideoCacheStatus.FAILED -> "重试缓存"
                                        else -> "离线缓存"
                                    }
                                )
                            },
                            colors = if (cacheStatus == VideoCacheStatus.COMPLETED) {
                                AssistChipDefaults.assistChipColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    labelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    leadingIconContentColor = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                AssistChipDefaults.assistChipColors()
                            }
                        )
                    }
                    if (isHlsStream) {
                        AssistChip(
                            onClick = {
                                val next = !adFilterEnabled
                                adFilterEnabled = next
                                M3u8AdFilterPrefs.setEnabled(context, next)
                                Toast.makeText(
                                    context,
                                    if (next) "已开启 M3U8 智能去广告" else "已关闭 M3U8 去广告",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Block,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            label = {
                                Text(if (adFilterEnabled) "去广告: 开" else "去广告: 关")
                            },
                            colors = if (adFilterEnabled) {
                                AssistChipDefaults.assistChipColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    labelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    leadingIconContentColor = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                AssistChipDefaults.assistChipColors()
                            }
                        )
                    }
                }

                activeCacheTask?.takeIf {
                    it.status == VideoCacheStatus.PARSING ||
                        it.status == VideoCacheStatus.DOWNLOADING ||
                        it.status == VideoCacheStatus.MERGING
                }?.let { cacheTask ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "离线缓存 · ${cacheTask.status.label} ${(cacheTask.progress * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                IconButton(
                                    onClick = { app.videoCacheDownloadManager.cancelTask(cacheTask.id) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "取消缓存",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            LinearProgressIndicator(
                                progress = { cacheTask.progress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            val detailLine = buildString {
                                if (cacheTask.totalSegments > 0) {
                                    append("分片 ${cacheTask.downloadedSegments}/${cacheTask.totalSegments}")
                                }
                                if (cacheTask.downloadedBytes > 0L) {
                                    if (isNotEmpty()) append(" · ")
                                    append(FormatUtil.formatFileSize(cacheTask.downloadedBytes))
                                }
                                if (cacheTask.speedBps > 0L) {
                                    if (isNotEmpty()) append(" · ")
                                    append(FormatUtil.formatSpeed(cacheTask.speedBps))
                                }
                            }
                            if (detailLine.isNotBlank()) {
                                Text(
                                    text = detailLine,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                filteredAdResult?.takeIf { it.hasRemovals }?.let { adRes ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "已智能剔除 ${adRes.removedBlocks} 处 M3U8 插播广告（${adRes.removedSegments} 分片，约 ${adRes.removedSeconds.roundToInt()} 秒）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                if (activeTorrent != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "磁力边下边播状态",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "${(activeTorrent.progress * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                            LinearProgressIndicator(
                                progress = { activeTorrent.progress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "速度: ${FormatUtil.formatSpeed(activeTorrent.downloadRateBps)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "节点: ${activeTorrent.numPeers} · 大小: ${FormatUtil.formatFileSize(activeTorrent.totalSize)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (activeTorrent.videoFileName.isNotBlank()) {
                                Text(
                                    text = "文件: ${activeTorrent.videoFileName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        text = "手势提示：左右滑动调进度 · 左侧上下调亮度 · 右侧上下调音量 · 双击暂停/播放 · 点「画面」切换适应/铺满/拉伸",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        }
    }

    if (showCastDialog) {
        DlnaDevicePickerDialog(
            castState = castState,
            hasReferer = request.referer.isNotBlank(),
            onRefresh = { dlnaCastManager.startDiscovery() },
            onSelectDevice = { device ->
                val startPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                dlnaCastManager.castVideo(
                    device = device,
                    title = request.title,
                    rawUrl = request.url,
                    startPositionMs = startPos
                )
                showCastDialog = false
            },
            onOpenSystemCast = {
                val opened = runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_CAST_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    true
                }.getOrDefault(false)
                if (!opened) {
                    Toast.makeText(context, "请在手机系统设置中打开“无线投屏 / 多屏互动”", Toast.LENGTH_LONG).show()
                }
            },
            onStopCasting = {
                dlnaCastManager.stopCasting()
                showCastDialog = false
            },
            onDismiss = {
                dlnaCastManager.clearError()
                showCastDialog = false
            }
        )
    }
}

@Composable
private fun PlayerGestureHud(hud: PlayerHudState) {
    Surface(
        color = Color.Black.copy(alpha = 0.74f),
        shape = RoundedCornerShape(14.dp)
    ) {
        when (hud) {
            is PlayerHudState.Seek -> {
                Column(
                    modifier = Modifier
                        .width(180.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (hud.deltaSeconds >= 0L) {
                            Icons.Rounded.FastForward
                        } else {
                            Icons.Rounded.FastRewind
                        },
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                    val deltaSign = if (hud.deltaSeconds >= 0L) "+${hud.deltaSeconds}s" else "${hud.deltaSeconds}s"
                    Text(
                        text = "${formatTimeMs(hud.targetMs)} / ${formatTimeMs(hud.durationMs)}",
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = deltaSign,
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelMedium
                    )
                    if (hud.durationMs > 0L) {
                        LinearProgressIndicator(
                            progress = { (hud.targetMs.toFloat() / hud.durationMs).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = Color.White.copy(alpha = 0.28f)
                        )
                    }
                }
            }

            is PlayerHudState.Brightness -> {
                val pct = (hud.fraction * 100f).roundToInt().coerceIn(0, 100)
                Column(
                    modifier = Modifier
                        .width(156.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Brightness6,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                    Text(
                        text = "亮度 $pct%",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    LinearProgressIndicator(
                        progress = { hud.fraction.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                        color = Color(0xFFFFD54F),
                        trackColor = Color.White.copy(alpha = 0.28f)
                    )
                }
            }

            is PlayerHudState.Volume -> {
                val pct = (hud.fraction * 100f).roundToInt().coerceIn(0, 100)
                val icon = when {
                    pct <= 0 -> Icons.AutoMirrored.Rounded.VolumeOff
                    pct < 50 -> Icons.AutoMirrored.Rounded.VolumeDown
                    else -> Icons.AutoMirrored.Rounded.VolumeUp
                }
                Column(
                    modifier = Modifier
                        .width(156.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                    Text(
                        text = if (pct == 0) "静音" else "音量 $pct%",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    LinearProgressIndicator(
                        progress = { hud.fraction.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = Color.White.copy(alpha = 0.28f)
                    )
                }
            }

            is PlayerHudState.FlashMessage -> {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    hud.isPauseIcon?.let { paused ->
                        Icon(
                            imageVector = if (paused) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(
                        text = hud.text,
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

private fun readCurrentBrightness(activity: Activity?, context: Context): Float {
    val winBrightness = activity?.window?.attributes?.screenBrightness ?: -1f
    if (winBrightness in 0f..1f) return winBrightness
    val sysVal = runCatching {
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
    }.getOrDefault(128)
    return (sysVal / 255f).coerceIn(0.05f, 1f)
}

@Composable
private fun DlnaCastingOverlay(
    castState: DlnaCastState,
    onTogglePlayPause: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onSwitchDevice: () -> Unit,
    onExitCast: () -> Unit
) {
    val deviceName = castState.activeDevice?.friendlyName ?: "电视设备"
    var sliderDragging by remember { mutableStateOf(false) }
    var dragPositionMs by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xE610131A))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tv,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = "正在投屏到「$deviceName」",
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (castState.durationMs > 0L) {
                val displayPos = if (sliderDragging) dragPositionMs.toLong() else castState.positionMs
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = formatTimeMs(displayPos),
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.labelSmall
                    )
                    Slider(
                        value = displayPos.coerceIn(0L, castState.durationMs).toFloat(),
                        onValueChange = {
                            sliderDragging = true
                            dragPositionMs = it
                        },
                        onValueChangeFinished = {
                            sliderDragging = false
                            onSeekTo(dragPositionMs.toLong())
                        },
                        valueRange = 0f..castState.durationMs.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(24.dp)
                    )
                    Text(
                        text = formatTimeMs(castState.durationMs),
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            } else {
                Text(
                    text = if (castState.isPlaying) "电视播放中" else "电视已暂停",
                    color = Color.White.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.labelMedium
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                IconButton(onClick = { onSeekBy(-15_000L) }) {
                    Icon(
                        imageVector = Icons.Rounded.FastRewind,
                        contentDescription = "快退15秒",
                        tint = Color.White
                    )
                }
                FilledTonalIconButton(onClick = onTogglePlayPause) {
                    Icon(
                        imageVector = if (castState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (castState.isPlaying) "暂停" else "继续播放"
                    )
                }
                IconButton(onClick = { onSeekBy(15_000L) }) {
                    Icon(
                        imageVector = Icons.Rounded.FastForward,
                        contentDescription = "快进15秒",
                        tint = Color.White
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AssistChip(
                    onClick = onSwitchDevice,
                    label = { Text("切换设备", color = Color.White) },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = Color.White.copy(alpha = 0.14f)
                    )
                )
                AssistChip(
                    onClick = onExitCast,
                    label = { Text("退出投屏", color = Color(0xFFFF8A80)) },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = Color.White.copy(alpha = 0.14f)
                    )
                )
            }

            castState.errorMessage?.let { err ->
                Text(
                    text = err,
                    color = Color(0xFFFF8A80),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DlnaDevicePickerDialog(
    castState: DlnaCastState,
    hasReferer: Boolean,
    onRefresh: () -> Unit,
    onSelectDevice: (DlnaDevice) -> Unit,
    onOpenSystemCast: () -> Unit,
    onStopCasting: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("投屏到电视 (DLNA)")
                if (castState.isScanning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "重新搜索"
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "请确保手机与电视连接在同一 Wi-Fi，电视支持 DLNA 或已打开乐播投屏等接收端。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (hasReferer) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "提示：当前播放地址带有 Referer 防盗链，若电视无法直接加载，可切换播放线路或使用下方「系统无线投屏」。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }

                castState.errorMessage?.let { err ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }

                if (castState.devices.isEmpty()) {
                    Surface(
                        tonalElevation = 1.dp,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 20.dp, horizontal = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tv,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = if (castState.isScanning) {
                                    "正在搜索局域网电视设备..."
                                } else {
                                    "暂未发现支持 DLNA 的电视设备"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (!castState.isScanning) {
                                OutlinedButton(onClick = onRefresh) {
                                    Text("重新搜索")
                                }
                            }
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        castState.devices.forEach { device ->
                            val isActive = castState.isCasting && castState.activeDevice?.id == device.id
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                tonalElevation = if (isActive) 4.dp else 1.dp,
                                color = if (isActive) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectDevice(device) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Tv,
                                        contentDescription = null,
                                        tint = if (isActive) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = device.friendlyName,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val subtitle = buildString {
                                            append(device.host)
                                            if (device.manufacturer.isNotBlank()) {
                                                append(" · ")
                                                append(device.manufacturer)
                                            }
                                        }
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isActive) {
                                        Text(
                                            text = "投屏中",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = onOpenSystemCast,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ScreenShare,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("系统无线投屏 (镜像整屏)")
                }
            }
        },
        confirmButton = {
            if (castState.isCasting) {
                TextButton(onClick = onStopCasting) {
                    Text("退出投屏", color = MaterialTheme.colorScheme.error)
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text("关闭")
                }
            }
        },
        dismissButton = if (castState.isCasting) {
            {
                TextButton(onClick = onDismiss) {
                    Text("关闭")
                }
            }
        } else {
            null
        }
    )
}

private fun formatTimeMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}
