package com.zhhach.mediaplus.feature.settings.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Feedback
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.zhhach.mediaplus.MediaPlusApp
import com.zhhach.mediaplus.core.download.AppDownloadManager
import com.zhhach.mediaplus.core.download.PublicDownloadRoot
import com.zhhach.mediaplus.core.player.M3u8AdFilterPrefs
import com.zhhach.mediaplus.core.torrent.TorrentEngine
import com.zhhach.mediaplus.core.torrent.TorrentStorageLocation
import com.zhhach.mediaplus.core.util.FormatUtil
import com.zhhach.mediaplus.feature.anime.model.AnimeSourceId
import com.zhhach.mediaplus.feature.movie.data.LibvioRepository
import com.zhhach.mediaplus.feature.movie.ui.P115CloudDialog
import com.zhhach.mediaplus.feature.music.data.MusicRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLEncoder

private const val GITHUB_REPO_URL = "https://github.com/zhhach123/MediaPlus"
private const val GITHUB_NEW_ISSUE_URL = "https://github.com/zhhach123/MediaPlus/issues/new"
private const val FEEDBACK_EMAIL = "zhhach921007@gmail.com"

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOnlineMovieSourceChanged: () -> Unit,
    onAllowAdultChanged: () -> Unit,
    onLibvioDomainChanged: () -> Unit,
    onAnimeDomainChanged: () -> Unit,
    onOpenLocalIndex: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val app = remember { MediaPlusApp.getInstance() }
    val downloadManager = app.appDownloadManager
    val videoCacheManager = app.videoCacheDownloadManager
    val torrentEngine = app.torrentEngine
    val magnetSearchRepo = app.magnetSearchRepository
    val onlineMovieRepo = app.onlineMovieRepository
    val libvioRepo = app.libvioRepository
    val animeRepo = app.animeRepository
    val musicRepo = app.musicRepository
    val p115Manager = app.p115CloudManager
    val p115Account by p115Manager.accountState.collectAsState()
    val updateManager = app.pgyerUpdateManager
    val analytics = app.umamiAnalytics
    val scope = rememberCoroutineScope()

    // Trigger recomposition whenever a setting is modified
    var refreshTick by remember { mutableIntStateOf(0) }

    val musicFolderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            downloadManager.setCustomFolderUri(uri)
            refreshTick++
            Toast.makeText(
                context,
                "已设置音乐下载目录：${AppDownloadManager.formatTreeUriDisplayPath(uri)}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val torrentExportFolderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            torrentEngine.setCustomExportTreeUri(uri)
            refreshTick++
            Toast.makeText(
                context,
                "已设置 BT 导出目录：${AppDownloadManager.formatTreeUriDisplayPath(uri)}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val videoFolderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            videoCacheManager.setCustomFolderUri(uri)
            refreshTick++
            Toast.makeText(
                context,
                "已设置在线视频离线缓存目录：${AppDownloadManager.formatTreeUriDisplayPath(uri)}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val (versionName, versionCode) = remember { updateManager.getCurrentVersionInfo() }
    val musicDownloadPath = remember(refreshTick) { downloadManager.getMusicDownloadDisplayPath() }
    val hasCustomMusicFolder = remember(refreshTick) { downloadManager.hasCustomFolder() }
    val videoCachePath = remember(refreshTick) { videoCacheManager.getDisplayPath() }
    val hasCustomVideoFolder = remember(refreshTick) { videoCacheManager.hasCustomFolder() }
    val useVideoSdCard = remember(refreshTick) { videoCacheManager.isUseSdCardAppStorage() }
    val torrentSavePath = remember(refreshTick) { torrentEngine.getSaveDisplayPath() }
    val torrentExportPath = remember(refreshTick) { torrentEngine.getExportDisplayPath() }
    val hasCustomTorrentExport = remember(refreshTick) { torrentEngine.hasCustomExportFolder() }
    val sdCardInfo = remember(refreshTick) { torrentEngine.getSdCardStorageInfo() }
    var allowAdultSources by remember { mutableStateOf(magnetSearchRepo.isAllowAdultSources()) }
    val adultToggleTimes = remember { mutableListOf<Long>() }
    var m3u8AdFilterEnabled by remember { mutableStateOf(M3u8AdFilterPrefs.isEnabled(context)) }
    var analyticsEnabled by remember { mutableStateOf(analytics.isEnabled()) }
    val customOnlineMovieUrl = remember(refreshTick) { onlineMovieRepo.getCustomApiUrl() }
    val customOnlineMovieName = remember(refreshTick) { onlineMovieRepo.getCustomSourceName() }
    val libvioDomain = remember(refreshTick) { libvioRepo.getBaseUrl() }
    val musicDomain = remember(refreshTick) { musicRepo.getBaseUrl() }
    val animeDomains = remember(refreshTick) {
        AnimeSourceId.entries.associateWith { animeRepo.getCustomDomain(it) }
    }
    var cacheSizeBytes by remember(refreshTick) { mutableStateOf(calculateCacheSize(context.cacheDir)) }

    var showMusicPathDialog by remember { mutableStateOf(false) }
    var showVideoCachePathDialog by remember { mutableStateOf(false) }
    var showTorrentPathDialog by remember { mutableStateOf(false) }
    var showOnlineMovieSourceDialog by remember { mutableStateOf(false) }
    var showLibvioDomainDialog by remember { mutableStateOf(false) }
    var showMusicDomainDialog by remember { mutableStateOf(false) }
    var editingAnimeSource by remember { mutableStateOf<AnimeSourceId?>(null) }
    var showFeedbackDialog by remember { mutableStateOf(false) }
    var showP115Dialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                }
                Text(
                    text = "设置",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // ==================== 1. 下载路径与缓存 ====================
        item {
            SettingsSectionCard(title = "下载路径与存储") {
                SettingsRowItem(
                    icon = Icons.Rounded.Folder,
                    title = "音乐与歌词下载路径",
                    subtitle = musicDownloadPath,
                    onClick = { showMusicPathDialog = true }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 14.dp))
                SettingsRowItem(
                    icon = Icons.Rounded.SdStorage,
                    title = "在线影视 / 动漫离线缓存路径",
                    subtitle = videoCachePath,
                    onClick = { showVideoCachePathDialog = true }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 14.dp))
                SettingsRowItem(
                    icon = Icons.Rounded.SdStorage,
                    title = "磁力 / BT 视频保存与导出路径",
                    subtitle = if (hasCustomTorrentExport) {
                        "下载: $torrentSavePath\n导出: $torrentExportPath"
                    } else {
                        torrentSavePath
                    },
                    onClick = { showTorrentPathDialog = true }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 14.dp))
                SettingsRowItem(
                    icon = Icons.Rounded.CleaningServices,
                    title = "清理应用缓存",
                    subtitle = "当前缓存约 ${FormatUtil.formatFileSize(cacheSizeBytes)}（含图片与旧安装包）",
                    onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                            }
                            cacheSizeBytes = calculateCacheSize(context.cacheDir)
                            refreshTick++
                            Toast.makeText(context, "缓存已清理", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
            }
        }

        // ==================== 2. 影视与音乐接口域名 ====================
        item {
            SettingsSectionCard(title = "影视与音乐资源设置") {
                SettingsSwitchRowItem(
                    icon = Icons.Rounded.Shield,
                    title = "允许成人源",
                    subtitle = "默认开启；开启后启用 Sukebei Nyaa 磁力源及影视全部分类，关闭后自动过滤",
                    checked = allowAdultSources,
                    onCheckedChange = { enabled ->
                        allowAdultSources = enabled
                        magnetSearchRepo.setAllowAdultSources(enabled)
                        onAllowAdultChanged()

                        val now = SystemClock.elapsedRealtime()
                        adultToggleTimes.removeAll { now - it > 8_000L }
                        adultToggleTimes.add(now)
                        if (adultToggleTimes.size >= 5) {
                            adultToggleTimes.clear()
                            onOpenLocalIndex()
                        } else {
                            Toast.makeText(
                                context,
                                if (enabled) "已开启成人源" else "已关闭成人源",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 14.dp))
                SettingsSwitchRowItem(
                    icon = Icons.Rounded.Block,
                    title = "M3U8 智能去广告",
                    subtitle = "默认开启；自动剔除在线影视与动漫 M3U8 中的插播广告切片（播放与离线缓存均生效）",
                    checked = m3u8AdFilterEnabled,
                    onCheckedChange = { enabled ->
                        m3u8AdFilterEnabled = enabled
                        M3u8AdFilterPrefs.setEnabled(context, enabled)
                        Toast.makeText(
                            context,
                            if (enabled) "已开启 M3U8 智能去广告" else "已关闭 M3U8 智能去广告",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 14.dp))
                SettingsRowItem(
                    icon = Icons.Rounded.Movie,
                    title = "在线影视自定义源 (MacCMS JSON)",
                    subtitle = if (customOnlineMovieUrl.isNotBlank()) {
                        "$customOnlineMovieName · $customOnlineMovieUrl"
                    } else {
                        "默认爱看机器人（多线聚合）+ 7 个直连 M3U8 影视源（含红牛/金鹰/魔都等），点此可添加自定义源"
                    },
                    onClick = { showOnlineMovieSourceDialog = true }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 14.dp))
                SettingsRowItem(
                    icon = if (p115Account.isLoggedIn) Icons.Rounded.CloudDone else Icons.Rounded.CloudUpload,
                    title = "115 网盘离线秒存",
                    subtitle = if (p115Account.isLoggedIn) {
                        val name = p115Account.userName.ifBlank { p115Account.userId }
                        val remain = if (p115Account.spaceRemain.isNotBlank()) " · 剩余 ${p115Account.spaceRemain}" else ""
                        "已绑定：$name$remain · 保存目录 ${p115Account.targetFolder}"
                    } else {
                        "未绑定；支持扫码登录 115，在磁力搜索页一键离线秒存（无需 CloudDrive2）"
                    },
                    onClick = { showP115Dialog = true }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 14.dp))
                SettingsRowItem(
                    icon = Icons.Rounded.Movie,
                    title = "LIBVIO 影视云盘域名",
                    subtitle = libvioDomain,
                    onClick = { showLibvioDomainDialog = true }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 14.dp))
                SettingsRowItem(
                    icon = Icons.Rounded.MusicNote,
                    title = "无损音乐接口域名",
                    subtitle = musicDomain,
                    onClick = { showMusicDomainDialog = true }
                )
            }
        }

        // ==================== 3. 动漫多源域名 ====================
        item {
            SettingsSectionCard(
                title = "动漫资源域名",
                trailingAction = {
                    TextButton(
                        onClick = {
                            AnimeSourceId.entries.forEach { src ->
                                animeRepo.updateCustomDomain(src, src.defaultDomain)
                            }
                            refreshTick++
                            onAnimeDomainChanged()
                            Toast.makeText(context, "已将所有动漫源恢复默认域名", Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("全部恢复默认")
                    }
                }
            ) {
                AnimeSourceId.entries.forEachIndexed { idx, source ->
                    if (idx > 0) {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 14.dp))
                    }
                    SettingsRowItem(
                        icon = Icons.Rounded.LiveTv,
                        title = source.displayName,
                        subtitle = animeDomains[source] ?: source.defaultDomain,
                        onClick = { editingAnimeSource = source }
                    )
                }
            }
        }

        // ==================== 4. 反馈与项目 ====================
        item {
            SettingsSectionCard(title = "反馈与项目") {
                SettingsSwitchRowItem(
                    icon = Icons.Rounded.Analytics,
                    title = "匿名使用统计",
                    subtitle = "仅上报随机匿名 ID、版本号与页面分布，用于统计装机量与活跃度，不收集搜索或观看记录",
                    checked = analyticsEnabled,
                    onCheckedChange = { enabled ->
                        analyticsEnabled = enabled
                        analytics.setEnabled(enabled)
                        Toast.makeText(
                            context,
                            if (enabled) "已开启匿名使用统计" else "已关闭匿名使用统计",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 14.dp))
                SettingsRowItem(
                    icon = Icons.Rounded.Feedback,
                    title = "意见反馈",
                    subtitle = "提交 Bug / 功能建议到 GitHub Issues 或发送邮件",
                    onClick = { showFeedbackDialog = true }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 14.dp))
                SettingsRowItem(
                    icon = Icons.Rounded.Code,
                    title = "项目开源地址",
                    subtitle = GITHUB_REPO_URL,
                    onClick = { openBrowserUrl(context, GITHUB_REPO_URL) }
                )
            }
        }

        // ==================== 5. 应用更新 ====================
        item {
            SettingsSectionCard(title = "应用更新与版本") {
                SettingsRowItem(
                    icon = Icons.Rounded.SystemUpdate,
                    title = "检查新版本",
                    subtitle = "当前版本 v$versionName (Build $versionCode)",
                    onClick = {
                        scope.launch { updateManager.checkForUpdate(silent = false) }
                    }
                )
            }
        }
    }

    // ==================== 弹窗：115 网盘绑定与目录 ====================
    if (showP115Dialog) {
        P115CloudDialog(
            manager = p115Manager,
            onDismiss = { showP115Dialog = false },
            onLoginSuccess = { showP115Dialog = false }
        )
    }

    // ==================== 弹窗：音乐下载路径 ====================
    if (showMusicPathDialog) {
        var selectedRoot by remember { mutableStateOf(downloadManager.getMusicRoot()) }
        var subDirInput by remember { mutableStateOf(downloadManager.getMusicSubDir()) }
        AlertDialog(
            onDismissRequest = { showMusicPathDialog = false },
            title = { Text("音乐与歌词下载路径") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "自定义文件夹 / 外置 SD 卡（推荐）",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (hasCustomMusicFolder) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Rounded.SdStorage,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "已启用自定义下载路径",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                                Text(
                                    text = musicDownloadPath,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                TextButton(
                                    onClick = {
                                        downloadManager.clearCustomFolderUri()
                                        refreshTick++
                                        Toast.makeText(context, "已切回系统默认公共目录", Toast.LENGTH_SHORT).show()
                                    },
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                                ) {
                                    Text("切回系统 Download / Music 目录")
                                }
                            }
                        }
                    }
                    FilledTonalButton(
                        onClick = {
                            runCatching {
                                musicFolderPickerLauncher.launch(downloadManager.getCustomFolderUri())
                            }.onFailure {
                                Toast.makeText(context, "无法打开系统文件选择器：${it.message}", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (hasCustomMusicFolder) "重新选择文件夹 / SD 卡" else "选择自定义文件夹 / SD 卡")
                    }
                    Text(
                        text = "支持内部存储任意文件夹及外置 SD 卡。打开系统选择器后，点击左上角「≡」菜单即可切换到 SD 卡，选好目录后点击「使用此文件夹」。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    HorizontalDivider()

                    Text(
                        text = "或使用系统公共目录：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PublicDownloadRoot.entries.forEach { root ->
                            FilterChip(
                                selected = !hasCustomMusicFolder && selectedRoot == root,
                                onClick = {
                                    if (hasCustomMusicFolder) {
                                        downloadManager.clearCustomFolderUri()
                                        refreshTick++
                                    }
                                    selectedRoot = root
                                },
                                label = { Text(root.label) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = subDirInput,
                        onValueChange = { subDirInput = it },
                        label = { Text("子文件夹名称") },
                        placeholder = { Text(AppDownloadManager.DEFAULT_SUBDIR) },
                        enabled = !hasCustomMusicFolder,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (!hasCustomMusicFolder) {
                        Text(
                            text = "预览: 内部存储/${selectedRoot.envDir}/${subDirInput.trim().ifBlank { AppDownloadManager.DEFAULT_SUBDIR }}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (!hasCustomMusicFolder) {
                            downloadManager.updateMusicDownloadLocation(selectedRoot, subDirInput)
                            Toast.makeText(context, "已保存音乐下载路径", Toast.LENGTH_SHORT).show()
                        }
                        showMusicPathDialog = false
                        refreshTick++
                    }
                ) { Text(if (hasCustomMusicFolder) "完成" else "保存") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        downloadManager.clearCustomFolderUri()
                        downloadManager.updateMusicDownloadLocation(
                            PublicDownloadRoot.DOWNLOADS,
                            AppDownloadManager.DEFAULT_SUBDIR
                        )
                        showMusicPathDialog = false
                        refreshTick++
                        Toast.makeText(context, "已恢复默认下载路径", Toast.LENGTH_SHORT).show()
                    }
                ) { Text("恢复默认") }
            }
        )
    }

    // ==================== 弹窗：在线影视 / 动漫离线缓存路径 ====================
    if (showVideoCachePathDialog) {
        AlertDialog(
            onDismissRequest = { showVideoCachePathDialog = false },
            title = { Text("在线影视 / 动漫离线缓存路径") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "当前缓存目录",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.SdStorage,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = when {
                                        hasCustomVideoFolder -> "自定义目录 / 外置 SD 卡 (SAF)"
                                        useVideoSdCard -> "外置 SD 卡应用专属目录"
                                        else -> "默认系统公共下载目录"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Text(
                                text = videoCachePath,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }

                    FilledTonalButton(
                        onClick = {
                            runCatching {
                                videoFolderPickerLauncher.launch(videoCacheManager.getCustomFolderUri())
                            }.onFailure {
                                Toast.makeText(context, "无法打开系统文件选择器：${it.message}", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (hasCustomVideoFolder) "重新选择自定义文件夹 / SD 卡" else "选择自定义文件夹 / SD 卡")
                    }
                    Text(
                        text = "在系统文件选择器中点击左上角「≡」可切换到外置 SD 卡任意文件夹。缓存的 M3U8 会自动去除插播广告并合并为单个可离线播放的视频文件。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    HorizontalDivider()

                    Text(
                        text = "快捷预设存储位置：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = !hasCustomVideoFolder && !useVideoSdCard,
                            onClick = {
                                videoCacheManager.resetToDefaultStorage()
                                refreshTick++
                            },
                            label = { Text("默认内部存储 (Download/MediaPlus/Videos)") }
                        )
                        FilterChip(
                            selected = !hasCustomVideoFolder && useVideoSdCard,
                            enabled = sdCardInfo != null,
                            onClick = {
                                videoCacheManager.setUseSdCardAppStorage(true)
                                refreshTick++
                            },
                            label = {
                                Text(
                                    if (sdCardInfo != null) {
                                        "外置 SD 卡专属目录 · ${sdCardInfo.volumeLabel} (${FormatUtil.formatFileSize(sdCardInfo.freeBytes)} 可用)"
                                    } else {
                                        "外置 SD 卡专属目录（未检测到已挂载 SD 卡）"
                                    }
                                )
                            }
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showVideoCachePathDialog = false }) {
                    Text("完成")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        videoCacheManager.resetToDefaultStorage()
                        refreshTick++
                        showVideoCachePathDialog = false
                        Toast.makeText(context, "已恢复默认视频缓存路径", Toast.LENGTH_SHORT).show()
                    }
                ) { Text("恢复默认") }
            }
        )
    }

    // ==================== 弹窗：BT / 磁力保存路径 ====================
    if (showTorrentPathDialog) {
        var selectedLocation by remember { mutableStateOf(torrentEngine.getStorageLocation()) }
        var subDirInput by remember { mutableStateOf(torrentEngine.getSubDirName()) }
        AlertDialog(
            onDismissRequest = { showTorrentPathDialog = false },
            title = { Text("磁力 / BT 视频保存与导出路径") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "1. BT 任务下载存储位置",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "新添加的磁力下载与边下边播任务将保存到所选存储。支持直接写入外置 SD 卡应用专属目录（大容量且免权限）；内部高速存储可避开 Android 15/16 FUSE 限制。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        TorrentStorageLocation.entries.forEach { loc ->
                            val isSdOption = loc.useSdCard
                            val enabled = !isSdOption || sdCardInfo != null
                            val chipLabel = if (isSdOption) {
                                if (sdCardInfo != null) {
                                    "${sdCardInfo.volumeLabel} (${FormatUtil.formatFileSize(sdCardInfo.freeBytes)} 可用)"
                                } else {
                                    "外置 SD 卡存储 (未检测到已挂载 SD 卡)"
                                }
                            } else {
                                loc.label
                            }
                            FilterChip(
                                selected = selectedLocation == loc,
                                enabled = enabled,
                                onClick = { selectedLocation = loc },
                                label = { Text(chipLabel) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = subDirInput,
                        onValueChange = { subDirInput = it },
                        label = { Text("子目录名称") },
                        placeholder = { Text(TorrentEngine.DEFAULT_SUBDIR) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    HorizontalDivider()

                    Text(
                        text = "2. BT 视频导出目录（支持 SD 卡任意目录）",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "当前导出目录：$torrentExportPath",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = {
                                runCatching {
                                    torrentExportFolderPickerLauncher.launch(torrentEngine.getCustomExportTreeUri())
                                }.onFailure {
                                    Toast.makeText(context, "无法打开系统文件选择器：${it.message}", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("选择导出目录 / SD 卡")
                        }
                        if (hasCustomTorrentExport) {
                            TextButton(
                                onClick = {
                                    torrentEngine.clearCustomExportTreeUri()
                                    refreshTick++
                                    Toast.makeText(context, "已恢复默认导出目录", Toast.LENGTH_SHORT).show()
                                }
                            ) { Text("恢复默认") }
                        }
                    }
                    Text(
                        text = "在 BT 任务列表点击「导出」时，会将视频保存到该目录（可选外置 SD 卡任意文件夹）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        torrentEngine.updateSaveLocation(selectedLocation, subDirInput)
                        showTorrentPathDialog = false
                        refreshTick++
                        Toast.makeText(context, "已更新 BT 保存路径（对新任务生效）", Toast.LENGTH_SHORT).show()
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        torrentEngine.updateSaveLocation(
                            TorrentStorageLocation.APP_INTERNAL_FILES,
                            TorrentEngine.DEFAULT_SUBDIR
                        )
                        torrentEngine.clearCustomExportTreeUri()
                        showTorrentPathDialog = false
                        refreshTick++
                        Toast.makeText(context, "已恢复默认 BT 路径", Toast.LENGTH_SHORT).show()
                    }
                ) { Text("恢复默认") }
            }
        )
    }

    // ==================== 弹窗：在线影视自定义源 ====================
    if (showOnlineMovieSourceDialog) {
        var nameInput by remember { mutableStateOf(onlineMovieRepo.getCustomSourceName()) }
        var urlInput by remember { mutableStateOf(onlineMovieRepo.getCustomApiUrl()) }
        AlertDialog(
            onDismissRequest = { showOnlineMovieSourceDialog = false },
            title = { Text("在线影视自定义源") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "默认已内置爱看机器人（30+ 线路聚合）以及金鹰 / 魔都 / U酷 / 虎牙 / 豪华 / 爱奇艺源 6 个直连免登录 M3U8 源。你也可以额外填入任意标准苹果 CMS JSON 接口地址（以 /api.php/provide/vod/ 结尾）：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("源名称") },
                        placeholder = { Text("自定义源") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text("JSON 接口地址") },
                        placeholder = { Text("https://example.com/api.php/provide/vod/") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = urlInput.isBlank() || urlInput.trim().startsWith("http"),
                    onClick = {
                        if (urlInput.isBlank()) {
                            onlineMovieRepo.clearCustomSource()
                            Toast.makeText(context, "已清除自定义影视源", Toast.LENGTH_SHORT).show()
                        } else {
                            onlineMovieRepo.setCustomSource(nameInput, urlInput)
                            Toast.makeText(context, "已保存自定义影视源", Toast.LENGTH_SHORT).show()
                        }
                        showOnlineMovieSourceDialog = false
                        refreshTick++
                        onOnlineMovieSourceChanged()
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        onlineMovieRepo.clearCustomSource()
                        showOnlineMovieSourceDialog = false
                        refreshTick++
                        onOnlineMovieSourceChanged()
                    }
                ) { Text("清除自定义") }
            }
        )
    }

    // ==================== 弹窗：LIBVIO 域名 ====================
    if (showLibvioDomainDialog) {
        var inputUrl by remember { mutableStateOf(libvioRepo.getBaseUrl()) }
        AlertDialog(
            onDismissRequest = { showLibvioDomainDialog = false },
            title = { Text("LIBVIO 影视域名设置") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "点选常用镜像或输入最新 LIBVIO 域名：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(LibvioRepository.PRESET_MIRRORS) { mirror ->
                            FilterChip(
                                selected = inputUrl.trimEnd('/') == mirror,
                                onClick = { inputUrl = mirror },
                                label = { Text(mirror.removePrefix("https://www.")) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = inputUrl,
                        onValueChange = { inputUrl = it },
                        label = { Text("域名地址 (含 https://)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = inputUrl.startsWith("http"),
                    onClick = {
                        libvioRepo.setBaseUrl(inputUrl)
                        showLibvioDomainDialog = false
                        refreshTick++
                        onLibvioDomainChanged()
                        Toast.makeText(context, "已更新 LIBVIO 域名", Toast.LENGTH_SHORT).show()
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        libvioRepo.setBaseUrl(LibvioRepository.DEFAULT_BASE_URL)
                        showLibvioDomainDialog = false
                        refreshTick++
                        onLibvioDomainChanged()
                    }
                ) { Text("恢复默认") }
            }
        )
    }

    // ==================== 弹窗：音乐接口域名 ====================
    if (showMusicDomainDialog) {
        var inputUrl by remember { mutableStateOf(musicRepo.getBaseUrl()) }
        AlertDialog(
            onDismissRequest = { showMusicDomainDialog = false },
            title = { Text("无损音乐接口域名") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "默认使用 ${MusicRepository.DEFAULT_BASE_URL}，如遇镜像变更可在此替换：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = inputUrl,
                        onValueChange = { inputUrl = it },
                        label = { Text("接口域名 (含 https://)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = inputUrl.startsWith("http"),
                    onClick = {
                        musicRepo.updateBaseUrl(inputUrl)
                        showMusicDomainDialog = false
                        refreshTick++
                        Toast.makeText(context, "已更新音乐接口域名", Toast.LENGTH_SHORT).show()
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        musicRepo.updateBaseUrl(MusicRepository.DEFAULT_BASE_URL)
                        showMusicDomainDialog = false
                        refreshTick++
                    }
                ) { Text("恢复默认") }
            }
        )
    }

    // ==================== 弹窗：单个动漫源域名 ====================
    editingAnimeSource?.let { source ->
        var inputDomain by remember(source) { mutableStateOf(animeRepo.getCustomDomain(source)) }
        AlertDialog(
            onDismissRequest = { editingAnimeSource = null },
            title = { Text("${source.displayName} 域名设置") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "默认域名: ${source.defaultDomain}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = inputDomain,
                        onValueChange = { inputDomain = it },
                        label = { Text("自定义域名 (含 https://)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = inputDomain.startsWith("http"),
                    onClick = {
                        animeRepo.updateCustomDomain(source, inputDomain)
                        editingAnimeSource = null
                        refreshTick++
                        onAnimeDomainChanged()
                        Toast.makeText(context, "已更新「${source.displayName}」域名", Toast.LENGTH_SHORT).show()
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = {
                        animeRepo.updateCustomDomain(source, source.defaultDomain)
                        editingAnimeSource = null
                        refreshTick++
                        onAnimeDomainChanged()
                    }
                ) { Text("恢复默认") }
            }
        )
    }

    // ==================== 弹窗：意见反馈 ====================
    if (showFeedbackDialog) {
        val categories = listOf("Bug 反馈", "功能建议", "资源源失效", "其他")
        var selectedCategory by remember { mutableStateOf(categories.first()) }
        var titleInput by remember { mutableStateOf("") }
        var contentInput by remember { mutableStateOf("") }
        val deviceInfo = remember {
            "App 版本: v$versionName (Build $versionCode)\n系统版本: Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n设备型号: ${Build.MANUFACTURER} ${Build.MODEL}"
        }

        fun buildFullBody(): String = buildString {
            appendLine("### 反馈类型")
            appendLine(selectedCategory)
            appendLine()
            appendLine("### 详细描述")
            appendLine(contentInput.trim().ifBlank { "（请补充复现步骤或建议内容）" })
            appendLine()
            appendLine("### 设备与版本信息")
            appendLine("```")
            appendLine(deviceInfo)
            appendLine("```")
        }

        AlertDialog(
            onDismissRequest = { showFeedbackDialog = false },
            title = { Text("意见反馈") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(categories) { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = cat },
                                label = { Text(cat) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it },
                        label = { Text("简短标题") },
                        placeholder = { Text("例如：某某动漫源无法加载") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = contentInput,
                        onValueChange = { contentInput = it },
                        label = { Text("反馈详情") },
                        placeholder = { Text("描述遇到的问题或想要的新功能...") },
                        minLines = 3,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "将自动附带应用版本与机型信息，便于快速定位问题。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val issueTitle = "[$selectedCategory] ${titleInput.trim().ifBlank { "用户反馈" }}"
                        val encodedTitle = URLEncoder.encode(issueTitle, "UTF-8")
                        val encodedBody = URLEncoder.encode(buildFullBody(), "UTF-8")
                        val url = "$GITHUB_NEW_ISSUE_URL?title=$encodedTitle&body=$encodedBody"
                        showFeedbackDialog = false
                        openBrowserUrl(context, url)
                    }
                ) {
                    Text("提交到 GitHub")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            val subject = "[MediaPlus][$selectedCategory] ${titleInput.trim().ifBlank { "用户反馈" }}"
                            val mailUri = "mailto:$FEEDBACK_EMAIL?subject=${URLEncoder.encode(subject, "UTF-8")}&body=${URLEncoder.encode(buildFullBody(), "UTF-8")}".toUri()
                            showFeedbackDialog = false
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_SENDTO, mailUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }.onFailure {
                                Toast.makeText(context, "未检测到邮箱应用，请使用 GitHub 提交反馈", Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) { Text("邮件反馈") }
                    TextButton(onClick = { showFeedbackDialog = false }) { Text("取消") }
                }
            }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    trailingAction: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            trailingAction?.invoke()
        }
        Surface(
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

@Composable
private fun SettingsSwitchRowItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun SettingsRowItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun calculateCacheSize(dir: File?): Long {
    if (dir == null || !dir.exists()) return 0L
    var total = 0L
    dir.walkTopDown().forEach { file ->
        if (file.isFile) total += file.length()
    }
    return total
}

private fun openBrowserUrl(context: Context, url: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(context, "未找到可用的浏览器应用", Toast.LENGTH_SHORT).show()
    }
}
