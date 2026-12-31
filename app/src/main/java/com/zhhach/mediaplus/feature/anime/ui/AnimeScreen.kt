package com.zhhach.mediaplus.feature.anime.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.zhhach.mediaplus.BuildConfig
import com.zhhach.mediaplus.feature.anime.model.AnimeDetail
import com.zhhach.mediaplus.feature.anime.model.AnimeEpisode
import com.zhhach.mediaplus.feature.anime.model.AnimeFavorite
import com.zhhach.mediaplus.feature.anime.model.AnimeHistoryItem
import com.zhhach.mediaplus.feature.anime.model.AnimeItem
import com.zhhach.mediaplus.feature.anime.model.AnimeSourceId
import com.zhhach.mediaplus.feature.player.VideoPlayRequest
import com.zhhach.mediaplus.ui.theme.LocalIsTv
import com.zhhach.mediaplus.ui.theme.tvFocusRing
import com.zhhach.mediaplus.ui.theme.tvFocusableCard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AnimeScreen(
    viewModel: AnimeViewModel,
    onPlayVideo: (VideoPlayRequest) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsState()
    val favorites by viewModel.favorites.collectAsState()
    val history by viewModel.history.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(state.toastMessage) {
        state.toastMessage?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.consumeToast()
        }
    }

    if (state.selectedAnimeItem != null) {
        val currentItem = state.selectedAnimeItem!!
        val currentSource = state.selectedAnimeSource
        val isFavorited = remember(favorites, currentSource, currentItem.detailUrl) {
            favorites.any { it.sourceId == currentSource.name && it.detailUrl == currentItem.detailUrl }
        }
        val historyRecord = remember(history, currentSource, currentItem.detailUrl) {
            history.firstOrNull { it.sourceId == currentSource.name && it.detailUrl == currentItem.detailUrl }
        }

        BackHandler { viewModel.closeDetail() }
        AnimeDetailView(
            item = currentItem,
            sourceId = currentSource,
            detail = state.animeDetail,
            isLoading = state.isDetailLoading,
            error = state.detailError,
            resolvingEpisodeName = state.resolvingEpisodeName,
            isFavorited = isFavorited,
            historyRecord = historyRecord,
            onToggleFavorite = { viewModel.toggleFavorite(currentItem, state.animeDetail) },
            onBack = viewModel::closeDetail,
            onRetry = { viewModel.openDetail(currentItem, currentSource) },
            onEpisodeClick = { title, episode ->
                val enriched = currentItem.copy(
                    title = title,
                    imgUrl = state.animeDetail?.imgUrl?.ifBlank { currentItem.imgUrl } ?: currentItem.imgUrl
                )
                viewModel.playEpisode(
                    animeItem = enriched,
                    animeTitle = title,
                    episode = episode,
                    sourceId = currentSource,
                    detail = state.animeDetail,
                    onReadyToPlay = onPlayVideo
                )
            },
            onRelatedClick = { rel -> viewModel.openDetail(rel, currentSource) },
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
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "动漫番剧",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Row {
                    if (state.activeTab == AnimeSubTab.HOME ||
                        state.activeTab == AnimeSubTab.SCHEDULE ||
                        state.activeTab == AnimeSubTab.SEARCH
                    ) {
                        IconButton(onClick = {
                            when (state.activeTab) {
                                AnimeSubTab.HOME -> viewModel.loadHome()
                                AnimeSubTab.SCHEDULE -> viewModel.loadWeekData()
                                AnimeSubTab.SEARCH -> viewModel.search()
                                else -> Unit
                            }
                        }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "刷新")
                        }
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Rounded.Settings, contentDescription = "设置")
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
        } else {
            Spacer(modifier = Modifier.height(6.dp))
        }

        // Sub-tabs: 推荐 / 追番表 / 搜索 / 收藏 / 记录
        val tabIndex = AnimeSubTab.entries.indexOf(state.activeTab)
        SecondaryTabRow(selectedTabIndex = tabIndex) {
            AnimeSubTab.entries.forEach { tab ->
                Tab(
                    selected = state.activeTab == tab,
                    onClick = { viewModel.selectTab(tab) },
                    text = {
                        Text(
                            text = tab.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }

        // Source switcher chips (only for browsing/searching remote sources)
        if (state.activeTab != AnimeSubTab.FAVORITES && state.activeTab != AnimeSubTab.HISTORY) {
            Spacer(modifier = Modifier.height(6.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(AnimeSourceId.entries) { source ->
                    FilterChip(
                        selected = state.activeSource == source,
                        onClick = { viewModel.switchSource(source) },
                        label = { Text(source.displayName) }
                    )
                }
            }
        }

        if (state.resolvingEpisodeName != null) {
            Spacer(modifier = Modifier.height(6.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(
                text = "正在解析「${state.resolvingEpisodeName}」视频流地址...",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(vertical = 4.dp)
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (state.activeTab) {
                AnimeSubTab.HOME -> AnimeHomeTab(
                    state = state,
                    onRetry = viewModel::loadHome,
                    onAnimeClick = { viewModel.openDetail(it, state.activeSource) }
                )

                AnimeSubTab.SCHEDULE -> AnimeScheduleTab(
                    state = state,
                    onSelectDay = viewModel::selectDay,
                    onRetry = viewModel::loadWeekData,
                    onAnimeClick = { viewModel.openDetail(it, state.activeSource) }
                )

                AnimeSubTab.SEARCH -> AnimeSearchTab(
                    state = state,
                    onQueryChange = viewModel::onSearchQueryChange,
                    onSearch = viewModel::search,
                    onAnimeClick = { viewModel.openDetail(it, state.activeSource) }
                )

                AnimeSubTab.FAVORITES -> AnimeFavoritesTab(
                    favorites = favorites,
                    onOpenFavorite = { fav ->
                        viewModel.openDetail(fav.toAnimeItem(), fav.resolveSource())
                    },
                    onRemoveFavorite = viewModel::removeFavorite
                )

                AnimeSubTab.HISTORY -> AnimeHistoryTab(
                    history = history,
                    onOpenHistory = { entry ->
                        viewModel.openDetail(entry.toAnimeItem(), entry.resolveSource())
                    },
                    onResumeHistory = { entry ->
                        viewModel.resumeHistory(entry, onPlayVideo)
                    },
                    onRemoveHistory = viewModel::removeHistory,
                    onClearHistory = viewModel::clearHistory
                )
            }
        }
    }
}

@Composable
private fun AnimeFavoritesTab(
    favorites: List<AnimeFavorite>,
    onOpenFavorite: (AnimeFavorite) -> Unit,
    onRemoveFavorite: (AnimeFavorite) -> Unit
) {
    if (favorites.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(24.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.FavoriteBorder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.size(48.dp)
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "暂无收藏番剧",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "进入番剧详情页点击右上角爱心即可加入追番收藏",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    val isTv = LocalIsTv.current
    LazyVerticalGrid(
        columns = if (isTv) GridCells.Adaptive(minSize = 128.dp) else GridCells.Fixed(3),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        items(favorites, key = { "${it.sourceId}-${it.detailUrl}" }) { fav ->
            val source = fav.resolveSource()
            Column(
                modifier = Modifier
                    .tvFocusableCard(shape = RoundedCornerShape(12.dp))
                    .clickable { onOpenFavorite(fav) }
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.72f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    if (fav.imgUrl.isNotBlank()) {
                        AsyncImage(
                            model = fav.imgUrl,
                            contentDescription = fav.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.LiveTv,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                    // Source badge (top-left)
                    Surface(
                        color = Color.Black.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(bottomEnd = 8.dp),
                        modifier = Modifier.align(Alignment.TopStart)
                    ) {
                        Text(
                            text = source.displayName.take(4),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                    // Quick remove favorite button (top-right)
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .clickable { onRemoveFavorite(fav) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "取消收藏",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    if (fav.episodeInfo.isNotBlank()) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(topStart = 8.dp),
                            modifier = Modifier.align(Alignment.BottomEnd)
                        ) {
                            Text(
                                text = fav.episodeInfo,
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
                    text = fav.title,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun AnimeHistoryTab(
    history: List<AnimeHistoryItem>,
    onOpenHistory: (AnimeHistoryItem) -> Unit,
    onResumeHistory: (AnimeHistoryItem) -> Unit,
    onRemoveHistory: (AnimeHistoryItem) -> Unit,
    onClearHistory: () -> Unit
) {
    var showClearConfirm by remember { mutableStateOf(false) }

    if (history.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(24.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.size(48.dp)
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "暂无播放记录",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "观看过的番剧集数会自动保存在这里，方便下次一键续播",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "共 ${history.size} 条播放记录",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(onClick = { showClearConfirm = true }) {
                Icon(
                    imageVector = Icons.Rounded.DeleteSweep,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("清空记录")
            }
        }

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            items(history, key = { "${it.sourceId}-${it.detailUrl}" }) { entry ->
                val source = entry.resolveSource()
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    tonalElevation = 2.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenHistory(entry) }
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (entry.imgUrl.isNotBlank()) {
                            AsyncImage(
                                model = entry.imgUrl,
                                contentDescription = entry.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(width = 58.dp, height = 78.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(width = 58.dp, height = 78.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.LiveTv, contentDescription = null)
                            }
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "上次看到：${entry.lastEpisodeName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = RoundedCornerShape(5.dp)
                                ) {
                                    Text(
                                        text = source.displayName,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                                Text(
                                    text = formatRelativeTime(entry.watchedAt),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(6.dp))

                        FilledTonalButton(
                            onClick = { onResumeHistory(entry) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Text("续播", style = MaterialTheme.typography.labelMedium)
                        }

                        IconButton(
                            onClick = { onRemoveHistory(entry) },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = "删除记录",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清空播放记录") },
            text = { Text("确定要清空全部 ${history.size} 条动漫播放记录吗？收藏列表不受影响。") },
            confirmButton = {
                Button(onClick = {
                    showClearConfirm = false
                    onClearHistory()
                }) { Text("清空") }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("取消") }
            }
        )
    }
}

private fun formatRelativeTime(timestamp: Long): String {
    val diff = (System.currentTimeMillis() - timestamp).coerceAtLeast(0L)
    val minutes = diff / 60_000L
    val hours = minutes / 60L
    val days = hours / 24L
    return when {
        minutes < 1 -> "刚刚"
        minutes < 60 -> "${minutes}分钟前"
        hours < 24 -> "${hours}小时前"
        days < 7 -> "${days}天前"
        else -> SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(timestamp))
    }
}

@Composable
private fun AnimeHomeTab(
    state: AnimeUiState,
    onRetry: () -> Unit,
    onAnimeClick: (AnimeItem) -> Unit
) {
    when {
        state.isHomeLoading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("正在拉取 ${state.activeSource.displayName} 番剧列表...")
                }
            }
        }

        state.homeError != null -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(20.dp)
                ) {
                    Text(
                        text = state.homeError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(onClick = onRetry) { Text("重试") }
                }
            }
        }

        else -> {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(18.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(state.sections, key = { it.title }) { section ->
                    Column {
                        Text(
                            text = section.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(section.animes, key = { "${section.title}-${it.detailUrl}-${it.title}" }) { anime ->
                                AnimePosterCard(
                                    anime = anime,
                                    onClick = { onAnimeClick(anime) },
                                    modifier = Modifier.width(114.dp)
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
private fun AnimeScheduleTab(
    state: AnimeUiState,
    onSelectDay: (Int) -> Unit,
    onRetry: () -> Unit,
    onAnimeClick: (AnimeItem) -> Unit
) {
    val weekNames = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
    Column(modifier = Modifier.fillMaxSize()) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(weekNames.indices.toList()) { idx ->
                FilterChip(
                    selected = state.selectedDayIndex == idx,
                    onClick = { onSelectDay(idx) },
                    label = { Text(weekNames[idx]) }
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        when {
            state.isWeekLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }

            state.weekError != null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(state.weekError, color = MaterialTheme.colorScheme.error)
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(onClick = onRetry) { Text("重试") }
                    }
                }
            }

            else -> {
                val dayItems = state.weekData[state.selectedDayIndex].orEmpty()
                if (dayItems.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("当日暂无更新数据", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 16.dp)
                    ) {
                        items(dayItems, key = { "${it.detailUrl}-${it.title}" }) { anime ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                tonalElevation = 1.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onAnimeClick(anime) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (anime.imgUrl.isNotBlank()) {
                                        AsyncImage(
                                            model = anime.imgUrl,
                                            contentDescription = anime.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(width = 52.dp, height = 70.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(MaterialTheme.colorScheme.primaryContainer),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Rounded.LiveTv, contentDescription = null)
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = anime.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (anime.episodeInfo.isNotBlank()) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = anime.episodeInfo,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = "查看")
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
private fun AnimeSearchTab(
    state: AnimeUiState,
    onQueryChange: (String) -> Unit,
    onSearch: (String?) -> Unit,
    onAnimeClick: (AnimeItem) -> Unit
) {
    val focusManager = LocalFocusManager.current
    val isTv = LocalIsTv.current
    var showTvSearchDialog by remember { mutableStateOf(false) }
    var draftQuery by remember(state.searchQuery) { mutableStateOf(state.searchQuery) }

    Column(modifier = Modifier.fillMaxSize()) {
        if (isTv) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .tvFocusRing(shape = RoundedCornerShape(14.dp))
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            draftQuery = state.searchQuery
                            showTvSearchDialog = true
                        },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp),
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
                            text = state.searchQuery.ifBlank { "在 ${state.activeSource.displayName} 中搜索动漫..." },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (state.searchQuery.isBlank()) {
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
                if (state.searchQuery.isNotEmpty()) {
                    IconButton(
                        onClick = { onQueryChange("") },
                        modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(10.dp), includeChildFocus = true)
                    ) {
                        Icon(Icons.Rounded.Clear, contentDescription = "清空")
                    }
                }
            }

            if (showTvSearchDialog) {
                val focusRequester = remember { FocusRequester() }
                LaunchedEffect(Unit) {
                    focusRequester.requestFocus()
                }
                AlertDialog(
                    onDismissRequest = { showTvSearchDialog = false },
                    title = { Text("搜索动漫") },
                    text = {
                        OutlinedTextField(
                            value = draftQuery,
                            onValueChange = { draftQuery = it.replace("\n", "") },
                            singleLine = true,
                            placeholder = {
                                Text(
                                    "在 ${state.activeSource.displayName} 中搜索动漫...",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                onQueryChange(draftQuery)
                                showTvSearchDialog = false
                                onSearch(draftQuery)
                            }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                        )
                    },
                    confirmButton = {
                        Button(onClick = {
                            onQueryChange(draftQuery)
                            showTvSearchDialog = false
                            onSearch(draftQuery)
                        }) {
                            Text("搜索")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showTvSearchDialog = false }) {
                            Text("取消")
                        }
                    }
                )
            }
        } else {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                placeholder = { Text("在 ${state.activeSource.displayName} 中搜索动漫...", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (state.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Rounded.Clear, contentDescription = "清空")
                            }
                        }
                        TextButton(onClick = {
                            focusManager.clearFocus()
                            onSearch(null)
                        }) { Text("搜索") }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    focusManager.clearFocus()
                    onSearch(null)
                })
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        when {
            state.isSearchLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }

            state.searchError != null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(state.searchError, color = MaterialTheme.colorScheme.error)
                }
            }

            state.searchResults.isEmpty() -> {
                val samples = listOf("进击的巨人", "鬼灭之刃", "咒术回战", "葬送的芙莉莲", "海贼王", "名侦探柯南")
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("热门番剧搜索", style = MaterialTheme.typography.labelLarge)
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(samples) { kw ->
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
                LazyVerticalGrid(
                    columns = if (isTv) GridCells.Adaptive(minSize = 128.dp) else GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    items(state.searchResults, key = { "${it.detailUrl}-${it.title}" }) { anime ->
                        AnimePosterCard(anime = anime, onClick = { onAnimeClick(anime) })
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimePosterCard(
    anime: AnimeItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .tvFocusableCard(shape = RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            if (anime.imgUrl.isNotBlank()) {
                AsyncImage(
                    model = anime.imgUrl,
                    contentDescription = anime.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.LiveTv,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
            if (anime.episodeInfo.isNotBlank()) {
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(topStart = 8.dp),
                    modifier = Modifier.align(Alignment.BottomEnd)
                ) {
                    Text(
                        text = anime.episodeInfo,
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
            text = anime.title,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnimeDetailView(
    item: AnimeItem,
    sourceId: AnimeSourceId,
    detail: AnimeDetail?,
    isLoading: Boolean,
    error: String?,
    resolvingEpisodeName: String?,
    isFavorited: Boolean,
    historyRecord: AnimeHistoryItem?,
    onToggleFavorite: () -> Unit,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onEpisodeClick: (String, AnimeEpisode) -> Unit,
    onRelatedClick: (AnimeItem) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedChannel by remember(detail) { mutableIntStateOf(detail?.channels?.keys?.firstOrNull() ?: 0) }
    val displayTitle = detail?.title?.ifBlank { item.title } ?: item.title

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
            }
            Text(
                text = displayTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (isFavorited) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = if (isFavorited) "取消收藏" else "加入收藏",
                    tint = if (isFavorited) Color(0xFFE53935) else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (resolvingEpisodeName != null) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(
                text = "正在解析「$resolvingEpisodeName」视频流地址...",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        when {
            isLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }

            error != null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(error, color = MaterialTheme.colorScheme.error)
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(onClick = onRetry) { Text("重试") }
                    }
                }
            }

            detail != null -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    item("header") {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            AsyncImage(
                                model = detail.imgUrl.ifBlank { item.imgUrl },
                                contentDescription = displayTitle,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(width = 112.dp, height = 156.dp)
                                    .clip(RoundedCornerShape(14.dp))
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = displayTitle,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = sourceId.displayName,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    detail.tags.take(6).forEach { tag ->
                                        Surface(
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = tag,
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                FilledTonalButton(
                                    onClick = onToggleFavorite,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isFavorited) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                        contentDescription = null,
                                        tint = if (isFavorited) Color(0xFFE53935) else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (isFavorited) "已收藏" else "加入收藏", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }

                    if (historyRecord != null) {
                        item("resume") {
                            Button(
                                onClick = {
                                    onEpisodeClick(
                                        displayTitle,
                                        AnimeEpisode(
                                            name = historyRecord.lastEpisodeName,
                                            url = historyRecord.lastEpisodeUrl
                                        )
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.PlayCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("继续观看 · ${historyRecord.lastEpisodeName}")
                            }
                        }
                    }

                    if (detail.description.isNotBlank()) {
                        item("desc") {
                            Text(
                                text = detail.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (detail.channels.isNotEmpty()) {
                        item("channels") {
                            Column {
                                Text(
                                    text = "选集播放",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(detail.channels.keys.toList()) { channelIdx ->
                                        FilterChip(
                                            selected = selectedChannel == channelIdx,
                                            onClick = { selectedChannel = channelIdx },
                                            label = { Text("播放线路 ${channelIdx + 1}") }
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                val episodes = detail.channels[selectedChannel].orEmpty()
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    episodes.forEach { ep ->
                                        val isLastWatched = historyRecord != null &&
                                            (ep.url == historyRecord.lastEpisodeUrl || ep.name == historyRecord.lastEpisodeName)
                                        if (isLastWatched) {
                                            Button(
                                                onClick = { onEpisodeClick(displayTitle, ep) },
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                                shape = RoundedCornerShape(10.dp)
                                            ) {
                                                Text(ep.name, style = MaterialTheme.typography.labelMedium)
                                            }
                                        } else {
                                            OutlinedButton(
                                                onClick = { onEpisodeClick(displayTitle, ep) },
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                                shape = RoundedCornerShape(10.dp)
                                            ) {
                                                Text(ep.name, style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (detail.relatedAnimes.isNotEmpty()) {
                        item("related") {
                            Column {
                                Text(
                                    text = "相关推荐",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    items(detail.relatedAnimes, key = { "${it.detailUrl}-${it.title}" }) { rel ->
                                        AnimePosterCard(
                                            anime = rel,
                                            onClick = { onRelatedClick(rel) },
                                            modifier = Modifier.width(104.dp)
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
