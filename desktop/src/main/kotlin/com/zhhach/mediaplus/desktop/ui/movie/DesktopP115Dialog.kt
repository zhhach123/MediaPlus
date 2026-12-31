package com.zhhach.mediaplus.desktop.ui.movie

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhhach.mediaplus.core.cloud.P115DirItem
import com.zhhach.mediaplus.core.cloud.P115OfflineTask
import com.zhhach.mediaplus.core.cloud.P115QrApp
import com.zhhach.mediaplus.core.cloud.P115QrPollResult
import com.zhhach.mediaplus.core.cloud.P115QrSession
import com.zhhach.mediaplus.core.util.FormatUtil
import com.zhhach.mediaplus.desktop.core.DesktopAppContainer
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jetbrains.skia.Image as SkiaImage

@Composable
fun DesktopP115Dialog(
    onDismiss: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val manager = DesktopAppContainer.p115CloudManager
    val account by manager.accountState.collectAsState()
    val scope = rememberCoroutineScope()

    var selectedApp by remember { mutableStateOf(P115QrApp.ALIPAY_MINI) }
    var qrSession by remember { mutableStateOf<P115QrSession?>(null) }
    var qrStatusText by remember { mutableStateOf("") }
    var isLoadingQr by remember { mutableStateOf(false) }

    var showCookieInput by remember { mutableStateOf(false) }
    var cookieText by remember { mutableStateOf("") }

    var targetFolderInput by remember(account.targetFolder) { mutableStateOf(account.targetFolder) }
    var activeTab by remember { mutableStateOf(0) } // 0 = 离线任务, 1 = 目录浏览
    var offlineTasks by remember { mutableStateOf<List<P115OfflineTask>>(emptyList()) }
    var isLoadingTasks by remember { mutableStateOf(false) }

    var dirStack by remember { mutableStateOf(listOf("0" to "/")) }
    var dirs by remember { mutableStateOf<List<P115DirItem>>(emptyList()) }
    var newFolderName by remember { mutableStateOf("") }
    var isLoadingDirs by remember { mutableStateOf(false) }

    fun startQr(app: P115QrApp) {
        scope.launch {
            isLoadingQr = true
            qrStatusText = "正在获取二维码..."
            runCatching {
                val session = manager.qrStart(app)
                qrSession = session
                qrStatusText = "请使用 ${app.label} 扫码登录 115 网盘"
            }.onFailure { err ->
                qrSession = null
                qrStatusText = "获取二维码失败：${err.message}"
            }
            isLoadingQr = false
        }
    }

    // Auto-poll QR login status
    LaunchedEffect(qrSession, account.isLoggedIn) {
        val session = qrSession ?: return@LaunchedEffect
        if (account.isLoggedIn) return@LaunchedEffect
        while (isActive && !account.isLoggedIn) {
            delay(2000)
            when (val res = manager.qrPoll(session)) {
                P115QrPollResult.Waiting -> Unit
                P115QrPollResult.Scanned -> qrStatusText = "已扫码，请在手机端确认登录..."
                is P115QrPollResult.Confirmed -> {
                    qrSession = null
                    qrStatusText = "登录成功！"
                    onShowMessage("115 网盘登录成功：${res.account.userName.ifBlank { res.account.userId }}")
                    break
                }
                P115QrPollResult.Expired -> {
                    qrStatusText = "二维码已过期，请点击刷新"
                    break
                }
                P115QrPollResult.Cancelled -> {
                    qrStatusText = "已取消登录"
                    break
                }
                is P115QrPollResult.Error -> {
                    qrStatusText = "轮询失败：${res.message}"
                    break
                }
            }
        }
    }

    LaunchedEffect(account.isLoggedIn, activeTab, dirStack) {
        if (!account.isLoggedIn) return@LaunchedEffect
        if (activeTab == 0) {
            isLoadingTasks = true
            runCatching { offlineTasks = manager.listOfflineTasks() }
            isLoadingTasks = false
        } else {
            isLoadingDirs = true
            runCatching { dirs = manager.listDirs(dirStack.last().first) }
            isLoadingDirs = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(min = 600.dp, max = 760.dp).heightIn(max = 680.dp),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.CloudQueue, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("115 网盘秒存管理", fontWeight = FontWeight.Bold)
                }
                if (account.isLoggedIn) {
                    TextButton(onClick = {
                        manager.logout()
                        onShowMessage("已退出 115 网盘登录")
                    }) {
                        Text("退出登录", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!account.isLoggedIn) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        P115QrApp.entries.forEach { app ->
                            FilterChip(
                                selected = selectedApp == app,
                                onClick = {
                                    selectedApp = app
                                    startQr(app)
                                },
                                label = { Text(app.label) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(190.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White),
                            contentAlignment = Alignment.Center
                        ) {
                            val bmp = remember(qrSession?.pngBytes) {
                                qrSession?.pngBytes?.let { bytes ->
                                    runCatching { SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
                                }
                            }
                            when {
                                isLoadingQr -> CircularProgressIndicator()
                                bmp != null -> Image(bmp, contentDescription = "115 QR", modifier = Modifier.size(176.dp))
                                else -> Button(onClick = { startQr(selectedApp) }) { Text("生成二维码") }
                            }
                        }

                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("原生协议扫码登录", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                qrStatusText.ifBlank { "选择上方客户端类型后点击「生成二维码」，扫码后自动登录，无需部署任何外部插件。" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(onClick = { startQr(selectedApp) }) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("刷新二维码")
                                }
                                OutlinedButton(onClick = { showCookieInput = !showCookieInput }) {
                                    Text(if (showCookieInput) "收起 Cookie" else "手动 Cookie 登录")
                                }
                            }
                        }
                    }

                    if (showCookieInput) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = cookieText,
                                onValueChange = { cookieText = it },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                label = { Text("粘贴 115 Cookie (UID=...; CID=...; SEID=...)") }
                            )
                            Button(
                                enabled = cookieText.isNotBlank(),
                                onClick = {
                                    scope.launch {
                                        runCatching {
                                            val st = manager.loginWithCookie(cookieText)
                                            onShowMessage("115 登录成功：${st.userName.ifBlank { st.userId }}")
                                        }.onFailure { err ->
                                            onShowMessage("Cookie 验证失败：${err.message}")
                                        }
                                    }
                                }
                            ) { Text("验证登录") }
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    "已登录：${account.userName.ifBlank { "UID ${account.userId}" }}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                if (account.spaceRemain.isNotBlank()) {
                                    Text(
                                        "可用空间：${account.spaceRemain}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = targetFolderInput,
                                    onValueChange = { targetFolderInput = it },
                                    modifier = Modifier.width(210.dp),
                                    singleLine = true,
                                    label = { Text("秒存目标目录") }
                                )
                                Button(onClick = {
                                    manager.setTargetFolder(targetFolderInput)
                                    onShowMessage("已保存 115 目标目录：${manager.getTargetFolder()}")
                                }) { Text("保存") }
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(selected = activeTab == 0, onClick = { activeTab = 0 }, label = { Text("最近离线任务") })
                        FilterChip(selected = activeTab == 1, onClick = { activeTab = 1 }, label = { Text("网盘目录选择") })
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = {
                            scope.launch {
                                runCatching {
                                    manager.refreshAccountInfo()
                                    if (activeTab == 0) offlineTasks = manager.listOfflineTasks()
                                    else dirs = manager.listDirs(dirStack.last().first)
                                }
                            }
                        }) { Text("刷新") }
                    }

                    if (activeTab == 0) {
                        if (isLoadingTasks) {
                            Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        } else if (offlineTasks.isEmpty()) {
                            Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                                Text("暂无离线任务", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else {
                            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(offlineTasks, key = { "${it.infoHash}_${it.addTime}" }) { t ->
                                    Surface(shape = RoundedCornerShape(8.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(t.name.ifBlank { t.infoHash }, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                                Text(
                                                    "${FormatUtil.formatFileSize(t.sizeBytes)} · ${t.statusLabel}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        val currentPath = "/" + dirStack.drop(1).joinToString("/") { it.second }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (dirStack.size > 1) {
                                OutlinedButton(onClick = { dirStack = dirStack.dropLast(1) }) { Text("上一级") }
                            }
                            Text(currentPath, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Button(onClick = {
                                targetFolderInput = currentPath
                                manager.setTargetFolder(currentPath)
                                onShowMessage("已设为秒存目录：$currentPath")
                            }) { Text("选定当前目录") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = newFolderName,
                                onValueChange = { newFolderName = it },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                placeholder = { Text("在当前目录下新建文件夹...") }
                            )
                            FilledTonalButton(
                                enabled = newFolderName.isNotBlank(),
                                onClick = {
                                    scope.launch {
                                        runCatching {
                                            manager.createDir(dirStack.last().first, newFolderName.trim())
                                            newFolderName = ""
                                            dirs = manager.listDirs(dirStack.last().first)
                                            onShowMessage("新建目录成功")
                                        }.onFailure { onShowMessage("新建失败：${it.message}") }
                                    }
                                }
                            ) { Text("新建") }
                        }
                        if (isLoadingDirs) {
                            Box(Modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        } else {
                            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                items(dirs, key = { it.cid }) { d ->
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        tonalElevation = 1.dp,
                                        modifier = Modifier.fillMaxWidth().clickable {
                                            dirStack = dirStack + (d.cid to d.name)
                                        }
                                    ) {
                                        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Rounded.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                            Spacer(Modifier.width(8.dp))
                                            Text(d.name, modifier = Modifier.weight(1f))
                                            Icon(Icons.Rounded.ChevronRight, contentDescription = null)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}
