package com.zhhach.mediaplus.feature.catalog.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import coil3.compose.SubcomposeAsyncImage
import com.zhhach.mediaplus.feature.catalog.model.CatalogActorGenderTab
import com.zhhach.mediaplus.feature.catalog.model.CatalogCoverUrlHelper
import com.zhhach.mediaplus.feature.catalog.model.CatalogDetail
import com.zhhach.mediaplus.feature.catalog.model.CatalogFacet
import com.zhhach.mediaplus.feature.catalog.model.CatalogItem
import com.zhhach.mediaplus.feature.catalog.model.CatalogMatchMode
import com.zhhach.mediaplus.feature.catalog.model.CatalogSortOrder
import com.zhhach.mediaplus.ui.theme.tvFocusableCard
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogScreen(
    viewModel: CatalogViewModel,
    onBack: () -> Unit,
    onStreamMagnet: (magnetUri: String, title: String) -> Unit,
    onDownloadMagnet: (magnetUri: String, title: String) -> Unit,
    onSearchMagnetByCode: (code: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val state by viewModel.uiState.collectAsState()
    val gridState = rememberLazyGridState()

    var showFilterSheet by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.ensureInitialized()
    }

    BackHandler(enabled = state.selectedDetail != null || showFilterSheet) {
        when {
            state.selectedDetail != null -> viewModel.closeDetail()
            showFilterSheet -> showFilterSheet = false
        }
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val layout = gridState.layoutInfo
            val total = layout.totalItemsCount
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible >= total - 8
        }
    }
    LaunchedEffect(shouldLoadMore, state.currentPage, state.totalPages, state.isLoading) {
        if (shouldLoadMore && !state.isLoading && !state.isLoadingMore && state.currentPage < state.totalPages) {
            viewModel.loadNextPage()
        }
    }

    LaunchedEffect(
        state.selectedCategories,
        state.selectedActors,
        state.matchMode,
        state.sortOrder,
        state.onlyWithLinks,
        state.onlyFavorites
    ) {
        if (gridState.firstVisibleItemIndex > 0) {
            gridState.scrollToItem(0)
        }
    }

    val activeFilterCount = state.selectedCategories.size + state.selectedActors.size

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "本地索引库",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (state.stats.videoCount > 0) {
                        "共 ${state.stats.videoCount} 条 · 匹配 ${state.totalCount} 条"
                    } else {
                        "离线元数据索引"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Box {
                IconButton(onClick = { showSortMenu = true }) {
                    Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "排序")
                }
                DropdownMenu(
                    expanded = showSortMenu,
                    onDismissRequest = { showSortMenu = false }
                ) {
                    CatalogSortOrder.entries.forEach { order ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = order.label,
                                    fontWeight = if (order == state.sortOrder) FontWeight.Bold else FontWeight.Normal,
                                    color = if (order == state.sortOrder) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            },
                            onClick = {
                                showSortMenu = false
                                viewModel.setSortOrder(order)
                            }
                        )
                    }
                }
            }
            IconButton(onClick = { showFilterSheet = true }) {
                BadgedBox(
                    badge = {
                        if (activeFilterCount > 0) {
                            Badge { Text(activeFilterCount.toString()) }
                        }
                    }
                ) {
                    Icon(Icons.Rounded.FilterList, contentDescription = "筛选演员和分类")
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .height(42.dp)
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
                Box(modifier = Modifier.weight(1f)) {
                    if (state.query.isEmpty()) {
                        Text(
                            text = "搜索番号或标题（如 SSIS-050）...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    BasicTextField(
                        value = state.query,
                        onValueChange = viewModel::onQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                focusManager.clearFocus()
                                viewModel.submitSearch()
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (state.query.isNotEmpty()) {
                    IconButton(
                        onClick = { viewModel.clearSearch() },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "清除",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                TextButton(
                    onClick = {
                        focusManager.clearFocus()
                        viewModel.submitSearch()
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    Text("检索", style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            item(key = "chip_links") {
                FilterChip(
                    selected = state.onlyWithLinks,
                    onClick = { viewModel.toggleOnlyWithLinks() },
                    label = { Text("有链接", style = MaterialTheme.typography.labelMedium) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Link,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                )
            }
            item(key = "chip_favs") {
                FilterChip(
                    selected = state.onlyFavorites,
                    onClick = { viewModel.toggleOnlyFavorites() },
                    label = {
                        Text(
                            "收藏 (${state.favoriteIds.size})",
                            style = MaterialTheme.typography.labelMedium
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (state.onlyFavorites) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                )
            }
            item(key = "chip_sort") {
                FilterChip(
                    selected = false,
                    onClick = { showSortMenu = true },
                    label = { Text(state.sortOrder.label, style = MaterialTheme.typography.labelMedium) }
                )
            }
            items(state.selectedActors, key = { "actor_$it" }) { actor ->
                FilterChip(
                    selected = true,
                    onClick = { viewModel.toggleActor(actor) },
                    label = { Text("演员: $actor", style = MaterialTheme.typography.labelMedium) },
                    trailingIcon = {
                        Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(14.dp))
                    }
                )
            }
            items(state.selectedCategories, key = { "cat_$it" }) { cat ->
                FilterChip(
                    selected = true,
                    onClick = { viewModel.toggleCategory(cat) },
                    label = { Text("分类: $cat", style = MaterialTheme.typography.labelMedium) },
                    trailingIcon = {
                        Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(14.dp))
                    }
                )
            }
            if (activeFilterCount > 0 || state.onlyWithLinks || state.onlyFavorites || state.query.isNotBlank()) {
                item(key = "chip_clear") {
                    TextButton(
                        onClick = { viewModel.clearAllFilters() },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text("重置", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        when {
            state.isInitializing -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = "首次加载正在解压本地索引库...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            state.errorMessage != null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Text(
                            text = state.errorMessage.orEmpty(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Button(onClick = { viewModel.ensureInitialized() }) {
                            Text("重试")
                        }
                    }
                }
            }

            state.isLoading && state.items.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }

            state.items.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("没有匹配的条目", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedButton(onClick = { viewModel.clearAllFilters() }) {
                            Text("清除筛选条件")
                        }
                    }
                }
            }

            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    state = gridState,
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(state.items, key = { it.javdbId }) { item ->
                        CatalogItemCard(
                            item = item,
                            isFavorite = item.javdbId in state.favoriteIds,
                            onClick = { viewModel.openDetail(item.javdbId) }
                        )
                    }
                    if (state.isLoadingMore) {
                        item(span = { GridItemSpan(2) }, key = "loading_more") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                            }
                        }
                    } else if (state.currentPage >= state.totalPages && state.items.isNotEmpty()) {
                        item(span = { GridItemSpan(2) }, key = "end_footer") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "已加载全部 ${state.totalCount} 条",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFilterSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showFilterSheet = false },
            sheetState = sheetState
        ) {
            CatalogFilterSheetContent(
                allActors = state.allActors,
                allCategories = state.allCategories,
                selectedActors = state.selectedActors,
                selectedCategories = state.selectedCategories,
                matchMode = state.matchMode,
                totalCount = state.totalCount,
                isLoading = state.isLoading,
                onToggleActor = viewModel::toggleActor,
                onToggleCategory = viewModel::toggleCategory,
                onSetMatchMode = viewModel::setMatchMode,
                onClearAll = viewModel::clearAllFilters,
                onDone = { showFilterSheet = false }
            )
        }
    }

    state.selectedDetail?.let { detail ->
        CatalogDetailDialog(
            detail = detail,
            isFavorite = detail.item.javdbId in state.favoriteIds,
            onToggleFavorite = { viewModel.toggleFavorite(detail.item.javdbId) },
            onSelectCategory = { viewModel.filterBySingleCategory(it) },
            onSelectActor = { viewModel.filterBySingleActor(it) },
            onCopyText = { label, text ->
                copyToClipboard(context, label, text)
                Toast.makeText(context, "已复制 $label", Toast.LENGTH_SHORT).show()
            },
            onOpenExternalUrl = { url ->
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }.onFailure {
                    Toast.makeText(context, "未找到可打开该链接的应用，请先复制后粘贴到下载器", Toast.LENGTH_LONG).show()
                }
            },
            onStreamMagnet = { magnet ->
                viewModel.closeDetail()
                onStreamMagnet(magnet, "${detail.item.code} ${detail.item.title}".trim())
            },
            onDownloadMagnet = { magnet ->
                onDownloadMagnet(magnet, "${detail.item.code} ${detail.item.title}".trim())
                Toast.makeText(context, "已加入 BT 下载任务", Toast.LENGTH_SHORT).show()
            },
            onSearchMagnet = {
                val keyword = detail.item.code.ifBlank { detail.item.title }
                viewModel.closeDetail()
                onSearchMagnetByCode(keyword)
            },
            onDismiss = { viewModel.closeDetail() }
        )
    }
}

@Composable
private fun CatalogItemCard(
    item: CatalogItem,
    isFavorite: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusableCard(shape = RoundedCornerShape(14.dp), focusedScale = 1.02f)
            .clickable(onClick = onClick)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.48f)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            ) {
                CatalogCoverImage(
                    rawCoverUrl = item.coverUrl,
                    code = item.code,
                    highRes = false,
                    modifier = Modifier.fillMaxSize()
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.68f))
                            )
                        )
                )

                item.score?.let { sc ->
                    Surface(
                        color = Color.Black.copy(alpha = 0.68f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = Color(0xFFFFC107),
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = String.format(Locale.US, "%.2f", sc),
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }

                if (isFavorite) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = null,
                        tint = Color(0xFFFF5252),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                            .size(16.dp)
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 7.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = item.code.ifBlank { item.javdbId },
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.hasMagnet || item.hasEd2k) {
                        Surface(
                            color = if (item.hasMagnet) {
                                Color(0xFF2E7D32).copy(alpha = 0.9f)
                            } else {
                                Color(0xFF1565C0).copy(alpha = 0.9f)
                            },
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text(
                                text = if (item.hasMagnet) "磁力" else "电驴",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = item.title.ifBlank { item.code },
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    minLines = 2
                )
                Text(
                    text = buildString {
                        append(item.releaseDate.ifBlank { "未知日期" })
                        if (item.duration.isNotBlank()) {
                            append(" · ")
                            append(item.duration)
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun CatalogCoverImage(
    rawCoverUrl: String,
    code: String,
    highRes: Boolean,
    modifier: Modifier = Modifier
) {
    val candidates = remember(rawCoverUrl, code, highRes) {
        CatalogCoverUrlHelper.buildCandidates(rawCoverUrl, code, highRes)
    }
    var attemptIndex by remember(rawCoverUrl, code, highRes) { mutableIntStateOf(0) }

    val currentUrl = candidates.getOrNull(attemptIndex)
    if (currentUrl == null) {
        Box(
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Image,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.size(28.dp)
                )
                Text(
                    text = code.ifBlank { "无封面" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    } else {
        SubcomposeAsyncImage(
            model = currentUrl,
            contentDescription = code,
            contentScale = ContentScale.Crop,
            modifier = modifier,
            loading = {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                )
            },
            error = {
                LaunchedEffect(currentUrl) {
                    if (attemptIndex < candidates.size) {
                        attemptIndex++
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                )
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CatalogFilterSheetContent(
    allActors: List<CatalogFacet>,
    allCategories: List<CatalogFacet>,
    selectedActors: List<String>,
    selectedCategories: List<String>,
    matchMode: CatalogMatchMode,
    totalCount: Int,
    isLoading: Boolean,
    onToggleActor: (String) -> Unit,
    onToggleCategory: (String) -> Unit,
    onSetMatchMode: (CatalogMatchMode) -> Unit,
    onClearAll: () -> Unit,
    onDone: () -> Unit
) {
    var activeTab by remember { mutableIntStateOf(0) }
    var genderTab by remember { mutableStateOf(CatalogActorGenderTab.FEMALE) }
    var facetQuery by remember { mutableStateOf("") }

    val filteredActors = remember(allActors, genderTab, facetQuery) {
        val kw = facetQuery.trim()
        allActors.asSequence()
            .filter { facet ->
                when (genderTab) {
                    CatalogActorGenderTab.FEMALE -> facet.gender == "f"
                    CatalogActorGenderTab.MALE -> facet.gender == "m"
                    CatalogActorGenderTab.UNKNOWN -> facet.gender.isNullOrBlank()
                }
            }
            .filter { kw.isEmpty() || it.name.contains(kw, ignoreCase = true) }
            .take(180)
            .toList()
    }

    val filteredCategories = remember(allCategories, facetQuery) {
        val kw = facetQuery.trim()
        allCategories.filter { kw.isEmpty() || it.name.contains(kw, ignoreCase = true) }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 600.dp)
            .padding(horizontal = 16.dp)
            .padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "筛选（支持多选）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onClearAll) { Text("清除全部") }
                Button(
                    onClick = onDone,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    Text(if (isLoading) "查询中..." else "查看 ($totalCount)")
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "多选逻辑：",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            CatalogMatchMode.entries.forEach { mode ->
                FilterChip(
                    selected = matchMode == mode,
                    onClick = { onSetMatchMode(mode) },
                    label = { Text(mode.label, style = MaterialTheme.typography.labelMedium) }
                )
            }
        }

        if (selectedActors.isNotEmpty() || selectedCategories.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(selectedActors, key = { "sel_actor_$it" }) { actor ->
                    FilterChip(
                        selected = true,
                        onClick = { onToggleActor(actor) },
                        label = { Text("演员: $actor", style = MaterialTheme.typography.labelSmall) },
                        trailingIcon = {
                            Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(14.dp))
                        }
                    )
                }
                items(selectedCategories, key = { "sel_cat_$it" }) { cat ->
                    FilterChip(
                        selected = true,
                        onClick = { onToggleCategory(cat) },
                        label = { Text("分类: $cat", style = MaterialTheme.typography.labelSmall) },
                        trailingIcon = {
                            Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(14.dp))
                        }
                    )
                }
            }
        }

        SecondaryTabRow(selectedTabIndex = activeTab) {
            Tab(
                selected = activeTab == 0,
                onClick = { activeTab = 0; facetQuery = "" },
                text = { Text("演员 (${selectedActors.size})") }
            )
            Tab(
                selected = activeTab == 1,
                onClick = { activeTab = 1; facetQuery = "" },
                text = { Text("分类 (${selectedCategories.size})") }
            )
        }

        OutlinedTextField(
            value = facetQuery,
            onValueChange = { facetQuery = it },
            placeholder = {
                Text(if (activeTab == 0) "快速检索演员名称..." else "快速检索分类标签...")
            },
            singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            trailingIcon = {
                if (facetQuery.isNotEmpty()) {
                    IconButton(onClick = { facetQuery = "" }) {
                        Icon(Icons.Rounded.Close, contentDescription = "清除", modifier = Modifier.size(16.dp))
                    }
                }
            },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )

        if (activeTab == 0) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CatalogActorGenderTab.entries.forEach { tab ->
                    FilterChip(
                        selected = genderTab == tab,
                        onClick = { genderTab = tab },
                        label = { Text(tab.label) }
                    )
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    filteredActors.forEach { actor ->
                        FilterChip(
                            selected = actor.name in selectedActors,
                            onClick = { onToggleActor(actor.name) },
                            label = { Text("${actor.name} (${actor.count})", style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    filteredCategories.forEach { cat ->
                        FilterChip(
                            selected = cat.name in selectedCategories,
                            onClick = { onToggleCategory(cat.name) },
                            label = { Text("${cat.name} (${cat.count})", style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CatalogDetailDialog(
    detail: CatalogDetail,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onSelectCategory: (String) -> Unit,
    onSelectActor: (String) -> Unit,
    onCopyText: (label: String, text: String) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onStreamMagnet: (String) -> Unit,
    onDownloadMagnet: (String) -> Unit,
    onSearchMagnet: () -> Unit,
    onDismiss: () -> Unit
) {
    val item = detail.item
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭")
                    }
                    Text(
                        text = item.code.ifBlank { item.javdbId },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { onCopyText("番号", item.code.ifBlank { item.javdbId }) }) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "复制番号")
                    }
                    IconButton(onClick = onToggleFavorite) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = "收藏",
                            tint = if (isFavorite) Color(0xFFFF5252) else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                HorizontalDivider()

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1.48f)
                            .clip(RoundedCornerShape(14.dp))
                    ) {
                        CatalogCoverImage(
                            rawCoverUrl = item.coverUrl,
                            code = item.code,
                            highRes = true,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Text(
                        text = item.title.ifBlank { item.code },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (item.releaseDate.isNotBlank()) {
                            Text(
                                text = "日期：${item.releaseDate}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (item.duration.isNotBlank()) {
                            Text(
                                text = "时长：${item.duration}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        item.score?.let { sc ->
                            Text(
                                text = "★ ${String.format(Locale.US, "%.2f", sc)}" +
                                    (item.scoreCount?.let { " ($it)" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onSearchMagnet,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("用番号搜磁力")
                        }
                        if (item.detailUrl.isNotBlank()) {
                            OutlinedButton(
                                onClick = { onOpenExternalUrl(item.detailUrl) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("打开原页面")
                            }
                        }
                    }

                    if (detail.actors.isNotEmpty()) {
                        Text(
                            text = "演员（点击筛选）",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            detail.actors.forEach { actor ->
                                val tag = when (actor.gender) {
                                    "f" -> "${actor.name} ♀"
                                    "m" -> "${actor.name} ♂"
                                    else -> actor.name
                                }
                                FilterChip(
                                    selected = false,
                                    onClick = { onSelectActor(actor.name) },
                                    label = { Text(tag, style = MaterialTheme.typography.labelMedium) }
                                )
                            }
                        }
                    }

                    if (detail.categories.isNotEmpty()) {
                        Text(
                            text = "分类（点击筛选）",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            detail.categories.forEach { cat ->
                                FilterChip(
                                    selected = false,
                                    onClick = { onSelectCategory(cat) },
                                    label = { Text(cat, style = MaterialTheme.typography.labelMedium) }
                                )
                            }
                        }
                    }

                    Text(
                        text = "内置下载链接 (${detail.downloadLinks.size})",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )

                    if (detail.downloadLinks.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "本地索引未收录直链，可点击上方「用番号搜磁力」搜索磁力，或「打开原页面」查看评论区链接。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    } else {
                        detail.downloadLinks.forEachIndexed { idx, link ->
                            val isMagnet = link.startsWith("magnet:", ignoreCase = true)
                            val isEd2k = link.startsWith("ed2k://", ignoreCase = true)
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                tonalElevation = 2.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = when {
                                            isMagnet -> "磁力链接 #${idx + 1}"
                                            isEd2k -> "电驴 (ed2k) #${idx + 1}"
                                            else -> "下载链接 #${idx + 1}"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = link,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (isMagnet) {
                                            Button(
                                                onClick = { onStreamMagnet(link) },
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                            ) {
                                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("边下边播")
                                            }
                                            FilledTonalButton(
                                                onClick = { onDownloadMagnet(link) },
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                            ) {
                                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("BT下载")
                                            }
                                        } else {
                                            Button(
                                                onClick = { onCopyText(if (isEd2k) "ed2k 链接" else "链接", link) },
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                            ) {
                                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("复制链接")
                                            }
                                            OutlinedButton(
                                                onClick = { onOpenExternalUrl(link) },
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                            ) {
                                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("外部打开")
                                            }
                                        }
                                        if (isMagnet) {
                                            IconButton(onClick = { onCopyText("磁力链接", link) }) {
                                                Icon(Icons.Rounded.ContentCopy, contentDescription = "复制")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (detail.lists.isNotEmpty()) {
                        Text(
                            text = "来源清单",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            detail.lists.forEach { listRef ->
                                OutlinedButton(
                                    onClick = { onOpenExternalUrl("https://javdb.com/lists/${listRef.id}") },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text(listRef.name, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}
