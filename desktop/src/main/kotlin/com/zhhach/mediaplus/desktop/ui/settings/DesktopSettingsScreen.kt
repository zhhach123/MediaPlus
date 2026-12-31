package com.zhhach.mediaplus.desktop.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zhhach.mediaplus.core.util.FormatUtil
import com.zhhach.mediaplus.desktop.core.*
import com.zhhach.mediaplus.desktop.ui.movie.DesktopP115Dialog
import com.zhhach.mediaplus.feature.anime.model.AnimeSourceId
import java.io.File

@Composable
fun DesktopSettingsScreen(
    onOpenHiddenCatalog: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val magnetRepo = DesktopAppContainer.magnetSearchRepository
    val onlineRepo = DesktopAppContainer.onlineMovieRepository
    val libvioRepo = DesktopAppContainer.libvioRepository
    val musicRepo = DesktopAppContainer.musicRepository
    val animeRepo = DesktopAppContainer.animeRepository
    val p115 = DesktopAppContainer.p115CloudManager
    val downloadManager = DesktopAppContainer.downloadManager
    val torrentEngine = DesktopAppContainer.torrentEngine

    val adFilterEnabled by DesktopAppContainer.adFilterEnabled.collectAsState()
    val externalPlayerPath by DesktopAppContainer.externalPlayerPath.collectAsState()
    val p115Account by p115.accountState.collectAsState()

    var allowAdult by remember { mutableStateOf(magnetRepo.isAllowAdultSources()) }
    var adultToggleTimestamps by remember { mutableStateOf<List<Long>>(emptyList()) }

    var musicDir by remember { mutableStateOf(downloadManager.getMusicDownloadDir().absolutePath) }
    var videoDir by remember { mutableStateOf(downloadManager.getVideoCacheDir().absolutePath) }
    var btDir by remember { mutableStateOf(torrentEngine.getSaveDir().absolutePath) }
    var cacheSizeBytes by remember { mutableStateOf(DesktopPaths.computeDirSizeBytes(DesktopPaths.cacheDir)) }

    var customExtPlayerInput by remember(externalPlayerPath) { mutableStateOf(externalPlayerPath) }
    var customOnlineName by remember { mutableStateOf(onlineRepo.getCustomSourceName()) }
    var customOnlineUrl by remember { mutableStateOf(onlineRepo.getCustomApiUrl()) }
    var libvioUrl by remember { mutableStateOf(libvioRepo.getBaseUrl()) }
    var musicApiUrl by remember { mutableStateOf(musicRepo.getBaseUrl()) }
    var showAnimeDomainsDialog by remember { mutableStateOf(false) }
    var showP115Dialog by remember { mutableStateOf(false) }

    val detectedPlayers = remember(externalPlayerPath) {
        DesktopSystemActions.detectExternalPlayers(externalPlayerPath)
    }
    var vlcAvailable by remember { mutableStateOf(DesktopVlcSupport.isAvailable()) }
    var vlcStatus by remember { mutableStateOf(DesktopVlcSupport.getStatusMessage()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("桌面端设置", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "MediaPlus PC v1.8.2 (${DesktopPlatform.displayName}) · 与手机端保持全功能同步",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Player & Playback Engine
        item {
            SettingsCard("视频播放与去广告引擎") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text("内置 libVLC 播放引擎状态", fontWeight = FontWeight.SemiBold)
                        Text(vlcStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!vlcAvailable) {
                            OutlinedButton(onClick = {
                                vlcAvailable = DesktopVlcSupport.refresh()
                                vlcStatus = DesktopVlcSupport.getStatusMessage()
                                onShowMessage(vlcStatus)
                            }) { Text("重新检测") }
                            OutlinedButton(onClick = { DesktopSystemActions.openUrl(DesktopVlcSupport.getDownloadUrl()) }) {
                                Text(if (DesktopPlatform.isWindows) "下载 64 位 VLC" else "下载安装 VLC")
                            }
                        }
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text("M3U8 智能去广告过滤", fontWeight = FontWeight.SemiBold)
                        Text("通过本地代理自动识别并剔除 HLS 插播切片广告，同时支持防盗链 Referer 注入", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = adFilterEnabled, onCheckedChange = { DesktopAppContainer.setAdFilterEnabled(it) })
                }
                HorizontalDivider()
                Text(
                    "已检测到外部播放器：" + if (detectedPlayers.isEmpty()) "无（可手动指定 MPV / PotPlayer / IINA / VLC 路径）"
                    else detectedPlayers.joinToString("、") { it.label },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = customExtPlayerInput,
                        onValueChange = { customExtPlayerInput = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("优先外部播放器可执行路径（可选）") }
                    )
                    Button(onClick = {
                        DesktopAppContainer.setExternalPlayerPath(customExtPlayerInput)
                        onShowMessage("已保存外部播放器路径")
                    }) { Text("保存") }
                }
            }
        }

        // Storage Directories
        item {
            SettingsCard("PC 本地存储目录与缓存") {
                DirSettingRow("音乐与歌词下载目录", musicDir, onPick = {
                    DesktopSystemActions.pickDirectory("选择音乐下载目录", File(musicDir))?.let { dir ->
                        downloadManager.setMusicDownloadDir(dir)
                        musicDir = dir.absolutePath
                        onShowMessage("音乐下载目录已更新")
                    }
                }, onOpen = { DesktopSystemActions.openFileOrFolder(File(musicDir)) })
                DirSettingRow("在线视频离线缓存目录", videoDir, onPick = {
                    DesktopSystemActions.pickDirectory("选择视频缓存目录", File(videoDir))?.let { dir ->
                        downloadManager.setVideoCacheDir(dir)
                        videoDir = dir.absolutePath
                        onShowMessage("视频缓存目录已更新")
                    }
                }, onOpen = { DesktopSystemActions.openFileOrFolder(File(videoDir)) })
                DirSettingRow("BT 磁力下载目录", btDir, onPick = {
                    DesktopSystemActions.pickDirectory("选择 BT 下载目录", File(btDir))?.let { dir ->
                        torrentEngine.setSaveDir(dir)
                        btDir = dir.absolutePath
                        onShowMessage("BT 下载目录已更新")
                    }
                }, onOpen = { DesktopSystemActions.openFileOrFolder(File(btDir)) })
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text("应用缓存目录", fontWeight = FontWeight.SemiBold)
                        Text("${DesktopPaths.cacheDir.absolutePath}（约 ${FormatUtil.formatFileSize(cacheSizeBytes)}）", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton(onClick = {
                        val freed = DesktopPaths.clearCacheDir(keepCatalogDb = true)
                        cacheSizeBytes = DesktopPaths.computeDirSizeBytes(DesktopPaths.cacheDir)
                        onShowMessage("已清理缓存 ${FormatUtil.formatFileSize(freed)}")
                    }) { Text("清理缓存") }
                }
            }
        }

        // 115 Cloud + Search Policy (with exact same 5-taps-in-8s hidden entry!)
        item {
            SettingsCard("云盘秒存与磁力搜索设置") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text("115 网盘秒存账号", fontWeight = FontWeight.SemiBold)
                        Text(
                            if (p115Account.isLoggedIn) "已登录：${p115Account.userName.ifBlank { p115Account.userId }} · 目录 ${p115Account.targetFolder}"
                            else "未登录，支持扫码一键离线秒存磁力链接",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    FilledTonalButton(onClick = { showP115Dialog = true }) {
                        Text(if (p115Account.isLoggedIn) "管理 115" else "扫码登录")
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text("允许成人磁力源 (Sukebei)", fontWeight = FontWeight.SemiBold)
                        Text("开启后磁力搜索将包含 Sukebei 索引源", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = allowAdult,
                        onCheckedChange = { checked ->
                            allowAdult = checked
                            magnetRepo.setAllowAdultSources(checked)
                            // Same hidden trigger as Android: toggle 5 times within 8 seconds
                            val now = System.currentTimeMillis()
                            val recent = (adultToggleTimestamps + now).filter { now - it <= 8_000L }
                            if (recent.size >= 5) {
                                adultToggleTimestamps = emptyList()
                                onOpenHiddenCatalog()
                            } else {
                                adultToggleTimestamps = recent
                            }
                        }
                    )
                }
            }
        }

        // Custom Domains
        item {
            SettingsCard("自定义接口与域名配置") {
                Text("自定义在线影视 MacCMS 源（JSON API）", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customOnlineName,
                        onValueChange = { customOnlineName = it },
                        modifier = Modifier.width(160.dp),
                        singleLine = true,
                        label = { Text("源名称") }
                    )
                    OutlinedTextField(
                        value = customOnlineUrl,
                        onValueChange = { customOnlineUrl = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("API 地址 (api.php/provide/vod/)") }
                    )
                    Button(onClick = {
                        if (customOnlineUrl.isBlank()) {
                            onlineRepo.clearCustomSource()
                            onShowMessage("已清除自定义在线影视源")
                        } else {
                            onlineRepo.setCustomSource(customOnlineName.ifBlank { "自定义源" }, customOnlineUrl)
                            onShowMessage("已保存自定义在线影视源")
                        }
                    }) { Text("保存") }
                }

                HorizontalDivider()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = libvioUrl,
                        onValueChange = { libvioUrl = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("LIBVIO 域名") }
                    )
                    Button(onClick = {
                        libvioRepo.setBaseUrl(libvioUrl)
                        onShowMessage("已更新 LIBVIO 域名")
                    }) { Text("保存") }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = musicApiUrl,
                        onValueChange = { musicApiUrl = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("无损音乐服务域名") }
                    )
                    Button(onClick = {
                        musicRepo.updateBaseUrl(musicApiUrl)
                        onShowMessage("已更新音乐服务域名")
                    }) { Text("保存") }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("自定义 8 个动漫源域名", fontWeight = FontWeight.SemiBold)
                    OutlinedButton(onClick = { showAnimeDomainsDialog = true }) { Text("配置动漫域名") }
                }
            }
        }
    }

    if (showP115Dialog) {
        DesktopP115Dialog(onDismiss = { showP115Dialog = false }, onShowMessage = onShowMessage)
    }

    if (showAnimeDomainsDialog) {
        val domainStates = remember {
            AnimeSourceId.entries.associateWith { mutableStateOf(animeRepo.getCustomDomain(it)) }
        }
        AlertDialog(
            onDismissRequest = { showAnimeDomainsDialog = false },
            modifier = Modifier.widthIn(min = 540.dp, max = 680.dp).heightIn(max = 620.dp),
            title = { Text("自定义动漫源域名", fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(AnimeSourceId.entries.size) { idx ->
                        val src = AnimeSourceId.entries[idx]
                        val st = domainStates.getValue(src)
                        OutlinedTextField(
                            value = st.value,
                            onValueChange = { st.value = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("${src.displayName} (默认: ${src.defaultDomain})") }
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    domainStates.forEach { (src, st) -> animeRepo.updateCustomDomain(src, st.value) }
                    showAnimeDomainsDialog = false
                    onShowMessage("已保存所有动漫源域名配置")
                }) { Text("保存全部") }
            },
            dismissButton = { TextButton(onClick = { showAnimeDomainsDialog = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(14.dp), tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun DirSettingRow(label: String, path: String, onPick: () -> Unit, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, fontWeight = FontWeight.Medium)
            Text(path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedButton(onClick = onPick) { Text("更改") }
        FilledTonalButton(onClick = onOpen) { Text("打开") }
    }
}
