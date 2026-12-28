package com.zhhach.mediaplus.feature.settings.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Feedback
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.zhhach.mediaplus.MediaPlusApp
import com.zhhach.mediaplus.R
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
import java.net.URLEncoder

private const val GITHUB_REPO_URL = "https://github.com/zhhach123/MediaPlus"
private const val GITHUB_NEW_ISSUE_URL = "https://github.com/zhhach123/MediaPlus/issues/new"
private const val FEEDBACK_EMAIL = "zhhach921007@gmail.com"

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
    var showFeedbackDialog by remember { mutableStateOf(false) }
    var showDonateDialog by remember { mutableStateOf(false) }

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

        // ==================== 4. 反馈与支持 ====================
        item {
            SettingsSectionCard(title = "反馈与支持") {
                SettingsRowItem(
                    icon = Icons.Rounded.Feedback,
                    title = "意见反馈",
                    subtitle = "提交 Bug / 功能建议到 GitHub Issues 或发送邮件",
                    onClick = { showFeedbackDialog = true }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 14.dp))
                SettingsRowItem(
                    icon = Icons.Rounded.Favorite,
                    title = "请作者喝杯咖啡",
                    subtitle = "微信扫码赞赏支持 MediaPlus 持续维护",
                    onClick = { showDonateDialog = true }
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
                        text = "新添加的磁力下载与边下边播任务将保存到所选目录。推荐使用「应用内部高速存储」，可避开 Android 15/16 外部 FUSE 文件系统闪退，下载完成后可在 BT 任务中一键导出到系统 Download 目录。",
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
                            TorrentStorageLocation.APP_INTERNAL_FILES,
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

    // ==================== 弹窗：微信收款码打赏 ====================
    if (showDonateDialog) {
        AlertDialog(
            onDismissRequest = { showDonateDialog = false },
            title = { Text("感谢你的支持") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "MediaPlus 为免费开源项目，如果对你有帮助，欢迎微信扫码请作者喝杯咖啡 ☕",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Box(
                        modifier = Modifier
                            .size(220.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .padding(10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(R.drawable.wechat_donate_qr),
                            contentDescription = "微信赞赏收款码",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Text(
                        text = "可先保存收款码到相册，再打开微信扫一扫识别",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            val saved = saveDonateQrToGallery(context)
                            Toast.makeText(
                                context,
                                if (saved) "已保存收款码到系统相册，可在微信扫一扫中选取" else "保存失败，请截图后在微信扫码",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                ) {
                    Text("保存到相册")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedButton(
                        onClick = {
                            val launched = openWeChatScanner(context)
                            if (!launched) {
                                Toast.makeText(context, "未检测到微信，请先保存收款码后手动打开微信扫码", Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) { Text("微信扫一扫") }
                    TextButton(onClick = { showDonateDialog = false }) { Text("关闭") }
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

private suspend fun saveDonateQrToGallery(context: Context): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        val bitmap = BitmapFactory.decodeResource(context.resources, R.drawable.wechat_donate_qr)
            ?: return@withContext false
        val fileName = "MediaPlus_WeChat_Donate_${System.currentTimeMillis()}.png"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/MediaPlus")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext false
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                "MediaPlus"
            ).apply { if (!exists()) mkdirs() }
            val file = File(dir, fileName)
            file.outputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            true
        }
    }.getOrDefault(false)
}

private fun openWeChatScanner(context: Context): Boolean {
    return runCatching {
        val intent = Intent().apply {
            setClassName("com.tencent.mm", "com.tencent.mm.ui.LauncherUI")
            putExtra("LauncherUI.From.Scaner.Shortcut", true)
            action = Intent.ACTION_VIEW
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        context.startActivity(intent)
        true
    }.getOrElse {
        runCatching {
            val launch = context.packageManager.getLaunchIntentForPackage("com.tencent.mm")
                ?: return@getOrElse false
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launch)
            true
        }.getOrDefault(false)
    }
}
