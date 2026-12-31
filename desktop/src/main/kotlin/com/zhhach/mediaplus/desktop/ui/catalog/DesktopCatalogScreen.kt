package com.zhhach.mediaplus.desktop.ui.catalog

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
import com.zhhach.mediaplus.desktop.core.DesktopSystemActions
import com.zhhach.mediaplus.desktop.core.DesktopVideoPlayRequest
import com.zhhach.mediaplus.desktop.data.DesktopCatalogRepository
import com.zhhach.mediaplus.desktop.ui.movie.EmptyHint
import com.zhhach.mediaplus.desktop.ui.movie.ErrorHint
import com.zhhach.mediaplus.desktop.ui.movie.PosterCard
import com.zhhach.mediaplus.feature.catalog.model.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun DesktopCatalogScreen(
    onClose: () -> Unit,
    onJumpToMagnetSearch: (String) -> Unit,
    onPlayVideo: (DesktopVideoPlayRequest) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val repo = remember { DesktopCatalogRepository() }
    val p115 = DesktopAppContainer.p115CloudManager
    val torrentEngine = DesktopAppContainer.torrentEngine
    val scope = rememberCoroutineScope()

    DisposableEffect(Unit) {
        onDispose { repo.close() }
    }

    var stats by remember { mutableStateOf<CatalogStats?>(null) }
    var allCategories by remember { mutableStateOf<List<CatalogFacet>>(emptyList()) }
    var allActors by remember { mutableStateOf<List<CatalogFacet>>(emptyList()) }

    var query by remember { mutableStateOf("") }
    var selectedCategories by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedActors by remember { mutableStateOf<List<String>>(emptyList()) }
    var matchMode by remember { mutableStateOf(CatalogMatchMode.ALL) }
    var sortOrder by remember { mutableStateOf(CatalogSortOrder.SCORE_DESC) }
    var onlyWithLinks by remember { mutableStateOf(false) }
    var onlyFavorites by remember { mutableStateOf(false) }
    var favoriteIds by remember { mutableStateOf(repo.getFavoriteIds()) }

    var pageResult by remember { mutableStateOf(CatalogPageResult(emptyList(), 0, 1, 1)) }
    var currentPage by remember { mutableStateOf(1) }
    var isLoading by remember { mutableStateOf(true) }
    var errorText by remember { mutableStateOf<String?>(null) }

    var showFilterDialog by remember { mutableStateOf(false) }
    var activeDetail by remember { mutableStateOf<CatalogDetail?>(null) }

    LaunchedEffect(Unit) {
        runCatching {
            stats = repo.getStats()
            allCategories = repo.getCategories()
            allActors = repo.getActors()
        }.onFailure { errorText = it.message }
    }

    LaunchedEffect(query, selectedCategories, selectedActors, matchMode, sortOrder, onlyWithLinks, onlyFavorites, currentPage) {
        isLoading = true
        errorText = null
        runCatching {
            pageResult = repo.queryItems(
                query = query,
                categories = selectedCategories,
                actors = selectedActors,
                matchMode = matchMode,
                sortOrder = sortOrder,
                onlyWithLinks = onlyWithLinks,
                onlyFavorites = onlyFavorites,
                favoriteIds = favoriteIds,
                page = currentPage
            )
        }.onFailure { errorText = it.message ?: "查询索引库失败" }
        isLoading = false
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.ArrowBack, contentDescription = "返回") }
                    Text("本地索引库", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    stats?.let { st ->
                        Text(
                            "共 ${st.videoCount} 部 · ${st.categoryCount} 标签 · ${st.actorCount} 演员",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { showFilterDialog = true }) {
                        Icon(Icons.Rounded.FilterList, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("标签 / 演员多选 (${selectedCategories.size + selectedActors.size})")
                    }
                    if (selectedCategories.isNotEmpty() || selectedActors.isNotEmpty() || query.isNotBlank()) {
                        OutlinedButton(onClick = {
                            query = ""
                            selectedCategories = emptyList()
                            selectedActors = emptyList()
                            currentPage = 1
                        }) { Text("重置筛选") }
                    }
                }
            }

            // Search + quick filters
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it; currentPage = 1 },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text("搜索番号或标题...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) }
                )
                FilterChip(
                    selected = onlyWithLinks,
                    onClick = { onlyWithLinks = !onlyWithLinks; currentPage = 1 },
                    label = { Text("仅有磁链") }
                )
                FilterChip(
                    selected = onlyFavorites,
                    onClick = { onlyFavorites = !onlyFavorites; currentPage = 1 },
                    label = { Text("收藏 (${favoriteIds.size})") }
                )
                FilterChip(
                    selected = matchMode == CatalogMatchMode.ALL,
                    onClick = {
                        matchMode = if (matchMode == CatalogMatchMode.ALL) CatalogMatchMode.ANY else CatalogMatchMode.ALL
                        currentPage = 1
                    },
                    label = { Text(if (matchMode == CatalogMatchMode.ALL) "多选:全部满足(AND)" else "多选:任一满足(OR)") }
                )
            }

            // Sort chips + active selected filters
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(CatalogSortOrder.entries, key = { it.name }) { order ->
                    FilterChip(
                        selected = sortOrder == order,
                        onClick = { sortOrder = order; currentPage = 1 },
                        label = { Text(order.label) }
                    )
                }
                items(selectedCategories, key = { "cat_$it" }) { cat ->
                    InputChip(
                        selected = true,
                        onClick = { selectedCategories = selectedCategories - cat; currentPage = 1 },
                        label = { Text("# $cat") },
                        trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(14.dp)) }
                    )
                }
                items(selectedActors, key = { "act_$it" }) { act ->
                    InputChip(
                        selected = true,
                        onClick = { selectedActors = selectedActors - act; currentPage = 1 },
                        label = { Text("@ $act") },
                        trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(14.dp)) }
                    )
                }
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    errorText != null -> ErrorHint(errorText!!) { currentPage = 1 }
                    pageResult.items.isEmpty() -> EmptyHint("未找到匹配条目")
                    else -> Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f)) {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = 180.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(pageResult.items, key = { it.javdbId }) { item ->
                                    val badge = buildString {
                                        if (item.score != null) append("★%.2f".format(item.score))
                                        if (item.hasMagnet) {
                                            if (isNotEmpty()) append(" · ")
                                            append("磁力")
                                        }
                                    }
                                    PosterCard(
                                        title = "${item.code} ${item.title}",
                                        coverUrl = item.coverUrl,
                                        badge = badge,
                                        subtitle = listOf(item.releaseDate, item.duration).filter { it.isNotBlank() }.joinToString(" · "),
                                        onClick = {
                                            scope.launch {
                                                runCatching { activeDetail = repo.getDetail(item.javdbId) }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(enabled = pageResult.page > 1, onClick = { currentPage = pageResult.page - 1 }) { Text("上一页") }
                            Text(
                                "  第 ${pageResult.page} / ${pageResult.totalPages} 页（共 ${pageResult.totalCount} 条）  ",
                                style = MaterialTheme.typography.labelLarge
                            )
                            OutlinedButton(enabled = pageResult.page < pageResult.totalPages, onClick = { currentPage = pageResult.page + 1 }) { Text("下一页") }
                        }
                    }
                }
            }
        }
    }

    // Multi-select Category & Actor Filter Dialog
    if (showFilterDialog) {
        var filterTab by remember { mutableStateOf(0) }
        var facetSearch by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showFilterDialog = false },
            modifier = Modifier.widthIn(min = 600.dp, max = 780.dp).heightIn(max = 640.dp),
            title = { Text("多选筛选（支持叠加）", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = filterTab == 0, onClick = { filterTab = 0 }, label = { Text("分类标签 (${allCategories.size})") })
                        FilterChip(selected = filterTab == 1, onClick = { filterTab = 1 }, label = { Text("演员 (${allActors.size})") })
                    }
                    OutlinedTextField(
                        value = facetSearch,
                        onValueChange = { facetSearch = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("过滤名称...") }
                    )
                    val list = if (filterTab == 0) allCategories else allActors
                    val filtered = remember(list, facetSearch) {
                        val kw = facetSearch.trim().lowercase()
                        if (kw.isEmpty()) list.take(200)
                        else list.filter { it.name.lowercase().contains(kw) }.take(200)
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 150.dp),
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filtered, key = { "${filterTab}_${it.name}" }) { facet ->
                            val isSelected = if (filterTab == 0) facet.name in selectedCategories else facet.name in selectedActors
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    if (filterTab == 0) {
                                        selectedCategories = if (isSelected) selectedCategories - facet.name else selectedCategories + facet.name
                                    } else {
                                        selectedActors = if (isSelected) selectedActors - facet.name else selectedActors + facet.name
                                    }
                                    currentPage = 1
                                },
                                label = { Text("${facet.name} (${facet.count})", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }
                }
            },
            confirmButton = { Button(onClick = { showFilterDialog = false }) { Text("完成") } }
        )
    }

    // Detail Dialog
    activeDetail?.let { detail ->
        val item = detail.item
        val isFav = item.javdbId in favoriteIds
        AlertDialog(
            onDismissRequest = { activeDetail = null },
            modifier = Modifier.widthIn(min = 660.dp, max = 860.dp).heightIn(max = 680.dp),
            title = {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${item.code} · ${item.title}", modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                    IconButton(onClick = { favoriteIds = repo.toggleFavorite(item.javdbId) }) {
                        Icon(
                            if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = "收藏",
                            tint = if (isFav) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            if (item.coverUrl.isNotBlank()) {
                                AsyncImage(
                                    model = item.coverUrl,
                                    contentDescription = item.code,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(220.dp, 150.dp).clip(RoundedCornerShape(8.dp))
                                )
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("番号：${item.code}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                Text("发行：${item.releaseDate} · 时长：${item.duration} · 评分：${item.score ?: "-"}")
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = {
                                        activeDetail = null
                                        onClose()
                                        onJumpToMagnetSearch(item.code)
                                    }) { Text("全网搜磁力") }
                                    OutlinedButton(onClick = {
                                        DesktopSystemActions.copyToClipboard(item.code)
                                        onShowMessage("已复制番号 ${item.code}")
                                    }) { Text("复制番号") }
                                }
                            }
                        }
                    }
                    if (detail.actors.isNotEmpty()) {
                        item {
                            Text("演员（点击筛选）", fontWeight = FontWeight.SemiBold)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(detail.actors) { actor ->
                                    AssistChip(
                                        onClick = {
                                            if (actor.name !in selectedActors) selectedActors = selectedActors + actor.name
                                            currentPage = 1
                                            activeDetail = null
                                        },
                                        label = { Text(actor.name) }
                                    )
                                }
                            }
                        }
                    }
                    if (detail.categories.isNotEmpty()) {
                        item {
                            Text("标签（点击筛选）", fontWeight = FontWeight.SemiBold)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(detail.categories) { cat ->
                                    AssistChip(
                                        onClick = {
                                            if (cat !in selectedCategories) selectedCategories = selectedCategories + cat
                                            currentPage = 1
                                            activeDetail = null
                                        },
                                        label = { Text(cat) }
                                    )
                                }
                            }
                        }
                    }
                    if (detail.downloadLinks.isNotEmpty()) {
                        item { Text("内置链接 (${detail.downloadLinks.size})", fontWeight = FontWeight.SemiBold) }
                        items(detail.downloadLinks) { link ->
                            val isMagnet = link.startsWith("magnet:", true)
                            Surface(shape = RoundedCornerShape(8.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(link, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                                    if (isMagnet) {
                                        FilledTonalButton(onClick = {
                                            scope.launch {
                                                onShowMessage("正在准备边下边播...")
                                                torrentEngine.startStreaming(link, item.code).onSuccess { task ->
                                                    var url = task.streamUrl
                                                    repeat(20) {
                                                        if (url.isNotBlank()) return@repeat
                                                        delay(1000)
                                                        url = torrentEngine.tasks.value.firstOrNull { it.infoHash.equals(task.infoHash, true) }?.streamUrl.orEmpty()
                                                    }
                                                    if (url.isNotBlank()) {
                                                        activeDetail = null
                                                        onPlayVideo(DesktopVideoPlayRequest(title = "${item.code} ${item.title}", url = url, torrentInfoHash = task.infoHash))
                                                    } else {
                                                        onShowMessage("已添加至 BT 任务列表，请稍后播放")
                                                    }
                                                }
                                            }
                                        }) { Text("播") }
                                        Button(onClick = {
                                            if (!p115.isLoggedIn()) {
                                                onShowMessage("请先在影视页或设置中扫码登录 115 网盘")
                                            } else {
                                                scope.launch {
                                                    val res = p115.submitMagnet(link)
                                                    onShowMessage(res.message)
                                                }
                                            }
                                        }) { Text("115秒存") }
                                    }
                                    OutlinedButton(onClick = {
                                        DesktopSystemActions.copyToClipboard(link)
                                        onShowMessage("已复制链接")
                                    }) { Text("复制") }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { activeDetail = null }) { Text("关闭") } }
        )
    }
}
