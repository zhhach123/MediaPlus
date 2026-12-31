package com.zhhach.mediaplus.desktop.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhhach.mediaplus.core.util.FormatUtil
import com.zhhach.mediaplus.desktop.core.*
import com.zhhach.mediaplus.feature.player.SourceSpeedState
import com.zhhach.mediaplus.feature.player.VideoSourceSpeedTester
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class AspectMode(val label: String, val scale: ContentScale) {
    FIT("自适应", ContentScale.Fit),
    FILL("铺满裁剪", ContentScale.Crop),
    STRETCH("拉伸填满", ContentScale.FillBounds)
}

@Composable
fun DesktopVideoPlayerScreen(
    request: DesktopVideoPlayRequest,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onClose: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val controller = remember { DesktopVideoController() }
    val frame by controller.frame.collectAsState()
    val state by controller.state.collectAsState()
    val adFilterEnabled by DesktopAppContainer.adFilterEnabled.collectAsState()
    val extPlayerPath by DesktopAppContainer.externalPlayerPath.collectAsState()
    val btTasks by DesktopAppContainer.torrentEngine.tasks.collectAsState()

    val focusRequester = remember { FocusRequester() }

    var sources by remember(request) { mutableStateOf(request.sources) }
    var activeSourceIndex by remember(request) { mutableStateOf(request.activeSourceIndex.coerceIn(0, (request.sources.size - 1).coerceAtLeast(0))) }
    var currentRawUrl by remember(request) { mutableStateOf(request.url) }
    var currentHeaders by remember(request) { mutableStateOf(request.headers) }
    var currentPlaybackUrl by remember(request) { mutableStateOf(request.url) }

    var showControls by remember { mutableStateOf(true) }
    var showSourceDrawer by remember { mutableStateOf(false) }
    var aspectMode by remember { mutableStateOf(AspectMode.FIT) }
    var filteredAdInfo by remember { mutableStateOf<String?>(null) }
    var isSwitchingSource by remember { mutableStateOf(false) }

    // Speed test states
    var speedStates by remember(request) { mutableStateOf<Map<String, SourceSpeedState>>(emptyMap()) }
    var singleSpeedState by remember(request) { mutableStateOf<SourceSpeedState>(SourceSpeedState.Idle) }
    var isBatchTesting by remember { mutableStateOf(false) }

    val activeBtTask = remember(btTasks, request.torrentInfoHash) {
        if (request.torrentInfoHash.isBlank()) null
        else btTasks.firstOrNull { it.infoHash.equals(request.torrentInfoHash, true) }
    }

    fun preparePlaybackUrl(rawUrl: String, headers: Map<String, String>): String {
        val lower = rawUrl.lowercase()
        val isHttp = lower.startsWith("http://") || lower.startsWith("https://")
        val isLocal = lower.startsWith("http://127.0.0.1") || lower.startsWith("http://localhost")
        if (!isHttp || isLocal) return rawUrl
        val isM3u8 = ".m3u8" in lower || "format=m3u8" in lower
        return if (isM3u8) {
            DesktopAppContainer.m3u8ProxyServer.registerPlaylist(
                url = rawUrl,
                headers = headers,
                onAdsFiltered = { res ->
                    filteredAdInfo = "已智能过滤 ${res.removedBlocks} 段广告 (~${res.removedSeconds.roundToInt()}s)"
                }
            )
        } else if (headers.any { it.key.equals("Referer", true) && it.value.isNotBlank() }) {
            DesktopAppContainer.m3u8ProxyServer.registerDirectMedia(rawUrl, headers)
        } else {
            rawUrl
        }
    }

    fun startStream(rawUrl: String, headers: Map<String, String>, seekMs: Long = 0L) {
        currentRawUrl = rawUrl
        currentHeaders = headers
        filteredAdInfo = null
        val playUrl = preparePlaybackUrl(rawUrl, headers)
        currentPlaybackUrl = playUrl
        if (controller.state.value.isVlcAvailable) {
            controller.play(playUrl, headers, startPositionMs = seekMs)
        }
    }

    fun switchToSource(index: Int) {
        if (index !in sources.indices) return
        val resumePos = state.positionMs
        scope.launch {
            isSwitchingSource = true
            val target = sources[index]
            val resolvedPair = runCatching {
                if (target.url.isNotBlank()) {
                    target.url to target.headers
                } else {
                    val res = target.resolver?.invoke() ?: error("无可用解析器")
                    // Cache resolved URL back into source list
                    sources = sources.toMutableList().apply {
                        this[index] = target.copy(url = res.first, headers = res.second)
                    }
                    res
                }
            }
            resolvedPair.onSuccess { (url, hdrs) ->
                activeSourceIndex = index
                startStream(url, hdrs, seekMs = resumePos)
                onShowMessage("已切换至 ${target.label}" + if (resumePos > 2000) "（已自动续播 ${FormatUtil.formatDuration(resumePos)}）" else "")
            }.onFailure { err ->
                onShowMessage("切源失败：${err.message}")
            }
            isSwitchingSource = false
        }
    }

    fun runSingleSpeedTest() {
        scope.launch {
            singleSpeedState = SourceSpeedState.Testing
            val ref = currentHeaders.entries.firstOrNull { it.key.equals("Referer", true) }?.value.orEmpty()
            singleSpeedState = VideoSourceSpeedTester.testStream(currentRawUrl, ref)
        }
    }

    fun runAllSourcesSpeedTest() {
        if (sources.isEmpty() || isBatchTesting) return
        scope.launch {
            isBatchTesting = true
            speedStates = sources.associate { it.id to SourceSpeedState.Testing }
            val jobs = sources.mapIndexed { idx, src ->
                async {
                    val resolved = runCatching {
                        if (src.url.isNotBlank()) src.url to src.headers
                        else {
                            val r = src.resolver?.invoke() ?: error("无法解析地址")
                            sources = sources.toMutableList().apply {
                                if (idx < size) this[idx] = this[idx].copy(url = r.first, headers = r.second)
                            }
                            r
                        }
                    }
                    val result = resolved.fold(
                        onSuccess = { (u, h) ->
                            val ref = h.entries.firstOrNull { it.key.equals("Referer", true) }?.value.orEmpty()
                            VideoSourceSpeedTester.testStream(u, ref)
                        },
                        onFailure = { SourceSpeedState.Failed("解析失败") }
                    )
                    speedStates = speedStates + (src.id to result)
                }
            }
            jobs.awaitAll()
            isBatchTesting = false
        }
    }

    LaunchedEffect(request) {
        DesktopAppContainer.audioPlayerManager.pause()
        startStream(request.url, request.headers, seekMs = 0L)
        runCatching { focusRequester.requestFocus() }
    }

    DisposableEffect(Unit) {
        onDispose { controller.release() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.Spacebar -> { controller.togglePlayPause(); true }
                    Key.DirectionRight -> { controller.seekBy(10_000L); true }
                    Key.DirectionLeft -> { controller.seekBy(-10_000L); true }
                    Key.DirectionUp -> { controller.setVolume(state.volume + 10); true }
                    Key.DirectionDown -> { controller.setVolume(state.volume - 10); true }
                    Key.F -> { onToggleFullscreen(); true }
                    Key.Escape -> {
                        if (isFullscreen) onToggleFullscreen() else onClose()
                        true
                    }
                    else -> false
                }
            }
    ) {
        // Video Surface (Compose Skia frame bitmap — zero Swing heavyweight clipping!)
        val bmp = frame
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = request.title,
                contentScale = aspectMode.scale,
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { showControls = !showControls }
            )
        } else {
            Box(
                modifier = Modifier.fillMaxSize().clickable { showControls = !showControls },
                contentAlignment = Alignment.Center
            ) {
                if (!state.isVlcAvailable) {
                    val isMismatch = DesktopVlcSupport.isArchMismatch()
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(32.dp)
                    ) {
                        Icon(Icons.Rounded.SmartDisplay, contentDescription = null, tint = Color.White, modifier = Modifier.size(56.dp))
                        Text(
                            if (isMismatch) "检测到 32 位 VLC（需要 64 位版本）" else "尚未检测到 64 位 VLC 运行库",
                            color = Color.White,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (isMismatch) {
                                "${DesktopVlcSupport.getStatusMessage()}\n\n" +
                                    "VLC 官网默认下载按钮有时会下到 32 位安装包；请点击下方按钮下载 64 位（win64）安装包，" +
                                    "安装完成后点击「重新检测」即可立即窗口内嵌播放。"
                            } else {
                                "${DesktopVlcSupport.getStatusMessage()}\n" +
                                    "现在也可以一键调用外部播放器播放（已自动应用 M3U8 去广告与防盗链代理）。"
                            },
                            color = Color.White.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = {
                                DesktopSystemActions.launchExternalPlayer(
                                    url = currentPlaybackUrl,
                                    title = request.title,
                                    headers = currentHeaders,
                                    preferredPath = extPlayerPath
                                ).onSuccess { onShowMessage(it) }
                                    .onFailure { onShowMessage("启动外部播放器失败：${it.message}") }
                            }) { Text("立即用外部播放器打开") }
                            FilledTonalButton(onClick = {
                                if (controller.retryInit()) {
                                    onShowMessage("已检测到 64 位 libVLC，正在启动内嵌播放")
                                    startStream(currentRawUrl, currentHeaders, seekMs = 0L)
                                } else {
                                    onShowMessage(DesktopVlcSupport.getStatusMessage())
                                }
                            }) { Text("重新检测") }
                            OutlinedButton(onClick = { DesktopSystemActions.openUrl(DesktopVlcSupport.getDownloadUrl()) }) {
                                Text(if (DesktopPlatform.isWindows) "下载 64 位 VLC" else "前往下载 VLC", color = Color.White)
                            }
                        }
                    }
                } else if (state.error != null) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(state.error!!, color = Color(0xFFFF8A80), style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { startStream(currentRawUrl, currentHeaders, state.positionMs) }) { Text("重试") }
                            if (sources.size > 1) {
                                FilledTonalButton(onClick = { showSourceDrawer = true }) { Text("切换线路") }
                            }
                            OutlinedButton(onClick = {
                                DesktopSystemActions.launchExternalPlayer(currentPlaybackUrl, request.title, currentHeaders, extPlayerPath)
                                    .onSuccess(onShowMessage)
                            }) { Text("外部播放器打开", color = Color.White) }
                        }
                    }
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(color = Color.White)
                        Text(
                            if (isSwitchingSource) "正在无缝切换线路并恢复进度..." else "正在缓冲视频流...",
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                }
            }
        }

        // Buffering spinner over video
        if (bmp != null && (state.isBuffering || isSwitchingSource)) {
            CircularProgressIndicator(
                color = Color.White,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // Top & Bottom Controls Overlay
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(Modifier.fillMaxSize()) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.82f), Color.Transparent)))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(onClick = {
                        if (isFullscreen) onToggleFullscreen()
                        onClose()
                    }) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "返回", tint = Color.White)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(request.title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            sources.getOrNull(activeSourceIndex)?.let { active ->
                                Text("当前线路：${active.label}", color = Color(0xFF90CAF9), style = MaterialTheme.typography.labelSmall)
                            }
                            filteredAdInfo?.let { info ->
                                Text(info, color = Color(0xFFA5D6A7), style = MaterialTheme.typography.labelSmall)
                            }
                            activeBtTask?.let { bt ->
                                Text(
                                    "BT 边下边播 · ↓${FormatUtil.formatSpeed(bt.downloadRateBps)} · ${bt.numPeers} Peers · ${(bt.progress * 100).toInt()}%",
                                    color = Color(0xFFFFCC80),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }

                    // Single-source speed test badge or multi-source switch button
                    if (sources.size > 1) {
                        FilledTonalButton(onClick = { showSourceDrawer = !showSourceDrawer }) {
                            Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("换源 / 测速 (${sources.size})")
                        }
                    } else {
                        OutlinedButton(onClick = ::runSingleSpeedTest) {
                            val label = when (val s = singleSpeedState) {
                                SourceSpeedState.Idle -> "测速"
                                SourceSpeedState.Testing -> "测速中..."
                                is SourceSpeedState.Success -> s.shortLabel()
                                is SourceSpeedState.Failed -> "测速失败"
                            }
                            Icon(Icons.Rounded.Speed, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(label, color = Color.White)
                        }
                    }

                    // Aspect mode cycle
                    TextButton(onClick = {
                        val all = AspectMode.entries
                        aspectMode = all[(all.indexOf(aspectMode) + 1) % all.size]
                    }) { Text(aspectMode.label, color = Color.White) }

                    // Playback speed cycle
                    TextButton(onClick = {
                        val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f)
                        val curIdx = speeds.indexOfFirst { kotlin.math.abs(it - state.playbackRate) < 0.05f }
                        val next = speeds[(curIdx + 1) % speeds.size]
                        controller.setPlaybackRate(next)
                    }) { Text("${state.playbackRate}x", color = Color.White) }

                    // Ad filter quick toggle
                    TextButton(onClick = {
                        DesktopAppContainer.setAdFilterEnabled(!adFilterEnabled)
                        onShowMessage(if (!adFilterEnabled) "已开启 M3U8 去广告（下次切源/加载生效）" else "已关闭 M3U8 去广告")
                    }) {
                        Text(if (adFilterEnabled) "去广告:开" else "去广告:关", color = if (adFilterEnabled) Color(0xFFA5D6A7) else Color.White.copy(alpha = 0.7f))
                    }

                    // External player button
                    OutlinedButton(onClick = {
                        controller.pause()
                        DesktopSystemActions.launchExternalPlayer(
                            url = currentPlaybackUrl,
                            title = request.title,
                            headers = currentHeaders,
                            preferredPath = extPlayerPath
                        ).onSuccess(onShowMessage).onFailure { onShowMessage("打开失败：${it.message}") }
                    }) {
                        Icon(Icons.Rounded.OpenInNew, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("外部播放", color = Color.White)
                    }
                }

                // Bottom Control Bar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val dur = state.durationMs.coerceAtLeast(1L)
                    Slider(
                        value = (state.positionMs.toFloat() / dur).coerceIn(0f, 1f),
                        onValueChange = { frac -> controller.seekTo((frac * dur).toLong()) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(onClick = { controller.togglePlayPause() }) {
                            Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = "播放/暂停", tint = Color.White)
                        }
                        IconButton(onClick = { controller.seekBy(-10_000L) }) {
                            Icon(Icons.Rounded.Replay10, contentDescription = "快退10秒", tint = Color.White)
                        }
                        IconButton(onClick = { controller.seekBy(10_000L) }) {
                            Icon(Icons.Rounded.Forward10, contentDescription = "快进10秒", tint = Color.White)
                        }
                        Text(
                            "${FormatUtil.formatDuration(state.positionMs)} / ${FormatUtil.formatDuration(state.durationMs)}",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            "快捷键：空格 暂停 · ←/→ 快进退 · ↑/↓ 音量 · F 全屏",
                            color = Color.White.copy(alpha = 0.6f),
                            style = MaterialTheme.typography.labelSmall
                        )
                        IconButton(onClick = { controller.toggleMute() }) {
                            Icon(if (state.isMuted || state.volume == 0) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp, contentDescription = "静音", tint = Color.White)
                        }
                        Slider(
                            value = state.volume / 100f,
                            onValueChange = { controller.setVolume((it * 100).toInt()) },
                            modifier = Modifier.width(100.dp)
                        )
                        IconButton(onClick = onToggleFullscreen) {
                            Icon(if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, contentDescription = "全屏", tint = Color.White)
                        }
                    }
                }
            }
        }

        // Right-side Multi-Source Switcher & Live Speed Test Drawer
        AnimatedVisibility(
            visible = showSourceDrawer,
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(360.dp)
        ) {
            Surface(color = Color(0xEE181A20), contentColor = Color.White, modifier = Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("切换播放源 · 实时测速", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                        IconButton(onClick = { showSourceDrawer = false }) {
                            Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = Color.White)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !isBatchTesting, onClick = ::runAllSourcesSpeedTest, modifier = Modifier.weight(1f)) {
                            Text(if (isBatchTesting) "测速中..." else "全部测速")
                        }
                        val fastestIdx = remember(speedStates, sources) {
                            sources.indices.mapNotNull { idx ->
                                val st = speedStates[sources[idx].id] as? SourceSpeedState.Success ?: return@mapNotNull null
                                idx to st
                            }.maxByOrNull { it.second.speedBps }?.first
                        }
                        FilledTonalButton(
                            enabled = fastestIdx != null && fastestIdx != activeSourceIndex,
                            onClick = { fastestIdx?.let { switchToSource(it) } }
                        ) { Text("切至最快") }
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(sources, key = { idx, s -> "${s.id}_$idx" }) { idx, src ->
                            val isSelected = idx == activeSourceIndex
                            val sp = speedStates[src.id] ?: SourceSpeedState.Idle
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.08f),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    if (!isSelected) switchToSource(idx)
                                }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            src.label,
                                            color = Color.White,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (isSelected) {
                                            Text("当前播放中 · 切换其他源将自动续播进度", color = Color(0xFF90CAF9), style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                    when (sp) {
                                        SourceSpeedState.Idle -> Text("未测速", color = Color.White.copy(alpha = 0.5f), style = MaterialTheme.typography.labelSmall)
                                        SourceSpeedState.Testing -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                                        is SourceSpeedState.Success -> {
                                            val speedColor = when {
                                                sp.isLocal || sp.speedBps >= 1_500_000L -> Color(0xFF69F0AE)
                                                sp.speedBps >= 400_000L -> Color(0xFFFFD54F)
                                                else -> Color(0xFFFF8A65)
                                            }
                                            Text(sp.shortLabel(), color = speedColor, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                                        }
                                        is SourceSpeedState.Failed -> Text(sp.reason, color = Color(0xFFFF8A80), style = MaterialTheme.typography.labelSmall)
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
