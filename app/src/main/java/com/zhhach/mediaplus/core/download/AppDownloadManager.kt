package com.zhhach.mediaplus.core.download

import android.app.DownloadManager
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.edit
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

enum class PublicDownloadRoot(val label: String, val envDir: String) {
    DOWNLOADS("Download 目录", Environment.DIRECTORY_DOWNLOADS),
    MUSIC("Music 目录", Environment.DIRECTORY_MUSIC)
}

@Serializable
data class DownloadedMusicRecord(
    val id: String,
    val downloadId: Long = -1L,
    val songName: String,
    val artist: String = "",
    val albumName: String = "",
    val picUrl: String = "",
    val fileName: String,
    val qualityBadge: String = "",
    val extension: String = "mp3",
    val displayPath: String = "",
    val localUri: String = "",
    val fileSizeBytes: Long = 0L,
    val downloadedAt: Long = System.currentTimeMillis()
)

enum class MusicDownloadStatus(val label: String) {
    DOWNLOADING("下载中"),
    COMPLETED("已下载"),
    FAILED("下载失败")
}

data class DownloadedMusicItem(
    val record: DownloadedMusicRecord,
    val status: MusicDownloadStatus,
    val progress: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val playableUri: String = ""
)

class AppDownloadManager(private val appContext: Context) {

    companion object {
        private const val PREFS_NAME = "download_settings_prefs"
        private const val KEY_MUSIC_ROOT = "music_root"
        private const val KEY_MUSIC_SUBDIR = "music_subdir"
        private const val KEY_MUSIC_RECORDS = "downloaded_music_records_json"
        const val DEFAULT_SUBDIR = "MediaPlus"
        private val AUDIO_EXTENSIONS = setOf("flac", "mp3", "wav", "m4a", "aac", "ogg", "ape")
    }

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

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
        val cleanExt = extension.trimStart('.').lowercase().ifBlank { "mp3" }
        val safeName = "${sanitizeFileName(title)}.$cleanExt"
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
     * Enqueues a music track and stores its metadata so it can be tracked and played offline.
     */
    fun enqueueMusicDownload(
        url: String,
        songName: String,
        artist: String,
        albumName: String,
        picUrl: String,
        displayTitle: String,
        extension: String,
        qualityBadge: String,
        referer: String? = null
    ): Long {
        val cleanExt = extension.trimStart('.').lowercase().ifBlank { "mp3" }
        val safeName = "${sanitizeFileName(displayTitle)}.$cleanExt"
        val downloadId = enqueueMediaDownload(
            url = url,
            title = displayTitle,
            extension = cleanExt,
            referer = referer
        )
        val record = DownloadedMusicRecord(
            id = "dm_$downloadId",
            downloadId = downloadId,
            songName = songName.ifBlank { displayTitle },
            artist = artist,
            albumName = albumName,
            picUrl = picUrl,
            fileName = safeName,
            qualityBadge = qualityBadge.ifBlank { cleanExt.uppercase() },
            extension = cleanExt,
            displayPath = getMusicDownloadDisplayPath(),
            downloadedAt = System.currentTimeMillis()
        )
        val current = loadMusicRecords().filterNot { it.fileName.equals(safeName, ignoreCase = true) }.toMutableList()
        current.add(0, record)
        saveMusicRecords(current)
        return downloadId
    }

    private fun loadMusicRecords(): List<DownloadedMusicRecord> {
        val raw = prefs.getString(KEY_MUSIC_RECORDS, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<DownloadedMusicRecord>>(raw)
        }.getOrDefault(emptyList())
    }

    private fun saveMusicRecords(records: List<DownloadedMusicRecord>) {
        runCatching {
            prefs.edit { putString(KEY_MUSIC_RECORDS, json.encodeToString(records)) }
        }
    }

    /**
     * Queries live DownloadManager status for tracked songs and merges any previously downloaded
     * audio files found in MediaStore/local download folders.
     */
    suspend fun getDownloadedMusicList(): List<DownloadedMusicItem> = withContext(Dispatchers.IO) {
        val dm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val storedRecords = loadMusicRecords().toMutableList()
        var recordsChanged = false

        val result = mutableListOf<DownloadedMusicItem>()
        val seenFileNames = HashSet<String>()

        val iterator = storedRecords.listIterator()
        while (iterator.hasNext()) {
            val rec = iterator.next()
            var status = MusicDownloadStatus.COMPLETED
            var progress = 1f
            var downloadedBytes = rec.fileSizeBytes
            var totalBytes = rec.fileSizeBytes
            var playableUri = rec.localUri

            if (rec.downloadId > 0L) {
                val query = DownloadManager.Query().setFilterById(rec.downloadId)
                val foundInDm = runCatching {
                    dm.query(query)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val statusCol = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                            val soFarCol = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                            val totalCol = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                            val uriCol = cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)

                            val dmStatus = if (statusCol >= 0) cursor.getInt(statusCol) else -1
                            val soFar = if (soFarCol >= 0) cursor.getLong(soFarCol).coerceAtLeast(0L) else 0L
                            val total = if (totalCol >= 0) cursor.getLong(totalCol).coerceAtLeast(0L) else 0L
                            val localUriStr = if (uriCol >= 0) cursor.getString(uriCol).orEmpty() else ""

                            downloadedBytes = soFar
                            totalBytes = if (total > 0L) total else soFar

                            when (dmStatus) {
                                DownloadManager.STATUS_PENDING,
                                DownloadManager.STATUS_RUNNING,
                                DownloadManager.STATUS_PAUSED -> {
                                    status = MusicDownloadStatus.DOWNLOADING
                                    progress = if (total > 0L) (soFar.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                                }

                                DownloadManager.STATUS_SUCCESSFUL -> {
                                    status = MusicDownloadStatus.COMPLETED
                                    progress = 1f
                                    val contentUri = runCatching {
                                        dm.getUriForDownloadedFile(rec.downloadId)?.toString()
                                    }.getOrNull().orEmpty()
                                    playableUri = contentUri.ifBlank { localUriStr }.ifBlank { rec.localUri }
                                    if (playableUri != rec.localUri || (totalBytes > 0L && totalBytes != rec.fileSizeBytes)) {
                                        iterator.set(
                                            rec.copy(
                                                localUri = playableUri,
                                                fileSizeBytes = totalBytes.coerceAtLeast(rec.fileSizeBytes)
                                            )
                                        )
                                        recordsChanged = true
                                    }
                                }

                                DownloadManager.STATUS_FAILED -> {
                                    status = MusicDownloadStatus.FAILED
                                    progress = 0f
                                }
                            }
                            true
                        } else {
                            false
                        }
                    } ?: false
                }.getOrDefault(false)

                // If DownloadManager no longer tracks this ID, fall back to checking saved URI
                if (!foundInDm && rec.localUri.isBlank()) {
                    continue
                }
            }

            if (status == MusicDownloadStatus.COMPLETED && playableUri.isNotBlank() && !isUriReadable(playableUri)) {
                // File was removed externally; skip stale entry
                iterator.remove()
                recordsChanged = true
                continue
            }

            seenFileNames.add(rec.fileName.lowercase())
            result.add(
                DownloadedMusicItem(
                    record = rec.copy(
                        localUri = playableUri,
                        fileSizeBytes = totalBytes.coerceAtLeast(rec.fileSizeBytes)
                    ),
                    status = status,
                    progress = progress,
                    downloadedBytes = downloadedBytes,
                    totalBytes = totalBytes.coerceAtLeast(rec.fileSizeBytes),
                    playableUri = playableUri
                )
            )
        }

        if (recordsChanged) {
            saveMusicRecords(storedRecords)
        }

        // Also discover audio files already saved in configured Download/Music subfolder
        val scanned = scanExistingAudioFiles(seenFileNames)
        (result + scanned).sortedByDescending { it.record.downloadedAt }
    }

    private fun scanExistingAudioFiles(seenFileNames: MutableSet<String>): List<DownloadedMusicItem> {
        val discovered = mutableListOf<DownloadedMusicItem>()
        val subDir = getMusicSubDir()
        val displayPath = getMusicDownloadDisplayPath()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collections = listOf(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            )
            val projection = arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.RELATIVE_PATH
            )
            val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
            val selectionArgs = arrayOf("%$subDir%")

            for (collection in collections) {
                runCatching {
                    appContext.contentResolver.query(
                        collection,
                        projection,
                        selection,
                        selectionArgs,
                        "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
                    )?.use { cursor ->
                        val idIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                        val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                        val modIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                        val relIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)

                        while (cursor.moveToNext()) {
                            val name = cursor.getString(nameIdx).orEmpty()
                            val ext = name.substringAfterLast('.', "").lowercase()
                            if (ext !in AUDIO_EXTENSIONS) continue
                            if (!seenFileNames.add(name.lowercase())) continue

                            val mediaId = cursor.getLong(idIdx)
                            val size = cursor.getLong(sizeIdx).coerceAtLeast(0L)
                            val dateModifiedMs = cursor.getLong(modIdx) * 1000L
                            val relPath = cursor.getString(relIdx).orEmpty().trimEnd('/')
                            val contentUri = ContentUris.withAppendedId(collection, mediaId).toString()

                            val baseName = name.substringBeforeLast('.')
                            val parts = baseName.split(" - ", limit = 2)
                            val songName = parts[0].trim().ifBlank { baseName }
                            val artist = parts.getOrNull(1)?.trim().orEmpty()

                            discovered.add(
                                DownloadedMusicItem(
                                    record = DownloadedMusicRecord(
                                        id = "ms_$mediaId",
                                        downloadId = -1L,
                                        songName = songName,
                                        artist = artist,
                                        fileName = name,
                                        qualityBadge = ext.uppercase(),
                                        extension = ext,
                                        displayPath = if (relPath.isNotBlank()) "内部存储/$relPath" else displayPath,
                                        localUri = contentUri,
                                        fileSizeBytes = size,
                                        downloadedAt = dateModifiedMs
                                    ),
                                    status = MusicDownloadStatus.COMPLETED,
                                    progress = 1f,
                                    downloadedBytes = size,
                                    totalBytes = size,
                                    playableUri = contentUri
                                )
                            )
                        }
                    }
                }
            }
        } else {
            @Suppress("DEPRECATION")
            val dirs = listOf(
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), subDir),
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), subDir)
            )
            dirs.filter { it.exists() && it.isDirectory }.forEach { dir ->
                dir.listFiles()?.forEach { file ->
                    val ext = file.extension.lowercase()
                    if (!file.isFile || ext !in AUDIO_EXTENSIONS) return@forEach
                    if (!seenFileNames.add(file.name.lowercase())) return@forEach

                    val baseName = file.nameWithoutExtension
                    val parts = baseName.split(" - ", limit = 2)
                    val songName = parts[0].trim().ifBlank { baseName }
                    val artist = parts.getOrNull(1)?.trim().orEmpty()
                    val fileUri = Uri.fromFile(file).toString()

                    discovered.add(
                        DownloadedMusicItem(
                            record = DownloadedMusicRecord(
                                id = "file_${file.absolutePath.hashCode()}",
                                downloadId = -1L,
                                songName = songName,
                                artist = artist,
                                fileName = file.name,
                                qualityBadge = ext.uppercase(),
                                extension = ext,
                                displayPath = dir.absolutePath,
                                localUri = fileUri,
                                fileSizeBytes = file.length(),
                                downloadedAt = file.lastModified()
                            ),
                            status = MusicDownloadStatus.COMPLETED,
                            progress = 1f,
                            downloadedBytes = file.length(),
                            totalBytes = file.length(),
                            playableUri = fileUri
                        )
                    )
                }
            }
        }
        return discovered
    }

    /**
     * Attempts to load a matching `.lrc` file for a downloaded track if saved in the same folder.
     */
    suspend fun readLocalLyricFor(fileName: String): String = withContext(Dispatchers.IO) {
        val lrcName = "${fileName.substringBeforeLast('.')}.lrc"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collections = listOf(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                MediaStore.Files.getContentUri("external")
            )
            for (collection in collections) {
                val found = runCatching {
                    appContext.contentResolver.query(
                        collection,
                        arrayOf(MediaStore.MediaColumns._ID),
                        "${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                        arrayOf(lrcName),
                        null
                    )?.use { c ->
                        if (c.moveToFirst()) {
                            val id = c.getLong(0)
                            val uri = ContentUris.withAppendedId(collection, id)
                            appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        } else null
                    }
                }.getOrNull()
                if (!found.isNullOrBlank()) return@withContext found
            }
            ""
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(getMusicRoot().envDir), getMusicSubDir())
            val lrcFile = File(dir, lrcName)
            if (lrcFile.exists() && lrcFile.isFile) {
                runCatching { lrcFile.readText(Charsets.UTF_8) }.getOrDefault("")
            } else ""
        }
    }

    suspend fun deleteDownloadedMusic(item: DownloadedMusicItem): Boolean = withContext(Dispatchers.IO) {
        val rec = item.record
        val updated = loadMusicRecords().filterNot { it.id == rec.id || it.fileName.equals(rec.fileName, ignoreCase = true) }
        saveMusicRecords(updated)

        var deleted = false
        if (rec.downloadId > 0L) {
            runCatching {
                val dm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                if (dm.remove(rec.downloadId) > 0) deleted = true
            }
        }
        val uriStr = item.playableUri.ifBlank { rec.localUri }
        if (uriStr.isNotBlank()) {
            runCatching {
                val uri = uriStr.toUri()
                when (uri.scheme) {
                    "content" -> {
                        if (appContext.contentResolver.delete(uri, null, null) > 0) deleted = true
                    }
                    "file" -> {
                        val f = uri.path?.let { File(it) }
                        if (f != null && f.exists() && f.delete()) deleted = true
                    }
                }
            }
        }
        deleted || true
    }

    private fun isUriReadable(uriStr: String): Boolean {
        return runCatching {
            val uri = uriStr.toUri()
            when (uri.scheme) {
                "file" -> uri.path?.let { File(it).exists() } ?: false
                "content" -> appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
                else -> true
            }
        }.getOrDefault(false)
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
            @Suppress("DEPRECATION")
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
