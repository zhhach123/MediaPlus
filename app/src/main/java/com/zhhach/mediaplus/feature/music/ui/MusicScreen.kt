package com.zhhach.mediaplus.feature.music.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import coil3.compose.AsyncImage
import com.zhhach.mediaplus.core.download.DownloadedMusicItem
import com.zhhach.mediaplus.core.download.MusicDownloadStatus
import com.zhhach.mediaplus.core.util.FormatUtil
import com.zhhach.mediaplus.feature.music.data.LocalAudioCoverRequest
import com.zhhach.mediaplus.feature.music.model.MusicPlatform
import com.zhhach.mediaplus.feature.music.model.MusicSong
import com.zhhach.mediaplus.feature.music.model.PlaylistTrack
import com.zhhach.mediaplus.feature.music.model.fromDownloadedItem
import com.zhhach.mediaplus.ui.theme.tvFocusRing
import com.zhhach.mediaplus.ui.theme.tvFocusableCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicScreen(
    viewModel: MusicViewModel,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsState()
    val playbackState by viewModel.playbackState.collectAsState()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    val audioPermission = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        )
    }

    val audioPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPermission = granted
        if (granted) {
            viewModel.scanLocalMusic(showLoading = true)
        } else {
            Toast.makeText(context, "未授予音频读取权限，您仍可使用「手动导入」选择本地歌曲", Toast.LENGTH_LONG).show()
        }
    }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    // Request POST_NOTIFICATIONS on Android 13+ when entering Music tab so system notification
    // media controls & foreground playback keep-alive bar display cleanly.
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val notifGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!notifGranted) {
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    var pendingImportTargetPlaylistId by remember { mutableStateOf<String?>(null) }
    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        val targetPlaylistId = pendingImportTargetPlaylistId
        pendingImportTargetPlaylistId = null
        if (uris.isNotEmpty()) {
            viewModel.importLocalFiles(uris, targetPlaylistId = targetPlaylistId)
        }
    }

    LaunchedEffect(state.toastMessage) {
        state.toastMessage?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.consumeToast()
        }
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
                text = "无损音乐",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Row {
                if (state.activeTab == MusicSubTab.DOWNLOADS) {
                    IconButton(onClick = { viewModel.refreshDownloads(showLoading = true) }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新已下载")
                    }
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Rounded.Settings, contentDescription = "设置")
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        val tabIndex = MusicSubTab.entries.indexOf(state.activeTab)
        SecondaryTabRow(selectedTabIndex = tabIndex) {
            MusicSubTab.entries.forEach { tab ->
                val title = when (tab) {
                    MusicSubTab.DOWNLOADS -> if (state.downloadedItems.isNotEmpty()) {
                        "${tab.label}(${state.downloadedItems.size})"
                    } else tab.label

                    MusicSubTab.LOCAL -> if (state.localTracks.isNotEmpty()) {
                        "${tab.label}(${state.localTracks.size})"
                    } else tab.label

                    else -> tab.label
                }
                Tab(
                    selected = state.activeTab == tab,
                    onClick = { viewModel.selectTab(tab) },
                    text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.tvFocusRing(
                        shape = RoundedCornerShape(10.dp),
                        includeChildFocus = true
                    )
                )
            }
        }

        state.resolvingMessage?.let { msg ->
            Spacer(modifier = Modifier.height(6.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(
                text = msg,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        state.batchDownload?.let { batch ->
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "批量下载「${batch.playlistName}」 (${batch.processed}/${batch.total})",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            TextButton(
                                onClick = { viewModel.selectTab(MusicSubTab.DOWNLOADS) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text("查看已下载", style = MaterialTheme.typography.labelSmall)
                            }
                            TextButton(
                                onClick = viewModel::cancelBatchDownload,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text(
                                    "停止",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                    LinearProgressIndicator(
                        progress = {
                            if (batch.total > 0) (batch.processed.toFloat() / batch.total.toFloat()).coerceIn(0f, 1f) else 0f
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "当前：${batch.currentSongName} · 已加入 ${batch.enqueued} · 跳过 ${batch.skipped}" +
                            if (batch.failed > 0) " · 失败 ${batch.failed}" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when (state.activeTab) {
                MusicSubTab.PLAYLISTS -> {
                    MusicPlaylistsTab(
                        playlists = state.playlists,
                        selectedPlaylistId = state.selectedPlaylistId,
                        playMode = playbackState.playMode,
                        playingTrackId = if (playbackState.isPlaying) playbackState.currentTrack?.id else null,
                        onCyclePlayMode = viewModel::cyclePlayMode,
                        onOpenPlaylist = viewModel::openPlaylist,
                        onCreatePlaylist = viewModel::createPlaylist,
                        onRenamePlaylist = viewModel::renamePlaylist,
                        onDeletePlaylist = viewModel::deletePlaylist,
                        onPlayPlaylist = viewModel::playPlaylist,
                        onRemoveTrack = viewModel::removeTrackFromPlaylist,
                        onImportLocalToPlaylist = { playlistId ->
                            pendingImportTargetPlaylistId = playlistId
                            audioPickerLauncher.launch(arrayOf("audio/*"))
                        },
                        onOpenPlaylistImport = viewModel::openPlaylistImport,
                        isBatchDownloading = state.batchDownload != null,
                        onDownloadPlaylist = viewModel::downloadPlaylist,
                        onDownloadTrack = { track -> viewModel.downloadSinglePlaylistTrack(track) },
                        onGoToLocalTab = { viewModel.selectTab(MusicSubTab.LOCAL) }
                    )
                }

                MusicSubTab.LOCAL -> {
                    MusicLocalTab(
                        localTracks = state.localTracks,
                        filterQuery = state.localFilterQuery,
                        isScanning = state.isLocalScanning,
                        hasAudioPermission = hasAudioPermission,
                        playMode = playbackState.playMode,
                        playingTrackId = if (playbackState.isPlaying) playbackState.currentTrack?.id else null,
                        onFilterChange = viewModel::onLocalFilterChange,
                        onRequestPermission = { audioPermLauncher.launch(audioPermission) },
                        onRescan = {
                            if (hasAudioPermission) {
                                viewModel.scanLocalMusic(showLoading = true)
                            } else {
                                audioPermLauncher.launch(audioPermission)
                            }
                        },
                        onImportFiles = {
                            pendingImportTargetPlaylistId = null
                            audioPickerLauncher.launch(arrayOf("audio/*"))
                        },
                        onCyclePlayMode = viewModel::cyclePlayMode,
                        onPlayTracks = { tracks, idx ->
                            viewModel.playLocalTracks(tracks, idx, title = "本地音乐")
                        },
                        onAddToPlaylist = viewModel::requestAddToPlaylist
                    )
                }

                MusicSubTab.SEARCH -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        OutlinedTextField(
                            value = state.query,
                            onValueChange = viewModel::onQueryChange,
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            placeholder = {
                                Text(
                                    text = if (state.selectedPlatform == MusicPlatform.KUWO) {
                                        "输入歌名、歌手，或粘贴酷我专辑/歌单链接"
                                    } else {
                                        "输入歌曲名称或歌手进行搜索"
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            trailingIcon = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (state.query.isNotEmpty()) {
                                        IconButton(onClick = { viewModel.onQueryChange("") }) {
                                            Icon(Icons.Rounded.Clear, contentDescription = "清空")
                                        }
                                    }
                                    TextButton(onClick = {
                                        focusManager.clearFocus()
                                        viewModel.search()
                                    }) {
                                        Text("搜索")
                                    }
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                focusManager.clearFocus()
                                viewModel.search()
                            })
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(MusicPlatform.entries) { platform ->
                                FilterChip(
                                    selected = state.selectedPlatform == platform,
                                    onClick = { viewModel.selectPlatform(platform) },
                                    label = { Text(platform.label) }
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            when {
                                state.isLoading -> {
                                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            CircularProgressIndicator()
                                            Spacer(modifier = Modifier.height(10.dp))
                                            Text("正在搜索曲库...", style = MaterialTheme.typography.bodyMedium)
                                        }
                                    }
                                }

                                state.errorMessage != null -> {
                                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(
                                                text = state.errorMessage ?: "",
                                                color = MaterialTheme.colorScheme.error,
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                            Spacer(modifier = Modifier.height(12.dp))
                                            Button(onClick = { viewModel.search() }) {
                                                Text("重试")
                                            }
                                        }
                                    }
                                }

                                state.songs.isEmpty() -> {
                                    MusicEmptySuggestions(onPickKeyword = { viewModel.search(it) })
                                }

                                else -> {
                                    LazyColumn(
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        contentPadding = PaddingValues(bottom = 16.dp)
                                    ) {
                                        state.collectionInfo?.let { info ->
                                            item("collection_header") {
                                                Card(
                                                    shape = RoundedCornerShape(16.dp),
                                                    colors = CardDefaults.cardColors(
                                                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                                                    )
                                                ) {
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(12.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        AsyncImage(
                                                            model = info.picUrl,
                                                            contentDescription = info.name,
                                                            contentScale = ContentScale.Crop,
                                                            modifier = Modifier
                                                                .size(64.dp)
                                                                .clip(RoundedCornerShape(12.dp))
                                                        )
                                                        Spacer(modifier = Modifier.width(12.dp))
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Text(
                                                                text = info.name,
                                                                style = MaterialTheme.typography.titleMedium,
                                                                fontWeight = FontWeight.SemiBold,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                            if (info.description.isNotBlank()) {
                                                                Text(
                                                                    text = info.description,
                                                                    style = MaterialTheme.typography.bodySmall,
                                                                    maxLines = 2,
                                                                    overflow = TextOverflow.Ellipsis
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        state.total?.let { total ->
                                            item("result_count") {
                                                Text(
                                                    text = "共找到 $total 首相关曲目",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }

                                        items(state.songs, key = { "${it.platform}-${it.requestSongId}-${it.name}" }) { song ->
                                            val isCurrent = playbackState.currentSong?.requestSongId == song.requestSongId
                                            MusicSongRow(
                                                song = song,
                                                isPlayingCurrent = isCurrent && playbackState.isPlaying,
                                                onPlay = { viewModel.previewSong(song) },
                                                onAddToPlaylist = {
                                                    viewModel.requestAddToPlaylist(
                                                        listOf(PlaylistTrack.fromMusicSong(song))
                                                    )
                                                },
                                                onDownload = { viewModel.openDownloadSheet(song) },
                                                onArtistClick = { if (song.artist.isNotBlank()) viewModel.search(song.artist) },
                                                onAlbumClick = { viewModel.openAlbum(song) }
                                            )
                                        }

                                        if (state.hasMore) {
                                            item("load_more") {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(vertical = 8.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    if (state.isLoadingMore) {
                                                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                                    } else {
                                                        OutlinedButton(onClick = { viewModel.loadMore() }) {
                                                            Text("加载更多")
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
                }

                MusicSubTab.DOWNLOADS -> {
                    MusicDownloadsTab(
                        items = state.downloadedItems,
                        isLoading = state.isDownloadsLoading,
                        downloadDirPath = state.downloadDirPath,
                        playingSongId = if (playbackState.isPlaying) playbackState.currentSong?.requestSongId else null,
                        onPlayAll = viewModel::playAllDownloaded,
                        onPlay = viewModel::playDownloadedItem,
                        onAddToPlaylist = { item ->
                            if (item.status == MusicDownloadStatus.COMPLETED && item.playableUri.isNotBlank()) {
                                viewModel.requestAddToPlaylist(listOf(PlaylistTrack.fromDownloadedItem(item)))
                            }
                        },
                        onDelete = viewModel::deleteDownloadedItem
                    )
                }
            }
        }
    }

    // Playlist Text / Link Import Dialog
    if (state.playlistImport.visible) {
        PlaylistImportDialog(
            state = state.playlistImport,
            playlists = state.playlists,
            inspectInput = viewModel::inspectPlaylistImportInput,
            onInputChange = viewModel::updatePlaylistImportInput,
            onTargetPlaylistChange = viewModel::updatePlaylistImportTarget,
            onCustomNameChange = viewModel::updatePlaylistImportName,
            onPlatformChange = viewModel::updatePlaylistImportPlatform,
            onPreferLosslessChange = viewModel::updatePlaylistImportPreferLossless,
            onStartImport = viewModel::startPlaylistImport,
            onCancelImport = viewModel::cancelPlaylistImport,
            onOpenPlaylist = viewModel::openImportedPlaylist,
            onDismiss = viewModel::dismissPlaylistImport
        )
    }

    // Add to Playlist picker dialog
    state.pendingAddTracks?.let { pending ->
        AddToPlaylistDialog(
            playlists = state.playlists,
            trackCount = pending.size,
            onSelectPlaylist = viewModel::addPendingTracksToPlaylist,
            onCreateAndAdd = viewModel::createPlaylistAndAddPending,
            onDismiss = viewModel::dismissAddToPlaylist
        )
    }

    // Quality Download Sheet
    state.downloadSheetSong?.let { song ->
        ModalBottomSheet(onDismissRequest = { viewModel.dismissDownloadSheet() }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "选择下载音质",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = song.displayFileName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))

                song.qualities.forEach { quality ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        tonalElevation = 2.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.downloadSong(song, quality) }
                    ) {
                        ListItem(
                            headlineContent = { Text(quality.label, fontWeight = FontWeight.Medium) },
                            supportingContent = {
                                if (quality.size.isNotBlank()) Text("文件大小: ${quality.size}")
                            },
                            leadingContent = {
                                Icon(Icons.Rounded.Download, contentDescription = null)
                            },
                            trailingContent = {
                                Badge(
                                    containerColor = when {
                                        quality.format.equals("flac", true) -> Color(0xFFD32F2F)
                                        quality.bitrate == "320" -> Color(0xFF2E7D32)
                                        else -> MaterialTheme.colorScheme.primary
                                    }
                                ) {
                                    Text(
                                        text = quality.badge,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        )
                    }
                }

                // Lyric download option
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    tonalElevation = 1.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.downloadLyric(song) }
                ) {
                    ListItem(
                        headlineContent = { Text("歌词文件") },
                        supportingContent = { Text("保存标准 .lrc 歌词文件") },
                        leadingContent = { Icon(Icons.Rounded.Lyrics, contentDescription = null) },
                        trailingContent = {
                            Badge(containerColor = MaterialTheme.colorScheme.tertiary) {
                                Text(
                                    "LRC",
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    )
                }
            }
        }
    }

    // Quark Share Dialog
    state.quarkSong?.let { song ->
        var codeInput by remember(song.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { viewModel.dismissQuarkDialog() },
            title = { Text("夸克网盘资源") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(song.displayFileName, fontWeight = FontWeight.Medium)
                    when {
                        state.isQuarkLoading -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text("正在获取夸克分享链接...")
                            }
                        }

                        state.quarkShare?.codeRequired == true -> {
                            Text("该资源需要输入来源站下载口令：", style = MaterialTheme.typography.bodySmall)
                            OutlinedTextField(
                                value = codeInput,
                                onValueChange = { codeInput = it },
                                label = { Text("下载口令") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        state.quarkShare != null && state.quarkShare!!.url.isNotBlank() -> {
                            val share = state.quarkShare!!
                            Text("链接: ${share.url}", style = MaterialTheme.typography.bodySmall)
                            if (share.passcode.isNotBlank()) {
                                Text("提取码: ${share.passcode}", fontWeight = FontWeight.Bold)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = {
                                    val clipText = listOfNotNull(
                                        share.url,
                                        share.passcode.takeIf { it.isNotBlank() }?.let { "提取码: $it" }
                                    ).joinToString(" ")
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("quark_share", clipText))
                                    Toast.makeText(context, "已复制分享信息", Toast.LENGTH_SHORT).show()
                                }) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("复制")
                                }
                                Button(onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, share.url.toUri()))
                                    }
                                }) {
                                    Text("浏览器打开")
                                }
                            }
                        }

                        state.quarkError != null -> {
                            Text(state.quarkError ?: "", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            confirmButton = {
                if (state.quarkShare?.codeRequired == true) {
                    Button(
                        onClick = { viewModel.openQuarkShare(song, codeInput.trim()) },
                        enabled = codeInput.isNotBlank() && !state.isQuarkLoading
                    ) {
                        Text("提交口令")
                    }
                } else {
                    TextButton(onClick = { viewModel.dismissQuarkDialog() }) {
                        Text("关闭")
                    }
                }
            }
        )
    }
}

@Composable
private fun MusicDownloadsTab(
    items: List<DownloadedMusicItem>,
    isLoading: Boolean,
    downloadDirPath: String,
    playingSongId: String?,
    onPlayAll: () -> Unit,
    onPlay: (DownloadedMusicItem) -> Unit,
    onAddToPlaylist: (DownloadedMusicItem) -> Unit,
    onDelete: (DownloadedMusicItem) -> Unit
) {
    var pendingDelete by remember { mutableStateOf<DownloadedMusicItem?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Folder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "保存目录：$downloadDirPath",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (items.any { it.status == MusicDownloadStatus.COMPLETED }) {
                OutlinedButton(
                    onClick = onPlayAll,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("全部播放", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        when {
            isLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }

            items.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DownloadDone,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "暂无已下载音乐",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "在搜索页点击歌曲右侧下载按钮即可保存到本地，支持离线播放",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            else -> {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    items(items, key = { it.record.id }) { item ->
                        val rec = item.record
                        val isPlaying = playingSongId == rec.id
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            tonalElevation = if (isPlaying) 4.dp else 1.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPlay(item) }
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val coverModel: Any? = when {
                                        item.playableUri.isNotBlank() ->
                                            LocalAudioCoverRequest(audioUri = item.playableUri, fallbackUrl = rec.picUrl)
                                        rec.picUrl.isNotBlank() -> rec.picUrl
                                        else -> null
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(50.dp)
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
                                                contentDescription = rec.songName,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.width(12.dp))

                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = rec.songName,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (rec.qualityBadge.isNotBlank()) {
                                                Spacer(modifier = Modifier.width(6.dp))
                                                QualityTag(
                                                    text = rec.qualityBadge,
                                                    bgColor = when {
                                                        rec.extension.equals("flac", true) -> Color(0xFFD32F2F)
                                                        rec.qualityBadge.contains("320") -> Color(0xFF2E7D32)
                                                        else -> MaterialTheme.colorScheme.primary
                                                    }
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(3.dp))
                                        val sizeText = if (item.totalBytes > 0L) FormatUtil.formatFileSize(item.totalBytes) else ""
                                        val metaText = buildList {
                                            if (rec.artist.isNotBlank()) add(rec.artist)
                                            if (sizeText.isNotBlank()) add(sizeText)
                                            when (item.status) {
                                                MusicDownloadStatus.DOWNLOADING -> add("下载中 ${(item.progress * 100).toInt()}%")
                                                MusicDownloadStatus.FAILED -> add("下载失败")
                                                MusicDownloadStatus.COMPLETED -> add("本地已保存")
                                            }
                                        }.joinToString(" · ")
                                        Text(
                                            text = metaText,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (item.status == MusicDownloadStatus.FAILED) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    if (item.status == MusicDownloadStatus.COMPLETED) {
                                        IconButton(onClick = { onAddToPlaylist(item) }) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                                contentDescription = "添加到播放列表"
                                            )
                                        }
                                        IconButton(onClick = { onPlay(item) }) {
                                            Icon(
                                                imageVector = if (isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                                                contentDescription = "播放本地歌曲",
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    IconButton(onClick = { pendingDelete = item }) {
                                        Icon(
                                            imageVector = Icons.Rounded.Delete,
                                            contentDescription = "删除本地歌曲",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                if (item.status == MusicDownloadStatus.DOWNLOADING) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    if (item.progress > 0f) {
                                        LinearProgressIndicator(
                                            progress = { item.progress.coerceIn(0f, 1f) },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    } else {
                                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除已下载音乐") },
            text = { Text("确定删除「${target.record.fileName}」及其本地文件吗？") },
            confirmButton = {
                Button(onClick = {
                    val toDelete = target
                    pendingDelete = null
                    onDelete(toDelete)
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun MusicSongRow(
    song: MusicSong,
    isPlayingCurrent: Boolean,
    onPlay: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDownload: () -> Unit,
    onArtistClick: () -> Unit,
    onAlbumClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = if (isPlayingCurrent) 4.dp else 1.dp,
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
            AsyncImage(
                model = song.picUrl,
                contentDescription = song.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(10.dp))
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = song.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isPlayingCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (song.hasSq) {
                        Spacer(modifier = Modifier.width(6.dp))
                        QualityTag("SQ", Color(0xFFD32F2F))
                    } else if (song.hasHq) {
                        Spacer(modifier = Modifier.width(6.dp))
                        QualityTag("HQ", Color(0xFF2E7D32))
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (song.artist.isNotBlank()) {
                        Text(
                            text = song.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable(onClick = onArtistClick)
                        )
                    }
                    if (song.albumName.isNotBlank()) {
                        Text(
                            text = " · 《${song.albumName}》",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable(onClick = onAlbumClick)
                        )
                    }
                }
            }
            if (song.platform != "quark") {
                IconButton(
                    onClick = onAddToPlaylist,
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        contentDescription = "加入播放列表"
                    )
                }
                IconButton(
                    onClick = onPlay,
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        imageVector = if (isPlayingCurrent) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                        contentDescription = "试听",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            IconButton(
                onClick = onDownload,
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = "下载"
                )
            }
        }
    }
}

@Composable
private fun QualityTag(text: String, bgColor: Color) {
    Surface(
        color = bgColor.copy(alpha = 0.14f),
        shape = RoundedCornerShape(4.dp)
    ) {
        Text(
            text = text,
            color = bgColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
        )
    }
}

@Composable
private fun MusicEmptySuggestions(onPickKeyword: (String) -> Unit) {
    val hotKeywords = listOf("周杰伦", "陈奕迅", "米津玄师", "YOASOBI", "林俊杰", "邓紫棋", "泽野弘之", "久石让")
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Rounded.MusicNote,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
            modifier = Modifier.size(48.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text("搜索全网无损音乐，支持在线试听、滚动歌词与 FLAC 下载", style = MaterialTheme.typography.bodyMedium)
        Spacer(modifier = Modifier.height(20.dp))
        Text("热门搜索", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(modifier = Modifier.height(10.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(hotKeywords) { kw ->
                FilterChip(
                    selected = false,
                    onClick = { onPickKeyword(kw) },
                    label = { Text(kw) }
                )
            }
        }
    }
}
