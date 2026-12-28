package com.zhhach.mediaplus.feature.player

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.provider.Settings
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.ScreenShare
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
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
import com.zhhach.mediaplus.feature.movie.model.TorrentTask
import java.util.Locale
import kotlin.math.roundToInt

data class VideoPlayRequest(
    val title: String,
    val url: String,
    val referer: String = "",
    val torrentInfoHash: String? = null
)

@kotlin.OptIn(ExperimentalLayoutApi::class)
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    request: VideoPlayRequest,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val app = MediaPlusApp.getInstance()
    val dlnaCastManager = app.dlnaCastManager

    var isFullscreen by remember { mutableStateOf(false) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var showSpeedMenu by remember { mutableStateOf(false) }
    var showCastDialog by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var adFilterEnabled by remember { mutableStateOf(M3u8AdFilterPrefs.isEnabled(context)) }
    var filteredAdResult by remember(request.url, adFilterEnabled) { mutableStateOf<M3u8AdFilterResult?>(null) }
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

    LaunchedEffect(Unit) {
        app.audioPlayerManager.pause()
    }

    // Manage orientation & system bars when toggling fullscreen
    DisposableEffect(isFullscreen) {
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            if (isFullscreen) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (activity != null) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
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
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        isBuffering = playbackState == Player.STATE_BUFFERING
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .then(if (!isFullscreen) Modifier.statusBarsPadding() else Modifier)
    ) {
        // Top overlay bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.72f))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = {
                if (isFullscreen) isFullscreen = false else onBack()
            }) {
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
            IconButton(onClick = {
                showCastDialog = true
                dlnaCastManager.startDiscovery()
            }) {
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
                IconButton(onClick = { showSpeedMenu = true }) {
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
                            text = { Text("${speed}x") },
                            onClick = {
                                playbackSpeed = speed
                                showSpeedMenu = false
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
            IconButton(onClick = { isFullscreen = !isFullscreen }) {
                Icon(
                    imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                    contentDescription = "全屏",
                    tint = Color.White
                )
            }
        }

        // Video viewport
        Box(
            modifier = if (isFullscreen) {
                Modifier.fillMaxSize()
            } else {
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
            },
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = true
                        keepScreenOn = true
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                },
                update = {
                    it.player = exoPlayer
                    it.useController = !castState.isCasting && !castState.isConnecting
                },
                modifier = Modifier.fillMaxSize()
            )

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
            } else if (isBuffering && errorMessage == null) {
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
                        text = "当前倍速: ${playbackSpeed}x · 支持 DLNA 投屏到智能电视、横屏全屏或调用外部播放器",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
