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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

data class ResolvedVideoSource(
    val url: String,
    val referer: String = "",
    val title: String? = null
)

data class VideoSourceOption(
    val id: String,
    val label: String,
    val subtitle: String = "",
    val url: String = "",
    val referer: String = "",
    val resolver: (suspend () -> ResolvedVideoSource)? = null
)

data class VideoPlayRequest(
    val title: String,
    val url: String,
    val referer: String = "",
    val torrentInfoHash: String? = null,
    val sources: List<VideoSourceOption> = emptyList(),
    val initialSourceIndex: Int = 0,
    val onSourceSelected: ((Int) -> Unit)? = null
)

private class PendingSeekRef(
    var targetPosMs: Long = 0L,
    var sourceLabel: String? = null,
    var lastValidPosMs: Long = 0L
)

private val EPISODE_NUMBER_REGEX = Regex(
    """(?:第\s*0*(\d{1,4})\s*[集话期]?|\bEP?\s*0*(\d{1,4})\b|^0*(\d{1,4})$)""",
    RegexOption.IGNORE_CASE
)

private fun normalizeEpisodeLabel(raw: String): String =
    raw.trim().lowercase(Locale.ROOT).replace(Regex("""[\s\-_·•()（）\[\]【】]"""), "")

private fun extractEpisodeNumber(raw: String): Int? {
    val m = EPISODE_NUMBER_REGEX.find(raw.trim()) ?: return null
    val token = m.groupValues.drop(1).firstOrNull { it.isNotBlank() } ?: return null
    return token.toIntOrNull()
}

internal fun matchEpisodeIndex(
    targetName: String,
    targetIndex: Int,
    targetCount: Int,
    candidateNames: List<String>
): Int? {
    if (candidateNames.isEmpty()) return null
    val normTarget = normalizeEpisodeLabel(targetName)
    if (normTarget.isNotBlank()) {
        val exactIdx = candidateNames.indexOfFirst { normalizeEpisodeLabel(it) == normTarget }
        if (exactIdx >= 0) return exactIdx
    }
    val targetNum = extractEpisodeNumber(targetName)
    if (targetNum != null) {
        val numIdx = candidateNames.indexOfFirst { extractEpisodeNumber(it) == targetNum }
        if (numIdx >= 0) return numIdx
    }
    if (targetCount == 1 && candidateNames.size == 1) {
        return 0
    }
    if (targetIndex in candidateNames.indices) {
        return targetIndex
    }
    return null
}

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
    val coroutineScope = rememberCoroutineScope()
    val rootFocusRequester = remember { FocusRequester() }
    val playPauseFocusRequester = remember { FocusRequester() }
    val activeSourceFocusRequester = remember { FocusRequester() }

    val hasMultipleSources = request.sources.size > 1
    var activeTitle by remember(request) { mutableStateOf(request.title) }
    var activeUrl by remember(request) { mutableStateOf(request.url) }
    var activeReferer by remember(request) { mutableStateOf(request.referer) }
    var activeSourceIndex by remember(request) {
        mutableIntStateOf(
            if (request.sources.isNotEmpty()) {
                request.initialSourceIndex.coerceIn(0, request.sources.lastIndex)
            } else {
                0
            }
        )
    }
    val resolvedSourceCache = remember(request) {
        mutableMapOf<Int, ResolvedVideoSource>().apply {
            if (request.sources.isNotEmpty()) {
                val initIdx = request.initialSourceIndex.coerceIn(0, request.sources.lastIndex)
                put(initIdx, ResolvedVideoSource(request.url, request.referer, request.title))
            }
        }
    }
    val pendingSeekRef = remember(request) { PendingSeekRef() }
    var isSwitchingSource by remember(request) { mutableStateOf(false) }
    var switchingSourceLabel by remember(request) { mutableStateOf<String?>(null) }
    var showSourcePanel by remember { mutableStateOf(false) }
    var sourceSwitchJob by remember { mutableStateOf<Job?>(null) }

    // Source speed-test state
    var sourceSpeedMap by remember(request) { mutableStateOf<Map<Int, SourceSpeedState>>(emptyMap()) }
    var singleStreamSpeed by remember(activeUrl) { mutableStateOf<SourceSpeedState>(SourceSpeedState.Idle) }
    var isSpeedTesting by remember(request) { mutableStateOf(false) }
    var speedTestJob by remember { mutableStateOf<Job?>(null) }

    val fastestSourceIndex: Int? = remember(sourceSpeedMap) {
        sourceSpeedMap.entries
            .mapNotNull { (idx, st) ->
                val ok = st as? SourceSpeedState.Success ?: return@mapNotNull null
                idx to ok
            }
            .maxWithOrNull(
                compareBy<Pair<Int, SourceSpeedState.Success>> { it.second.speedBps }
                    .thenByDescending { -it.second.latencyMs }
            )
            ?.first
    }

    DisposableEffect(request) {
        onDispose {
            speedTestJob?.cancel()
            sourceSwitchJob?.cancel()
        }
    }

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
    var filteredAdResult by remember(activeUrl, adFilterEnabled) {
        mutableStateOf<M3u8AdFilterResult?>(null)
    }

    val isHlsStream = remember(activeUrl) {
        activeUrl.contains(".m3u8", ignoreCase = true)
    }
    val canOfflineCache = remember(activeUrl, request.torrentInfoHash) {
        request.torrentInfoHash == null &&
            (activeUrl.startsWith("http://") || activeUrl.startsWith("https://")) &&
            !activeUrl.startsWith("http://127.0.0.1") &&
            !activeUrl.startsWith("http://localhost")
    }

    val castState by dlnaCastManager.state.collectAsState()
    val torrentTasks by app.torrentEngine.tasks.collectAsState()
    val videoCacheTasks by app.videoCacheDownloadManager.tasks.collectAsState()
    val activeCacheTask: VideoCacheTask? = remember(videoCacheTasks, activeUrl) {
        videoCacheTasks.firstOrNull {
            it.sourceUrl == activeUrl && it.status != VideoCacheStatus.CANCELED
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

    // Close source selector panel first on system back
    BackHandler(enabled = showSourcePanel) {
        showSourcePanel = false
        controlsTick++
    }

    // Press system back in fullscreen -> exit fullscreen first
    BackHandler(enabled = isFullscreen && !showSourcePanel) {
        isLocked = false
        isFullscreen = false
    }

    LaunchedEffect(Unit) {
        app.audioPlayerManager.pause()
    }

    // Auto-dismiss transient flash HUD (play/pause & aspect ratio banner)
    LaunchedEffect(flashNonce) {
        if (flashNonce > 0) {
            delay(1500L)
            if (activeHud is PlayerHudState.FlashMessage) {
                activeHud = null
            }
        }
    }

    // Auto-hide controls overlay after 4s of inactivity while playing
    LaunchedEffect(showControls, controlsTick, isPlaying, isSliderScrubbing, showSpeedMenu, showCastDialog, showSourcePanel) {
        if (showControls && isPlaying && !isSliderScrubbing && !showSpeedMenu && !showCastDialog && !showSourcePanel) {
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

    val exoPlayer = remember(activeUrl, activeReferer, adFilterEnabled) {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(HttpClient.DEFAULT_USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(20_000)
            .setReadTimeoutMs(30_000)
            .apply {
                if (activeReferer.isNotBlank()) {
                    setDefaultRequestProperties(mapOf("Referer" to activeReferer))
                }
            }
        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
        val mediaItem = MediaItem.fromUri(activeUrl)
        val initialSeekMs = pendingSeekRef.targetPosMs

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
                        if (playbackState == Player.STATE_READY) {
                            val desired = pendingSeekRef.targetPosMs
                            if (desired > 0L) {
                                val dur = duration
                                val safeTarget = if (dur > 3_000L) {
                                    desired.coerceIn(0L, (dur - 2_000L).coerceAtLeast(0L))
                                } else {
                                    desired
                                }
                                if (abs(currentPosition - safeTarget) > 3_000L) {
                                    seekTo(safeTarget)
                                }
                                currentPosMs = safeTarget
                                pendingSeekRef.lastValidPosMs = safeTarget
                                val switchedLabel = pendingSeekRef.sourceLabel
                                pendingSeekRef.targetPosMs = 0L
                                pendingSeekRef.sourceLabel = null
                                if (!switchedLabel.isNullOrBlank() && safeTarget > 1_000L) {
                                    showFlashMessage("已切至「$switchedLabel」· 跳转 ${formatTimeMs(safeTarget)}")
                                }
                            }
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
                if (initialSeekMs > 0L) {
                    seekTo(initialSeekMs)
                }
                playbackParameters = PlaybackParameters(playbackSpeed)
                prepare()
                playWhenReady = true
            }
    }

    fun applyResolvedSource(
        index: Int,
        option: VideoSourceOption,
        resolved: ResolvedVideoSource,
        resumePosMs: Long
    ) {
        pendingSeekRef.targetPosMs = resumePosMs
        pendingSeekRef.sourceLabel = option.label
        if (resumePosMs > 0L) {
            pendingSeekRef.lastValidPosMs = resumePosMs
            currentPosMs = resumePosMs
        }
        errorMessage = null
        isBuffering = true
        isSwitchingSource = false
        switchingSourceLabel = null
        activeSourceIndex = index
        activeUrl = resolved.url
        activeReferer = resolved.referer
        if (!resolved.title.isNullOrBlank()) {
            activeTitle = resolved.title
        }
        request.onSourceSelected?.invoke(index)
        controlsTick++
        if (resumePosMs > 1_000L) {
            showFlashMessage("切换至「${option.label}」，将跳转 ${formatTimeMs(resumePosMs)}")
        } else {
            showFlashMessage("已切换至「${option.label}」")
        }
    }

    fun switchToSource(index: Int) {
        if (index !in request.sources.indices) return
        if (index == activeSourceIndex && errorMessage == null && !isSwitchingSource) {
            showSourcePanel = false
            return
        }
        val option = request.sources[index]
        val livePos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val resumePosMs = when {
            livePos > 1_000L -> livePos
            currentPosMs > 1_000L -> currentPosMs
            pendingSeekRef.targetPosMs > 1_000L -> pendingSeekRef.targetPosMs
            else -> pendingSeekRef.lastValidPosMs
        }
        showSourcePanel = false
        sourceSwitchJob?.cancel()

        val cached = resolvedSourceCache[index]
        if (cached != null) {
            applyResolvedSource(index, option, cached, resumePosMs)
            return
        }
        if (option.url.isNotBlank()) {
            val direct = ResolvedVideoSource(
                url = option.url,
                referer = option.referer,
                title = null
            )
            resolvedSourceCache[index] = direct
            applyResolvedSource(index, option, direct, resumePosMs)
            return
        }
        val resolver = option.resolver
        if (resolver == null) {
            showFlashMessage("该线路暂无可用播放地址")
            return
        }
        isSwitchingSource = true
        switchingSourceLabel = option.label
        errorMessage = null
        sourceSwitchJob = coroutineScope.launch {
            runCatching { resolver() }
                .onSuccess { resolved ->
                    if (resolved.url.isBlank()) {
                        isSwitchingSource = false
                        switchingSourceLabel = null
                        showFlashMessage("「${option.label}」未返回播放地址，请换其他源")
                    } else {
                        resolvedSourceCache[index] = resolved
                        applyResolvedSource(index, option, resolved, resumePosMs)
                    }
                }
                .onFailure { err ->
                    isSwitchingSource = false
                    switchingSourceLabel = null
                    showFlashMessage("切换「${option.label}」失败: ${err.localizedMessage ?: "请尝试其他源"}")
                }
        }
    }

    fun runSingleStreamSpeedTest() {
        speedTestJob?.cancel()
        isSpeedTesting = true
        singleStreamSpeed = SourceSpeedState.Testing
        val targetUrl = activeUrl
        val targetReferer = activeReferer
        speedTestJob = coroutineScope.launch {
            val result = VideoSourceSpeedTester.testStream(targetUrl, targetReferer)
            singleStreamSpeed = result
            isSpeedTesting = false
            when (result) {
                is SourceSpeedState.Success -> showFlashMessage("测速：${result.shortLabel()}")
                is SourceSpeedState.Failed -> showFlashMessage("测速失败：${result.reason}")
                else -> Unit
            }
        }
    }

    fun runAllSourcesSpeedTest() {
        if (!hasMultipleSources) {
            runSingleStreamSpeedTest()
            return
        }
        speedTestJob?.cancel()
        isSpeedTesting = true
        sourceSpeedMap = request.sources.indices.associateWith { SourceSpeedState.Testing }
        val sourcesSnapshot = request.sources
        speedTestJob = coroutineScope.launch {
            val semaphore = Semaphore(3)
            try {
                sourcesSnapshot.mapIndexed { idx, option ->
                    async {
                        semaphore.withPermit {
                            val resolved = resolvedSourceCache[idx]
                                ?: if (option.url.isNotBlank()) {
                                    ResolvedVideoSource(option.url, option.referer, null).also {
                                        resolvedSourceCache[idx] = it
                                    }
                                } else {
                                    option.resolver?.let { resolver ->
                                        runCatching { resolver() }.getOrNull()?.also {
                                            if (it.url.isNotBlank()) resolvedSourceCache[idx] = it
                                        }
                                    }
                                }
                            val result = if (resolved == null || resolved.url.isBlank()) {
                                SourceSpeedState.Failed("解析失败")
                            } else {
                                VideoSourceSpeedTester.testStream(resolved.url, resolved.referer)
                            }
                            sourceSpeedMap = sourceSpeedMap + (idx to result)
                            if (idx == activeSourceIndex) {
                                singleStreamSpeed = result
                            }
                        }
                    }
                }.awaitAll()
            } finally {
                isSpeedTesting = false
            }
        }
    }

    // Poll playback position smoothly for bottom progress bar
    LaunchedEffect(exoPlayer) {
        while (isActive) {
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            if (!isSliderScrubbing) {
                currentPosMs = pos
            }
            if (pos > 1_000L && pendingSeekRef.targetPosMs <= 0L) {
                pendingSeekRef.lastValidPosMs = pos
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

    LaunchedEffect(showControls, showSourcePanel, isTv) {
        if (showSourcePanel) {
            delay(80)
            runCatching { activeSourceFocusRequester.requestFocus() }
        } else if (!showControls) {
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
        if (target > 1_000L) pendingSeekRef.lastValidPosMs = target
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
                if (showCastDialog || showSpeedMenu || showSourcePanel || castState.isCasting) return@onPreviewKeyEvent false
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
                                        if (seekTargetMs > 1_000L) pendingSeekRef.lastValidPosMs = seekTargetMs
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
                        text = activeTitle,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (hasMultipleSources) {
                        val currentSourceLabel = request.sources.getOrNull(activeSourceIndex)?.label.orEmpty()
                        Surface(
                            color = if (showSourcePanel) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.88f)
                            } else {
                                Color.White.copy(alpha = 0.16f)
                            },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .padding(horizontal = 2.dp)
                                .tvFocusRing(shape = RoundedCornerShape(8.dp), focusBorderColor = Color.White)
                                .clickable {
                                    controlsTick++
                                    showSourcePanel = !showSourcePanel
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SwapHoriz,
                                    contentDescription = "切换播放源",
                                    tint = Color.White,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = if (isFullscreen && currentSourceLabel.isNotBlank()) {
                                        "换源·$currentSourceLabel"
                                    } else {
                                        "换源"
                                    },
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 128.dp)
                                )
                            }
                        }
                    }
                    // Speed test quick pill in top bar
                    val topSpeedState = if (hasMultipleSources) {
                        sourceSpeedMap[activeSourceIndex] ?: SourceSpeedState.Idle
                    } else {
                        singleStreamSpeed
                    }
                    Surface(
                        color = Color.White.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .padding(horizontal = 2.dp)
                            .tvFocusRing(shape = RoundedCornerShape(8.dp), focusBorderColor = Color.White)
                            .clickable {
                                controlsTick++
                                if (hasMultipleSources) {
                                    showSourcePanel = true
                                    if (!isSpeedTesting) runAllSourcesSpeedTest()
                                } else if (!isSpeedTesting) {
                                    runSingleStreamSpeedTest()
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            if (isSpeedTesting) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 1.6.dp,
                                    modifier = Modifier.size(13.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.NetworkCheck,
                                    contentDescription = "测速",
                                    tint = speedAccentColor(topSpeedState, defaultColor = Color.White),
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            Text(
                                text = when {
                                    isSpeedTesting -> "测速中"
                                    topSpeedState is SourceSpeedState.Success -> topSpeedState.compactLabel()
                                    topSpeedState is SourceSpeedState.Failed -> topSpeedState.reason
                                    else -> "测速"
                                },
                                color = speedAccentColor(topSpeedState, defaultColor = Color.White),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                    }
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
                                setDataAndType(activeUrl.toUri(), "video/*")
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
                            if (target > 1_000L) pendingSeekRef.lastValidPosMs = target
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
            } else if (isSwitchingSource) {
                Surface(
                    color = Color.Black.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "正在切换至「${switchingSourceLabel ?: "新播放源"}」...",
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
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

            if (!castState.isCasting && !castState.isConnecting && !isSwitchingSource) {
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
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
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
                                    ),
                                    modifier = Modifier.tvFocusRing(
                                        shape = RoundedCornerShape(8.dp),
                                        focusBorderColor = Color.White,
                                        includeChildFocus = true
                                    )
                                )
                                if (hasMultipleSources) {
                                    AssistChip(
                                        onClick = {
                                            showSourcePanel = true
                                            controlsTick++
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Rounded.SwapHoriz,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        },
                                        label = { Text("切换播放源", color = Color.White) },
                                        colors = AssistChipDefaults.assistChipColors(
                                            containerColor = Color.White.copy(alpha = 0.22f)
                                        ),
                                        modifier = Modifier.tvFocusRing(
                                            shape = RoundedCornerShape(8.dp),
                                            focusBorderColor = Color.White,
                                            includeChildFocus = true
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Fullscreen right-side translucent source selector panel (touch & Android TV D-pad friendly)
            if (isFullscreen && showSourcePanel && hasMultipleSources) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.35f))
                        .clickable {
                            showSourcePanel = false
                            controlsTick++
                        }
                ) {
                    val resumeHintPos = currentPosMs.takeIf { it > 1_000L } ?: pendingSeekRef.lastValidPosMs
                    Surface(
                        color = Color(0xE6141418),
                        shape = RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp),
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight()
                            .widthIn(min = 240.dp, max = 300.dp)
                            .clickable(enabled = false) {}
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .displayCutoutPadding()
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "切换播放源 (${request.sources.size})",
                                        color = Color.White,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = if (resumeHintPos > 1_000L) {
                                            "切换后自动跳转至 ${formatTimeMs(resumeHintPos)}"
                                        } else {
                                            "切换后自动保持当前播放进度"
                                        },
                                        color = Color.White.copy(alpha = 0.68f),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        showSourcePanel = false
                                        controlsTick++
                                    },
                                    modifier = Modifier
                                        .size(32.dp)
                                        .tvFocusRing(
                                            shape = CircleShape,
                                            focusBorderColor = Color.White,
                                            includeChildFocus = true
                                        )
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "关闭",
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            // Speed test toolbar inside fullscreen drawer
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = Color.White.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .tvFocusRing(shape = RoundedCornerShape(8.dp), focusBorderColor = Color.White)
                                        .clickable(enabled = !isSpeedTesting) {
                                            controlsTick++
                                            runAllSourcesSpeedTest()
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        if (isSpeedTesting) {
                                            CircularProgressIndicator(
                                                color = Color.White,
                                                strokeWidth = 1.8.dp,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Rounded.NetworkCheck,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text(
                                            text = if (isSpeedTesting) {
                                                "测速中..."
                                            } else if (sourceSpeedMap.isEmpty()) {
                                                "检测各源速度"
                                            } else {
                                                "重新测速"
                                            },
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1
                                        )
                                    }
                                }
                                if (fastestSourceIndex != null && fastestSourceIndex != activeSourceIndex) {
                                    Surface(
                                        color = Color(0xFF2E7D32).copy(alpha = 0.85f),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .tvFocusRing(shape = RoundedCornerShape(8.dp), focusBorderColor = Color.White)
                                            .clickable { switchToSource(fastestSourceIndex) }
                                    ) {
                                        Text(
                                            text = "切至最快",
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                        )
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                request.sources.forEachIndexed { idx, option ->
                                    val isSelected = idx == activeSourceIndex
                                    val isFastest = idx == fastestSourceIndex
                                    val speedState = sourceSpeedMap[idx] ?: SourceSpeedState.Idle
                                    Surface(
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                                        } else {
                                            Color.White.copy(alpha = 0.08f)
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .then(
                                                if (isSelected) Modifier.focusRequester(activeSourceFocusRequester)
                                                else Modifier
                                            )
                                            .tvFocusRing(
                                                shape = RoundedCornerShape(10.dp),
                                                focusBorderColor = Color.White
                                            )
                                            .clickable { switchToSource(idx) }
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        text = option.label,
                                                        color = if (isSelected) {
                                                            MaterialTheme.colorScheme.primaryContainer
                                                        } else {
                                                            Color.White
                                                        },
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false)
                                                    )
                                                    if (isFastest) {
                                                        Surface(
                                                            color = Color(0xFF4CAF50).copy(alpha = 0.26f),
                                                            shape = RoundedCornerShape(4.dp)
                                                        ) {
                                                            Text(
                                                                text = "最快",
                                                                color = Color(0xFF81C784),
                                                                style = MaterialTheme.typography.labelSmall,
                                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                                if (option.subtitle.isNotBlank()) {
                                                    Text(
                                                        text = option.subtitle,
                                                        color = Color.White.copy(alpha = 0.65f),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                if (speedState !is SourceSpeedState.Idle) {
                                                    SourceSpeedBadge(
                                                        speedState = speedState,
                                                        onDarkSurface = true
                                                    )
                                                }
                                            }
                                            if (isSelected) {
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Icon(
                                                    imageVector = Icons.Rounded.CheckCircle,
                                                    contentDescription = "当前线路",
                                                    tint = MaterialTheme.colorScheme.primaryContainer,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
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
                    text = activeTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )

                if (hasMultipleSources) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "播放源（切换后自动跳转进度）",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (fastestSourceIndex != null && fastestSourceIndex != activeSourceIndex) {
                                    TextButton(
                                        onClick = { switchToSource(fastestSourceIndex) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Text(
                                            text = "切至最快",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Color(0xFF2E7D32)
                                        )
                                    }
                                }
                                TextButton(
                                    enabled = !isSpeedTesting,
                                    onClick = { runAllSourcesSpeedTest() },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.height(30.dp)
                                ) {
                                    if (isSpeedTesting) {
                                        CircularProgressIndicator(
                                            strokeWidth = 1.8.dp,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.NetworkCheck,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (isSpeedTesting) "测速中" else "一键测速",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(end = 4.dp)
                        ) {
                            itemsIndexed(request.sources) { idx, option ->
                                val speedState = sourceSpeedMap[idx] ?: SourceSpeedState.Idle
                                val isFastest = idx == fastestSourceIndex
                                FilterChip(
                                    selected = idx == activeSourceIndex,
                                    onClick = { switchToSource(idx) },
                                    label = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Text(option.label, maxLines = 1)
                                            when (speedState) {
                                                SourceSpeedState.Testing -> CircularProgressIndicator(
                                                    strokeWidth = 1.6.dp,
                                                    modifier = Modifier.size(12.dp)
                                                )
                                                is SourceSpeedState.Success -> Text(
                                                    text = if (isFastest) "⚡${speedState.compactLabel()}" else speedState.compactLabel(),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = speedAccentColor(
                                                        state = speedState,
                                                        defaultColor = MaterialTheme.colorScheme.primary,
                                                        onDarkSurface = false
                                                    )
                                                )
                                                is SourceSpeedState.Failed -> Text(
                                                    text = speedState.reason,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.error
                                                )
                                                SourceSpeedState.Idle -> Unit
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AssistChip(
                        onClick = {
                            if (hasMultipleSources) runAllSourcesSpeedTest() else runSingleStreamSpeedTest()
                        },
                        leadingIcon = {
                            if (isSpeedTesting) {
                                CircularProgressIndicator(strokeWidth = 1.8.dp, modifier = Modifier.size(16.dp))
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.NetworkCheck,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        },
                        label = {
                            val st = if (hasMultipleSources) {
                                sourceSpeedMap[activeSourceIndex] ?: singleStreamSpeed
                            } else {
                                singleStreamSpeed
                            }
                            Text(
                                when {
                                    isSpeedTesting -> "正在测速..."
                                    st is SourceSpeedState.Success -> "线路速度: ${st.shortLabel()}"
                                    st is SourceSpeedState.Failed -> "测速: ${st.reason}"
                                    else -> "线路测速"
                                }
                            )
                        }
                    )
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
                                            title = activeTitle,
                                            url = activeUrl,
                                            referer = activeReferer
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
                                val resumePos = exoPlayer.currentPosition.coerceAtLeast(0L)
                                    .takeIf { it > 1_000L } ?: pendingSeekRef.lastValidPosMs
                                pendingSeekRef.targetPosMs = resumePos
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

    if (!isFullscreen && showSourcePanel && hasMultipleSources) {
        val resumeHintPos = currentPosMs.takeIf { it > 1_000L } ?: pendingSeekRef.lastValidPosMs
        AlertDialog(
            onDismissRequest = { showSourcePanel = false },
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("切换播放源 (${request.sources.size})")
                    TextButton(
                        enabled = !isSpeedTesting,
                        onClick = { runAllSourcesSpeedTest() }
                    ) {
                        if (isSpeedTesting) {
                            CircularProgressIndicator(strokeWidth = 1.8.dp, modifier = Modifier.size(14.dp))
                        } else {
                            Icon(Icons.Rounded.NetworkCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isSpeedTesting) "测速中" else "全部测速")
                    }
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (resumeHintPos > 1_000L) {
                            "切换后将自动跳转至 ${formatTimeMs(resumeHintPos)}"
                        } else {
                            "切换后将自动保持当前播放进度"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    request.sources.forEachIndexed { idx, option ->
                        val isSelected = idx == activeSourceIndex
                        val isFastest = idx == fastestSourceIndex
                        val speedState = sourceSpeedMap[idx] ?: SourceSpeedState.Idle
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { switchToSource(idx) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = option.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                        )
                                        if (isFastest) {
                                            Surface(
                                                color = Color(0xFF2E7D32).copy(alpha = 0.14f),
                                                shape = RoundedCornerShape(4.dp)
                                            ) {
                                                Text(
                                                    text = "最快",
                                                    color = Color(0xFF2E7D32),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                    }
                                    if (option.subtitle.isNotBlank()) {
                                        Text(
                                            text = option.subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (speedState !is SourceSpeedState.Idle) {
                                        SourceSpeedBadge(
                                            speedState = speedState,
                                            onDarkSurface = false
                                        )
                                    }
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "当前线路",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            dismissButton = {
                if (fastestSourceIndex != null && fastestSourceIndex != activeSourceIndex) {
                    TextButton(onClick = { switchToSource(fastestSourceIndex) }) {
                        Text("切至最快源", color = Color(0xFF2E7D32))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSourcePanel = false }) {
                    Text("关闭")
                }
            }
        )
    }

    if (showCastDialog) {
        DlnaDevicePickerDialog(
            castState = castState,
            hasReferer = activeReferer.isNotBlank(),
            onRefresh = { dlnaCastManager.startDiscovery() },
            onSelectDevice = { device ->
                val startPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                dlnaCastManager.castVideo(
                    device = device,
                    title = activeTitle,
                    rawUrl = activeUrl,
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
private fun speedAccentColor(
    state: SourceSpeedState,
    defaultColor: Color,
    onDarkSurface: Boolean = true
): Color {
    return when (state) {
        is SourceSpeedState.Success -> {
            if (state.isLocal || state.speedBps >= 2L * 1024L * 1024L) {
                if (onDarkSurface) Color(0xFF81C784) else Color(0xFF2E7D32)
            } else if (state.speedBps >= 600L * 1024L) {
                if (onDarkSurface) Color(0xFFFFCA28) else Color(0xFFEF6C00)
            } else {
                if (onDarkSurface) Color(0xFFFF8A80) else Color(0xFFC62828)
            }
        }
        is SourceSpeedState.Failed -> if (onDarkSurface) Color(0xFFFF8A80) else Color(0xFFC62828)
        else -> defaultColor
    }
}

@Composable
private fun SourceSpeedBadge(
    speedState: SourceSpeedState,
    onDarkSurface: Boolean
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        when (speedState) {
            SourceSpeedState.Testing -> {
                CircularProgressIndicator(
                    color = if (onDarkSurface) Color.White.copy(alpha = 0.8f) else MaterialTheme.colorScheme.primary,
                    strokeWidth = 1.6.dp,
                    modifier = Modifier.size(11.dp)
                )
                Text(
                    text = "测速中...",
                    color = if (onDarkSurface) Color.White.copy(alpha = 0.72f) else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            is SourceSpeedState.Success -> {
                val color = speedAccentColor(
                    state = speedState,
                    defaultColor = if (onDarkSurface) Color.White else MaterialTheme.colorScheme.primary,
                    onDarkSurface = onDarkSurface
                )
                Text(
                    text = speedState.shortLabel(),
                    color = color,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium
                )
            }
            is SourceSpeedState.Failed -> {
                val color = speedAccentColor(
                    state = speedState,
                    defaultColor = if (onDarkSurface) Color(0xFFFF8A80) else MaterialTheme.colorScheme.error,
                    onDarkSurface = onDarkSurface
                )
                Text(
                    text = speedState.reason,
                    color = color,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            SourceSpeedState.Idle -> Unit
        }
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
