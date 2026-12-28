package com.zhhach.mediaplus.feature.anime.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.zhhach.mediaplus.feature.anime.model.AnimeDetail
import com.zhhach.mediaplus.feature.anime.model.AnimeEpisode
import com.zhhach.mediaplus.feature.anime.model.AnimeItem
import com.zhhach.mediaplus.feature.anime.model.AnimeSourceId
import com.zhhach.mediaplus.feature.player.VideoPlayRequest

@Composable
fun AnimeScreen(
    viewModel: AnimeViewModel,
    onPlayVideo: (VideoPlayRequest) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(state.toastMessage) {
        state.toastMessage?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.consumeToast()
        }
    }

    if (state.selectedAnimeItem != null) {
        BackHandler { viewModel.closeDetail() }
        AnimeDetailView(
            item = state.selectedAnimeItem!!,
            detail = state.animeDetail,
            isLoading = state.isDetailLoading,
            error = state.detailError,
            resolvingEpisodeName = state.resolvingEpisodeName,
            onBack = viewModel::closeDetail,
            onRetry = { viewModel.openDetail(state.selectedAnimeItem!!) },
            onEpisodeClick = { title, episode ->
                viewModel.playEpisode(title, episode, onPlayVideo)
            },
            onRelatedClick = viewModel::openDetail,
            modifier = modifier
        )
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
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
                IconButton(onClick = {
                    when (state.activeTab) {
                        AnimeSubTab.HOME -> viewModel.loadHome()
                        AnimeSubTab.SCHEDULE -> viewModel.loadWeekData()
                        AnimeSubTab.SEARCH -> viewModel.search()
                    }
                }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "刷新")
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Rounded.Settings, contentDescription = "设置")
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Source switcher chips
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

        Spacer(modifier = Modifier.height(6.dp))

        // Sub-tabs: 推荐 / 追番表 / 搜索
        val tabIndex = AnimeSubTab.entries.indexOf(state.activeTab)
        SecondaryTabRow(selectedTabIndex = tabIndex) {
            AnimeSubTab.entries.forEach { tab ->
                Tab(
                    selected = state.activeTab == tab,
                    onClick = { viewModel.selectTab(tab) },
                    text = { Text(tab.label) }
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (state.activeTab) {
                AnimeSubTab.HOME -> AnimeHomeTab(
                    state = state,
                    onRetry = viewModel::loadHome,
                    onAnimeClick = viewModel::openDetail
                )

                AnimeSubTab.SCHEDULE -> AnimeScheduleTab(
                    state = state,
                    onSelectDay = viewModel::selectDay,
                    onRetry = viewModel::loadWeekData,
                    onAnimeClick = viewModel::openDetail
                )

                AnimeSubTab.SEARCH -> AnimeSearchTab(
                    state = state,
                    onQueryChange = viewModel::onSearchQueryChange,
                    onSearch = viewModel::search,
                    onAnimeClick = viewModel::openDetail
                )
            }
        }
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
    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            placeholder = { Text("在 ${state.activeSource.displayName} 中搜索动漫...") },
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
                    columns = GridCells.Fixed(3),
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
    Column(modifier = modifier.clickable(onClick = onClick)) {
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
    detail: AnimeDetail?,
    isLoading: Boolean,
    error: String?,
    resolvingEpisodeName: String?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onEpisodeClick: (String, AnimeEpisode) -> Unit,
    onRelatedClick: (AnimeItem) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedChannel by remember(detail) { mutableIntStateOf(detail?.channels?.keys?.firstOrNull() ?: 0) }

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
                text = detail?.title?.ifBlank { item.title } ?: item.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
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
                                contentDescription = detail.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(width = 112.dp, height = 156.dp)
                                    .clip(RoundedCornerShape(14.dp))
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = detail.title.ifBlank { item.title },
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                if (detail.tags.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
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
                                }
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
                                        OutlinedButton(
                                            onClick = {
                                                onEpisodeClick(detail.title.ifBlank { item.title }, ep)
                                            },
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
