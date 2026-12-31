package com.zhhach.mediaplus.desktop.ui.music

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import com.zhhach.mediaplus.core.util.FormatUtil
import com.zhhach.mediaplus.desktop.core.DesktopAppContainer
import com.zhhach.mediaplus.desktop.core.DesktopDownloadStatus
import com.zhhach.mediaplus.desktop.core.DesktopSystemActions
import com.zhhach.mediaplus.desktop.ui.movie.EmptyHint
import com.zhhach.mediaplus.desktop.ui.movie.ErrorHint
import com.zhhach.mediaplus.feature.music.data.PlaylistImportProgress
import com.zhhach.mediaplus.feature.music.model.MusicPlatform
import com.zhhach.mediaplus.feature.music.model.MusicPlaylist
import com.zhhach.mediaplus.feature.music.model.MusicSong
import com.zhhach.mediaplus.feature.music.model.PlaylistTrack
import kotlinx.coroutines.launch
import java.io.File

enum class DesktopMusicSubTab(val label: String) {
    SEARCH("在线无损搜索"),
    PLAYLISTS("我的歌单"),
    LOCAL("本地音乐库"),
    DOWNLOADS("下载管理")
}

@Composable
fun DesktopMusicScreen(
    playlistRepo: DesktopPlaylistRepository,
    onShowMessage: (String) -> Unit
) {
    val musicRepo = DesktopAppContainer.musicRepository
    val importManager = DesktopAppContainer.playlistImportManager
    val audioPlayer = DesktopAppContainer.audioPlayerManager
    val downloadManager = DesktopAppContainer.downloadManager
    val scope = rememberCoroutineScope()

    var activeTab by remember { mutableStateOf(DesktopMusicSubTab.SEARCH) }

    // Search state
    var platform by remember { mutableStateOf(MusicPlatform.KUWO) }
    var searchQuery by remember { mutableStateOf("") }
    var searchSongs by remember { mutableStateOf<List<MusicSong>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }

    // Playlists & local state
    val playlists by playlistRepo.playlists.collectAsState()
    val localTracks by playlistRepo.localLibrary.collectAsState()
    val downloads by downloadManager.musicDownloads.collectAsState()
    var selectedPlaylistId by remember { mutableStateOf<String?>(null) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var showBatchImportDialog by remember { mutableStateOf(false) }
    var trackToAddToPlaylist by remember { mutableStateOf<PlaylistTrack?>(null) }

    fun performSearch() {
        val kw = searchQuery.trim()
        if (kw.isBlank()) return
        scope.launch {
            isSearching = true
            searchError = null
            runCatching {
                val res = musicRepo.search(kw, platform, 1)
                searchSongs = res.list
            }.onFailure { err ->
                searchError = err.message ?: "搜索失败"
            }
            isSearching = false
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DesktopMusicSubTab.entries.forEach { tab ->
                    val count = when (tab) {
                        DesktopMusicSubTab.PLAYLISTS -> playlists.size
                        DesktopMusicSubTab.LOCAL -> localTracks.size
                        DesktopMusicSubTab.DOWNLOADS -> downloads.size
                        else -> 0
                    }
                    FilterChip(
                        selected = activeTab == tab,
                        onClick = { activeTab = tab },
                        label = { Text(if (count > 0) "${tab.label} ($count)" else tab.label) }
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { showBatchImportDialog = true }) {
                    Icon(Icons.Rounded.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("批量导入歌单")
                }
                OutlinedButton(onClick = { showCreatePlaylistDialog = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("新建歌单")
                }
            }
        }

        when (activeTab) {
            DesktopMusicSubTab.SEARCH -> {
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
                        placeholder = { Text("输入歌名 / 歌手 / 歌单或专辑链接...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) }
                    )
                    Button(onClick = ::performSearch) { Text("搜索") }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MusicPlatform.entries.forEach { p ->
                        FilterChip(
                            selected = platform == p,
                            onClick = {
                                platform = p
                                if (searchQuery.isNotBlank()) performSearch()
                            },
                            label = { Text(p.label) }
                        )
                    }
                }

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        isSearching -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        searchError != null -> ErrorHint(searchError!!, ::performSearch)
                        searchSongs.isEmpty() -> EmptyHint("输入歌曲或歌手名开始搜索无损 FLAC / 320K 音乐")
                        else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            itemsIndexed(searchSongs, key = { idx, s -> "${s.platform}_${s.id}_$idx" }) { idx, song ->
                                Surface(shape = RoundedCornerShape(10.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        if (song.picUrl.isNotBlank()) {
                                            AsyncImage(
                                                model = song.picUrl,
                                                contentDescription = song.name,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp))
                                            )
                                        }
                                        Column(Modifier.weight(1f)) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text(song.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                if (song.hasSq) {
                                                    Badge(containerColor = MaterialTheme.colorScheme.primaryContainer) { Text("FLAC") }
                                                } else if (song.hasHq) {
                                                    Badge(containerColor = MaterialTheme.colorScheme.secondaryContainer) { Text("320K") }
                                                }
                                            }
                                            Text(
                                                listOf(song.artist, song.albumName).filter { it.isNotBlank() }.joinToString(" · "),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (platform == MusicPlatform.QUARK) {
                                            FilledTonalButton(onClick = {
                                                scope.launch {
                                                    runCatching {
                                                        val res = musicRepo.getQuarkShare(song)
                                                        if (res.url.isNotBlank()) {
                                                            if (res.passcode.isNotBlank()) DesktopSystemActions.copyToClipboard(res.passcode)
                                                            DesktopSystemActions.openUrl(res.url)
                                                            onShowMessage("已打开夸克网盘分享${if (res.passcode.isNotBlank()) "，提取码 ${res.passcode} 已复制" else ""}")
                                                        } else {
                                                            onShowMessage("该曲目需要验证码或暂无夸克链接")
                                                        }
                                                    }.onFailure { onShowMessage("获取夸克链接失败：${it.message}") }
                                                }
                                            }) { Text("夸克网盘") }
                                        } else {
                                            FilledTonalButton(onClick = {
                                                val queue = searchSongs.map { PlaylistTrack.fromMusicSong(it) }
                                                audioPlayer.playQueue(queue, idx)
                                            }) { Text("播放") }
                                            OutlinedButton(onClick = {
                                                downloadManager.enqueueMusicDownload(song, platform)
                                                onShowMessage("已加入下载队列：${song.name}")
                                            }) { Text("下载") }
                                            IconButton(onClick = { trackToAddToPlaylist = PlaylistTrack.fromMusicSong(song) }) {
                                                Icon(Icons.Rounded.PlaylistAdd, contentDescription = "加入歌单")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            DesktopMusicSubTab.PLAYLISTS -> {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    // Left playlist list
                    Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp, modifier = Modifier.width(260.dp).fillMaxHeight()) {
                        if (playlists.isEmpty()) {
                            EmptyHint("暂无歌单\n点击右上角新建或批量导入")
                        } else {
                            val activeId = selectedPlaylistId ?: playlists.first().id
                            LazyColumn(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                items(playlists, key = { it.id }) { pl ->
                                    val selected = pl.id == activeId
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                        modifier = Modifier.fillMaxWidth().clickable { selectedPlaylistId = pl.id }
                                    ) {
                                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text(pl.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text("${pl.tracks.size} 首歌曲", style = MaterialTheme.typography.labelSmall)
                                            }
                                            IconButton(onClick = {
                                                playlistRepo.deletePlaylist(pl.id)
                                                if (selectedPlaylistId == pl.id) selectedPlaylistId = null
                                            }) { Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp)) }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Right tracks of selected playlist
                    val currentPl = playlists.firstOrNull { it.id == selectedPlaylistId } ?: playlists.firstOrNull()
                    Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp, modifier = Modifier.weight(1f).fillMaxHeight()) {
                        if (currentPl == null) {
                            EmptyHint("请选择或创建一个歌单")
                        } else {
                            Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${currentPl.name} (${currentPl.tracks.size}首)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            enabled = currentPl.tracks.isNotEmpty(),
                                            onClick = { audioPlayer.playQueue(currentPl.tracks, 0) }
                                        ) { Text("播放全部") }
                                        FilledTonalButton(
                                            enabled = currentPl.tracks.any { !it.isLocal },
                                            onClick = {
                                                val onlineOnes = currentPl.tracks.filter { !it.isLocal }
                                                onlineOnes.forEach { tr ->
                                                    val p = MusicPlatform.entries.firstOrNull { it.id == tr.platform } ?: MusicPlatform.KUWO
                                                    downloadManager.enqueueMusicDownload(tr.toMusicSong(), p)
                                                }
                                                onShowMessage("已开始一键下载 ${onlineOnes.size} 首歌曲至电脑本地")
                                            }
                                        ) { Text("一键下载全部") }
                                    }
                                }
                                HorizontalDivider()
                                if (currentPl.tracks.isEmpty()) {
                                    EmptyHint("歌单为空")
                                } else {
                                    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        itemsIndexed(currentPl.tracks, key = { idx, t -> "${t.id}_$idx" }) { idx, track ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                                    .clickable { audioPlayer.playQueue(currentPl.tracks, idx) }
                                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text("${idx + 1}.", modifier = Modifier.width(32.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                Column(Modifier.weight(1f)) {
                                                    Text(track.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text(track.artist, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                if (!track.isLocal) {
                                                    IconButton(onClick = {
                                                        val p = MusicPlatform.entries.firstOrNull { it.id == track.platform } ?: MusicPlatform.KUWO
                                                        downloadManager.enqueueMusicDownload(track.toMusicSong(), p)
                                                        onShowMessage("已加入下载：${track.name}")
                                                    }) { Icon(Icons.Rounded.Download, contentDescription = "下载", modifier = Modifier.size(18.dp)) }
                                                }
                                                IconButton(onClick = { playlistRepo.removeTrackFromPlaylist(currentPl.id, track.id) }) {
                                                    Icon(Icons.Rounded.Close, contentDescription = "移除", modifier = Modifier.size(18.dp))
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

            DesktopMusicSubTab.LOCAL -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = {
                        val dir = DesktopSystemActions.pickDirectory("选择本地音乐文件夹")
                        if (dir != null) {
                            scope.launch {
                                val scanned = playlistRepo.scanFolderToLocalLibrary(dir)
                                onShowMessage("已扫描导入 ${scanned.size} 首本地音乐")
                            }
                        }
                    }) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("扫描本地文件夹")
                    }
                    OutlinedButton(onClick = {
                        val files = DesktopSystemActions.pickAudioFiles()
                        if (files.isNotEmpty()) {
                            val imported = playlistRepo.importFilesToLocalLibrary(files)
                            onShowMessage("已导入 ${imported.size} 个音频文件")
                        }
                    }) { Text("选择音频文件") }
                    if (localTracks.isNotEmpty()) {
                        FilledTonalButton(onClick = { audioPlayer.playQueue(localTracks, 0) }) { Text("播放全部本地") }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (localTracks.isEmpty()) {
                        EmptyHint("暂未导入本地音乐，点击上方「扫描本地文件夹」导入电脑上的 FLAC/MP3/WAV/M4A 歌曲")
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            itemsIndexed(localTracks, key = { idx, t -> "${t.uri}_$idx" }) { idx, track ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    tonalElevation = 1.dp,
                                    modifier = Modifier.fillMaxWidth().clickable { audioPlayer.playQueue(localTracks, idx) }
                                ) {
                                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(track.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("${track.artist} · ${track.qualityBadge} · ${track.uri}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        IconButton(onClick = { trackToAddToPlaylist = track }) {
                                            Icon(Icons.Rounded.PlaylistAdd, contentDescription = "加入歌单")
                                        }
                                        IconButton(onClick = { playlistRepo.removeFromLocalLibrary(track.id) }) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "移除")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            DesktopMusicSubTab.DOWNLOADS -> {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("下载目录：${downloadManager.getMusicDownloadDir().absolutePath}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val completedTracks = downloads.filter { it.statusEnum == DesktopDownloadStatus.COMPLETED && File(it.filePath).isFile }
                        if (completedTracks.isNotEmpty()) {
                            FilledTonalButton(onClick = { audioPlayer.playQueue(completedTracks.map { it.toPlaylistTrack() }, 0) }) {
                                Text("播放全部已下载")
                            }
                        }
                        OutlinedButton(onClick = { DesktopSystemActions.openFileOrFolder(downloadManager.getMusicDownloadDir()) }) {
                            Text("打开下载目录")
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (downloads.isEmpty()) {
                        EmptyHint("暂无音乐下载任务")
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(downloads, key = { it.id }) { item ->
                                Surface(shape = RoundedCornerShape(10.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text("${item.songName} - ${item.artist}", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(
                                                    "${item.qualityBadge} · ${item.statusEnum.label}" +
                                                        (if (item.fileSizeBytes > 0) " · ${FormatUtil.formatFileSize(item.fileSizeBytes)}" else "") +
                                                        (if (item.errorMessage.isNotBlank()) " · ${item.errorMessage}" else ""),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = if (item.statusEnum == DesktopDownloadStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            if (item.statusEnum == DesktopDownloadStatus.COMPLETED && File(item.filePath).isFile) {
                                                FilledTonalButton(onClick = { audioPlayer.playSingle(item.toPlaylistTrack()) }) { Text("播放") }
                                            }
                                            IconButton(onClick = { downloadManager.removeMusicDownload(item.id, deleteFile = false) }) {
                                                Icon(Icons.Rounded.DeleteOutline, contentDescription = null)
                                            }
                                        }
                                        if (item.statusEnum == DesktopDownloadStatus.DOWNLOADING) {
                                            LinearProgressIndicator(progress = { item.progress }, modifier = Modifier.fillMaxWidth())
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

    if (showCreatePlaylistDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreatePlaylistDialog = false },
            title = { Text("新建歌单") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("歌单名称") }
                )
            },
            confirmButton = {
                Button(onClick = {
                    val pl = playlistRepo.createPlaylist(name)
                    selectedPlaylistId = pl.id
                    activeTab = DesktopMusicSubTab.PLAYLISTS
                    showCreatePlaylistDialog = false
                }) { Text("创建") }
            },
            dismissButton = { TextButton(onClick = { showCreatePlaylistDialog = false }) { Text("取消") } }
        )
    }

    trackToAddToPlaylist?.let { track ->
        AlertDialog(
            onDismissRequest = { trackToAddToPlaylist = null },
            title = { Text("添加到歌单：${track.name}") },
            text = {
                if (playlists.isEmpty()) {
                    Text("还没有歌单，请先创建一个新歌单。")
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(playlists, key = { it.id }) { pl ->
                            OutlinedButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    val added = playlistRepo.addTracksToPlaylist(pl.id, listOf(track))
                                    onShowMessage(if (added > 0) "已加入「${pl.name}」" else "歌曲已在「${pl.name}」中")
                                    trackToAddToPlaylist = null
                                }
                            ) { Text("${pl.name} (${pl.tracks.size}首)") }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { trackToAddToPlaylist = null }) { Text("关闭") } }
        )
    }

    if (showBatchImportDialog) {
        DesktopPlaylistBatchImportDialog(
            onDismiss = { showBatchImportDialog = false },
            onImported = { name, tracks, autoDownload ->
                val pl = playlistRepo.createPlaylist(name, tracks)
                selectedPlaylistId = pl.id
                activeTab = DesktopMusicSubTab.PLAYLISTS
                showBatchImportDialog = false
                if (autoDownload) {
                    tracks.filter { !it.isLocal }.forEach { tr ->
                        val p = MusicPlatform.entries.firstOrNull { it.id == tr.platform } ?: MusicPlatform.KUWO
                        downloadManager.enqueueMusicDownload(tr.toMusicSong(), p)
                    }
                    onShowMessage("已导入「${pl.name}」(${tracks.size}首)，并开始一键下载全部歌曲！")
                } else {
                    onShowMessage("已导入歌单「${pl.name}」(${tracks.size}首)")
                }
            },
            onShowMessage = onShowMessage
        )
    }
}

@Composable
private fun DesktopPlaylistBatchImportDialog(
    onDismiss: () -> Unit,
    onImported: (name: String, tracks: List<PlaylistTrack>, autoDownload: Boolean) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val importManager = DesktopAppContainer.playlistImportManager
    val scope = rememberCoroutineScope()

    var rawInput by remember { mutableStateOf("") }
    var playlistName by remember { mutableStateOf("") }
    var autoDownload by remember { mutableStateOf(true) }
    var preferredPlatform by remember { mutableStateOf(MusicPlatform.KUWO) }
    var isImporting by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<PlaylistImportProgress?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }

    val preview = remember(rawInput) { importManager.inspectInput(rawInput) }

    AlertDialog(
        onDismissRequest = { if (!isImporting) onDismiss() },
        modifier = Modifier.widthIn(min = 580.dp, max = 720.dp),
        title = { Text("批量导入歌单（链接 / 歌单文字）", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = playlistName,
                    onValueChange = { playlistName = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("歌单名称（留空自动识别）") }
                )
                OutlinedTextField(
                    value = rawInput,
                    onValueChange = { rawInput = it },
                    modifier = Modifier.fillMaxWidth().height(180.dp),
                    label = { Text("粘贴网易云/QQ/酷狗/酷我歌单链接，或每行一首歌曲文字") },
                    placeholder = { Text("例如：\n1. 周杰伦 - 晴天\n2. 李健《贝加尔湖畔》\n或直接粘贴歌单分享链接") }
                )
                if (rawInput.isNotBlank()) {
                    Text(
                        if (preview.isLink) "已识别为歌单分享链接：${preview.detectedUrl}"
                        else "已识别 ${preview.candidateCount} 首待匹配歌曲",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Checkbox(checked = autoDownload, onCheckedChange = { autoDownload = it })
                    Text("导入完成后自动一键下载至电脑本地（含歌词）")
                }
                progress?.let { p ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(
                            progress = { if (p.total > 0) p.processed.toFloat() / p.total else 0f },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("${p.stage} (${p.processed}/${p.total}，已匹配 ${p.matched}) ${p.currentSongLabel}", style = MaterialTheme.typography.labelSmall)
                    }
                }
                errorText?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            Button(
                enabled = !isImporting && rawInput.isNotBlank(),
                onClick = {
                    scope.launch {
                        isImporting = true
                        errorText = null
                        runCatching {
                            val parsed = importManager.resolveInput(rawInput)
                            val result = importManager.matchAndBuildTracks(parsed, preferredPlatform) { prog ->
                                progress = prog
                            }
                            if (result.matchedTracks.isEmpty()) {
                                errorText = "未匹配到可播放曲目，请检查输入格式"
                            } else {
                                onImported(
                                    playlistName.ifBlank { result.suggestedName },
                                    result.matchedTracks,
                                    autoDownload
                                )
                            }
                        }.onFailure { err ->
                            errorText = err.message ?: "导入失败"
                            onShowMessage("导入失败：${err.message}")
                        }
                        isImporting = false
                    }
                }
            ) {
                Text(if (isImporting) "正在匹配..." else "开始导入")
            }
        },
        dismissButton = {
            TextButton(enabled = !isImporting, onClick = onDismiss) { Text("取消") }
        }
    )
}
