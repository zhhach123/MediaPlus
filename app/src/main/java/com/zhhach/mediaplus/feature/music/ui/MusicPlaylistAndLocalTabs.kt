package com.zhhach.mediaplus.feature.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.zhhach.mediaplus.core.player.AudioPlayMode
import com.zhhach.mediaplus.core.util.FormatUtil
import com.zhhach.mediaplus.feature.music.data.LocalAudioCoverRequest
import com.zhhach.mediaplus.feature.music.model.MusicPlaylist
import com.zhhach.mediaplus.feature.music.model.PlaylistTrack
import com.zhhach.mediaplus.ui.theme.tvFocusableCard

@Composable
internal fun MusicPlaylistsTab(
    playlists: List<MusicPlaylist>,
    selectedPlaylistId: String?,
    playMode: AudioPlayMode,
    playingTrackId: String?,
    onCyclePlayMode: () -> Unit,
    onOpenPlaylist: (String?) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onRenamePlaylist: (String, String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onPlayPlaylist: (MusicPlaylist, Int) -> Unit,
    onRemoveTrack: (String, String) -> Unit,
    onImportLocalToPlaylist: (String) -> Unit,
    onOpenPlaylistImport: (String?) -> Unit,
    isBatchDownloading: Boolean,
    onDownloadPlaylist: (playlistId: String, preferLossless: Boolean) -> Unit,
    onDownloadTrack: (PlaylistTrack) -> Unit,
    onGoToLocalTab: () -> Unit
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<MusicPlaylist?>(null) }
    var deleteTarget by remember { mutableStateOf<MusicPlaylist?>(null) }

    val activePlaylist = remember(playlists, selectedPlaylistId) {
        selectedPlaylistId?.let { id -> playlists.firstOrNull { it.id == id } }
    }

    if (activePlaylist != null) {
        PlaylistDetailView(
            playlist = activePlaylist,
            playMode = playMode,
            playingTrackId = playingTrackId,
            isBatchDownloading = isBatchDownloading,
            onBack = { onOpenPlaylist(null) },
            onCyclePlayMode = onCyclePlayMode,
            onPlayAll = { onPlayPlaylist(activePlaylist, 0) },
            onPlayIndex = { idx -> onPlayPlaylist(activePlaylist, idx) },
            onRemoveTrack = { trackId -> onRemoveTrack(activePlaylist.id, trackId) },
            onDownloadAll = { preferLossless -> onDownloadPlaylist(activePlaylist.id, preferLossless) },
            onDownloadTrack = onDownloadTrack,
            onImportLocal = { onImportLocalToPlaylist(activePlaylist.id) },
            onImportTextOrLink = { onOpenPlaylistImport(activePlaylist.id) },
            onGoToLocalTab = onGoToLocalTab,
            onRename = { renameTarget = activePlaylist }
        )
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = { showCreateDialog = true },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("新建歌单", maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = { onOpenPlaylistImport(null) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("导入歌单", maxLines = 1, softWrap = false)
                }
                AssistChip(
                    onClick = onCyclePlayMode,
                    leadingIcon = {
                        Icon(
                            imageVector = playMode.icon(),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text(playMode.label, maxLines = 1) }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (playlists.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "还没有播放列表，点击上方新建一个吧",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    items(playlists, key = { it.id }) { playlist ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            tonalElevation = 2.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusableCard(shape = RoundedCornerShape(14.dp), focusedScale = 1.015f)
                                .clickable { onOpenPlaylist(playlist.id) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val coverTrack = playlist.tracks.firstOrNull {
                                    it.picUrl.isNotBlank() || (it.isLocal && it.uri.isNotBlank())
                                }
                                val coverModel: Any? = when {
                                    coverTrack == null -> null
                                    coverTrack.isLocal && coverTrack.uri.isNotBlank() ->
                                        LocalAudioCoverRequest(audioUri = coverTrack.uri, fallbackUrl = coverTrack.picUrl)
                                    coverTrack.picUrl.isNotBlank() -> coverTrack.picUrl
                                    else -> null
                                }
                                Box(
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    if (coverModel != null) {
                                        AsyncImage(
                                            model = coverModel,
                                            contentDescription = playlist.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = playlist.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "${playlist.tracks.size} 首歌曲",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (playlist.tracks.isNotEmpty()) {
                                    IconButton(onClick = { onPlayPlaylist(playlist, 0) }) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = "播放列表",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                IconButton(onClick = { renameTarget = playlist }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = "重命名",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(onClick = { deleteTarget = playlist }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = "删除播放列表",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        PlaylistNameDialog(
            title = "新建播放列表",
            initialName = "",
            confirmLabel = "创建",
            onConfirm = { name ->
                showCreateDialog = false
                onCreatePlaylist(name)
            },
            onDismiss = { showCreateDialog = false }
        )
    }

    renameTarget?.let { target ->
        PlaylistNameDialog(
            title = "重命名播放列表",
            initialName = target.name,
            confirmLabel = "保存",
            onConfirm = { name ->
                renameTarget = null
                onRenamePlaylist(target.id, name)
            },
            onDismiss = { renameTarget = null }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除播放列表") },
            text = { Text("确定删除播放列表「${target.name}」吗？（不会删除手机里的本地音频文件）") },
            confirmButton = {
                Button(onClick = {
                    val id = target.id
                    deleteTarget = null
                    onDeletePlaylist(id)
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun PlaylistDetailView(
    playlist: MusicPlaylist,
    playMode: AudioPlayMode,
    playingTrackId: String?,
    isBatchDownloading: Boolean,
    onBack: () -> Unit,
    onCyclePlayMode: () -> Unit,
    onPlayAll: () -> Unit,
    onPlayIndex: (Int) -> Unit,
    onRemoveTrack: (String) -> Unit,
    onDownloadAll: (preferLossless: Boolean) -> Unit,
    onDownloadTrack: (PlaylistTrack) -> Unit,
    onImportLocal: () -> Unit,
    onImportTextOrLink: () -> Unit,
    onGoToLocalTab: () -> Unit,
    onRename: () -> Unit
) {
    val onlineTrackCount = remember(playlist.tracks) {
        playlist.tracks.count { !it.isLocal && it.platform != "local" && it.platform != "quark" }
    }
    var showBatchDownloadDialog by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回列表")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playlist.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${playlist.tracks.size} 首歌曲",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onRename) {
                Icon(Icons.Rounded.Edit, contentDescription = "重命名")
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = onPlayAll,
                enabled = playlist.tracks.isNotEmpty(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(modifier = Modifier.width(3.dp))
                Text("播放全部", maxLines = 1, softWrap = false)
            }
            if (onlineTrackCount > 0) {
                FilledTonalButton(
                    onClick = { showBatchDownloadDialog = true },
                    enabled = !isBatchDownloading,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = if (isBatchDownloading) "下载中..." else "一键下载($onlineTrackCount)",
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
            OutlinedButton(
                onClick = onImportTextOrLink,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(3.dp))
                Text("链接/文字导入", maxLines = 1, softWrap = false)
            }
            OutlinedButton(
                onClick = onImportLocal,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(3.dp))
                Text("本地音频", maxLines = 1, softWrap = false)
            }
            AssistChip(
                onClick = onCyclePlayMode,
                leadingIcon = {
                    Icon(
                        imageVector = playMode.icon(),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = { Text(playMode.label, maxLines = 1) }
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (playlist.tracks.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        text = "播放列表还是空的",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "支持粘贴歌单链接/歌曲文字一键导入，或导入手机本地音频",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(onClick = onImportTextOrLink) {
                            Text("链接/文字导入")
                        }
                        OutlinedButton(onClick = onImportLocal) {
                            Text("导入本地音频")
                        }
                        OutlinedButton(onClick = onGoToLocalTab) {
                            Text("本地音乐挑歌")
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                itemsIndexed(playlist.tracks, key = { idx, t -> "${idx}_${t.id}" }) { index, track ->
                    val isPlaying = playingTrackId == track.id
                    PlaylistTrackRow(
                        track = track,
                        isPlaying = isPlaying,
                        onPlay = { onPlayIndex(index) },
                        trailingAction = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (!track.isLocal && track.platform != "local" && track.platform != "quark") {
                                    IconButton(onClick = { onDownloadTrack(track) }) {
                                        Icon(
                                            imageVector = Icons.Rounded.Download,
                                            contentDescription = "下载歌曲",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                IconButton(onClick = { onRemoveTrack(track.id) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = "从列表移除",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    )
                }
            }
        }
    }

    if (showBatchDownloadDialog) {
        AlertDialog(
            onDismissRequest = { showBatchDownloadDialog = false },
            title = { Text("一键下载歌单") },
            text = {
                Text(
                    "将为「${playlist.name}」中的 $onlineTrackCount 首在线歌曲批量解析并下载到本地（已下载歌曲将自动跳过）。请选择优先音质："
                )
            },
            confirmButton = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = {
                            showBatchDownloadDialog = false
                            onDownloadAll(false)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("高品质 MP3 (320K，推荐)")
                    }
                    FilledTonalButton(
                        onClick = {
                            showBatchDownloadDialog = false
                            onDownloadAll(true)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("优先无损 FLAC（无则自动降级 320K）")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDownloadDialog = false }) { Text("取消") }
            }
        )
    }
}

@Composable
internal fun MusicLocalTab(
    localTracks: List<PlaylistTrack>,
    filterQuery: String,
    isScanning: Boolean,
    hasAudioPermission: Boolean,
    playMode: AudioPlayMode,
    playingTrackId: String?,
    onFilterChange: (String) -> Unit,
    onRequestPermission: () -> Unit,
    onRescan: () -> Unit,
    onImportFiles: () -> Unit,
    onCyclePlayMode: () -> Unit,
    onPlayTracks: (List<PlaylistTrack>, Int) -> Unit,
    onAddToPlaylist: (List<PlaylistTrack>) -> Unit
) {
    val filteredTracks = remember(localTracks, filterQuery) {
        val q = filterQuery.trim().lowercase()
        if (q.isEmpty()) {
            localTracks
        } else {
            localTracks.filter {
                it.name.lowercase().contains(q) ||
                    it.artist.lowercase().contains(q) ||
                    it.albumName.lowercase().contains(q)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (!hasAudioPermission) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "需要音频读取权限以自动扫描手机本地歌曲",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = "授权后可一键扫描本机 MP3 / FLAC / WAV 等歌曲，也可直接点击「手动导入」选取文件。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onRequestPermission) {
                            Text("授权并扫描")
                        }
                        OutlinedButton(onClick = onImportFiles) {
                            Text("手动导入文件")
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }

        // Controls row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Button(
                onClick = { onPlayTracks(filteredTracks, 0) },
                enabled = filteredTracks.isNotEmpty(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(2.dp))
                Text("播放全部 (${filteredTracks.size})")
            }
            OutlinedButton(
                onClick = onImportFiles,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("导入")
            }
            Spacer(modifier = Modifier.weight(1f))
            IconButton(onClick = onCyclePlayMode) {
                Icon(
                    imageVector = playMode.icon(),
                    contentDescription = playMode.label,
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            if (filteredTracks.isNotEmpty()) {
                IconButton(onClick = { onAddToPlaylist(filteredTracks) }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        contentDescription = "全部加入播放列表"
                    )
                }
            }
            IconButton(onClick = onRescan) {
                Icon(Icons.Rounded.Refresh, contentDescription = "重新扫描本地歌曲")
            }
        }

        if (localTracks.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = filterQuery,
                onValueChange = onFilterChange,
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                placeholder = { Text("筛选本地歌曲名 / 歌手") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (filterQuery.isNotEmpty()) {
                        IconButton(onClick = { onFilterChange("") }) {
                            Icon(Icons.Rounded.Clear, contentDescription = "清空")
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        when {
            isScanning -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("正在扫描手机本地音频...", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            filteredTracks.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LibraryMusic,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = if (localTracks.isEmpty()) "暂未发现本地歌曲" else "未找到匹配的本地歌曲",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (localTracks.isEmpty()) {
                            OutlinedButton(onClick = onImportFiles) {
                                Text("从文件管理器选择音频")
                            }
                        }
                    }
                }
            }

            else -> {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    itemsIndexed(filteredTracks, key = { idx, t -> "${idx}_${t.id}" }) { index, track ->
                        val isPlaying = playingTrackId == track.id
                        PlaylistTrackRow(
                            track = track,
                            isPlaying = isPlaying,
                            onPlay = { onPlayTracks(filteredTracks, index) },
                            trailingAction = {
                                IconButton(onClick = { onAddToPlaylist(listOf(track)) }) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                        contentDescription = "添加到播放列表"
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistTrackRow(
    track: PlaylistTrack,
    isPlaying: Boolean,
    onPlay: () -> Unit,
    trailingAction: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = if (isPlaying) 4.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusableCard(shape = RoundedCornerShape(14.dp), focusedScale = 1.015f)
            .clickable(onClick = onPlay)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val coverModel: Any? = when {
                track.isLocal && track.uri.isNotBlank() ->
                    LocalAudioCoverRequest(audioUri = track.uri, fallbackUrl = track.picUrl)
                track.picUrl.isNotBlank() -> track.picUrl
                else -> null
            }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
                if (coverModel != null) {
                    AsyncImage(
                        model = coverModel,
                        contentDescription = track.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = track.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (track.qualityBadge.isNotBlank()) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text(
                                text = track.qualityBadge,
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                val subtitle = buildList {
                    add(track.artist.ifBlank { if (track.isLocal) "本地音乐" else "在线曲目" })
                    if (track.albumName.isNotBlank()) add(track.albumName)
                    if (track.durationMs > 0L) add(FormatUtil.formatDuration(track.durationMs))
                }.joinToString(" · ")
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(onClick = onPlay) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                    contentDescription = "播放",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            trailingAction()
        }
    }
}

@Composable
internal fun AddToPlaylistDialog(
    playlists: List<MusicPlaylist>,
    trackCount: Int,
    onSelectPlaylist: (String) -> Unit,
    onCreateAndAdd: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var showNewInput by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加到播放列表 ($trackCount 首)") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (showNewInput) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("新播放列表名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        playlists.forEach { pl ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                tonalElevation = 2.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectPlaylist(pl.id) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = pl.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${pl.tracks.size} 首歌曲",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = { showNewInput = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("新建播放列表并添加")
                    }
                }
            }
        },
        confirmButton = {
            if (showNewInput) {
                Button(
                    onClick = { onCreateAndAdd(newName.trim().ifBlank { "新建播放列表" }) }
                ) {
                    Text("创建并添加")
                }
            } else {
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        },
        dismissButton = if (showNewInput) {
            {
                TextButton(onClick = { showNewInput = false }) { Text("返回") }
            }
        } else {
            null
        }
    )
}

@Composable
private fun PlaylistNameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("播放列表名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(text.trim().ifBlank { "新建播放列表" }) }
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
