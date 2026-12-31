package com.zhhach.mediaplus.desktop.ui.anime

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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.zhhach.mediaplus.desktop.core.DesktopAppContainer
import com.zhhach.mediaplus.desktop.core.DesktopVideoPlayRequest
import com.zhhach.mediaplus.desktop.core.DesktopVideoSourceOption
import com.zhhach.mediaplus.desktop.ui.movie.EmptyHint
import com.zhhach.mediaplus.desktop.ui.movie.ErrorHint
import com.zhhach.mediaplus.desktop.ui.movie.PosterCard
import com.zhhach.mediaplus.feature.anime.model.*
import kotlinx.coroutines.launch

@Composable
fun DesktopAnimeScreen(
    onPlayVideo: (DesktopVideoPlayRequest) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val repo = DesktopAppContainer.animeRepository
    val downloadManager = DesktopAppContainer.downloadManager
    val scope = rememberCoroutineScope()

    val activeSourceId by repo.activeSourceId.collectAsState()
    val favorites by repo.favorites.collectAsState()
    val history by repo.history.collectAsState()

    var mode by remember { mutableStateOf(0) } // 0=首页/搜索, 1=收藏, 2=历史
    var searchQuery by remember { mutableStateOf("") }
    var sections by remember { mutableStateOf<List<AnimeSection>>(emptyList()) }
    var searchResults by remember { mutableStateOf<List<AnimeItem>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    var activeDetailItem by remember { mutableStateOf<Pair<AnimeSourceId, AnimeItem>?>(null) }
    var activeDetail by remember { mutableStateOf<AnimeDetail?>(null) }
    var isDetailLoading by remember { mutableStateOf(false) }
    var isResolvingPlay by remember { mutableStateOf(false) }

    fun loadHome() {
        scope.launch {
            isLoading = true
            isSearching = false
            errorText = null
            runCatching { sections = repo.getHomeData() }
                .onFailure { errorText = it.message ?: "加载动漫首页失败" }
            isLoading = false
        }
    }

    fun doSearch(keyword: String) {
        val kw = keyword.trim()
        if (kw.isBlank()) {
            loadHome()
            return
        }
        scope.launch {
            isLoading = true
            isSearching = true
            mode = 0
            errorText = null
            runCatching { searchResults = repo.getSearchData(kw, 1) }
                .onFailure { errorText = it.message ?: "搜索失败" }
            isLoading = false
        }
    }

    fun openDetail(sourceId: AnimeSourceId, item: AnimeItem) {
        activeDetailItem = sourceId to item
        activeDetail = null
        scope.launch {
            isDetailLoading = true
            runCatching { activeDetail = repo.getAnimeDetail(item.detailUrl, sourceId) }
                .onFailure { onShowMessage("加载番剧详情失败：${it.message}") }
            isDetailLoading = false
        }
    }

    LaunchedEffect(activeSourceId) {
        if (searchQuery.isBlank()) loadHome() else doSearch(searchQuery)
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Search & mode bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("在 ${activeSourceId.displayName} 中搜索番剧...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotBlank()) {
                        IconButton(onClick = { searchQuery = ""; loadHome() }) {
                            Icon(Icons.Rounded.Close, contentDescription = null)
                        }
                    }
                }
            )
            Button(onClick = { doSearch(searchQuery) }) { Text("搜索") }
            FilterChip(
                selected = mode == 1,
                onClick = { mode = if (mode == 1) 0 else 1 },
                label = { Text("追番收藏 (${favorites.size})") }
            )
            FilterChip(
                selected = mode == 2,
                onClick = { mode = if (mode == 2) 0 else 2 },
                label = { Text("观看历史 (${history.size})") }
            )
        }

        // Source chips (all 8 anime sources)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(AnimeSourceId.entries, key = { it.name }) { src ->
                FilterChip(
                    selected = activeSourceId == src && mode == 0,
                    onClick = {
                        mode = 0
                        repo.switchSource(src)
                    },
                    label = { Text(src.displayName) }
                )
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                mode == 1 -> {
                    if (favorites.isEmpty()) {
                        EmptyHint("暂无追番收藏")
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 158.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(favorites, key = { "${it.sourceId}_${it.detailUrl}" }) { fav ->
                                val src = fav.resolveSource()
                                PosterCard(
                                    title = fav.title,
                                    coverUrl = fav.imgUrl,
                                    badge = src.displayName,
                                    subtitle = fav.episodeInfo,
                                    onClick = { openDetail(src, fav.toAnimeItem()) }
                                )
                            }
                        }
                    }
                }
                mode == 2 -> {
                    if (history.isEmpty()) {
                        EmptyHint("暂无番剧观看记录")
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(history, key = { "${it.sourceId}_${it.detailUrl}" }) { item ->
                                val src = item.resolveSource()
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    tonalElevation = 1.dp,
                                    modifier = Modifier.fillMaxWidth().clickable { openDetail(src, item.toAnimeItem()) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        AsyncImage(
                                            model = item.imgUrl,
                                            contentDescription = item.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.size(48.dp, 64.dp).clip(RoundedCornerShape(6.dp))
                                        )
                                        Column(Modifier.weight(1f)) {
                                            Text(item.title, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                "${src.displayName} · 上次看到：${item.lastEpisodeName}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(onClick = { repo.removeHistory(item.sourceId, item.detailUrl) }) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                errorText != null -> ErrorHint(errorText!!) { if (isSearching) doSearch(searchQuery) else loadHome() }
                isSearching -> {
                    if (searchResults.isEmpty()) {
                        EmptyHint("未搜索到相关番剧，可尝试切换上方其他动漫源")
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 158.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(searchResults, key = { it.detailUrl }) { item ->
                                PosterCard(
                                    title = item.title,
                                    coverUrl = item.imgUrl,
                                    badge = item.episodeInfo,
                                    subtitle = activeSourceId.displayName,
                                    onClick = { openDetail(activeSourceId, item) }
                                )
                            }
                        }
                    }
                }
                sections.isEmpty() -> EmptyHint("暂无内容，可尝试切换其他动漫源")
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    items(sections, key = { it.title }) { sec ->
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(sec.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(sec.animes, key = { "${sec.title}_${it.detailUrl}" }) { item ->
                                    Box(Modifier.width(152.dp)) {
                                        PosterCard(
                                            title = item.title,
                                            coverUrl = item.imgUrl,
                                            badge = item.episodeInfo,
                                            onClick = { openDetail(activeSourceId, item) }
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

    // Detail Dialog with multi-channel switching + lazy in-player source switch & speed test!
    activeDetailItem?.let { (srcId, item) ->
        val detail = activeDetail
        val isFav = favorites.any { it.sourceId == srcId.name && it.detailUrl == item.detailUrl }
        var selectedChannelIdx by remember(item.detailUrl) { mutableStateOf(0) }
        val channelKeys = remember(detail) { detail?.channels?.keys?.sorted().orEmpty() }
        val activeChannelKey = channelKeys.getOrNull(selectedChannelIdx)
        val episodes = activeChannelKey?.let { detail?.channels?.get(it) }.orEmpty()

        AlertDialog(
            onDismissRequest = { if (!isResolvingPlay) { activeDetailItem = null; activeDetail = null } },
            modifier = Modifier.widthIn(min = 640.dp, max = 820.dp).heightIn(max = 680.dp),
            title = {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(detail?.title ?: item.title, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                    IconButton(onClick = {
                        val added = repo.toggleFavorite(srcId, item)
                        onShowMessage(if (added) "已加入追番收藏" else "已取消收藏")
                    }) {
                        Icon(
                            if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = "收藏",
                            tint = if (isFav) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            },
            text = {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        AsyncImage(
                            model = detail?.imgUrl?.ifBlank { item.imgUrl } ?: item.imgUrl,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(110.dp, 150.dp).clip(RoundedCornerShape(8.dp))
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(srcId.displayName, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            if (!detail?.tags.isNullOrEmpty()) {
                                Text(detail!!.tags.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (!detail?.description.isNullOrBlank()) {
                                Text(detail!!.description, style = MaterialTheme.typography.bodySmall, maxLines = 5, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }

                    if (isResolvingPlay) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("正在解析播放地址...", color = MaterialTheme.colorScheme.primary)
                        }
                    }

                    if (isDetailLoading) {
                        Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    } else if (channelKeys.isEmpty()) {
                        EmptyHint("未解析到可用播放线路")
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(channelKeys.size) { idx ->
                                val key = channelKeys[idx]
                                val count = detail?.channels?.get(key)?.size ?: 0
                                FilterChip(
                                    selected = selectedChannelIdx == idx,
                                    onClick = { selectedChannelIdx = idx },
                                    label = { Text("线路 ${idx + 1} ($count)") }
                                )
                            }
                        }

                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 136.dp),
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(episodes.size) { epIdx ->
                                val ep = episodes[epIdx]
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    FilledTonalButton(
                                        enabled = !isResolvingPlay,
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                        onClick = {
                                            scope.launch {
                                                isResolvingPlay = true
                                                runCatching {
                                                    val stream = repo.getVideoStream(ep.url, srcId)
                                                    repo.recordHistory(srcId, item, ep)
                                                    // Build multi-channel source list for in-player switch & speed test!
                                                    val sourceOptions = channelKeys.mapIndexedNotNull { cIdx, chKey ->
                                                        val chEps = detail?.channels?.get(chKey).orEmpty()
                                                        val matchEp = chEps.firstOrNull { it.name == ep.name }
                                                            ?: chEps.getOrNull(epIdx)
                                                            ?: return@mapIndexedNotNull null
                                                        if (cIdx == selectedChannelIdx) {
                                                            DesktopVideoSourceOption(
                                                                id = "${srcId.name}_$chKey",
                                                                label = "${srcId.displayName} · 线路 ${cIdx + 1}",
                                                                url = stream.url,
                                                                headers = stream.headers
                                                            )
                                                        } else {
                                                            DesktopVideoSourceOption(
                                                                id = "${srcId.name}_$chKey",
                                                                label = "${srcId.displayName} · 线路 ${cIdx + 1}",
                                                                resolver = {
                                                                    val s = repo.getVideoStream(matchEp.url, srcId)
                                                                    s.url to s.headers
                                                                }
                                                            )
                                                        }
                                                    }
                                                    val activeIdx = sourceOptions.indexOfFirst { it.url == stream.url }.coerceAtLeast(0)
                                                    activeDetailItem = null
                                                    activeDetail = null
                                                    onPlayVideo(
                                                        DesktopVideoPlayRequest(
                                                            title = "${detail?.title ?: item.title} · ${ep.name}",
                                                            url = stream.url,
                                                            headers = stream.headers,
                                                            sources = sourceOptions,
                                                            activeSourceIndex = activeIdx
                                                        )
                                                    )
                                                }.onFailure { err ->
                                                    onShowMessage("解析播放流失败：${err.message}")
                                                }
                                                isResolvingPlay = false
                                            }
                                        }
                                    ) {
                                        Text(ep.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                                    }
                                    IconButton(
                                        modifier = Modifier.size(30.dp),
                                        onClick = {
                                            scope.launch {
                                                runCatching {
                                                    val stream = repo.getVideoStream(ep.url, srcId)
                                                    downloadManager.enqueueVideoCache(
                                                        title = "${detail?.title ?: item.title}_${ep.name}",
                                                        url = stream.url,
                                                        headers = stream.headers
                                                    )
                                                    onShowMessage("已添加离线缓存：${item.title} ${ep.name}")
                                                }.onFailure { onShowMessage("缓存失败：${it.message}") }
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Rounded.Download, contentDescription = "缓存", modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { activeDetailItem = null; activeDetail = null }) { Text("关闭") } }
        )
    }
}
