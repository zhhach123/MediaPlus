package com.zhhach.mediaplus.feature.movie.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import coil3.compose.AsyncImage
import com.zhhach.mediaplus.BuildConfig
import com.zhhach.mediaplus.core.cloud.P115AccountState
import com.zhhach.mediaplus.core.cloud.XunleiLauncher
import com.zhhach.mediaplus.core.download.VideoCacheStatus
import com.zhhach.mediaplus.core.download.VideoCacheTask
import com.zhhach.mediaplus.core.util.FormatUtil
import com.zhhach.mediaplus.feature.movie.model.MagnetItem
import com.zhhach.mediaplus.feature.movie.model.MagnetSortMode
import com.zhhach.mediaplus.feature.movie.model.MagnetSourceId
import com.zhhach.mediaplus.feature.movie.model.TorrentTask
import com.zhhach.mediaplus.feature.movie.model.TorrentTaskState
import com.zhhach.mediaplus.feature.player.VideoPlayRequest
import com.zhhach.mediaplus.feature.player.VideoSourceOption
import com.zhhach.mediaplus.feature.player.matchEpisodeIndex
import com.zhhach.mediaplus.ui.theme.LocalIsTv
import com.zhhach.mediaplus.ui.theme.tvFocusRing

@Composable
fun MovieScreen(
    viewModel: MovieViewModel,
    onPlayVideo: (VideoPlayRequest) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsState()
    val tasks by viewModel.torrentTasks.collectAsState()
    val videoCacheTasks by viewModel.videoCacheTasks.collectAsState()
    val p115Account by viewModel.p115AccountState.collectAsState()
    val context = LocalContext.current
    var showPasteMagnetDialog by remember { mutableStateOf(false) }
    var showLibvioDomainDialog by remember { mutableStateOf(false) }
    var showDoubanDialog by remember { mutableStateOf(false) }
    var showP115Dialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.require115LoginPrompt) {
        if (state.require115LoginPrompt) {
            showP115Dialog = true
            viewModel.consume115LoginPrompt()
        }
    }

    val openInSystemBrowser: (String, String) -> Unit = { url, extractCode ->
        if (extractCode.isNotBlank()) {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("extract_code", extractCode))
            Toast.makeText(context, "已复制提取码「$extractCode」，正在跳转浏览器...", Toast.LENGTH_SHORT).show()
        }
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            Toast.makeText(context, "未找到可用的浏览器应用，请复制链接手动打开", Toast.LENGTH_SHORT).show()
        }
    }

    val copyToClipboard: (String, String) -> Unit = { label, value ->
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(context, "已复制$label", Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(state.toastMessage) {
        state.toastMessage?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.consumeToast()
        }
    }

    // Auto-open VideoPlayerScreen once the buffered torrent reaches READY_TO_STREAM or COMPLETED
    val bufferingTask = remember(tasks, state.bufferingHash) {
        state.bufferingHash?.let { hash ->
            tasks.firstOrNull { it.infoHash.equals(hash, ignoreCase = true) }
        }
    }
    LaunchedEffect(bufferingTask?.state, bufferingTask?.streamUrl) {
        if (bufferingTask != null &&
            bufferingTask.streamUrl.isNotBlank() &&
            (bufferingTask.state == TorrentTaskState.READY_TO_STREAM || bufferingTask.state == TorrentTaskState.COMPLETED)
        ) {
            val targetUrl = if (bufferingTask.state == TorrentTaskState.COMPLETED && bufferingTask.videoFilePath.isNotBlank()) {
                "file://${bufferingTask.videoFilePath}"
            } else {
                bufferingTask.streamUrl
            }
            viewModel.dismissBufferingDialog()
            onPlayVideo(
                VideoPlayRequest(
                    title = bufferingTask.videoFileName.ifBlank { bufferingTask.title },
                    url = targetUrl,
                    torrentInfoHash = bufferingTask.infoHash
                )
            )
        }
    }

    // Show Online Movie detail & M3U8 episode picker when an online item is selected
    if (state.selectedOnlineItem != null) {
        val selectedItem = state.selectedOnlineItem!!
        BackHandler { viewModel.closeOnlineMovieDetail() }
        OnlineMovieDetailView(
            item = selectedItem,
            isLoadingLines = state.isOnlineDetailLoading,
            linesError = state.onlineDetailError,
            watchRecord = state.onlineWatchRecord,
            isFavorited = state.onlineFavorites.any { it.uniqueKey == selectedItem.uniqueKey },
            onToggleFavorite = { viewModel.toggleOnlineFavorite(selectedItem) },
            onBack = viewModel::closeOnlineMovieDetail,
            onRetryLoadLines = { viewModel.openOnlineMovieDetail(selectedItem.copy(playLines = emptyList())) },
            onPlayEpisode = { episode, lineIdx, epIdx ->
                viewModel.recordOnlineWatch(
                    item = selectedItem,
                    episodeName = episode.name,
                    lineIndex = lineIdx,
                    episodeIndex = epIdx
                )
                val currentLineCount = selectedItem.playLines.getOrNull(lineIdx)?.episodes?.size ?: 1
                val matchedEntries = mutableListOf<Triple<Int, Int, VideoSourceOption>>()
                var initialOptionIdx = 0
                selectedItem.playLines.forEachIndexed { idx, line ->
                    if (idx == lineIdx) {
                        initialOptionIdx = matchedEntries.size
                        matchedEntries += Triple(
                            idx,
                            epIdx,
                            VideoSourceOption(
                                id = "${selectedItem.uniqueKey}:$idx:${episode.url}",
                                label = line.name.ifBlank { "线路 ${idx + 1}" },
                                subtitle = episode.name,
                                url = episode.url
                            )
                        )
                    } else {
                        val matchedIdx = matchEpisodeIndex(
                            targetName = episode.name,
                            targetIndex = epIdx,
                            targetCount = currentLineCount,
                            candidateNames = line.episodes.map { it.name }
                        )
                        val matchedEp = matchedIdx?.let { line.episodes.getOrNull(it) }
                        if (matchedIdx != null && matchedEp != null && matchedEp.url.isNotBlank()) {
                            matchedEntries += Triple(
                                idx,
                                matchedIdx,
                                VideoSourceOption(
                                    id = "${selectedItem.uniqueKey}:$idx:${matchedEp.url}",
                                    label = line.name.ifBlank { "线路 ${idx + 1}" },
                                    subtitle = matchedEp.name,
                                    url = matchedEp.url
                                )
                            )
                        }
                    }
                }
                onPlayVideo(
                    VideoPlayRequest(
                        title = "${selectedItem.title} - ${episode.name}",
                        url = episode.url,
                        sources = matchedEntries.map { it.third },
                        initialSourceIndex = initialOptionIdx,
                        onSourceSelected = { selectedOptIdx ->
                            matchedEntries.getOrNull(selectedOptIdx)?.let { (newLineIdx, newEpIdx, opt) ->
                                viewModel.recordOnlineWatch(
                                    item = selectedItem,
                                    episodeName = opt.subtitle.ifBlank { episode.name },
                                    lineIndex = newLineIdx,
                                    episodeIndex = newEpIdx
                                )
                            }
                        }
                    )
                )
            },
            onCacheEpisode = { episode ->
                viewModel.cacheOnlineEpisode(
                    title = "${selectedItem.title} - ${episode.name}",
                    url = episode.url
                )
            },
            modifier = modifier
        )
        return
    }

    // Show LIBVIO detail & cloud drive links page when an item is selected
    if (state.selectedLibvioItem != null) {
        BackHandler { viewModel.closeLibvioDetail() }
        LibvioDetailView(
            item = state.selectedLibvioItem!!,
            detail = state.libvioDetail,
            isLoading = state.isLibvioDetailLoading,
            error = state.libvioDetailError,
            resolvingEntryName = state.resolvingLibvioEntryName,
            lastResolvedLink = state.lastResolvedCloudLink,
            onBack = viewModel::closeLibvioDetail,
            onRetry = { viewModel.openLibvioDetail(state.selectedLibvioItem!!) },
            onEntryClick = { entry, lineName ->
                viewModel.resolveAndOpenLibvioEntry(entry, lineName) { resolved ->
                    openInSystemBrowser(resolved.url, resolved.extractCode)
                }
            },
            onOpenUrlInBrowser = openInSystemBrowser,
            onCopyText = copyToClipboard,
            modifier = modifier
        )
        return
    }

    val isTvEdition = BuildConfig.IS_TV_EDITION

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        if (!isTvEdition) {
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "影视资源",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    Surface(
                        onClick = { showDoubanDialog = true },
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF2E7D32).copy(alpha = 0.12f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BookmarkAdded,
                                contentDescription = "豆瓣片单",
                                tint = Color(0xFF2E7D32),
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (state.doubanCache.items.isNotEmpty()) {
                                    "豆瓣(${state.doubanCache.items.size})"
                                } else {
                                    "豆瓣片单"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFF2E7D32),
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    IconButton(
                        onClick = { showP115Dialog = true },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = if (p115Account.isLoggedIn) Icons.Rounded.CloudDone else Icons.Rounded.CloudUpload,
                            contentDescription = "115 网盘秒存",
                            tint = if (p115Account.isLoggedIn) Color(0xFF1565C0) else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = { showPasteMagnetDialog = true },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(Icons.Rounded.AddLink, contentDescription = "粘贴磁力链接", modifier = Modifier.size(20.dp))
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(Icons.Rounded.Settings, contentDescription = "设置", modifier = Modifier.size(20.dp))
                    }
                }
            }

            val tabIndex = MovieSubTab.entries.indexOf(state.activeTab)
            val totalDownloadCount = tasks.size + videoCacheTasks.size
            SecondaryTabRow(selectedTabIndex = tabIndex) {
                MovieSubTab.entries.forEach { tab ->
                    val title = if (tab == MovieSubTab.TASKS && totalDownloadCount > 0) {
                        "${tab.label}($totalDownloadCount)"
                    } else tab.label
                    Tab(
                        selected = state.activeTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        modifier = Modifier
                            .height(40.dp)
                            .tvFocusRing(
                                shape = RoundedCornerShape(10.dp),
                                includeChildFocus = true
                            ),
                        text = {
                            Text(
                                text = title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
        } else {
            Spacer(modifier = Modifier.height(8.dp))
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val effectiveTab = if (isTvEdition) MovieSubTab.ONLINE else state.activeTab
            when (effectiveTab) {
                MovieSubTab.ONLINE -> OnlineMovieBrowseTab(
                    state = state,
                    onSelectSection = viewModel::selectOnlineSection,
                    onQueryChange = viewModel::onOnlineQueryChange,
                    onSearch = viewModel::searchOnlineMovies,
                    onToggleSearchAll = viewModel::toggleOnlineSearchAllSources,
                    onSelectSource = viewModel::selectOnlineSource,
                    onSelectCategory = viewModel::selectOnlineCategory,
                    onRefresh = viewModel::refreshOnlineMovies,
                    onLoadMore = viewModel::loadMoreOnlineMovies,
                    onOpenItem = viewModel::openOnlineMovieDetail,
                    onOpenFavorite = viewModel::openOnlineFavorite,
                    onRemoveFavorite = viewModel::removeOnlineFavorite,
                    onOpenWatchRecord = viewModel::openOnlineWatchRecord,
                    onRemoveWatchRecord = viewModel::removeOnlineWatchRecord,
                    onClearWatchHistory = viewModel::clearOnlineWatchHistory
                )

                MovieSubTab.LIBVIO -> LibvioBrowseTab(
                    state = state,
                    onQueryChange = viewModel::onLibvioQueryChange,
                    onSearch = viewModel::searchLibvio,
                    onSelectCategory = viewModel::selectLibvioCategory,
                    onRefresh = {
                        if (state.isLibvioSearchMode && state.libvioQuery.isNotBlank()) {
                            viewModel.searchLibvio()
                        } else {
                            viewModel.loadLibvioCategory(state.libvioCategory)
                        }
                    },
                    onLoadMore = viewModel::loadMoreLibvio,
                    onOpenItem = viewModel::openLibvioDetail,
                    onOpenDomainSettings = { showLibvioDomainDialog = true },
                    onOpenWebsiteInBrowser = { url -> openInSystemBrowser(url, "") }
                )

                MovieSubTab.SEARCH -> MagnetSearchTab(
                    state = state,
                    p115Account = p115Account,
                    onQueryChange = viewModel::onQueryChange,
                    onSelectSource = viewModel::selectSource,
                    onSelectSortMode = viewModel::selectMagnetSortMode,
                    onSearch = viewModel::search,
                    onOpenP115Settings = { showP115Dialog = true },
                    onOpenDoubanWatchlist = { showDoubanDialog = true },
                    onStream = { item -> viewModel.startOnlineStream(item.magnetUri, item.title) },
                    onDownload = { item -> viewModel.startDownload(item.magnetUri, item.title) },
                    onSaveTo115 = { item -> viewModel.submitMagnetTo115(item) },
                    onOpenXunlei = { item ->
                        XunleiLauncher.openMagnetInXunlei(context, item.magnetUri, item.title)
                    },
                    onCopyMagnet = { item ->
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("magnet", item.magnetUri))
                        Toast.makeText(context, "已复制磁力链接", Toast.LENGTH_SHORT).show()
                    },
                    onOpenExternal = { item ->
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, item.magnetUri.toUri()))
                        }.onFailure {
                            Toast.makeText(context, "未检测到外部磁力/BT应用", Toast.LENGTH_SHORT).show()
                        }
                    }
                )

                MovieSubTab.TASKS -> TorrentTasksTab(
                    tasks = tasks,
                    videoCacheTasks = videoCacheTasks,
                    videoCachePath = viewModel.getVideoCacheDisplayPath(),
                    onOpenPathSettings = onOpenSettings,
                    onPlayCachedVideo = { cacheTask ->
                        if (cacheTask.playableUri.isNotBlank()) {
                            onPlayVideo(
                                VideoPlayRequest(
                                    title = cacheTask.title,
                                    url = cacheTask.playableUri
                                )
                            )
                        }
                    },
                    onRetryCachedVideo = viewModel::retryVideoCache,
                    onCancelCachedVideo = viewModel::cancelVideoCache,
                    onDeleteCachedVideo = viewModel::deleteVideoCache,
                    onPlay = { task ->
                        if (task.streamUrl.isNotBlank()) {
                            val targetUrl = if (task.state == TorrentTaskState.COMPLETED && task.videoFilePath.isNotBlank()) {
                                "file://${task.videoFilePath}"
                            } else {
                                task.streamUrl
                            }
                            onPlayVideo(
                                VideoPlayRequest(
                                    title = task.videoFileName.ifBlank { task.title },
                                    url = targetUrl,
                                    torrentInfoHash = task.infoHash
                                )
                            )
                        } else {
                            viewModel.startOnlineStream(task.magnetUri, task.title)
                        }
                    },
                    onTogglePause = viewModel::togglePause,
                    onBoost = viewModel::boostTorrentTask,
                    onOpenExternal = { task ->
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, task.magnetUri.toUri()))
                        }.onFailure {
                            Toast.makeText(context, "未检测到外部磁力/BT应用", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onExport = { viewModel.exportTaskToDownloads(it.infoHash) },
                    onRemove = { viewModel.removeTask(it.infoHash, deleteFiles = true) },
                    trackerCount = viewModel.getActiveTrackerCount()
                )
            }
        }
    }

    // Live Buffering Dialog for Online Magnet Streaming (边下边播)
    if (state.bufferingHash != null) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissBufferingDialog() },
            title = { Text("正在准备磁力在线播放") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = bufferingTask?.videoFileName?.ifBlank { bufferingTask.title }
                            ?: "正在连接 DHT / Tracker 节点...",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = bufferingTask?.state?.label ?: "解析磁力元数据...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (bufferingTask != null && bufferingTask.progress > 0f) {
                        LinearProgressIndicator(
                            progress = { bufferingTask.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "速度: ${FormatUtil.formatSpeed(bufferingTask?.downloadRateBps ?: 0L)}",
                            style = MaterialTheme.typography.labelSmall
                        )
                        Text(
                            text = "节点数: ${bufferingTask?.numPeers ?: 0}",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Text(
                        text = "提示：首尾关键帧缓冲完成后将自动开始播放，也可先转入后台下载。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                if (bufferingTask != null && bufferingTask.streamUrl.isNotBlank()) {
                    Button(onClick = {
                        viewModel.dismissBufferingDialog()
                        onPlayVideo(
                            VideoPlayRequest(
                                title = bufferingTask.videoFileName.ifBlank { bufferingTask.title },
                                url = bufferingTask.streamUrl,
                                torrentInfoHash = bufferingTask.infoHash
                            )
                        )
                    }) {
                        Text("立即播放")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    viewModel.dismissBufferingDialog()
                    viewModel.selectTab(MovieSubTab.TASKS)
                }) {
                    Text("转入后台任务")
                }
            }
        )
    }

    // Paste Magnet Dialog
    if (showPasteMagnetDialog) {
        var magnetText by remember { mutableStateOf("") }
        var nameText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPasteMagnetDialog = false },
            title = { Text("解析磁力链接") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = magnetText,
                        onValueChange = { magnetText = it },
                        label = { Text("粘贴 magnet:?xt=urn:btih:... 链接") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = nameText,
                        onValueChange = { nameText = it },
                        label = { Text("自定义任务名称 (可选)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = magnetText.isNotBlank(),
                    onClick = {
                        showPasteMagnetDialog = false
                        viewModel.startOnlineStream(magnetText.trim(), nameText.trim())
                    }
                ) {
                    Text("边下边播")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = magnetText.isNotBlank(),
                    onClick = {
                        showPasteMagnetDialog = false
                        viewModel.startDownload(magnetText.trim(), nameText.trim())
                    }
                ) {
                    Text("离线下载")
                }
            }
        )
    }

    if (showLibvioDomainDialog) {
        LibvioDomainDialog(
            currentUrl = state.libvioBaseUrl,
            onDismiss = { showLibvioDomainDialog = false },
            onSave = { newUrl ->
                showLibvioDomainDialog = false
                viewModel.updateLibvioBaseUrl(newUrl)
            }
        )
    }

    if (showDoubanDialog) {
        DoubanWatchlistDialog(
            cache = state.doubanCache,
            isLoading = state.isDoubanLoading,
            progressText = state.doubanProgressText,
            errorMessage = state.doubanError,
            onDismiss = { showDoubanDialog = false },
            onSync = viewModel::syncDoubanWatchlist,
            onClearCache = viewModel::clearDoubanWatchlist,
            onSearchOnline = { item ->
                showDoubanDialog = false
                viewModel.searchOnlineFromDouban(item)
            },
            onSearchMagnet = { item ->
                showDoubanDialog = false
                viewModel.searchMagnetFromDouban(item)
            }
        )
    }

    if (showP115Dialog) {
        P115CloudDialog(
            manager = viewModel.getP115Manager(),
            onDismiss = { showP115Dialog = false },
            onLoginSuccess = {
                showP115Dialog = false
                viewModel.onP115LoginSucceeded()
            }
        )
    }
}

@Composable
private fun MagnetSearchTab(
    state: MovieUiState,
    p115Account: P115AccountState,
    onQueryChange: (String) -> Unit,
    onSelectSource: (MagnetSourceId) -> Unit,
    onSelectSortMode: (MagnetSortMode) -> Unit,
    onSearch: (String?) -> Unit,
    onOpenP115Settings: () -> Unit,
    onOpenDoubanWatchlist: () -> Unit,
    onStream: (MagnetItem) -> Unit,
    onDownload: (MagnetItem) -> Unit,
    onSaveTo115: (MagnetItem) -> Unit,
    onOpenXunlei: (MagnetItem) -> Unit,
    onCopyMagnet: (MagnetItem) -> Unit,
    onOpenExternal: (MagnetItem) -> Unit
) {
    val visibleSources = remember(state.allowAdultSources) {
        MagnetSourceId.entries.filter { !it.isAdult || state.allowAdultSources }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        CompactMovieSearchBar(
            query = state.query,
            placeholder = "搜索 4K 影视/番剧/番号，或粘贴磁力链接",
            onQueryChange = onQueryChange,
            onSearch = { onSearch(null) }
        )

        Spacer(modifier = Modifier.height(6.dp))

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(visibleSources) { src ->
                FilterChip(
                    selected = state.selectedSource == src,
                    onClick = { onSelectSource(src) },
                    label = { Text(src.displayName) }
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Sort mode + 115 Cloud + Douban quick strip
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(MagnetSortMode.entries) { mode ->
                FilterChip(
                    selected = state.magnetSortMode == mode,
                    onClick = { onSelectSortMode(mode) },
                    label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.height(30.dp)
                )
            }
            item {
                FilterChip(
                    selected = p115Account.isLoggedIn,
                    onClick = onOpenP115Settings,
                    leadingIcon = {
                        Icon(
                            imageVector = if (p115Account.isLoggedIn) Icons.Rounded.CloudDone else Icons.Rounded.CloudUpload,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                    },
                    label = {
                        Text(
                            text = if (p115Account.isLoggedIn) {
                                "115·${p115Account.userName.ifBlank { "已绑" }}"
                            } else {
                                "绑定 115 秒存"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    },
                    modifier = Modifier.height(30.dp)
                )
            }
            item {
                FilterChip(
                    selected = state.doubanCache.items.isNotEmpty(),
                    onClick = onOpenDoubanWatchlist,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.BookmarkAdded,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                    },
                    label = { Text("豆瓣片单", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.height(30.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        when {
            state.isLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("正在检索 Cue 4K 及多节点磁力索引...")
                    }
                }
            }

            state.errorMessage != null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(20.dp)
                    ) {
                        Text(state.errorMessage, color = MaterialTheme.colorScheme.error)
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(onClick = { onSearch(null) }) { Text("重试") }
                    }
                }
            }

            state.results.isEmpty() -> {
                val hotMovies = listOf("沙丘2", "星际穿越", "奥本海默", "流浪地球2", "哪吒", "Dune")
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Movie,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "已接入 Cue 4K 蓝光原盘源，支持在线边下边播、115 一键离线秒存与迅雷秒存",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("热门关键词", style = MaterialTheme.typography.labelLarge)
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(hotMovies) { kw ->
                            FilterChip(
                                selected = false,
                                onClick = { onSearch(kw) },
                                label = { Text(kw) }
                            )
                        }
                    }
                }
            }

            else -> {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    items(state.results, key = { "${it.sourceName}-${it.infoHash}-${it.title}" }) { item ->
                        val itemKey = item.infoHash.ifBlank { item.title }
                        MagnetResultCard(
                            item = item,
                            isSubmitting115 = state.submitting115Hash == itemKey,
                            onStream = { onStream(item) },
                            onDownload = { onDownload(item) },
                            onSaveTo115 = { onSaveTo115(item) },
                            onOpenXunlei = { onOpenXunlei(item) },
                            onCopy = { onCopyMagnet(item) },
                            onExternal = { onOpenExternal(item) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MagnetResultCard(
    item: MagnetItem,
    isSubmitting115: Boolean,
    onStream: () -> Unit,
    onDownload: () -> Unit,
    onSaveTo115: () -> Unit,
    onOpenXunlei: () -> Unit,
    onCopy: () -> Unit,
    onExternal: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                if (item.posterUrl.isNotBlank()) {
                    AsyncImage(
                        model = item.posterUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(width = 56.dp, height = 82.dp)
                            .clip(RoundedCornerShape(10.dp))
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val sourceColor = if (item.sourceName == "Cue 4K") Color(0xFF6A1B9A) else MaterialTheme.colorScheme.primary
                        SmallPill(item.sourceName, sourceColor)
                        item.qualityTags.forEach { tag ->
                            val tagColor = when (tag) {
                                "4K" -> Color(0xFFD84315)
                                "杜比视界", "HDR10+", "HDR" -> Color(0xFFE65100)
                                "REMUX", "蓝光原盘", "蓝光" -> Color(0xFF1565C0)
                                "全景声" -> Color(0xFF5E35B1)
                                "中字" -> Color(0xFF2E7D32)
                                else -> Color(0xFF00897B)
                            }
                            SmallPill(tag, tagColor)
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = buildString {
                            append("大小: ${item.sizeText}")
                            if (item.seeders > 0 || item.leechers > 0) {
                                append(" · 做种 ${item.seeders} / 下载 ${item.leechers}")
                            }
                            if (item.dateText.isNotBlank()) {
                                append(" · ${item.dateText}")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onStream,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.PlayCircle, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("边下边播", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(
                    onClick = onDownload,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("BT下载", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                }
                IconButton(onClick = onCopy, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = "复制磁力", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onExternal, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "外部打开", modifier = Modifier.size(18.dp))
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    enabled = !isSubmitting115,
                    onClick = onSaveTo115,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.weight(1f).height(34.dp)
                ) {
                    if (isSubmitting115) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                    } else {
                        Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(15.dp))
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isSubmitting115) "提交中..." else "115 秒存",
                        maxLines = 1,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                OutlinedButton(
                    onClick = onOpenXunlei,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.weight(1f).height(34.dp)
                ) {
                    Icon(Icons.Rounded.FlashOn, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("迅雷秒存", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun TorrentTasksTab(
    tasks: List<TorrentTask>,
    videoCacheTasks: List<VideoCacheTask>,
    videoCachePath: String,
    onOpenPathSettings: () -> Unit,
    onPlayCachedVideo: (VideoCacheTask) -> Unit,
    onRetryCachedVideo: (String) -> Unit,
    onCancelCachedVideo: (String) -> Unit,
    onDeleteCachedVideo: (String) -> Unit,
    onPlay: (TorrentTask) -> Unit,
    onTogglePause: (String) -> Unit,
    onBoost: (String) -> Unit,
    onOpenExternal: (TorrentTask) -> Unit,
    onExport: (TorrentTask) -> Unit,
    onRemove: (TorrentTask) -> Unit,
    trackerCount: Int
) {
    if (tasks.isEmpty() && videoCacheTasks.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.size(44.dp)
                )
                Text("暂无离线缓存或磁力下载任务", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    text = "在线影视/动漫播放页可点「离线缓存」保存到本地或外置 SD 卡",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(onClick = onOpenPathSettings) {
                    Icon(Icons.Rounded.SdStorage, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("设置缓存路径 / SD 卡")
                }
            }
        }
        return
    }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        // Storage banner
        item(key = "cache_storage_banner") {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenPathSettings)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SdStorage,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "离线缓存路径：$videoCachePath",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "更改",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        if (videoCacheTasks.isNotEmpty()) {
            item(key = "section_video_cache") {
                Text(
                    text = "在线视频离线缓存 (${videoCacheTasks.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(videoCacheTasks, key = { "cache_${it.id}" }) { cacheTask ->
                VideoCacheTaskCard(
                    task = cacheTask,
                    onPlay = { onPlayCachedVideo(cacheTask) },
                    onRetry = { onRetryCachedVideo(cacheTask.id) },
                    onCancel = { onCancelCachedVideo(cacheTask.id) },
                    onDelete = { onDeleteCachedVideo(cacheTask.id) }
                )
            }
        }

        if (tasks.isNotEmpty()) {
            item(key = "section_torrent_tasks") {
                Text(
                    text = "磁力 / BT 任务 (${tasks.size}) · 已加载 $trackerCount 个高速 Tracker",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }

        items(tasks, key = { it.infoHash }) { task ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = task.videoFileName.ifBlank { task.title },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        SmallPill(
                            text = task.state.label,
                            color = when (task.state) {
                                TorrentTaskState.READY_TO_STREAM, TorrentTaskState.COMPLETED -> Color(0xFF2E7D32)
                                TorrentTaskState.ERROR -> MaterialTheme.colorScheme.error
                                TorrentTaskState.PAUSED -> Color(0xFF757575)
                                else -> MaterialTheme.colorScheme.primary
                            }
                        )
                    }

                    LinearProgressIndicator(
                        progress = { task.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${(task.progress * 100).toInt()}% · ${FormatUtil.formatFileSize(task.downloadedSize)} / ${FormatUtil.formatFileSize(task.totalSize)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${FormatUtil.formatSpeed(task.downloadRateBps)} · ${task.numPeers} 节点",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    if (task.errorMessage.isNotBlank()) {
                        Text(
                            text = task.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = { onPlay(task) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(2.dp))
                                Text(
                                    text = if (task.state == TorrentTaskState.COMPLETED) "本地播放" else "边下边播",
                                    maxLines = 1,
                                    softWrap = false,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                            if (task.state == TorrentTaskState.COMPLETED && task.videoFilePath.isNotBlank()) {
                                FilledTonalButton(
                                    onClick = { onExport(task) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(2.dp))
                                    Text(
                                        text = "导出",
                                        maxLines = 1,
                                        softWrap = false,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { onTogglePause(task.infoHash) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (task.state == TorrentTaskState.PAUSED) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(2.dp))
                                    Text(
                                        text = if (task.state == TorrentTaskState.PAUSED) "继续" else "暂停",
                                        maxLines = 1,
                                        softWrap = false,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(0.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (task.state != TorrentTaskState.COMPLETED) {
                                IconButton(
                                    onClick = { onBoost(task.infoHash) },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Bolt,
                                        contentDescription = "更新 Tracker 并加速重连",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { onOpenExternal(task) },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                        contentDescription = "用外部下载器打开",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onRemove(task) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Delete,
                                    contentDescription = "删除任务",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoCacheTaskCard(
    task: VideoCacheTask,
    onPlay: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                SmallPill(
                    text = task.status.label,
                    color = when (task.status) {
                        VideoCacheStatus.COMPLETED -> Color(0xFF2E7D32)
                        VideoCacheStatus.FAILED -> MaterialTheme.colorScheme.error
                        VideoCacheStatus.CANCELED -> Color(0xFF757575)
                        else -> MaterialTheme.colorScheme.primary
                    }
                )
            }

            if (task.status == VideoCacheStatus.PARSING || task.status == VideoCacheStatus.MERGING) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(
                    progress = { task.progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val leftInfo = buildString {
                    append("${(task.progress * 100).toInt()}%")
                    if (task.totalSegments > 0) {
                        append(" · ${task.downloadedSegments}/${task.totalSegments} 分片")
                    }
                    if (task.downloadedBytes > 0L) {
                        append(" · ${FormatUtil.formatFileSize(task.downloadedBytes)}")
                    }
                }
                Text(
                    text = leftInfo,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (task.speedBps > 0L && task.status == VideoCacheStatus.DOWNLOADING) {
                    Text(
                        text = FormatUtil.formatSpeed(task.speedBps),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (task.filteredAdSegments > 0) {
                Text(
                    text = "已自动过滤 ${task.filteredAdSegments} 个广告切片",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF2E7D32)
                )
            }

            if (task.displayPath.isNotBlank() && task.status == VideoCacheStatus.COMPLETED) {
                Text(
                    text = "保存位置: ${task.displayPath}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (task.errorMessage.isNotBlank()) {
                Text(
                    text = task.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (task.status) {
                    VideoCacheStatus.COMPLETED -> {
                        Button(
                            onClick = onPlay,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("离线播放")
                        }
                    }

                    VideoCacheStatus.PARSING, VideoCacheStatus.DOWNLOADING, VideoCacheStatus.MERGING -> {
                        OutlinedButton(
                            onClick = onCancel,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("取消")
                        }
                    }

                    VideoCacheStatus.FAILED, VideoCacheStatus.CANCELED -> {
                        FilledTonalButton(
                            onClick = onRetry,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("重试")
                        }
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = "删除缓存",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
internal fun CompactMovieSearchBar(
    query: String,
    placeholder: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isTv = LocalIsTv.current
    if (isTv) {
        var showSearchDialog by remember { mutableStateOf(false) }
        var draftQuery by remember(query) { mutableStateOf(query) }

        Row(
            modifier = modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .tvFocusRing(shape = RoundedCornerShape(12.dp))
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                        draftQuery = query
                        showSearchDialog = true
                    },
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = query.ifBlank { placeholder },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (query.isBlank()) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    ) {
                        Text(
                            text = "按确定搜索",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier
                        .size(36.dp)
                        .tvFocusRing(shape = RoundedCornerShape(10.dp), includeChildFocus = true)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Clear,
                        contentDescription = "清空搜索",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (showSearchDialog) {
            val focusRequester = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                focusRequester.requestFocus()
            }
            AlertDialog(
                onDismissRequest = { showSearchDialog = false },
                title = { Text("搜索影视") },
                text = {
                    OutlinedTextField(
                        value = draftQuery,
                        onValueChange = { draftQuery = it.replace("\n", "") },
                        singleLine = true,
                        placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            onQueryChange(draftQuery)
                            showSearchDialog = false
                            onSearch()
                        }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                    )
                },
                confirmButton = {
                    Button(onClick = {
                        onQueryChange(draftQuery)
                        showSearchDialog = false
                        onSearch()
                    }) {
                        Text("搜索")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showSearchDialog = false }) {
                        Text("取消")
                    }
                }
            )
        }
        return
    }

    val focusManager = LocalFocusManager.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = { onQueryChange(it.replace("\n", "")) },
                    singleLine = true,
                    maxLines = 1,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        focusManager.clearFocus()
                        onSearch()
                    }),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Clear,
                        contentDescription = "清空",
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        focusManager.clearFocus()
                        onSearch()
                    }
            ) {
                Text(
                    text = "搜索",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun SmallPill(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = text,
            color = color,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}
