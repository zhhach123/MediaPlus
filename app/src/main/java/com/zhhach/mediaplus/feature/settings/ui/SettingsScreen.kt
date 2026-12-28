package com.zhhach.mediaplus.feature.settings.ui

import android.widget.Toast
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import com.zhhach.mediaplus.MediaPlusApp
import com.zhhach.mediaplus.core.download.AppDownloadManager
import com.zhhach.mediaplus.core.download.PublicDownloadRoot
import com.zhhach.mediaplus.core.torrent.TorrentEngine
import com.zhhach.mediaplus.core.torrent.TorrentStorageLocation
import com.zhhach.mediaplus.core.util.FormatUtil
import com.zhhach.mediaplus.feature.anime.model.AnimeSourceId
import com.zhhach.mediaplus.feature.movie.data.LibvioRepository
import com.zhhach.mediaplus.feature.music.data.MusicRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onLibvioDomainChanged: () -> Unit,
    onAnimeDomainChanged: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val app = remember { MediaPlusApp.getInstance() }
    val downloadManager = app.appDownloadManager
    val torrentEngine = app.torrentEngine
    val libvioRepo = app.libvioRepository
    val animeRepo = app.animeRepository
    val musicRepo = app.musicRepository
    val updateManager = app.pgyerUpdateManager
    val scope = rememberCoroutineScope()

    // Trigger recomposition whenever a setting is modified
    var refreshTick by remember { mutableIntStateOf(0) }

    val (versionName, versionCode) = remember { updateManager.getCurrentVersionInfo() }
    val musicDownloadPath = remember(refreshTick) { downloadManager.getMusicDownloadDisplayPath() }
    val torrentSavePath = remember(refreshTick) { torrentEngine.getSaveRootDir().absolutePath }
    val libvioDomain = remember(refreshTick) { libvioRepo.getBaseUrl() }
    val musicDomain = remember(refreshTick) { musicRepo.getBaseUrl() }
    val animeDomains = remember(refreshTick) {
        AnimeSourceId.entries.associateWith { animeRepo.getCustomDomain(it) }
    }
    var cacheSizeBytes by remember(refreshTick) { mutableStateOf(calculateCacheSize(context.cacheDir)) }

    var showMusicPathDialog by remember { mutableStateOf(false) }
    var showTorrentPathDialog by remember { mutableStateOf(false) }
    var showLibvioDomainDialog by remember { mutableStateOf(false) }
    var showMusicDomainDialog by remember { mutableStateOf(false) }
    var editingAnimeSource by remember { mutableStateOf<AnimeSourceId?>(null) }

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
                    icon = Icons.Rounded.Folder,
                    title = "磁力 / BT 视频保存路径",
                    subtitle = torrentSavePath,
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
            SettingsSectionCard(title = "影视与音乐资源域名") {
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

        // ==================== 4. 应用更新 ====================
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

    // ==================== 弹窗：音乐下载路径 ====================
    if (showMusicPathDialog) {
        var selectedRoot by remember { mutableStateOf(downloadManager.getMusicRoot()) }
        var subDirInput by remember { mutableStateOf(downloadManager.getMusicSubDir()) }
        AlertDialog(
            onDismissRequest = { showMusicPathDialog = false },
            title = { Text("音乐与歌词下载路径") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "选择系统公共根目录及子文件夹名称：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PublicDownloadRoot.entries.forEach { root ->
                            FilterChip(
                                selected = selectedRoot == root,
                                onClick = { selectedRoot = root },
                                label = { Text(root.label) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = subDirInput,
                        onValueChange = { subDirInput = it },
                        label = { Text("子文件夹名称") },
                        placeholder = { Text(AppDownloadManager.DEFAULT_SUBDIR) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "预览: 内部存储/${selectedRoot.envDir}/${subDirInput.trim().ifBlank { AppDownloadManager.DEFAULT_SUBDIR }}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        downloadManager.updateMusicDownloadLocation(selectedRoot, subDirInput)
                        showMusicPathDialog = false
                        refreshTick++
                        Toast.makeText(context, "已保存音乐下载路径", Toast.LENGTH_SHORT).show()
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        downloadManager.updateMusicDownloadLocation(
                            PublicDownloadRoot.DOWNLOADS,
                            AppDownloadManager.DEFAULT_SUBDIR
                        )
                        showMusicPathDialog = false
                        refreshTick++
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
            title = { Text("磁力 / BT 视频保存路径") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "新添加的磁力下载与边下边播任务将保存到所选目录：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        TorrentStorageLocation.entries.forEach { loc ->
                            FilterChip(
                                selected = selectedLocation == loc,
                                onClick = { selectedLocation = loc },
                                label = { Text(loc.label) }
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
                            TorrentStorageLocation.APP_EXTERNAL_TORRENTS,
                            TorrentEngine.DEFAULT_SUBDIR
                        )
                        showTorrentPathDialog = false
                        refreshTick++
                    }
                ) { Text("恢复默认") }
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
