package com.zhhach.mediaplus.core.update

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.zhhach.mediaplus.MediaPlusApp
import com.zhhach.mediaplus.core.util.FormatUtil
import kotlinx.coroutines.launch

@Composable
fun AppUpdateHost() {
    val context = LocalContext.current
    val updateManager = MediaPlusApp.getInstance().pgyerUpdateManager
    val state by updateManager.state.collectAsState()
    val scope = rememberCoroutineScope()

    // Trigger install automatically as soon as APK download finishes
    LaunchedEffect(state) {
        if (state is UpdateUiState.ReadyToInstall) {
            val (_, apkFile) = state as UpdateUiState.ReadyToInstall
            val launched = updateManager.installApk(context, apkFile)
            if (!launched) {
                Toast.makeText(context, "请先允许「安装未知应用」权限，再返回点击安装", Toast.LENGTH_LONG).show()
            }
        }
    }

    when (val current = state) {
        UpdateUiState.Idle -> Unit

        UpdateUiState.Checking -> {
            AlertDialog(
                onDismissRequest = { updateManager.dismiss() },
                title = { Text("检查更新") },
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text("正在查询最新版本...")
                    }
                },
                confirmButton = {
                    TextButton(onClick = { updateManager.dismiss() }) { Text("取消") }
                }
            )
        }

        is UpdateUiState.Available -> {
            val info = current.info
            AlertDialog(
                onDismissRequest = {
                    if (!info.needForceUpdate) updateManager.dismiss()
                },
                title = { Text("发现新版本 v${info.versionName}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (info.fileSizeBytes > 0L) {
                            Text(
                                text = "安装包大小: ${FormatUtil.formatFileSize(info.fileSizeBytes)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = info.updateDescription,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (info.landingPageUrl.isNotBlank()) {
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, info.landingPageUrl.toUri()))
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("在浏览器打开下载页")
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = { scope.launch { updateManager.downloadApk(info) } }) {
                        Text("立即更新")
                    }
                },
                dismissButton = {
                    if (!info.needForceUpdate) {
                        TextButton(onClick = { updateManager.dismiss() }) { Text("稍后再说") }
                    }
                }
            )
        }

        is UpdateUiState.Downloading -> {
            AlertDialog(
                onDismissRequest = { /* Keep visible during download */ },
                title = { Text("正在下载 v${current.info.versionName}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (current.totalBytes > 0L) {
                            LinearProgressIndicator(
                                progress = { current.progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = "${(current.progress * 100).toInt()}%  (${FormatUtil.formatFileSize(current.downloadedBytes)} / ${FormatUtil.formatFileSize(current.totalBytes)})",
                                style = MaterialTheme.typography.bodySmall
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = "已下载 ${FormatUtil.formatFileSize(current.downloadedBytes)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                },
                confirmButton = {}
            )
        }

        is UpdateUiState.ReadyToInstall -> {
            AlertDialog(
                onDismissRequest = {
                    if (!current.info.needForceUpdate) updateManager.dismiss()
                },
                title = { Text("安装包下载完成") },
                text = {
                    Text("新版本 v${current.info.versionName} 已就绪。如未自动弹出安装界面，请允许「安装未知应用」后点击立即安装。")
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val launched = updateManager.installApk(context, current.apkFile)
                            if (!launched) {
                                Toast.makeText(context, "请授权「安装未知应用」后再次点击安装", Toast.LENGTH_LONG).show()
                            }
                        }
                    ) {
                        Text("立即安装")
                    }
                },
                dismissButton = {
                    if (!current.info.needForceUpdate) {
                        TextButton(onClick = { updateManager.dismiss() }) { Text("关闭") }
                    }
                }
            )
        }

        is UpdateUiState.UpToDate -> {
            AlertDialog(
                onDismissRequest = { updateManager.dismiss() },
                title = { Text("已是最新版本") },
                text = {
                    Text("当前版本 v${current.currentVersionName} (Build ${current.currentVersionCode}) 已是最新。")
                },
                confirmButton = {
                    TextButton(onClick = { updateManager.dismiss() }) { Text("知道了") }
                }
            )
        }

        is UpdateUiState.Error -> {
            AlertDialog(
                onDismissRequest = { updateManager.dismiss() },
                title = { Text("更新提示") },
                text = { Text(current.message, color = MaterialTheme.colorScheme.error) },
                confirmButton = {
                    TextButton(onClick = { updateManager.dismiss() }) { Text("关闭") }
                }
            )
        }
    }
}
