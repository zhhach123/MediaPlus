package com.zhhach.mediaplus.desktop.ui.movie

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.zhhach.mediaplus.core.util.FormatUtil
import com.zhhach.mediaplus.desktop.core.DesktopAppContainer
import com.zhhach.mediaplus.desktop.core.DesktopDownloadStatus
import com.zhhach.mediaplus.desktop.core.DesktopLibvioRepository
import com.zhhach.mediaplus.desktop.core.DesktopSystemActions
import com.zhhach.mediaplus.desktop.core.DesktopVideoPlayRequest
import com.zhhach.mediaplus.desktop.core.DesktopVideoSourceOption
import com.zhhach.mediaplus.feature.movie.model.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

enum class DesktopMovieSubTab(val label: String) {
    ONLINE("在线影视"),
    LIBVIO("LIBVIO 云盘"),
    MAGNET("磁力 / 4K 搜索"),
    DOWNLOADS("离线 / BT 任务")
}

@Composable
fun DesktopMovieScreen(
    pendingMagnetQuery: String?,
    onConsumePendingMagnetQuery: () -> Unit,
    onPlayVideo: (DesktopVideoPlayRequest) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val onlineRepo = DesktopAppContainer.onlineMovieRepository
    val libvioRepo = DesktopAppContainer.libvioRepository
    val magnetRepo = DesktopAppContainer.magnetSearchRepository
    val p115 = DesktopAppContainer.p115CloudManager
    val torrentEngine = DesktopAppContainer.torrentEngine
    val downloadManager = DesktopAppContainer.downloadManager

    var activeTab by remember { mutableStateOf(DesktopMovieSubTab.ONLINE) }
    var showDoubanDialog by remember { mutableStateOf(false) }
    var showP115Dialog by remember { mutableStateOf(false) }
    val p115Account by p115.accountState.collectAsState()

    // --- ONLINE STATE ---
    var onlineSources by remember { mutableStateOf(onlineRepo.getSources()) }
    var selectedSource by remember { mutableStateOf(onlineRepo.getSelectedSource()) }
    var onlineCategories by remember { mutableStateOf(listOf(OnlineMovieCategory.LATEST)) }
    var selectedCategory by remember { mutableStateOf(OnlineMovieCategory.LATEST) }
    var onlineQuery by remember { mutableStateOf("") }
    var onlineAggregateSearch by remember { mutableStateOf(true) }
    var onlineItems by remember { mutableStateOf<List<OnlineMovieItem>>(emptyList()) }
    var onlinePage by remember { mutableStateOf(1) }
    var onlinePageCount by remember { mutableStateOf(1) }
    var onlineLoading by remember { mutableStateOf(false) }
    var onlineError by remember { mutableStateOf<String?>(null) }
    var onlineMode by remember { mutableStateOf(0) } // 0=列表, 1=收藏, 2=历史
    var onlineDetail by remember { mutableStateOf<OnlineMovieItem?>(null) }
    var onlineDetailLoading by remember { mutableStateOf(false) }
    val onlineFavorites by onlineRepo.favorites.collectAsState()
    var onlineHistory by remember { mutableStateOf(onlineRepo.getRecentWatchRecords()) }

    fun loadOnlineList(source: OnlineMovieSource = selectedSource, cat: OnlineMovieCategory = selectedCategory, page: Int = 1) {
        scope.launch {
            onlineLoading = true
            onlineError = null
            onlineMode = 0
            runCatching {
                val res = onlineRepo.fetchList(source, cat.id, page)
                onlineItems = res.items
                onlinePage = res.page
                onlinePageCount = res.pageCount.coerceAtLeast(1)
            }.onFailure { err ->
                onlineError = err.message ?: "加载影视列表失败"
            }
            onlineLoading = false
        }
    }

    fun searchOnline(keyword: String) {
        val kw = keyword.trim()
        if (kw.isBlank()) {
            loadOnlineList()
            return
        }
        scope.launch {
            onlineLoading = true
            onlineError = null
            onlineMode = 0
            runCatching {
                onlineItems = if (onlineAggregateSearch) {
                    onlineRepo.searchAllSources(kw)
                } else {
                    onlineRepo.searchSource(selectedSource, kw).items
                }
                onlinePage = 1
                onlinePageCount = 1
            }.onFailure { err ->
                onlineError = err.message ?: "搜索失败"
            }
            onlineLoading = false
        }
    }

    fun openOnlineDetail(item: OnlineMovieItem) {
        onlineDetail = item
        scope.launch {
            onlineDetailLoading = true
            runCatching {
                val src = onlineSources.firstOrNull { it.id == item.sourceId } ?: selectedSource
                onlineDetail = onlineRepo.fetchDetail(src, item.id)
            }.onFailure { err ->
                onShowMessage("加载详情失败：${err.message}")
            }
            onlineDetailLoading = false
        }
    }

    LaunchedEffect(selectedSource.id) {
        runCatching {
            onlineCategories = onlineRepo.fetchCategories(selectedSource)
            selectedCategory = onlineCategories.firstOrNull() ?: OnlineMovieCategory.LATEST
        }
        loadOnlineList(selectedSource, OnlineMovieCategory.LATEST, 1)
    }

    // --- LIBVIO STATE ---
    var libvioCategory by remember { mutableStateOf(LibvioCategory.HOME) }
    var libvioQuery by remember { mutableStateOf("") }
    var libvioItems by remember { mutableStateOf<List<LibvioItem>>(emptyList()) }
    var libvioLoading by remember { mutableStateOf(false) }
    var libvioError by remember { mutableStateOf<String?>(null) }
    var libvioDetail by remember { mutableStateOf<LibvioDetail?>(null) }
    var libvioDetailLoading by remember { mutableStateOf(false) }
    var libvioBaseUrl by remember { mutableStateOf(libvioRepo.getBaseUrl()) }

    fun loadLibvio(cat: LibvioCategory = libvioCategory) {
        scope.launch {
            libvioLoading = true
            libvioError = null
            runCatching { libvioItems = libvioRepo.fetchCategory(cat, 1) }
                .onFailure { libvioError = it.message ?: "LIBVIO 加载失败" }
            libvioLoading = false
        }
    }

    // --- MAGNET STATE ---
    var magnetQuery by remember { mutableStateOf("") }
    var magnetSource by remember { mutableStateOf(MagnetSourceId.ALL) }
    var magnetSort by remember { mutableStateOf(MagnetSortMode.SMART) }
    var magnetItems by remember { mutableStateOf<List<MagnetItem>>(emptyList()) }
    var magnetLoading by remember { mutableStateOf(false) }
    var magnetError by remember { mutableStateOf<String?>(null) }
    var customMagnetInput by remember { mutableStateOf("") }

    fun searchMagnet(keyword: String, preferredSource: MagnetSourceId = magnetSource) {
        val kw = keyword.trim()
        if (kw.isBlank()) return
        magnetQuery = kw
        magnetSource = preferredSource
        scope.launch {
            magnetLoading = true
            magnetError = null
            runCatching {
                val raw = magnetRepo.search(kw, preferredSource)
                magnetItems = when (magnetSort) {
                    MagnetSortMode.SMART -> raw.sortedWith(
                        compareByDescending<MagnetItem> { it.qualityScore }.thenByDescending { it.seeders }
                    )
                    MagnetSortMode.QUALITY_4K -> raw.sortedWith(
                        compareByDescending<MagnetItem> { it.qualityTags.any { t -> t.contains("4K", true) || t.contains("2160") } }
                            .thenByDescending { it.qualityScore }
                            .thenByDescending { it.seeders }
                    )
                    MagnetSortMode.SEEDERS -> raw.sortedByDescending { it.seeders }
                }
            }.onFailure { err ->
                magnetError = err.message ?: "磁力搜索失败"
            }
            magnetLoading = false
        }
    }

    fun startMagnetStreaming(magnetUri: String, title: String) {
        scope.launch {
            onShowMessage("正在连接 DHT / Tracker 解析磁力并准备边下边播...")
            torrentEngine.startStreaming(magnetUri, title).onSuccess { initialTask ->
                activeTab = DesktopMovieSubTab.DOWNLOADS
                // Wait up to 25s for local stream URL to become ready, then auto-open video player!
                var readyUrl = initialTask.streamUrl
                repeat(25) {
                    if (readyUrl.isNotBlank()) return@repeat
                    delay(1000)
                    readyUrl = torrentEngine.tasks.value
                        .firstOrNull { it.infoHash.equals(initialTask.infoHash, true) }
                        ?.streamUrl.orEmpty()
                }
                if (readyUrl.isNotBlank()) {
                    onPlayVideo(
                        DesktopVideoPlayRequest(
                            title = title,
                            url = readyUrl,
                            torrentInfoHash = initialTask.infoHash
                        )
                    )
                } else {
                    onShowMessage("磁力任务已在「离线 / BT 任务」中继续解析，就绪后可随时点击播放")
                }
            }.onFailure { err ->
                onShowMessage("启动边下边播失败：${err.message}")
            }
        }
    }

    fun submitTo115(magnetUri: String, title: String) {
        if (!p115.isLoggedIn()) {
            showP115Dialog = true
            onShowMessage("请先扫码登录 115 网盘")
            return
        }
        scope.launch {
            onShowMessage("正在提交 115 离线秒存：$title")
            val res = p115.submitMagnet(magnetUri)
            if (res.authExpired) {
                showP115Dialog = true
            }
            onShowMessage(res.message)
        }
    }

    // Handle jump from hidden catalog or Douban dialog
    LaunchedEffect(pendingMagnetQuery) {
        if (!pendingMagnetQuery.isNullOrBlank()) {
            activeTab = DesktopMovieSubTab.MAGNET
            searchMagnet(pendingMagnetQuery, MagnetSourceId.ALL)
            onConsumePendingMagnetQuery()
        }
    }

    LaunchedEffect(activeTab) {
        if (activeTab == DesktopMovieSubTab.LIBVIO && libvioItems.isEmpty() && !libvioLoading) {
            loadLibvio()
        }
    }

    val btTasks by torrentEngine.tasks.collectAsState()
    val videoCaches by downloadManager.videoCaches.collectAsState()

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Header bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                DesktopMovieSubTab.entries.forEach { tab ->
                    val badgeCount = if (tab == DesktopMovieSubTab.DOWNLOADS) btTasks.size + videoCaches.size else 0
                    FilterChip(
                        selected = activeTab == tab,
                        onClick = { activeTab = tab },
                        label = {
                            Text(if (badgeCount > 0) "${tab.label} ($badgeCount)" else tab.label)
                        }
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { showDoubanDialog = true }) {
                    Icon(Icons.Rounded.MovieFilter, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("豆瓣片单")
                }
                FilledTonalButton(onClick = { showP115Dialog = true }) {
                    Icon(Icons.Rounded.CloudDone, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (p115Account.isLoggedIn) "115 已登录" else "115 秒存")
                }
            }
        }

        when (activeTab) {
            DesktopMovieSubTab.ONLINE -> {
                // Source switcher + search bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = onlineQuery,
                        onValueChange = { onlineQuery = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        placeholder = { Text("搜索全网在线影视（支持多源聚合）...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (onlineQuery.isNotBlank()) {
                                IconButton(onClick = { onlineQuery = ""; loadOnlineList() }) {
                                    Icon(Icons.Rounded.Close, contentDescription = null)
                                }
                            }
                        }
                    )
                    FilterChip(
                        selected = onlineAggregateSearch,
                        onClick = { onlineAggregateSearch = !onlineAggregateSearch },
                        label = { Text("全源聚合") }
                    )
                    Button(onClick = { searchOnline(onlineQuery) }) { Text("搜索") }
                    FilterChip(
                        selected = onlineMode == 1,
                        onClick = { onlineMode = if (onlineMode == 1) 0 else 1 },
                        label = { Text("收藏 (${onlineFavorites.size})") }
                    )
                    FilterChip(
                        selected = onlineMode == 2,
                        onClick = {
                            onlineHistory = onlineRepo.getRecentWatchRecords()
                            onlineMode = if (onlineMode == 2) 0 else 2
                        },
                        label = { Text("历史") }
                    )
                }

                // Sources row
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(onlineSources, key = { it.id }) { src ->
                        FilterChip(
                            selected = selectedSource.id == src.id && onlineMode == 0,
                            onClick = {
                                onlineSources = onlineRepo.getSources()
                                selectedSource = src
                                onlineRepo.setSelectedSourceId(src.id)
                                onlineMode = 0
                            },
                            label = { Text(src.name) }
                        )
                    }
                }

                // Categories row
                if (onlineMode == 0 && onlineQuery.isBlank() && onlineCategories.size > 1) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(onlineCategories, key = { it.id }) { cat ->
                            FilterChip(
                                selected = selectedCategory.id == cat.id,
                                onClick = {
                                    selectedCategory = cat
                                    loadOnlineList(selectedSource, cat, 1)
                                },
                                label = { Text(cat.name) }
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        onlineMode == 1 -> {
                            val favItems = onlineFavorites.map { it.toOnlineMovieItem() }
                            if (favItems.isEmpty()) {
                                EmptyHint("暂无收藏影视")
                            } else {
                                OnlineMovieGrid(favItems, onClick = ::openOnlineDetail)
                            }
                        }
                        onlineMode == 2 -> {
                            if (onlineHistory.isEmpty()) {
                                EmptyHint("暂无观看记录")
                            } else {
                                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(onlineHistory, key = { it.uniqueKey }) { rec ->
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            tonalElevation = 1.dp,
                                            modifier = Modifier.fillMaxWidth().clickable { openOnlineDetail(rec.toOnlineMovieItem()) }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                AsyncImage(
                                                    model = rec.coverUrl,
                                                    contentDescription = rec.title,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.size(48.dp, 64.dp).clip(RoundedCornerShape(6.dp))
                                                )
                                                Column(Modifier.weight(1f)) {
                                                    Text(rec.title, fontWeight = FontWeight.SemiBold)
                                                    Text(
                                                        "${rec.sourceName} · 上次看到：${rec.episodeName}",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                IconButton(onClick = {
                                                    onlineRepo.removeWatchRecord(rec.uniqueKey)
                                                    onlineHistory = onlineRepo.getRecentWatchRecords()
                                                }) { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        onlineLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        onlineError != null -> ErrorHint(onlineError!!) { loadOnlineList() }
                        onlineItems.isEmpty() -> EmptyHint("未找到相关影视")
                        else -> Column(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(1f)) {
                                OnlineMovieGrid(onlineItems, onClick = ::openOnlineDetail)
                            }
                            if (onlinePageCount > 1) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedButton(
                                        enabled = onlinePage > 1,
                                        onClick = { loadOnlineList(selectedSource, selectedCategory, onlinePage - 1) }
                                    ) { Text("上一页") }
                                    Text("  第 $onlinePage / $onlinePageCount 页  ", style = MaterialTheme.typography.labelLarge)
                                    OutlinedButton(
                                        enabled = onlinePage < onlinePageCount,
                                        onClick = { loadOnlineList(selectedSource, selectedCategory, onlinePage + 1) }
                                    ) { Text("下一页") }
                                }
                            }
                        }
                    }
                }
            }

            DesktopMovieSubTab.LIBVIO -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = libvioQuery,
                        onValueChange = { libvioQuery = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        placeholder = { Text("搜索 LIBVIO 云盘资源（夸克 / UC / 百度 / 迅雷）...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) }
                    )
                    Button(onClick = {
                        scope.launch {
                            libvioLoading = true
                            libvioError = null
                            runCatching {
                                libvioItems = if (libvioQuery.isBlank()) libvioRepo.fetchCategory(libvioCategory, 1)
                                else libvioRepo.search(libvioQuery)
                            }.onFailure { libvioError = it.message }
                            libvioLoading = false
                        }
                    }) { Text("搜索") }
                    OutlinedButton(onClick = {
                        val mirrors = DesktopLibvioRepository.PRESET_MIRRORS
                        val next = mirrors[(mirrors.indexOf(libvioBaseUrl) + 1) % mirrors.size]
                        libvioRepo.setBaseUrl(next)
                        libvioBaseUrl = next
                        onShowMessage("已切换 LIBVIO 镜像：$next")
                        loadLibvio()
                    }) { Text("切换镜像") }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(LibvioCategory.entries, key = { it.name }) { cat ->
                        FilterChip(
                            selected = libvioCategory == cat,
                            onClick = {
                                libvioCategory = cat
                                loadLibvio(cat)
                            },
                            label = { Text(cat.label) }
                        )
                    }
                }

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        libvioLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        libvioError != null -> ErrorHint(libvioError!!) { loadLibvio() }
                        libvioItems.isEmpty() -> EmptyHint("暂无 LIBVIO 资源")
                        else -> LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 160.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(libvioItems, key = { it.detailUrl }) { item ->
                                PosterCard(
                                    title = item.title,
                                    coverUrl = item.coverUrl,
                                    badge = item.badge,
                                    subtitle = item.subtitle,
                                    onClick = {
                                        scope.launch {
                                            libvioDetailLoading = true
                                            runCatching { libvioDetail = libvioRepo.fetchDetail(item) }
                                                .onFailure { onShowMessage("获取详情失败：${it.message}") }
                                            libvioDetailLoading = false
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            DesktopMovieSubTab.MAGNET -> {
                val allowAdult = magnetRepo.isAllowAdultSources()
                val visibleSources = MagnetSourceId.entries.filter { allowAdult || !it.isAdult }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = magnetQuery,
                        onValueChange = { magnetQuery = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        placeholder = { Text("输入片名 / 番剧 / 番号 搜索 4K 磁力资源...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) }
                    )
                    Button(onClick = { searchMagnet(magnetQuery) }) { Text("搜磁力") }
                }

                // Direct magnet paste quick bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = customMagnetInput,
                        onValueChange = { customMagnetInput = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        placeholder = { Text("粘贴 magnet:?xt=... 链接，直接边下边播 / 下载 / 115 秒存") }
                    )
                    FilledTonalButton(
                        enabled = customMagnetInput.isNotBlank(),
                        onClick = { startMagnetStreaming(customMagnetInput.trim(), "自定义磁力播放") }
                    ) { Text("边下边播") }
                    OutlinedButton(
                        enabled = customMagnetInput.isNotBlank(),
                        onClick = { submitTo115(customMagnetInput.trim(), "自定义磁力") }
                    ) { Text("115 秒存") }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LazyRow(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(visibleSources, key = { it.name }) { src ->
                            FilterChip(
                                selected = magnetSource == src,
                                onClick = {
                                    magnetSource = src
                                    if (magnetQuery.isNotBlank()) searchMagnet(magnetQuery, src)
                                },
                                label = { Text(src.displayName) }
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        MagnetSortMode.entries.forEach { mode ->
                            FilterChip(
                                selected = magnetSort == mode,
                                onClick = {
                                    magnetSort = mode
                                    if (magnetQuery.isNotBlank()) searchMagnet(magnetQuery, magnetSource)
                                },
                                label = { Text(mode.label) }
                            )
                        }
                    }
                }

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        magnetLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        magnetError != null -> ErrorHint(magnetError!!) { searchMagnet(magnetQuery) }
                        magnetItems.isEmpty() -> EmptyHint("输入关键词搜索 Cue 4K / Knaben / Nyaa / 蜜柑 / 动漫花园 等磁力资源")
                        else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(magnetItems, key = { "${it.sourceName}_${it.infoHash}_${it.title.hashCode()}" }) { item ->
                                MagnetResultCard(
                                    item = item,
                                    onStream = { startMagnetStreaming(item.magnetUri, item.title) },
                                    onDownload = {
                                        scope.launch {
                                            torrentEngine.startDownload(item.magnetUri, item.title)
                                                .onSuccess {
                                                    onShowMessage("已添加 BT 下载任务：${item.title}")
                                                    activeTab = DesktopMovieSubTab.DOWNLOADS
                                                }
                                                .onFailure { onShowMessage("添加下载失败：${it.message}") }
                                        }
                                    },
                                    onSave115 = { submitTo115(item.magnetUri, item.title) },
                                    onCopy = {
                                        DesktopSystemActions.copyToClipboard(item.magnetUri)
                                        onShowMessage("已复制磁力链接")
                                    }
                                )
                            }
                        }
                    }
                }
            }

            DesktopMovieSubTab.DOWNLOADS -> {
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("BT 磁力任务 (${btTasks.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            TextButton(onClick = { DesktopSystemActions.openFileOrFolder(torrentEngine.getSaveDir()) }) {
                                Text("打开 BT 下载目录")
                            }
                        }
                    }
                    if (btTasks.isEmpty()) {
                        item {
                            Text("暂无 BT 下载任务", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                    } else {
                        items(btTasks, key = { it.infoHash }) { task ->
                            Surface(shape = RoundedCornerShape(10.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(task.title, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(task.state.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                    }
                                    LinearProgressIndicator(progress = { task.progress }, modifier = Modifier.fillMaxWidth())
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            "${(task.progress * 100).toInt()}% · ${FormatUtil.formatFileSize(task.downloadedSize)}/${FormatUtil.formatFileSize(task.totalSize)} · ↓${FormatUtil.formatSpeed(task.downloadRateBps)} · ${task.numPeers} Peers",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (task.streamUrl.isNotBlank() || (task.videoFilePath.isNotBlank() && File(task.videoFilePath).isFile)) {
                                                FilledTonalButton(onClick = {
                                                    val playUrl = if (task.state == TorrentTaskState.COMPLETED && File(task.videoFilePath).isFile) {
                                                        task.videoFilePath
                                                    } else task.streamUrl
                                                    onPlayVideo(
                                                        DesktopVideoPlayRequest(
                                                            title = task.title,
                                                            url = playUrl,
                                                            torrentInfoHash = task.infoHash
                                                        )
                                                    )
                                                }) { Text("播放") }
                                            }
                                            OutlinedButton(onClick = { torrentEngine.togglePause(task.infoHash) }) {
                                                Text(if (task.state == TorrentTaskState.PAUSED) "继续" else "暂停")
                                            }
                                            IconButton(onClick = { torrentEngine.removeTask(task.infoHash, deleteFiles = false) }) {
                                                Icon(Icons.Rounded.DeleteOutline, contentDescription = null)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("在线影视 / 动漫离线缓存 (${videoCaches.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            TextButton(onClick = { DesktopSystemActions.openFileOrFolder(downloadManager.getVideoCacheDir()) }) {
                                Text("打开视频缓存目录")
                            }
                        }
                    }
                    if (videoCaches.isEmpty()) {
                        item {
                            Text("暂无离线缓存视频", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                    } else {
                        items(videoCaches, key = { it.id }) { cache ->
                            Surface(shape = RoundedCornerShape(10.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(cache.title, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${cache.statusEnum.label} · ${cache.detailText}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                    }
                                    if (cache.statusEnum == DesktopDownloadStatus.DOWNLOADING) {
                                        LinearProgressIndicator(progress = { cache.progress }, modifier = Modifier.fillMaxWidth())
                                    }
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        if (cache.statusEnum == DesktopDownloadStatus.COMPLETED && File(cache.filePath).isFile) {
                                            FilledTonalButton(onClick = {
                                                onPlayVideo(DesktopVideoPlayRequest(title = cache.title, url = cache.filePath))
                                            }) { Text("本地播放") }
                                            Spacer(Modifier.width(6.dp))
                                        }
                                        IconButton(onClick = { downloadManager.removeVideoCache(cache.id, deleteFile = true) }) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null)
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

    // Online Movie Detail Dialog
    onlineDetail?.let { detail ->
        OnlineMovieDetailDialog(
            detail = detail,
            isLoading = onlineDetailLoading,
            isFavorite = onlineFavorites.any { it.uniqueKey == detail.uniqueKey },
            onToggleFavorite = {
                val nowFav = onlineRepo.toggleFavorite(detail)
                onShowMessage(if (nowFav) "已加入收藏" else "已取消收藏")
            },
            onDismiss = { onlineDetail = null },
            onPlayEpisode = { lineIndex, epIndex ->
                val line = detail.playLines.getOrNull(lineIndex) ?: return@OnlineMovieDetailDialog
                val ep = line.episodes.getOrNull(epIndex) ?: return@OnlineMovieDetailDialog
                onlineRepo.saveWatchRecord(
                    OnlineMovieWatchRecord(
                        uniqueKey = detail.uniqueKey,
                        sourceId = detail.sourceId,
                        sourceName = detail.sourceName,
                        vodId = detail.id,
                        title = detail.title,
                        coverUrl = detail.coverUrl,
                        remarks = detail.remarks,
                        typeName = detail.typeName,
                        year = detail.year,
                        episodeName = ep.name,
                        lineIndex = lineIndex,
                        episodeIndex = epIndex
                    )
                )
                // Collect ALL available sources/lines for this episode so in-player source switching & speed test work seamlessly!
                val candidateSources = detail.playLines.mapIndexedNotNull { idx, candidateLine ->
                    val matchingEp = candidateLine.episodes.firstOrNull { it.name == ep.name }
                        ?: candidateLine.episodes.getOrNull(epIndex)
                        ?: return@mapIndexedNotNull null
                    DesktopVideoSourceOption(
                        id = "${detail.uniqueKey}_$idx",
                        label = "${detail.sourceName} · ${candidateLine.name}",
                        url = matchingEp.url
                    )
                }
                val activeIdx = candidateSources.indexOfFirst { it.url == ep.url }.coerceAtLeast(0)
                onlineDetail = null
                onPlayVideo(
                    DesktopVideoPlayRequest(
                        title = "${detail.title} · ${ep.name}",
                        url = ep.url,
                        sources = candidateSources,
                        activeSourceIndex = activeIdx
                    )
                )
            },
            onCacheEpisode = { ep ->
                downloadManager.enqueueVideoCache(title = "${detail.title}_${ep.name}", url = ep.url)
                onShowMessage("已添加离线缓存：${detail.title} ${ep.name}")
            }
        )
    }

    // LIBVIO Detail Dialog
    if (libvioDetail != null || libvioDetailLoading) {
        LibvioDetailDialog(
            detail = libvioDetail,
            isLoading = libvioDetailLoading,
            onDismiss = { libvioDetail = null; libvioDetailLoading = false },
            onOpenEntry = { entry, lineName ->
                scope.launch {
                    runCatching {
                        val resolved = libvioRepo.resolveCloudLink(entry, lineName)
                        if (resolved.extractCode.isNotBlank()) {
                            DesktopSystemActions.copyToClipboard(resolved.extractCode)
                            onShowMessage("已自动复制提取码 ${resolved.extractCode}，正在浏览器打开 ${resolved.driveType.displayName}")
                        } else {
                            onShowMessage("正在浏览器打开 ${resolved.driveType.displayName}")
                        }
                        DesktopSystemActions.openUrl(resolved.url)
                    }.onFailure { err ->
                        onShowMessage("解析云盘链接失败：${err.message}")
                    }
                }
            }
        )
    }

    if (showDoubanDialog) {
        DesktopDoubanDialog(
            onDismiss = { showDoubanDialog = false },
            onSearchOnline = { kw ->
                activeTab = DesktopMovieSubTab.ONLINE
                onlineQuery = kw
                searchOnline(kw)
            },
            onSearchMagnet4K = { kw ->
                activeTab = DesktopMovieSubTab.MAGNET
                magnetSort = MagnetSortMode.QUALITY_4K
                searchMagnet(kw, MagnetSourceId.ALL)
            },
            onShowMessage = onShowMessage
        )
    }

    if (showP115Dialog) {
        DesktopP115Dialog(
            onDismiss = { showP115Dialog = false },
            onShowMessage = onShowMessage
        )
    }
}

@Composable
private fun OnlineMovieGrid(items: List<OnlineMovieItem>, onClick: (OnlineMovieItem) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 158.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(items, key = { it.uniqueKey }) { item ->
            PosterCard(
                title = item.title,
                coverUrl = item.coverUrl,
                badge = item.remarks.ifBlank { item.year },
                subtitle = "${item.sourceName} · ${item.typeName}",
                onClick = { onClick(item) }
            )
        }
    }
}

@Composable
fun PosterCard(
    title: String,
    coverUrl: String,
    badge: String = "",
    subtitle: String = "",
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp)
    ) {
        Column {
            Box(modifier = Modifier.fillMaxWidth().aspectRatio(0.72f).background(MaterialTheme.colorScheme.surfaceVariant)) {
                if (coverUrl.isNotBlank()) {
                    AsyncImage(
                        model = coverUrl,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (badge.isNotBlank()) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(bottomStart = 8.dp),
                        modifier = Modifier.align(Alignment.TopEnd)
                    ) {
                        Text(
                            badge,
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun MagnetResultCard(
    item: MagnetItem,
    onStream: () -> Unit,
    onDownload: () -> Unit,
    onSave115: () -> Unit,
    onCopy: () -> Unit
) {
    Surface(shape = RoundedCornerShape(10.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (item.posterUrl.isNotBlank()) {
                AsyncImage(
                    model = item.posterUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(46.dp, 64.dp).clip(RoundedCornerShape(6.dp))
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Badge(containerColor = MaterialTheme.colorScheme.primaryContainer) {
                        Text(item.sourceName, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    item.qualityTags.take(4).forEach { tag ->
                        Badge(containerColor = MaterialTheme.colorScheme.tertiaryContainer) {
                            Text(tag, color = MaterialTheme.colorScheme.onTertiaryContainer)
                        }
                    }
                    Text(
                        "${item.sizeText} · 做种 ${item.seeders} · ${item.dateText}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilledTonalButton(onClick = onStream) { Text("边下边播") }
                OutlinedButton(onClick = onDownload) { Text("BT下载") }
                Button(onClick = onSave115) { Text("115秒存") }
                IconButton(onClick = onCopy) { Icon(Icons.Rounded.ContentCopy, contentDescription = "复制磁力") }
            }
        }
    }
}

@Composable
private fun OnlineMovieDetailDialog(
    detail: OnlineMovieItem,
    isLoading: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onDismiss: () -> Unit,
    onPlayEpisode: (lineIndex: Int, episodeIndex: Int) -> Unit,
    onCacheEpisode: (OnlineMovieEpisode) -> Unit
) {
    var selectedLineIndex by remember(detail.uniqueKey) { mutableStateOf(0) }
    val activeLine = detail.playLines.getOrNull(selectedLineIndex)

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(min = 640.dp, max = 820.dp).heightIn(max = 680.dp),
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(detail.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold)
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "收藏",
                        tint = if (isFavorite) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        },
        text = {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (detail.coverUrl.isNotBlank()) {
                        AsyncImage(
                            model = detail.coverUrl,
                            contentDescription = detail.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(110.dp, 152.dp).clip(RoundedCornerShape(8.dp))
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${detail.sourceName} · ${detail.typeName} · ${detail.year} · ${detail.area}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        if (detail.actor.isNotBlank()) {
                            Text("主演：${detail.actor}", style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (detail.description.isNotBlank()) {
                            Text(detail.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 5, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                if (isLoading) {
                    Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                } else if (detail.playLines.isEmpty()) {
                    EmptyHint("未解析到可用播放线路")
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(detail.playLines.size) { idx ->
                            FilterChip(
                                selected = selectedLineIndex == idx,
                                onClick = { selectedLineIndex = idx },
                                label = { Text("${detail.playLines[idx].name} (${detail.playLines[idx].episodes.size})") }
                            )
                        }
                    }
                    val episodes = activeLine?.episodes.orEmpty()
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 140.dp),
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(episodes.size) { epIdx ->
                            val ep = episodes[epIdx]
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                FilledTonalButton(
                                    onClick = { onPlayEpisode(selectedLineIndex, epIdx) },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    Text(ep.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                                }
                                IconButton(onClick = { onCacheEpisode(ep) }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Rounded.Download, contentDescription = "缓存", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

@Composable
private fun LibvioDetailDialog(
    detail: LibvioDetail?,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onOpenEntry: (LibvioResourceEntry, String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(min = 560.dp, max = 760.dp).heightIn(max = 640.dp),
        title = { Text(detail?.title ?: "加载 LIBVIO 详情...", fontWeight = FontWeight.Bold) },
        text = {
            if (isLoading || detail == null) {
                Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (detail.description.isNotBlank()) {
                        item { Text(detail.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    if (detail.directCloudLinks.isNotEmpty()) {
                        item { Text("直出云盘链接", fontWeight = FontWeight.Bold) }
                        items(detail.directCloudLinks) { entry ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(entry.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Button(onClick = { onOpenEntry(entry, entry.driveType.displayName) }) { Text("打开云盘") }
                            }
                        }
                    }
                    items(detail.lines) { line ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(line.name, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                            line.entries.forEach { entry ->
                                OutlinedButton(
                                    onClick = { onOpenEntry(entry, line.name) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("${entry.driveType.displayName} · ${entry.name}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

@Composable
fun EmptyHint(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun ErrorHint(text: String, onRetry: () -> Unit) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        Button(onClick = onRetry) { Text("重试") }
    }
}
