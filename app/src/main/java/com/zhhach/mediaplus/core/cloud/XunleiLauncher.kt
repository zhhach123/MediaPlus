package com.zhhach.mediaplus.core.cloud

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.util.Base64
import android.widget.Toast
import androidx.core.net.toUri
import com.zhhach.mediaplus.feature.movie.model.MagnetUtils

/**
 * Launches the official Xunlei Android App directly with a magnet link so users can trigger
 * Xunlei's native cloud-save ("保存到迅雷云盘 / 秒存") without risking third-party API kick-off
 * or captcha blocks.
 */
object XunleiLauncher {

    private val XUNLEI_PACKAGES = listOf(
        "com.xunlei.downloadprovider", // 迅雷 App
        "com.xunlei.browser"           // 迅雷浏览器 / 云盘
    )

    fun openMagnetInXunlei(context: Context, magnetUri: String, title: String = "") {
        val hash = MagnetUtils.extractInfoHash(magnetUri)
        val cleanMagnet = if (hash.isNotBlank()) "magnet:?xt=urn:btih:$hash" else magnetUri.trim()

        // Always copy magnet to clipboard first so Xunlei's built-in clipboard watcher catches it too
        runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText(title.ifBlank { "magnet" }, cleanMagnet))
        }

        // 1. Try explicit magnet:// Intent targeted at installed Xunlei packages
        for (pkg in XUNLEI_PACKAGES) {
            val magnetIntent = Intent(Intent.ACTION_VIEW, cleanMagnet.toUri()).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(magnetIntent) }.isSuccess) {
                Toast.makeText(context, "已唤起迅雷，可直接点「保存到云盘 / 秒存」", Toast.LENGTH_SHORT).show()
                return
            }

            // 2. Fallback to thunder:// URI scheme for Xunlei builds that bind thunder:// directly
            val thunderUri = encodeThunderUri(cleanMagnet)
            val thunderIntent = Intent(Intent.ACTION_VIEW, thunderUri.toUri()).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(thunderIntent) }.isSuccess) {
                Toast.makeText(context, "已唤起迅雷云盘，可直接秒存", Toast.LENGTH_SHORT).show()
                return
            }

            // 3. Fallback to launching Xunlei main screen (its clipboard monitor pops up cloud-save)
            val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (launchIntent != null && runCatching { context.startActivity(launchIntent) }.isSuccess) {
                Toast.makeText(context, "已复制磁力并打开迅雷，点击弹窗即可秒存云盘", Toast.LENGTH_LONG).show()
                return
            }
        }

        // 4. Xunlei not installed: try system magnet handler chooser
        val fallback = Intent(Intent.ACTION_VIEW, cleanMagnet.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(fallback, "选择网盘 / 迅雷打开磁力").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(chooser) }.isSuccess) {
            Toast.makeText(context, "未检测到迅雷 App，已复制磁力并打开系统选择框", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "未检测到迅雷 App，已复制磁力链接，安装迅雷后打开即可秒存", Toast.LENGTH_LONG).show()
        }
    }

    private fun encodeThunderUri(url: String): String {
        val raw = "AA${url}ZZ".toByteArray(Charsets.UTF_8)
        val b64 = Base64.encodeToString(raw, Base64.NO_WRAP)
        return "thunder://$b64"
    }
}
