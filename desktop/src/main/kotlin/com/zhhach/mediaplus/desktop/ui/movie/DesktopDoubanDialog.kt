package com.zhhach.mediaplus.desktop.ui.movie

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import com.zhhach.mediaplus.feature.movie.data.DoubanWatchItem
import com.zhhach.mediaplus.feature.movie.data.DoubanWatchStatus
import com.zhhach.mediaplus.feature.movie.data.DoubanWatchlistCache
import kotlinx.coroutines.launch

@Composable
fun DesktopDoubanDialog(
    onDismiss: () -> Unit,
    onSearchOnline: (String) -> Unit,
    onSearchMagnet4K: (String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val repo = DesktopAppContainer.doubanWatchlistRepository
    val scope = rememberCoroutineScope()

    var cache by remember { mutableStateOf(repo.loadCache()) }
    var rawInput by remember { mutableStateOf(cache.rawInput.ifBlank { cache.userId }) }
    var selectedStatuses by remember {
        mutableStateOf(
            cache.selectedStatuses.map { DoubanWatchStatus.fromKey(it) }.toSet()
                .ifEmpty { setOf(DoubanWatchStatus.WISH, DoubanWatchStatus.DO) }
        )
    }
    var filterKeyword by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf<String?>(null) }
    var isSyncing by remember { mutableStateOf(false) }
    var progressText by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    val visibleItems = remember(cache.items, filterKeyword, statusFilter) {
        val kw = filterKeyword.trim().lowercase()
        cache.items.filter { item ->
            val matchStatus = statusFilter == null || item.status.equals(statusFilter, true)
            val matchKw = kw.isEmpty() || item.title.lowercase().contains(kw) || item.year.contains(kw)
            matchStatus && matchKw
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(min = 640.dp, max = 820.dp).heightIn(max = 680.dp),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.MovieFilter, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("豆瓣片单导入", fontWeight = FontWeight.Bold)
                }
                if (cache.items.isNotEmpty()) {
                    Text(
                        "${cache.nickname.ifBlank { cache.userId }} · 共 ${cache.items.size} 部",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = rawInput,
                        onValueChange = { rawInput = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("豆瓣 ID / 主页链接 / douc.cc 短链") },
                        placeholder = { Text("例如：123456789 或 https://www.douban.com/people/xxx/") }
                    )
                    Button(
                        enabled = !isSyncing && rawInput.isNotBlank(),
                        onClick = {
                            scope.launch {
                                isSyncing = true
                                errorText = null
                                progressText = "正在解析豆瓣主页..."
                                runCatching {
                                    val result = repo.syncWatchlist(
                                        rawInput = rawInput,
                                        statuses = selectedStatuses.toList(),
                                        onProgress = { msg -> progressText = msg }
                                    )
                                    cache = result
                                    onShowMessage("已同步豆瓣片单，共 ${result.items.size} 部")
                                }.onFailure { err ->
                                    errorText = err.message ?: "同步失败，请确认主页公开可见"
                                }
                                isSyncing = false
                                progressText = ""
                            }
                        }
                    ) {
                        if (isSyncing) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(if (isSyncing) "同步中" else "同步片单")
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("同步范围：", style = MaterialTheme.typography.labelMedium)
                    DoubanWatchStatus.entries.forEach { st ->
                        val selected = st in selectedStatuses
                        FilterChip(
                            selected = selected,
                            onClick = {
                                val next = if (selected && selectedStatuses.size > 1) {
                                    selectedStatuses - st
                                } else {
                                    selectedStatuses + st
                                }
                                selectedStatuses = next
                            },
                            label = { Text(st.label) }
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (cache.items.isNotEmpty()) {
                        TextButton(onClick = {
                            repo.clearCache()
                            cache = DoubanWatchlistCache()
                            onShowMessage("已清空豆瓣片单缓存")
                        }) {
                            Text("清空缓存")
                        }
                    }
                }

                if (progressText.isNotBlank()) {
                    Text(progressText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                errorText?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }

                if (cache.items.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = filterKeyword,
                            onValueChange = { filterKeyword = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            placeholder = { Text("在已导入片单中筛选片名/年份...") },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) }
                        )
                        FilterChip(
                            selected = statusFilter == null,
                            onClick = { statusFilter = null },
                            label = { Text("全部 (${cache.items.size})") }
                        )
                        DoubanWatchStatus.entries.forEach { st ->
                            val cnt = cache.items.count { it.status.equals(st.key, true) }
                            if (cnt > 0) {
                                FilterChip(
                                    selected = statusFilter == st.key,
                                    onClick = { statusFilter = if (statusFilter == st.key) null else st.key },
                                    label = { Text("${st.label} ($cnt)") }
                                )
                            }
                        }
                    }

                    HorizontalDivider()

                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(visibleItems, key = { "${it.status}_${it.subjectId}_${it.title}" }) { item ->
                            DoubanItemRow(
                                item = item,
                                onSearchOnline = {
                                    onDismiss()
                                    onSearchOnline(item.title)
                                },
                                onSearchMagnet4K = {
                                    onDismiss()
                                    onSearchMagnet4K(item.title)
                                }
                            )
                        }
                    }
                } else if (!isSyncing) {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(160.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "输入公开的豆瓣用户 ID 或分享短链即可拉取「想看 / 在看 / 看过」片单，\n点击条目即可一键搜索在线播放源或 4K 磁力资源。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

@Composable
private fun DoubanItemRow(
    item: DoubanWatchItem,
    onSearchOnline: () -> Unit,
    onSearchMagnet4K: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (item.coverUrl.isNotBlank()) {
                AsyncImage(
                    model = item.coverUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(width = 48.dp, height = 68.dp).clip(RoundedCornerShape(6.dp))
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        item.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.year.isNotBlank()) {
                        Text(
                            item.year,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    SuggestionChip(
                        onClick = {},
                        label = { Text(DoubanWatchStatus.fromKey(item.status).label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
                if (item.intro.isNotBlank()) {
                    Text(
                        item.intro,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            OutlinedButton(onClick = onSearchOnline) {
                Text("搜在线")
            }
            FilledTonalButton(onClick = onSearchMagnet4K) {
                Text("搜 4K 磁力")
            }
        }
    }
}
