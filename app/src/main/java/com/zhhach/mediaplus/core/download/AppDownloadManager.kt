package com.zhhach.mediaplus.core.download

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.edit
import androidx.core.net.toUri
import java.io.File

enum class PublicDownloadRoot(val label: String, val envDir: String) {
    DOWNLOADS("Download 目录", Environment.DIRECTORY_DOWNLOADS),
    MUSIC("Music 目录", Environment.DIRECTORY_MUSIC)
}

class AppDownloadManager(private val appContext: Context) {

    companion object {
        private const val PREFS_NAME = "download_settings_prefs"
        private const val KEY_MUSIC_ROOT = "music_root"
        private const val KEY_MUSIC_SUBDIR = "music_subdir"
        const val DEFAULT_SUBDIR = "MediaPlus"
    }

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getMusicRoot(): PublicDownloadRoot {
        val name = prefs.getString(KEY_MUSIC_ROOT, PublicDownloadRoot.DOWNLOADS.name)
        return PublicDownloadRoot.entries.firstOrNull { it.name == name } ?: PublicDownloadRoot.DOWNLOADS
    }

    fun getMusicSubDir(): String {
        val raw = prefs.getString(KEY_MUSIC_SUBDIR, DEFAULT_SUBDIR).orEmpty()
        return sanitizeSubPath(raw).ifBlank { DEFAULT_SUBDIR }
    }

    fun updateMusicDownloadLocation(root: PublicDownloadRoot, subDir: String) {
        val cleanSub = sanitizeSubPath(subDir).ifBlank { DEFAULT_SUBDIR }
        prefs.edit {
            putString(KEY_MUSIC_ROOT, root.name)
            putString(KEY_MUSIC_SUBDIR, cleanSub)
        }
    }

    fun getMusicDownloadDisplayPath(): String {
        return "内部存储/${getMusicRoot().envDir}/${getMusicSubDir()}"
    }

    private fun sanitizeFileName(raw: String): String {
        return raw.replace(Regex("""[\\/:*?"<>|]"""), "_").trim().ifBlank { "mediaplus_file" }
    }

    private fun sanitizeSubPath(raw: String): String {
        return raw.trim()
            .replace('\\', '/')
            .split('/')
            .map { it.replace(Regex("""[:*?"<>|]"""), "").trim() }
            .filter { it.isNotBlank() && it != "." && it != ".." }
            .joinToString("/")
    }

    /**
     * Enqueues a music/media file download via system DownloadManager into the configured public folder.
     */
    fun enqueueMediaDownload(
        url: String,
        title: String,
        extension: String,
        referer: String? = null
    ): Long {
        val dm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val safeName = "${sanitizeFileName(title)}.${extension.trimStart('.')}"
        val root = getMusicRoot()
        val subDir = getMusicSubDir()
        val request = DownloadManager.Request(url.toUri())
            .setTitle(safeName)
            .setDescription("MediaPlus 正在下载...")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(true)
            .setDestinationInExternalPublicDir(root.envDir, "$subDir/$safeName")

        if (!referer.isNullOrBlank()) {
            request.addRequestHeader("Referer", referer)
        }
        return dm.enqueue(request)
    }

    /**
     * Saves LRC lyric text directly into the configured public folder.
     */
    fun saveTextToDownloads(title: String, extension: String, content: String): String {
        val safeName = "${sanitizeFileName(title)}.${extension.trimStart('.')}"
        val root = getMusicRoot()
        val subDir = getMusicSubDir()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relativePath = "${root.envDir}/$subDir"
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
            }
            val resolver = appContext.contentResolver
            val collection = if (root == PublicDownloadRoot.DOWNLOADS) {
                MediaStore.Downloads.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Files.getContentUri("external")
            }
            val uri = resolver.insert(collection, values)
                ?: throw IllegalStateException("无法创建下载文件")
            resolver.openOutputStream(uri)?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
            }
            "$relativePath/$safeName"
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(root.envDir),
                subDir
            ).apply { if (!exists()) mkdirs() }
            val file = File(dir, safeName)
            file.writeText(content, Charsets.UTF_8)
            file.absolutePath
        }
    }
}
