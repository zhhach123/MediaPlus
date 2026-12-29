package com.zhhach.mediaplus.feature.music.ui

import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zhhach.mediaplus.feature.music.data.ImportInputPreview
import com.zhhach.mediaplus.feature.music.model.MusicPlatform
import com.zhhach.mediaplus.feature.music.model.MusicPlaylist

@Composable
internal fun PlaylistImportDialog(
    state: PlaylistImportUiState,
    playlists: List<MusicPlaylist>,
    inspectInput: (String) -> ImportInputPreview,
    onInputChange: (String) -> Unit,
    onTargetPlaylistChange: (String?) -> Unit,
    onCustomNameChange: (String) -> Unit,
    onPlatformChange: (MusicPlatform) -> Unit,
    onPreferLosslessChange: (Boolean) -> Unit,
    onStartImport: () -> Unit,
    onCancelImport: () -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val preview = remember(state.inputText) { inspectInput(state.inputText) }
    var showUnmatchedList by remember(state.completed) { mutableStateOf(false) }

    val matchPlatforms = remember {
        listOf(MusicPlatform.MYHKW_WY, MusicPlatform.KUWO, MusicPlatform.MYHKW_KW)
    }

    Dialog(
        onDismissRequest = { if (!state.isImporting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 560.dp)
                .heightIn(max = 720.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "歌单导入",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "支持网易云 / QQ音乐 / 酷我链接或歌曲文字",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        enabled = !state.isImporting
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭")
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Step 1: Guide & Clipboard Paste
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "1. 复制歌单链接或歌曲文字",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                FilledTonalButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        val clipText = cm.primaryClip?.getItemAt(0)
                                            ?.coerceToText(context)?.toString()?.trim().orEmpty()
                                        if (clipText.isBlank()) {
                                            Toast.makeText(context, "剪贴板为空，请先复制歌单链接或歌曲文字", Toast.LENGTH_SHORT).show()
                                        } else {
                                            onInputChange(clipText)
                                        }
                                    },
                                    enabled = !state.isImporting,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentPaste,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("粘贴剪贴板", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            Text(
                                text = "文字格式示例：李健《贝加尔湖畔》、周杰伦 - 青花瓷、1. 晴天 - 周杰伦（每行一首）；或直接粘贴网易云、QQ音乐、酷我歌单分享链接。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Step 2: Paste area
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "2. 粘贴歌单链接或文字信息到下方",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (state.inputText.isNotEmpty() && !state.isImporting) {
                                TextButton(
                                    onClick = { onInputChange("") },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Icon(Icons.Rounded.Clear, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(2.dp))
                                    Text("清空", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }

                        OutlinedTextField(
                            value = state.inputText,
                            onValueChange = onInputChange,
                            enabled = !state.isImporting,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 124.dp, max = 196.dp),
                            minLines = 5,
                            maxLines = 8,
                            shape = RoundedCornerShape(14.dp),
                            placeholder = {
                                Text(
                                    text = "粘贴歌单链接，或歌曲文字：\n李健《贝加尔湖畔》\n周杰伦《青花瓷》\n毛不易《无问》",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                )
                            }
                        )

                        // Live detection feedback
                        if (state.inputText.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (preview.isLink) Icons.Rounded.Link else Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = when {
                                        preview.isLink -> "已识别歌单链接（点击一键导入后自动抓取曲目）"
                                        preview.candidateCount > 0 -> "已识别 ${preview.candidateCount} 首歌曲文字（单次最多导入 200 首）"
                                        else -> "暂未识别出有效歌曲格式，请确保每行一首歌曲或包含完整链接"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (preview.isLink || preview.candidateCount > 0) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    }

                    // Target Playlist Selection
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "导入到",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item(key = "target_new") {
                                FilterChip(
                                    selected = state.targetPlaylistId == null,
                                    onClick = { onTargetPlaylistChange(null) },
                                    enabled = !state.isImporting,
                                    label = { Text("新建歌单") }
                                )
                            }
                            items(playlists, key = { it.id }) { pl ->
                                FilterChip(
                                    selected = state.targetPlaylistId == pl.id,
                                    onClick = { onTargetPlaylistChange(pl.id) },
                                    enabled = !state.isImporting,
                                    label = {
                                        Text(
                                            text = pl.name,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                )
                            }
                        }
                        if (state.targetPlaylistId == null) {
                            OutlinedTextField(
                                value = state.customPlaylistName,
                                onValueChange = onCustomNameChange,
                                enabled = !state.isImporting,
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                label = { Text("新歌单名称（可选）") },
                                placeholder = {
                                    Text(
                                        text = preview.suggestedName.ifBlank { "留空自动使用原歌单名" },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }

                    // Matching Line Selection
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "优先匹配线路（匹配失败自动切换兜底）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            matchPlatforms.forEach { platform ->
                                FilterChip(
                                    selected = state.preferredPlatform == platform,
                                    onClick = { onPlatformChange(platform) },
                                    enabled = !state.isImporting,
                                    label = { Text(platform.label) }
                                )
                            }
                        }
                    }

                    // Download Quality Selection (batch import downloads songs locally before creating the playlist)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "本地下载音质（下载完成后自动组成纯本地歌单）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !state.preferLossless,
                                onClick = { onPreferLosslessChange(false) },
                                enabled = !state.isImporting,
                                label = { Text("高品质 320K") }
                            )
                            FilterChip(
                                selected = state.preferLossless,
                                onClick = { onPreferLosslessChange(true) },
                                enabled = !state.isImporting,
                                label = { Text("优先无损 FLAC") }
                            )
                        }
                    }

                    // Live Progress
                    if (state.isImporting) {
                        val prog = state.progress
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = prog?.stage ?: "正在解析...",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    if (prog != null && prog.total > 0) {
                                        val doneLabel = if (prog.stage.contains("下载")) "已就绪" else "已匹配"
                                        Text(
                                            text = "${prog.processed}/${prog.total} · $doneLabel ${prog.matched} 首",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (prog != null && prog.total > 0) {
                                    LinearProgressIndicator(
                                        progress = { (prog.processed.toFloat() / prog.total.toFloat()).coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                                if (!prog?.currentSongLabel.isNullOrBlank()) {
                                    Text(
                                        text = "当前：${prog.currentSongLabel}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    // Error Message
                    state.errorMessage?.let { err ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }

                    // Completion Summary
                    state.completed?.let { done ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "导入完成 · ${done.sourceLabel}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = buildString {
                                        append("已将 ${done.addedCount} 首本地歌曲加入「${done.playlistName}」")
                                        val detailParts = buildList {
                                            if (done.downloadedCount > 0) add("新下载 ${done.downloadedCount} 首")
                                            if (done.reusedLocalCount > 0) add("复用已下载 ${done.reusedLocalCount} 首")
                                            if (done.unmatchedLabels.isNotEmpty()) add("未导入 ${done.unmatchedLabels.size} 首")
                                        }
                                        if (detailParts.isNotEmpty()) {
                                            append("（${detailParts.joinToString("，")}）")
                                        }
                                    },
                                    style = MaterialTheme.typography.bodySmall
                                )
                                if (done.unmatchedLabels.isNotEmpty()) {
                                    TextButton(
                                        onClick = { showUnmatchedList = !showUnmatchedList },
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                                    ) {
                                        Text(
                                            text = if (showUnmatchedList) "收起未导入列表" else "查看 ${done.unmatchedLabels.size} 首未导入歌曲",
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                    if (showUnmatchedList) {
                                        Text(
                                            text = done.unmatchedLabels.take(25).joinToString("\n") { "• $it" } +
                                                if (done.unmatchedLabels.size > 25) "\n… 等共 ${done.unmatchedLabels.size} 首" else "",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Button(
                                        onClick = { onOpenPlaylist(done.playlistId) },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text("打开本地歌单", maxLines = 1)
                                    }
                                    TextButton(
                                        onClick = { onInputChange("") },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text("继续导入", maxLines = 1)
                                    }
                                }
                            }
                        }
                    }

                    Text(
                        text = "*本功能仅支持用户自有歌单的迁移，每次可粘贴 1 个歌单链接或最多 200 行歌曲文字。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Bottom Action Bar
                if (state.isImporting) {
                    OutlinedButton(
                        onClick = onCancelImport,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp)
                    ) {
                        Text("取消导入")
                    }
                } else {
                    Button(
                        onClick = onStartImport,
                        enabled = state.inputText.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp),
                        shape = RoundedCornerShape(24.dp)
                    ) {
                        Text(
                            text = "下载并导入本地歌单",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}
