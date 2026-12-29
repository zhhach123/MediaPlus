package com.zhhach.mediaplus.feature.movie.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.zhhach.mediaplus.feature.movie.model.OnlineMovieCategory
import com.zhhach.mediaplus.feature.movie.model.OnlineMovieEpisode
import com.zhhach.mediaplus.feature.movie.model.OnlineMovieItem
import com.zhhach.mediaplus.ui.theme.tvFocusableCard
import com.zhhach.mediaplus.feature.movie.model.OnlineMovieSource
import com.zhhach.mediaplus.feature.movie.model.OnlineMovieWatchRecord

@Composable
fun OnlineMovieBrowseTab(
    state: MovieUiState,
    onQueryChange: (String) -> Unit,
    onSearch: (String?) -> Unit,
    onToggleSearchAll: () -> Unit,
    onSelectSource: (OnlineMovieSource) -> Unit,
    onSelectCategory: (OnlineMovieCategory) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenItem: (OnlineMovieItem) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        CompactMovieSearchBar(
            query = state.onlineQuery,
            placeholder = "搜索电影 / 剧集 / 综艺 / 动漫，直连在线播...",
            onQueryChange = onQueryChange,
            onSearch = { onSearch(null) }
        )

        Spacer(modifier = Modifier.height(6.dp))

        // Source switcher + all-source search toggle + refresh
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item {
                    FilterChip(
                        selected = state.onlineSearchAllSources,
                        onClick = onToggleSearchAll,
                        label = {
                            Text(if (state.onlineSearchAllSources) "全源搜:开" else "全源搜:关")
                        }
                    )
                }
                items(state.onlineSources, key = { it.id }) { source ->
                    FilterChip(
                        selected = state.activeOnlineSource?.id == source.id,
                        onClick = { onSelectSource(source) },
                        label = { Text(source.name) }
                    )
                }
            }
            IconButton(onClick = onRefresh) {
                Icon(Icons.Rounded.Refresh, contentDescription = "刷新")
            }
        }

        // Aggregate search source filter state (resets whenever query/items change)
        var selectedSearchSourceFilter by remember(state.onlineQuery, state.isOnlineSearchMode, state.onlineSearchAllSources) {
            mutableStateOf<String?>(null)
        }
        val searchSourceCounts = remember(state.onlineItems, state.isOnlineSearchMode, state.onlineSearchAllSources) {
            if (state.isOnlineSearchMode && state.onlineSearchAllSources) {
                state.onlineItems.groupingBy { it.sourceId to it.sourceName }.eachCount()
                    .entries
                    .sortedByDescending { it.value }
            } else {
                emptyList()
            }
        }
        val displayedOnlineItems = remember(state.onlineItems, selectedSearchSourceFilter) {
            val filterId = selectedSearchSourceFilter
            if (filterId == null) state.onlineItems
            else state.onlineItems.filter { it.sourceId == filterId }
        }

        // Category chips or Search banner
        if (state.isOnlineSearchMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (state.onlineSearchAllSources) {
                        "全源搜索「${state.onlineQuery}」(${displayedOnlineItems.size}/${state.onlineItems.size}条)"
                    } else {
                        "${state.activeOnlineSource?.name.orEmpty()}搜索「${state.onlineQuery}」(${state.onlineItems.size}条)"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { onSelectCategory(state.selectedOnlineCategory) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    Text("返回分类")
                }
            }
            if (searchSourceCounts.size > 1) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item {
                        FilterChip(
                            selected = selectedSearchSourceFilter == null,
                            onClick = { selectedSearchSourceFilter = null },
                            label = { Text("全部 (${state.onlineItems.size})") }
                        )
                    }
                    items(searchSourceCounts, key = { it.key.first }) { (sourcePair, count) ->
                        val (srcId, srcName) = sourcePair
                        FilterChip(
                            selected = selectedSearchSourceFilter == srcId,
                            onClick = {
                                selectedSearchSourceFilter = if (selectedSearchSourceFilter == srcId) null else srcId
                            },
                            label = { Text("${srcName.removeSuffix("影视")} ($count)") }
                        )
                    }
                }
            }
        } else if (state.onlineCategories.size > 1) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(state.onlineCategories, key = { it.id }) { cat ->
                    FilterChip(
                        selected = state.selectedOnlineCategory.id == cat.id,
                        onClick = { onSelectCategory(cat) },
                        label = { Text(cat.name) }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        when {
            state.isOnlineLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = if (state.isOnlineSearchMode && state.onlineSearchAllSources) {
                                "正在聚合搜索多个在线影视源..."
                            } else {
                                "正在加载 ${state.activeOnlineSource?.name ?: "在线影视"}..."
                            }
                        )
                    }
                }
            }

            state.onlineError != null && state.onlineItems.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = state.onlineError,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onRefresh) { Text("重试") }
                            val sources = state.onlineSources
                            if (sources.size > 1) {
                                val curIdx = sources.indexOfFirst { it.id == state.activeOnlineSource?.id }
                                val nextSource = sources[(curIdx + 1).coerceAtLeast(0) % sources.size]
                                OutlinedButton(onClick = { onSelectSource(nextSource) }) {
                                    Text("切换 ${nextSource.name}")
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(displayedOnlineItems, key = { it.uniqueKey }) { item ->
                        OnlineMoviePosterCard(
                            item = item,
                            showSourceBadge = state.isOnlineSearchMode && state.onlineSearchAllSources,
                            onClick = { onOpenItem(item) }
                        )
                    }

                    val canLoadMore = displayedOnlineItems.isNotEmpty() &&
                        !(state.isOnlineSearchMode && state.onlineSearchAllSources) &&
                        state.onlinePage < state.onlinePageCount
                    if (canLoadMore) {
                        item(span = { GridItemSpan(3) }) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (state.isOnlineLoadingMore) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(28.dp),
                                        strokeWidth = 2.5.dp
                                    )
                                } else {
                                    OutlinedButton(onClick = onLoadMore) {
                                        Text("加载下一页 (第 ${state.onlinePage + 1} / ${state.onlinePageCount} 页)")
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

@Composable
private fun OnlineMoviePosterCard(
    item: OnlineMovieItem,
    showSourceBadge: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusableCard(shape = RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.7f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            AsyncImage(
                model = item.coverUrl,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (showSourceBadge) {
                Surface(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.88f),
                    shape = RoundedCornerShape(topStart = 12.dp, bottomEnd = 8.dp),
                    modifier = Modifier.align(Alignment.TopStart)
                ) {
                    Text(
                        text = item.sourceName.removeSuffix("影视"),
                        color = MaterialTheme.colorScheme.onPrimary,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            if (item.remarks.isNotBlank()) {
                Surface(
                    color = Color.Black.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(topStart = 8.dp, bottomEnd = 12.dp),
                    modifier = Modifier.align(Alignment.BottomEnd)
                ) {
                    Text(
                        text = item.remarks,
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        val subText = listOf(item.year, item.typeName).filter { it.isNotBlank() }.joinToString(" · ")
        if (subText.isNotBlank()) {
            Text(
                text = subText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnlineMovieDetailView(
    item: OnlineMovieItem,
    isLoadingLines: Boolean,
    linesError: String?,
    watchRecord: OnlineMovieWatchRecord?,
    onBack: () -> Unit,
    onRetryLoadLines: () -> Unit,
    onPlayEpisode: (episode: OnlineMovieEpisode, lineIndex: Int, episodeIndex: Int) -> Unit,
    onCacheEpisode: (episode: OnlineMovieEpisode) -> Unit,
    modifier: Modifier = Modifier
) {
    val lines = item.playLines
    var selectedLineIdx by remember(item.uniqueKey, lines.size, watchRecord?.lineIndex) {
        val initial = watchRecord?.lineIndex ?: 0
        mutableIntStateOf(initial.coerceIn(0, (lines.size - 1).coerceAtLeast(0)))
    }
    var reverseOrder by remember(item.uniqueKey) { mutableStateOf(false) }
    var cacheMode by remember(item.uniqueKey) { mutableStateOf(false) }

    val activeLine = lines.getOrNull(selectedLineIdx) ?: lines.firstOrNull()
    val rawEpisodes = activeLine?.episodes.orEmpty()
    val indexedEpisodes = remember(rawEpisodes, reverseOrder) {
        val paired = rawEpisodes.mapIndexed { idx, ep -> idx to ep }
        if (reverseOrder) paired.reversed() else paired
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.sourceName} · M3U8 在线播放",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header poster + metadata
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AsyncImage(
                        model = item.coverUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(108.dp)
                            .height(152.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        val tags = listOfNotNull(
                            item.score.takeIf { it.isNotBlank() }?.let { "评分 $it" },
                            item.year.takeIf { it.isNotBlank() },
                            item.area.takeIf { it.isNotBlank() },
                            item.typeName.takeIf { it.isNotBlank() }
                        )
                        if (tags.isNotEmpty()) {
                            Text(
                                text = tags.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (item.remarks.isNotBlank()) {
                            Text(
                                text = "状态: ${item.remarks}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (item.director.isNotBlank()) {
                            Text(
                                text = "导演: ${item.director}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (item.actor.isNotBlank()) {
                            Text(
                                text = "主演: ${item.actor}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Primary quick-play / resume button
            if (activeLine != null && rawEpisodes.isNotEmpty()) {
                item {
                    val resumeLineIdx = watchRecord?.lineIndex?.takeIf { it in lines.indices } ?: selectedLineIdx
                    val resumeLine = lines[resumeLineIdx]
                    val resumeEpIdx = watchRecord?.episodeIndex?.takeIf { it in resumeLine.episodes.indices } ?: 0
                    val resumeEp = resumeLine.episodes[resumeEpIdx]
                    val buttonLabel = if (watchRecord != null) {
                        "继续观看 · ${watchRecord.episodeName}"
                    } else {
                        "立即播放 · ${resumeEp.name}"
                    }
                    Button(
                        onClick = { onPlayEpisode(resumeEp, resumeLineIdx, resumeEpIdx) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(buttonLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            // Synopsis
            if (item.description.isNotBlank()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "剧情简介",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = item.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Line selector + sort button / loading / error
            if (isLoadingLines) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.5.dp
                            )
                            Text(
                                text = "正在获取多条直连 M3U8 播放线路...",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            } else if (lines.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (cacheMode) "点选剧集离线缓存 (${rawEpisodes.size})" else "选集播放 (${rawEpisodes.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (cacheMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                            if (cacheMode) {
                                Text(
                                    text = "点击任意集数即可多线程缓存到本地 / SD 卡（自动去广告）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else if (lines.size > 1) {
                                Text(
                                    text = "共 ${lines.size} 条直连 M3U8 线路，若卡顿可左右切换线路",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FilterChip(
                                selected = cacheMode,
                                onClick = { cacheMode = !cacheMode },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = { Text(if (cacheMode) "退出缓存" else "缓存") }
                            )
                            if (rawEpisodes.size > 1) {
                                TextButton(onClick = { reverseOrder = !reverseOrder }) {
                                    Icon(
                                        Icons.Rounded.SwapVert,
                                        contentDescription = "切换排序",
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(2.dp))
                                    Text(if (reverseOrder) "倒序" else "正序")
                                }
                            }
                        }
                    }

                    if (lines.size > 1) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 6.dp, bottom = 8.dp)
                        ) {
                            items(lines.indices.toList()) { idx ->
                                FilterChip(
                                    selected = selectedLineIdx == idx,
                                    onClick = { selectedLineIdx = idx },
                                    label = { Text(lines[idx].name) }
                                )
                            }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        indexedEpisodes.forEach { (origIdx, ep) ->
                            val isLastWatched = watchRecord != null &&
                                watchRecord.lineIndex == selectedLineIdx &&
                                watchRecord.episodeIndex == origIdx
                            val onEpClick = {
                                if (cacheMode) {
                                    onCacheEpisode(ep)
                                } else {
                                    onPlayEpisode(ep, selectedLineIdx, origIdx)
                                }
                            }
                            if (cacheMode) {
                                OutlinedButton(
                                    onClick = onEpClick,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(ep.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            } else if (isLastWatched) {
                                Button(
                                    onClick = onEpClick,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(ep.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            } else {
                                FilledTonalButton(
                                    onClick = onEpClick,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(ep.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            } else {
                item {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = linesError ?: "未解析到可直连播放的视频地址，请重试或换其他影视源",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        OutlinedButton(onClick = onRetryLoadLines) {
                            Text("重新获取播放线路")
                        }
                    }
                }
            }
        }
    }
}
