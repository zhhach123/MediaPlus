package com.zhhach.mediaplus.feature.movie.ui

import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.zhhach.mediaplus.BuildConfig
import com.zhhach.mediaplus.feature.movie.data.DoubanWatchItem
import com.zhhach.mediaplus.feature.movie.data.DoubanWatchStatus
import com.zhhach.mediaplus.feature.movie.data.DoubanWatchlistCache
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DoubanWatchlistDialog(
    cache: DoubanWatchlistCache,
    isLoading: Boolean,
    progressText: String,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onSync: (rawInput: String, statuses: List<DoubanWatchStatus>) -> Unit,
    onClearCache: () -> Unit,
    onSearchOnline: (DoubanWatchItem) -> Unit,
    onSearchMagnet: (DoubanWatchItem) -> Unit
) {
    val context = LocalContext.current
    var inputText by remember(cache.rawInput, cache.userId) {
        mutableStateOf(cache.rawInput.ifBlank { cache.userId })
    }
    val selectedStatuses = remember(cache.selectedStatuses) {
        mutableStateListOf<DoubanWatchStatus>().apply {
            val initial = cache.selectedStatuses.map { DoubanWatchStatus.fromKey(it) }.distinct()
            if (initial.isNotEmpty()) addAll(initial) else addAll(listOf(DoubanWatchStatus.WISH, DoubanWatchStatus.DO))
        }
    }
    var filterStatus by remember { mutableStateOf<String?>(null) }
    var filterKeyword by remember { mutableStateOf("") }

    val filteredItems = remember(cache.items, filterStatus, filterKeyword) {
        val kw = filterKeyword.trim()
        cache.items.filter { item ->
            val matchStatus = filterStatus == null || item.status == filterStatus
            val matchKw = kw.isBlank() ||
                item.title.contains(kw, ignoreCase = true) ||
                item.year.contains(kw, ignoreCase = true) ||
                item.intro.contains(kw, ignoreCase = true)
            matchStatus && matchKw
        }
    }

    val isTvEdition = BuildConfig.IS_TV_EDITION

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.88f)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "豆瓣片单同步",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        val sub = if (cache.userId.isNotBlank() && cache.syncedAtMs > 0L) {
                            val timeStr = remember(cache.syncedAtMs) {
                                SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                                    .format(Date(cache.syncedAtMs))
                            }
                            "${cache.nickname.ifBlank { cache.userId }} · 共 ${cache.items.size} 部 · 更新于 $timeStr"
                        } else {
                            "公开片单免登录导入，一键检索在线源或 4K 磁力"
                        }
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (cache.items.isNotEmpty() && !isLoading) {
                        IconButton(onClick = onClearCache) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "清空片单")
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭")
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Input row
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    label = { Text("豆瓣 ID / 主页链接 / App 分享短链 (douc.cc)") },
                    placeholder = { Text("如: 12345678 或 https://www.douban.com/people/xxxx/") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                            if (clip.isNotBlank()) {
                                inputText = clip.trim()
                            } else {
                                Toast.makeText(context, "剪贴板为空", Toast.LENGTH_SHORT).show()
                            }
                        }) {
                            Icon(Icons.Rounded.ContentPaste, contentDescription = "粘贴")
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Status selector + Sync button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DoubanWatchStatus.entries.forEach { st ->
                        val checked = st in selectedStatuses
                        FilterChip(
                            selected = checked,
                            onClick = {
                                if (checked) {
                                    if (selectedStatuses.size > 1) selectedStatuses.remove(st)
                                } else {
                                    selectedStatuses.add(st)
                                }
                            },
                            label = { Text(st.label) }
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Button(
                        enabled = !isLoading && inputText.isNotBlank(),
                        onClick = { onSync(inputText.trim(), selectedStatuses.toList()) },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        } else {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (cache.items.isEmpty()) "同步" else "刷新")
                    }
                }

                if (isLoading && progressText.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = progressText,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                if (!errorMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                if (cache.items.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    HorizontalDivider()
                    Spacer(modifier = Modifier.height(8.dp))

                    // Local filter bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = filterStatus == null,
                            onClick = { filterStatus = null },
                            label = { Text("全部(${cache.items.size})") }
                        )
                        DoubanWatchStatus.entries.forEach { st ->
                            val count = cache.items.count { it.status == st.key }
                            if (count > 0) {
                                FilterChip(
                                    selected = filterStatus == st.key,
                                    onClick = { filterStatus = if (filterStatus == st.key) null else st.key },
                                    label = { Text("${st.label}($count)") }
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = filterKeyword,
                        onValueChange = { filterKeyword = it },
                        placeholder = { Text("在片单中筛选片名或年份...") },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Results list
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        cache.items.isEmpty() && !isLoading -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 28.dp, horizontal = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Movie,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                                    modifier = Modifier.size(44.dp)
                                )
                                Text(
                                    text = "还没有同步豆瓣片单",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "在豆瓣 App 打开「我的 → 主页 → 分享 → 复制链接」，粘贴到上方即可自动解析，无需登录豆瓣账号。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        filteredItems.isEmpty() && !isLoading -> {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("没有匹配的影片", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }

                        else -> {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(bottom = 8.dp)
                            ) {
                                items(filteredItems, key = { "${it.subjectId}-${it.status}" }) { item ->
                                    DoubanWatchItemCard(
                                        item = item,
                                        showMagnetAction = !isTvEdition,
                                        onSearchOnline = { onSearchOnline(item) },
                                        onSearchMagnet = { onSearchMagnet(item) }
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

@Composable
private fun DoubanWatchItemCard(
    item: DoubanWatchItem,
    showMagnetAction: Boolean,
    onSearchOnline: () -> Unit,
    onSearchMagnet: () -> Unit
) {
    val statusEnum = DoubanWatchStatus.fromKey(item.status)
    val badgeColor = when (statusEnum) {
        DoubanWatchStatus.WISH -> Color(0xFF2E7D32)
        DoubanWatchStatus.DO -> Color(0xFF1565C0)
        DoubanWatchStatus.COLLECT -> Color(0xFF6A1B9A)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (item.coverUrl.isNotBlank()) {
                AsyncImage(
                    model = item.coverUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(width = 52.dp, height = 74.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
                Spacer(modifier = Modifier.width(10.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = badgeColor.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = statusEnum.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (item.year.isNotBlank()) {
                        Text(
                            text = item.year,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (item.markedDate.isNotBlank()) {
                        Text(
                            text = "· ${item.markedDate}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = onSearchOnline,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Icon(Icons.Rounded.PlayCircle, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("在线搜播", style = MaterialTheme.typography.labelMedium)
                    }
                    if (showMagnetAction) {
                        TextButton(
                            onClick = onSearchMagnet,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("搜 4K 磁力", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}
