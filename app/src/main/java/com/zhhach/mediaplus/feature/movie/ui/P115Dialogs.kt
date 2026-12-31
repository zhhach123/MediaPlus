package com.zhhach.mediaplus.feature.movie.ui

import android.graphics.BitmapFactory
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zhhach.mediaplus.core.cloud.P115AccountState
import com.zhhach.mediaplus.core.cloud.P115CloudManager
import com.zhhach.mediaplus.core.cloud.P115DirItem
import com.zhhach.mediaplus.core.cloud.P115OfflineTask
import com.zhhach.mediaplus.core.cloud.P115QrApp
import com.zhhach.mediaplus.core.cloud.P115QrPollResult
import com.zhhach.mediaplus.core.cloud.P115QrSession
import com.zhhach.mediaplus.core.util.FormatUtil
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Unified 115 Cloud dialog:
 * - If not logged in: native QR code login + optional Cookie login
 * - If logged in: account quota, target offline save folder picker (with subfolder browsing & creation),
 *   and recent 115 offline ("秒存") task status
 */
@Composable
fun P115CloudDialog(
    manager: P115CloudManager,
    onDismiss: () -> Unit,
    onLoginSuccess: () -> Unit = {}
) {
    val account by manager.accountState.collectAsState()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 640.dp)
        ) {
            if (!account.isLoggedIn) {
                P115QrLoginContent(
                    manager = manager,
                    onDismiss = onDismiss,
                    onLoggedIn = onLoginSuccess
                )
            } else {
                P115AccountAndFolderContent(
                    manager = manager,
                    account = account,
                    onDismiss = onDismiss
                )
            }
        }
    }
}

@Composable
private fun P115QrLoginContent(
    manager: P115CloudManager,
    onDismiss: () -> Unit,
    onLoggedIn: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedApp by remember { mutableStateOf(P115QrApp.ALIPAY_MINI) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var session by remember { mutableStateOf<P115QrSession?>(null) }
    var isLoadingQr by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("正在生成 115 登录二维码...") }
    var errorText by remember { mutableStateOf<String?>(null) }

    var showCookieInput by remember { mutableStateOf(false) }
    var cookieInput by remember { mutableStateOf("") }
    var isVerifyingCookie by remember { mutableStateOf(false) }

    // Fetch QR session and poll automatically
    LaunchedEffect(selectedApp, refreshKey) {
        isLoadingQr = true
        errorText = null
        session = null
        statusText = "正在生成 ${selectedApp.label} 扫码通道..."

        val started = runCatching { manager.qrStart(selectedApp) }
        isLoadingQr = false
        val activeSession = started.getOrNull()
        if (activeSession == null) {
            errorText = started.exceptionOrNull()?.localizedMessage ?: "获取二维码失败，请切换通道或重试"
            return@LaunchedEffect
        }
        session = activeSession
        statusText = "请使用 115 App 扫码登录（当前通道：${selectedApp.label}）"

        while (true) {
            delay(2_000L)
            when (val res = manager.qrPoll(activeSession)) {
                P115QrPollResult.Waiting -> Unit
                P115QrPollResult.Scanned -> {
                    statusText = "已扫码，请在手机上点击确认登录..."
                }
                is P115QrPollResult.Confirmed -> {
                    Toast.makeText(
                        context,
                        "115 绑定成功：${res.account.userName.ifBlank { res.account.userId }}",
                        Toast.LENGTH_SHORT
                    ).show()
                    onLoggedIn()
                    break
                }
                P115QrPollResult.Expired -> {
                    errorText = "二维码已过期，请点击刷新重新生成"
                    break
                }
                P115QrPollResult.Cancelled -> {
                    errorText = "已取消扫码登录，可点击刷新重试"
                    break
                }
                is P115QrPollResult.Error -> {
                    errorText = res.message
                    break
                }
            }
        }
    }

    val qrBitmap = remember(session) {
        session?.pngBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }

    Column(
        modifier = Modifier
            .padding(18.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.QrCode2, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("绑定 115 网盘", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = "关闭")
            }
        }

        Text(
            text = "原生直连 115 离线接口，无需部署 CloudDrive2，磁力搜索页可一键离线秒存到指定文件夹。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(10.dp))

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(P115QrApp.entries) { appOption ->
                FilterChip(
                    selected = selectedApp == appOption,
                    onClick = { selectedApp = appOption },
                    label = { Text(appOption.label) }
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // QR Code Box
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color.White,
            tonalElevation = 2.dp,
            modifier = Modifier.size(216.dp)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(12.dp)) {
                when {
                    isLoadingQr -> CircularProgressIndicator()
                    qrBitmap != null -> Image(
                        bitmap = qrBitmap,
                        contentDescription = "115 登录二维码",
                        modifier = Modifier.size(192.dp)
                    )
                    else -> Text(
                        text = "二维码加载失败",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.DarkGray
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = errorText ?: statusText,
            style = MaterialTheme.typography.bodySmall,
            color = if (errorText != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
        )

        Spacer(modifier = Modifier.height(10.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilledTonalButton(onClick = { refreshKey++ }) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("刷新二维码")
            }
            TextButton(onClick = { showCookieInput = !showCookieInput }) {
                Text(if (showCookieInput) "收起 Cookie" else "手动粘贴 Cookie")
            }
        }

        if (showCookieInput) {
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = cookieInput,
                onValueChange = { cookieInput = it },
                label = { Text("115 Cookie (UID=...; CID=...; SEID=...)") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                enabled = cookieInput.isNotBlank() && !isVerifyingCookie,
                onClick = {
                    scope.launch {
                        isVerifyingCookie = true
                        runCatching { manager.loginWithCookie(cookieInput) }
                            .onSuccess { acc ->
                                Toast.makeText(
                                    context,
                                    "115 登录成功：${acc.userName.ifBlank { acc.userId }}",
                                    Toast.LENGTH_SHORT
                                ).show()
                                onLoggedIn()
                            }
                            .onFailure { err ->
                                errorText = err.localizedMessage ?: "Cookie 校验失败"
                            }
                        isVerifyingCookie = false
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (isVerifyingCookie) "正在验证 Cookie..." else "使用 Cookie 登录")
            }
        }
    }
}

@Composable
private fun P115AccountAndFolderContent(
    manager: P115CloudManager,
    account: P115AccountState,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Directory browser state
    val pathStack = remember { mutableStateListOf("0" to "根目录") }
    var dirs by remember { mutableStateOf<List<P115DirItem>>(emptyList()) }
    var isLoadingDirs by remember { mutableStateOf(false) }
    var dirError by remember { mutableStateOf<String?>(null) }

    var showCreateDirDialog by remember { mutableStateOf(false) }
    var showTasksTab by remember { mutableStateOf(false) }
    var offlineTasks by remember { mutableStateOf<List<P115OfflineTask>>(emptyList()) }
    var isLoadingTasks by remember { mutableStateOf(false) }

    val currentCid = pathStack.last().first
    val currentBrowsePath = remember(pathStack.toList()) {
        val names = pathStack.drop(1).map { it.second }
        if (names.isEmpty()) "/" else "/" + names.joinToString("/")
    }

    fun reloadDirs(cid: String) {
        scope.launch {
            isLoadingDirs = true
            dirError = null
            runCatching { manager.listDirs(cid) }
                .onSuccess { dirs = it }
                .onFailure { dirError = it.localizedMessage ?: "读取目录失败" }
            isLoadingDirs = false
        }
    }

    fun reloadTasks() {
        scope.launch {
            isLoadingTasks = true
            runCatching { manager.listOfflineTasks(1) }
                .onSuccess { offlineTasks = it }
                .onFailure {
                    Toast.makeText(context, it.localizedMessage ?: "读取离线任务失败", Toast.LENGTH_SHORT).show()
                }
            isLoadingTasks = false
        }
    }

    LaunchedEffect(Unit) {
        runCatching { manager.refreshAccountInfo() }
        reloadDirs("0")
    }

    Column(modifier = Modifier.padding(16.dp)) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.CloudDone, contentDescription = null, tint = Color(0xFF2E7D32))
                Column {
                    Text(
                        text = account.userName.ifBlank { "115 用户 ${account.userId}" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = buildString {
                            append("秒存目录：${account.targetFolder}")
                            if (account.spaceRemain.isNotBlank()) {
                                append(" · 剩余 ${account.spaceRemain}")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row {
                IconButton(onClick = {
                    manager.logout()
                    Toast.makeText(context, "已解绑 115 账号", Toast.LENGTH_SHORT).show()
                }) {
                    Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = "退出登录")
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭")
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Switch between Folder Picker and Offline Tasks
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = !showTasksTab,
                onClick = { showTasksTab = false },
                label = { Text("离线保存目录") }
            )
            FilterChip(
                selected = showTasksTab,
                onClick = {
                    showTasksTab = true
                    reloadTasks()
                },
                label = { Text("最近离线任务") }
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider()
        Spacer(modifier = Modifier.height(8.dp))

        if (!showTasksTab) {
            // Current browse path bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    if (pathStack.size > 1) {
                        IconButton(
                            onClick = {
                                pathStack.removeAt(pathStack.lastIndex)
                                reloadDirs(pathStack.last().first)
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "上级目录", modifier = Modifier.size(18.dp))
                        }
                    }
                    Text(
                        text = currentBrowsePath,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = { showCreateDirDialog = true }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.CreateNewFolder, contentDescription = "新建文件夹", modifier = Modifier.size(19.dp))
                    }
                    IconButton(onClick = { reloadDirs(currentCid) }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新目录", modifier = Modifier.size(19.dp))
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 300.dp)
            ) {
                when {
                    isLoadingDirs -> Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    }
                    dirError != null -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        Text(dirError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    dirs.isEmpty() -> Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                        Text("此目录暂无子文件夹", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(dirs, key = { it.cid }) { dir ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                        RoundedCornerShape(10.dp)
                                    )
                                    .clickable {
                                        pathStack.add(dir.cid to dir.name)
                                        reloadDirs(dir.cid)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.Folder,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = dir.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        manager.setTargetFolder(P115AccountState.DEFAULT_TARGET_FOLDER)
                        Toast.makeText(context, "已恢复默认目录 /MediaPlus（秒存时自动创建）", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text("默认 /MediaPlus", maxLines = 1)
                }
                Button(
                    onClick = {
                        manager.setTargetFolder(currentBrowsePath)
                        Toast.makeText(context, "已设为 115 秒存目录：$currentBrowsePath", Toast.LENGTH_SHORT).show()
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("选定当前目录", maxLines = 1)
                }
            }
        } else {
            // Recent offline tasks view
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 200.dp, max = 340.dp)
            ) {
                when {
                    isLoadingTasks -> Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    }
                    offlineTasks.isEmpty() -> Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                        Text("暂无 115 离线任务", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(offlineTasks, key = { "${it.infoHash}-${it.addTime}" }) { task ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                tonalElevation = 1.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = task.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = if (task.sizeBytes > 0L) FormatUtil.formatFileSize(task.sizeBytes) else "",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = task.statusLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (task.status == 2 || task.percentDone >= 100f) {
                                                Color(0xFF2E7D32)
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            }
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

    if (showCreateDirDialog) {
        var newFolderName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateDirDialog = false },
            title = { Text("新建 115 文件夹") },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    label = { Text("文件夹名称（在 $currentBrowsePath 下）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = newFolderName.isNotBlank(),
                    onClick = {
                        val name = newFolderName.trim()
                        showCreateDirDialog = false
                        scope.launch {
                            runCatching { manager.createDir(currentCid, name) }
                                .onSuccess {
                                    Toast.makeText(context, "已创建文件夹「$name」", Toast.LENGTH_SHORT).show()
                                    reloadDirs(currentCid)
                                }
                                .onFailure { err ->
                                    Toast.makeText(context, err.localizedMessage ?: "创建失败", Toast.LENGTH_SHORT).show()
                                }
                        }
                    }
                ) {
                    Text("创建")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDirDialog = false }) { Text("取消") }
            }
        )
    }
}
