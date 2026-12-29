package com.zhhach.mediaplus.core.download

import android.app.DownloadManager
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.edit
import androidx.core.net.toUri
import com.zhhach.mediaplus.core.network.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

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

private data class ActiveSafDownload(
    val status: MusicDownloadStatus,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val progress: Float = 0f,
    val docUri: String = ""
)

class AppDownloadManager(private val appContext: Context) {

    companion object {
        private const val PREFS_NAME = "download_settings_prefs"
        private const val KEY_MUSIC_ROOT = "music_root"
        private const val KEY_MUSIC_SUBDIR = "music_subdir"
        private const val KEY_CUSTOM_TREE_URI = "music_custom_tree_uri"
        private const val KEY_MUSIC_RECORDS = "downloaded_music_records_json"
        const val DEFAULT_SUBDIR = "MediaPlus"
        private val AUDIO_EXTENSIONS = setOf("flac", "mp3", "wav", "m4a", "aac", "ogg", "ape")

        fun formatTreeUriDisplayPath(treeUri: Uri): String {
            val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }
                .getOrNull()
                .orEmpty()
            if (docId.isBlank()) return treeUri.toString()
            val parts = docId.split(":", limit = 2)
            val volume = parts.getOrNull(0).orEmpty()
            val relPath = parts.getOrNull(1).orEmpty().trim('/')
            val volumeLabel = when {
                volume.equals("primary", ignoreCase = true) -> "内部存储"
                volume.equals("home", ignoreCase = true) -> "内部存储/Documents"
                volume.isNotBlank() -> "SD卡 ($volume)"
                else -> "自定义目录"
            }
            return if (relPath.isBlank()) volumeLabel else "$volumeLabel/$relPath"
        }
    }

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeSafDownloads = ConcurrentHashMap<String, ActiveSafDownload>()
    private val recordsLock = Any()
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

    fun getCustomFolderUri(): Uri? {
        val raw = prefs.getString(KEY_CUSTOM_TREE_URI, null)?.trim().orEmpty()
        if (raw.isBlank()) return null
        return runCatching { raw.toUri() }.getOrNull()
    }

    fun hasCustomFolder(): Boolean = getCustomFolderUri() != null

    /**
     * Persists a user-selected SAF directory (supports both internal storage and removable SD card).
     */
    fun setCustomFolderUri(treeUri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(treeUri, flags)
        }
        prefs.edit { putString(KEY_CUSTOM_TREE_URI, treeUri.toString()) }
    }

    fun clearCustomFolderUri() {
        prefs.edit { remove(KEY_CUSTOM_TREE_URI) }
    }

    fun updateMusicDownloadLocation(root: PublicDownloadRoot, subDir: String) {
        val cleanSub = sanitizeSubPath(subDir).ifBlank { DEFAULT_SUBDIR }
        prefs.edit {
            putString(KEY_MUSIC_ROOT, root.name)
            putString(KEY_MUSIC_SUBDIR, cleanSub)
            remove(KEY_CUSTOM_TREE_URI)
        }
    }

    fun getMusicDownloadDisplayPath(): String {
        val customUri = getCustomFolderUri()
        if (customUri != null) {
            return formatTreeUriDisplayPath(customUri)
        }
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

    private fun guessAudioMimeType(extension: String): String {
        return when (extension.lowercase()) {
            "flac" -> "audio/flac"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "m4a", "aac" -> "audio/mp4"
            "ogg" -> "audio/ogg"
            else -> "audio/*"
        }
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
     * Automatically writes directly via SAF when a custom folder / SD card is configured.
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
        val customTreeUri = getCustomFolderUri()

        if (customTreeUri != null) {
            val recordId = "saf_${System.currentTimeMillis()}"
            val displayPath = formatTreeUriDisplayPath(customTreeUri)
            val record = DownloadedMusicRecord(
                id = recordId,
                downloadId = -1L,
                songName = songName.ifBlank { displayTitle },
                artist = artist,
                albumName = albumName,
                picUrl = picUrl,
                fileName = safeName,
                qualityBadge = qualityBadge.ifBlank { cleanExt.uppercase() },
                extension = cleanExt,
                displayPath = displayPath,
                downloadedAt = System.currentTimeMillis()
            )
            val current = loadMusicRecords()
                .filterNot { it.fileName.equals(safeName, ignoreCase = true) }
                .toMutableList()
            current.add(0, record)
            saveMusicRecords(current)

            activeSafDownloads[recordId] = ActiveSafDownload(status = MusicDownloadStatus.DOWNLOADING)
            startSafAudioDownload(
                recordId = recordId,
                treeUri = customTreeUri,
                url = url,
                fileName = safeName,
                mimeType = guessAudioMimeType(cleanExt),
                referer = referer
            )
            return -1L
        }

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
        val current = loadMusicRecords()
            .filterNot { it.fileName.equals(safeName, ignoreCase = true) }
            .toMutableList()
        current.add(0, record)
        saveMusicRecords(current)
        return downloadId
    }

    /**
     * Synchronously downloads a music track to local storage (SAF custom folder or public storage)
     * and returns the completed [DownloadedMusicItem] with a valid local playable URI, or null on failure.
     * Used by batch playlist import so local playlists only contain already-downloaded local files.
     */
    suspend fun downloadMusicAndAwait(
        url: String,
        songName: String,
        artist: String,
        albumName: String,
        picUrl: String,
        displayTitle: String,
        extension: String,
        qualityBadge: String,
        referer: String? = null
    ): DownloadedMusicItem? = withContext(Dispatchers.IO) {
        val cleanExt = extension.trimStart('.').lowercase().ifBlank { "mp3" }
        val safeName = "${sanitizeFileName(displayTitle)}.$cleanExt"
        val mimeType = guessAudioMimeType(cleanExt)
        val cleanSongName = songName.ifBlank { displayTitle }
        val cleanQuality = qualityBadge.ifBlank { cleanExt.uppercase() }
        val customTreeUri = getCustomFolderUri()

        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", HttpClient.DEFAULT_USER_AGENT)
        if (!referer.isNullOrBlank()) {
            reqBuilder.header("Referer", referer)
        }

        if (customTreeUri != null) {
            var createdDocUri: Uri? = null
            return@withContext try {
                val treeDocId = DocumentsContract.getTreeDocumentId(customTreeUri)
                val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(customTreeUri, treeDocId)
                findChildDocumentUri(customTreeUri, safeName)?.let { oldUri ->
                    runCatching { DocumentsContract.deleteDocument(appContext.contentResolver, oldUri) }
                }
                val docUri = DocumentsContract.createDocument(
                    appContext.contentResolver,
                    parentDocUri,
                    mimeType,
                    safeName
                ) ?: return@withContext null
                createdDocUri = docUri

                var copied = 0L
                HttpClient.client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                    val body = resp.body
                    appContext.contentResolver.openOutputStream(docUri, "w")?.use { out ->
                        body.byteStream().use { input ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buffer)
                                if (read <= 0) break
                                out.write(buffer, 0, read)
                                copied += read
                            }
                            out.flush()
                        }
                    } ?: throw IOException("无法写入目标文件流")
                }

                if (copied <= 0L) throw IOException("下载内容为空")
                val docUriStr = docUri.toString()
                val record = DownloadedMusicRecord(
                    id = "saf_${System.currentTimeMillis()}_${safeName.hashCode().toUInt().toString(16)}",
                    downloadId = -1L,
                    songName = cleanSongName,
                    artist = artist,
                    albumName = albumName,
                    picUrl = picUrl,
                    fileName = safeName,
                    qualityBadge = cleanQuality,
                    extension = cleanExt,
                    displayPath = formatTreeUriDisplayPath(customTreeUri),
                    localUri = docUriStr,
                    fileSizeBytes = copied,
                    downloadedAt = System.currentTimeMillis()
                )
                upsertMusicRecord(record)
                DownloadedMusicItem(
                    record = record,
                    status = MusicDownloadStatus.COMPLETED,
                    progress = 1f,
                    downloadedBytes = copied,
                    totalBytes = copied,
                    playableUri = docUriStr
                )
            } catch (ce: CancellationException) {
                createdDocUri?.let { uri ->
                    runCatching { DocumentsContract.deleteDocument(appContext.contentResolver, uri) }
                }
                throw ce
            } catch (_: Exception) {
                createdDocUri?.let { uri ->
                    runCatching { DocumentsContract.deleteDocument(appContext.contentResolver, uri) }
                }
                null
            }
        }

        val root = getMusicRoot()
        val subDir = getMusicSubDir()
        val displayPath = getMusicDownloadDisplayPath()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var insertedUri: Uri? = null
            return@withContext try {
                val collection = if (root == PublicDownloadRoot.MUSIC) {
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                } else {
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI
                }
                val relPath = "${root.envDir}/$subDir"
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                    if (root == PublicDownloadRoot.MUSIC) {
                        put(MediaStore.Audio.Media.TITLE, cleanSongName)
                        if (artist.isNotBlank()) put(MediaStore.Audio.Media.ARTIST, artist)
                        if (albumName.isNotBlank()) put(MediaStore.Audio.Media.ALBUM, albumName)
                    }
                }
                val uri = appContext.contentResolver.insert(collection, values) ?: return@withContext null
                insertedUri = uri

                var copied = 0L
                HttpClient.client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                    val body = resp.body
                    appContext.contentResolver.openOutputStream(uri, "w")?.use { out ->
                        body.byteStream().use { input ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buffer)
                                if (read <= 0) break
                                out.write(buffer, 0, read)
                                copied += read
                            }
                            out.flush()
                        }
                    } ?: throw IOException("无法写入目标文件流")
                }

                if (copied <= 0L) throw IOException("下载内容为空")
                val doneValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                appContext.contentResolver.update(uri, doneValues, null, null)

                val uriStr = uri.toString()
                val record = DownloadedMusicRecord(
                    id = "local_${System.currentTimeMillis()}_${safeName.hashCode().toUInt().toString(16)}",
                    downloadId = -1L,
                    songName = cleanSongName,
                    artist = artist,
                    albumName = albumName,
                    picUrl = picUrl,
                    fileName = safeName,
                    qualityBadge = cleanQuality,
                    extension = cleanExt,
                    displayPath = displayPath,
                    localUri = uriStr,
                    fileSizeBytes = copied,
                    downloadedAt = System.currentTimeMillis()
                )
                upsertMusicRecord(record)
                DownloadedMusicItem(
                    record = record,
                    status = MusicDownloadStatus.COMPLETED,
                    progress = 1f,
                    downloadedBytes = copied,
                    totalBytes = copied,
                    playableUri = uriStr
                )
            } catch (ce: CancellationException) {
                insertedUri?.let { uri ->
                    runCatching { appContext.contentResolver.delete(uri, null, null) }
                }
                throw ce
            } catch (_: Exception) {
                insertedUri?.let { uri ->
                    runCatching { appContext.contentResolver.delete(uri, null, null) }
                }
                null
            }
        } else {
            var targetFile: File? = null
            return@withContext try {
                @Suppress("DEPRECATION")
                val baseDir = Environment.getExternalStoragePublicDirectory(root.envDir)
                val dir = File(baseDir, subDir)
                if (!dir.exists()) dir.mkdirs()
                val file = File(dir, safeName)
                targetFile = file

                var copied = 0L
                HttpClient.client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                    val body = resp.body
                    file.outputStream().use { out ->
                        body.byteStream().use { input ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buffer)
                                if (read <= 0) break
                                out.write(buffer, 0, read)
                                copied += read
                            }
                            out.flush()
                        }
                    }
                }
                if (copied <= 0L) throw IOException("下载内容为空")
                runCatching {
                    MediaScannerConnection.scanFile(appContext, arrayOf(file.absolutePath), arrayOf(mimeType), null)
                }
                val fileUriStr = Uri.fromFile(file).toString()
                val record = DownloadedMusicRecord(
                    id = "local_${System.currentTimeMillis()}_${safeName.hashCode().toUInt().toString(16)}",
                    downloadId = -1L,
                    songName = cleanSongName,
                    artist = artist,
                    albumName = albumName,
                    picUrl = picUrl,
                    fileName = safeName,
                    qualityBadge = cleanQuality,
                    extension = cleanExt,
                    displayPath = displayPath,
                    localUri = fileUriStr,
                    fileSizeBytes = copied,
                    downloadedAt = System.currentTimeMillis()
                )
                upsertMusicRecord(record)
                DownloadedMusicItem(
                    record = record,
                    status = MusicDownloadStatus.COMPLETED,
                    progress = 1f,
                    downloadedBytes = copied,
                    totalBytes = copied,
                    playableUri = fileUriStr
                )
            } catch (ce: CancellationException) {
                targetFile?.let { runCatching { it.delete() } }
                throw ce
            } catch (_: Exception) {
                targetFile?.let { runCatching { it.delete() } }
                null
            }
        }
    }

    private fun upsertMusicRecord(record: DownloadedMusicRecord) {
        synchronized(recordsLock) {
            val current = loadMusicRecords()
                .filterNot { it.fileName.equals(record.fileName, ignoreCase = true) }
                .toMutableList()
            current.add(0, record)
            saveMusicRecords(current)
        }
    }

    private fun startSafAudioDownload(
        recordId: String,
        treeUri: Uri,
        url: String,
        fileName: String,
        mimeType: String,
        referer: String?
    ) {
        downloadScope.launch {
            var createdDocUri: Uri? = null
            try {
                val resolver = appContext.contentResolver
                val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(
                    treeUri,
                    DocumentsContract.getTreeDocumentId(treeUri)
                )
                // Remove existing file with the same name to prevent "(1)" duplicates
                findChildDocumentUri(treeUri, fileName)?.let { existing ->
                    runCatching { DocumentsContract.deleteDocument(resolver, existing) }
                }

                val docUri = DocumentsContract.createDocument(resolver, parentDocUri, mimeType, fileName)
                    ?: throw IOException("无法在所选目录创建文件，请重新授权下载目录")
                createdDocUri = docUri

                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("User-Agent", HttpClient.DEFAULT_USER_AGENT)
                if (!referer.isNullOrBlank()) {
                    reqBuilder.header("Referer", referer)
                }

                HttpClient.client.newCall(reqBuilder.build()).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code}")
                    }
                    val body = response.body
                    val total = body.contentLength().coerceAtLeast(0L)
                    var copied = 0L

                    resolver.openOutputStream(docUri, "w")?.use { out ->
                        body.byteStream().use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                out.write(buffer, 0, read)
                                copied += read
                                val prog = if (total > 0L) (copied.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                                activeSafDownloads[recordId] = ActiveSafDownload(
                                    status = MusicDownloadStatus.DOWNLOADING,
                                    downloadedBytes = copied,
                                    totalBytes = if (total > 0L) total else copied,
                                    progress = prog,
                                    docUri = docUri.toString()
                                )
                            }
                            out.flush()
                        }
                    } ?: throw IOException("无法写入目标文件流")

                    val finalSize = copied.coerceAtLeast(total)
                    val docUriStr = docUri.toString()
                    activeSafDownloads[recordId] = ActiveSafDownload(
                        status = MusicDownloadStatus.COMPLETED,
                        downloadedBytes = finalSize,
                        totalBytes = finalSize,
                        progress = 1f,
                        docUri = docUriStr
                    )
                    val updated = loadMusicRecords().map { r ->
                        if (r.id == recordId) r.copy(localUri = docUriStr, fileSizeBytes = finalSize) else r
                    }
                    saveMusicRecords(updated)
                }
            } catch (_: Exception) {
                createdDocUri?.let { uri ->
                    runCatching { DocumentsContract.deleteDocument(appContext.contentResolver, uri) }
                }
                activeSafDownloads[recordId] = ActiveSafDownload(status = MusicDownloadStatus.FAILED)
            }
        }
    }

    private fun findChildDocumentUri(treeUri: Uri, targetDisplayName: String): Uri? {
        val resolver = appContext.contentResolver
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri,
            DocumentsContract.getTreeDocumentId(treeUri)
        )
        return runCatching {
            resolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME
                ),
                null,
                null,
                null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    val name = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else ""
                    if (name.equals(targetDisplayName, ignoreCase = true) && idCol >= 0) {
                        val docId = cursor.getString(idCol)
                        return@use DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    }
                }
                null
            }
        }.getOrNull()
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
     * Queries live DownloadManager / SAF download status for tracked songs and merges any
     * previously downloaded audio files found in MediaStore or the configured SAF/SD folder.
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

            val safActive = activeSafDownloads[rec.id]
            if (safActive != null) {
                status = safActive.status
                progress = safActive.progress
                downloadedBytes = safActive.downloadedBytes
                totalBytes = safActive.totalBytes.coerceAtLeast(rec.fileSizeBytes)
                if (safActive.docUri.isNotBlank()) {
                    playableUri = safActive.docUri
                }
                if (status == MusicDownloadStatus.COMPLETED) {
                    activeSafDownloads.remove(rec.id)
                }
            } else if (rec.downloadId > 0L) {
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

                if (!foundInDm && rec.localUri.isBlank()) {
                    continue
                }
            } else if (rec.localUri.isBlank()) {
                // Stale unfinished SAF record from an earlier killed session
                iterator.remove()
                recordsChanged = true
                continue
            }

            if (status == MusicDownloadStatus.COMPLETED && playableUri.isNotBlank() && !isUriReadable(playableUri)) {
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

        val scanned = scanExistingAudioFiles(seenFileNames)
        (result + scanned).sortedByDescending { it.record.downloadedAt }
    }

    private fun scanExistingAudioFiles(seenFileNames: MutableSet<String>): List<DownloadedMusicItem> {
        val discovered = mutableListOf<DownloadedMusicItem>()

        // 1. Scan custom SAF / SD card folder if configured
        getCustomFolderUri()?.let { treeUri ->
            val displayPath = formatTreeUriDisplayPath(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri,
                DocumentsContract.getTreeDocumentId(treeUri)
            )
            runCatching {
                appContext.contentResolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_SIZE,
                        DocumentsContract.Document.COLUMN_LAST_MODIFIED
                    ),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                    while (cursor.moveToNext()) {
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                        val ext = name.substringAfterLast('.', "").lowercase()
                        if (ext !in AUDIO_EXTENSIONS) continue
                        if (!seenFileNames.add(name.lowercase())) continue
                        if (idIdx < 0) continue

                        val docId = cursor.getString(idIdx)
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId).toString()
                        val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx).coerceAtLeast(0L) else 0L
                        val modified = if (modIdx >= 0) cursor.getLong(modIdx) else System.currentTimeMillis()
                        val baseName = name.substringBeforeLast('.')
                        val parts = baseName.split(" - ", limit = 2)
                        val songName = parts[0].trim().ifBlank { baseName }
                        val artist = parts.getOrNull(1)?.trim().orEmpty()

                        discovered.add(
                            DownloadedMusicItem(
                                record = DownloadedMusicRecord(
                                    id = "safdoc_${docId.hashCode()}",
                                    downloadId = -1L,
                                    songName = songName,
                                    artist = artist,
                                    fileName = name,
                                    qualityBadge = ext.uppercase(),
                                    extension = ext,
                                    displayPath = displayPath,
                                    localUri = docUri,
                                    fileSizeBytes = size,
                                    downloadedAt = modified
                                ),
                                status = MusicDownloadStatus.COMPLETED,
                                progress = 1f,
                                downloadedBytes = size,
                                totalBytes = size,
                                playableUri = docUri
                            )
                        )
                    }
                }
            }
        }

        // 2. Scan default MediaStore / public Download/Music subfolder
        val subDir = getMusicSubDir()
        val displayPath = "内部存储/${getMusicRoot().envDir}/$subDir"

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
        // 1. Check custom SAF / SD card directory first
        getCustomFolderUri()?.let { treeUri ->
            findChildDocumentUri(treeUri, lrcName)?.let { docUri ->
                val text = runCatching {
                    appContext.contentResolver.openInputStream(docUri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
                if (!text.isNullOrBlank()) return@withContext text
            }
        }

        // 2. Fallback to MediaStore / public folder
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
        activeSafDownloads.remove(rec.id)
        val updated = loadMusicRecords()
            .filterNot { it.id == rec.id || it.fileName.equals(rec.fileName, ignoreCase = true) }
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
                        val safDeleted = runCatching {
                            DocumentsContract.deleteDocument(appContext.contentResolver, uri)
                        }.getOrDefault(false)
                        if (safDeleted) {
                            deleted = true
                        } else if (appContext.contentResolver.delete(uri, null, null) > 0) {
                            deleted = true
                        }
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
     * Saves LRC lyric text directly into the configured custom SAF/SD folder or default public folder.
     */
    fun saveTextToDownloads(title: String, extension: String, content: String): String {
        val safeName = "${sanitizeFileName(title)}.${extension.trimStart('.')}"
        val customTreeUri = getCustomFolderUri()
        if (customTreeUri != null) {
            val resolver = appContext.contentResolver
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(
                customTreeUri,
                DocumentsContract.getTreeDocumentId(customTreeUri)
            )
            findChildDocumentUri(customTreeUri, safeName)?.let { existing ->
                runCatching { DocumentsContract.deleteDocument(resolver, existing) }
            }
            val docUri = DocumentsContract.createDocument(resolver, parentDocUri, "text/plain", safeName)
                ?: throw IllegalStateException("无法在自定义目录中创建歌词文件，请重新授权目录")
            resolver.openOutputStream(docUri, "w")?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
            } ?: throw IllegalStateException("无法写入歌词文件")
            return "${formatTreeUriDisplayPath(customTreeUri)}/$safeName"
        }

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
