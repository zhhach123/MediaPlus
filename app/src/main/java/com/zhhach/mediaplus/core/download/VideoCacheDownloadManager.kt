package com.zhhach.mediaplus.core.download

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.edit
import androidx.core.net.toUri
import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.core.player.M3u8AdFilter
import com.zhhach.mediaplus.core.player.M3u8AdFilterPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.URI
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

@Serializable
enum class VideoCacheStatus(val label: String) {
    PARSING("解析中"),
    DOWNLOADING("下载中"),
    MERGING("合并保存中"),
    COMPLETED("已缓存"),
    FAILED("下载失败"),
    CANCELED("已取消")
}

@Serializable
data class VideoCacheTask(
    val id: String,
    val title: String,
    val sourceUrl: String,
    val referer: String = "",
    val status: VideoCacheStatus = VideoCacheStatus.PARSING,
    val progress: Float = 0f,
    val downloadedSegments: Int = 0,
    val totalSegments: Int = 0,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBps: Long = 0L,
    val filteredAdSegments: Int = 0,
    val playableUri: String = "",
    val displayPath: String = "",
    val errorMessage: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * Multi-threaded HLS (M3U8 + AES-128 + ad-filtering) and direct MP4 offline video cache manager.
 *
 * Storage priority:
 * 1. User-selected SAF custom directory / removable SD card ([getCustomFolderUri]).
 * 2. Removable SD card app-specific directory if [isUseSdCardAppStorage] is enabled and mounted.
 * 3. Public `Download/MediaPlus/Videos` via MediaStore (Android 10+) or external Downloads dir.
 */
class VideoCacheDownloadManager(private val appContext: Context) {

    companion object {
        private const val PREFS_NAME = "video_cache_prefs"
        private const val KEY_CUSTOM_TREE_URI = "video_custom_tree_uri"
        private const val KEY_USE_SD_APP_STORAGE = "video_use_sd_app_storage"
        private const val KEY_SAVED_TASKS = "video_cache_tasks_json"
        private const val DEFAULT_SUBDIR = "MediaPlus/Videos"
        private const val MAX_CONCURRENT_SEGMENTS = 6
        private const val MAX_SEGMENT_RETRIES = 2
    }

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val downloadClient by lazy {
        HttpClient.client.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val _tasks = MutableStateFlow(loadPersistedTasks())
    val tasks: StateFlow<List<VideoCacheTask>> = _tasks.asStateFlow()

    // ==================== 路径与 SD 卡设置 ====================

    fun getCustomFolderUri(): Uri? {
        val raw = prefs.getString(KEY_CUSTOM_TREE_URI, null)?.trim().orEmpty()
        if (raw.isBlank()) return null
        return runCatching { raw.toUri() }.getOrNull()
    }

    fun hasCustomFolder(): Boolean = getCustomFolderUri() != null

    fun setCustomFolderUri(treeUri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(treeUri, flags)
        }
        prefs.edit {
            putString(KEY_CUSTOM_TREE_URI, treeUri.toString())
            putBoolean(KEY_USE_SD_APP_STORAGE, false)
        }
    }

    fun clearCustomFolderUri() {
        prefs.edit { remove(KEY_CUSTOM_TREE_URI) }
    }

    fun isUseSdCardAppStorage(): Boolean = prefs.getBoolean(KEY_USE_SD_APP_STORAGE, false)

    fun setUseSdCardAppStorage(enabled: Boolean) {
        prefs.edit {
            putBoolean(KEY_USE_SD_APP_STORAGE, enabled)
            if (enabled) remove(KEY_CUSTOM_TREE_URI)
        }
    }

    fun resetToDefaultStorage() {
        prefs.edit {
            remove(KEY_CUSTOM_TREE_URI)
            putBoolean(KEY_USE_SD_APP_STORAGE, false)
        }
    }

    fun getDisplayPath(): String {
        getCustomFolderUri()?.let { uri ->
            return AppDownloadManager.formatTreeUriDisplayPath(uri)
        }
        if (isUseSdCardAppStorage()) {
            val sdDir = findMountedSdCardDir()
            return if (sdDir != null) {
                val vol = extractSdVolumeLabel(sdDir)
                "$vol/Android/data/${appContext.packageName}/files/Videos"
            } else {
                "外置 SD 卡 (未挂载，临时回退至 Download/$DEFAULT_SUBDIR)"
            }
        }
        return "内部存储/Download/$DEFAULT_SUBDIR"
    }

    // ==================== 下载任务控制 ====================

    fun findTaskBySourceUrl(sourceUrl: String): VideoCacheTask? {
        return _tasks.value.firstOrNull {
            it.sourceUrl == sourceUrl && it.status != VideoCacheStatus.CANCELED
        }
    }

    fun enqueueDownload(
        title: String,
        url: String,
        referer: String = ""
    ): VideoCacheTask {
        val existing = _tasks.value.firstOrNull {
            it.sourceUrl == url && (
                it.status == VideoCacheStatus.PARSING ||
                    it.status == VideoCacheStatus.DOWNLOADING ||
                    it.status == VideoCacheStatus.MERGING ||
                    it.status == VideoCacheStatus.COMPLETED
                )
        }
        if (existing != null) return existing

        val taskId = UUID.randomUUID().toString()
        val initial = VideoCacheTask(
            id = taskId,
            title = title.trim().ifBlank { "未命名视频" },
            sourceUrl = url.trim(),
            referer = referer.trim(),
            status = VideoCacheStatus.PARSING
        )
        _tasks.update { list -> listOf(initial) + list.filterNot { it.sourceUrl == url } }
        persistTasks()

        val job = scope.launch {
            val tempDir = File(appContext.cacheDir, "m3u8_cache_$taskId")
            try {
                if (isHlsUrl(url)) {
                    downloadHlsTask(initial, tempDir)
                } else {
                    downloadDirectVideoTask(initial)
                }
            } catch (_: CancellationException) {
                updateTask(taskId) {
                    it.copy(
                        status = VideoCacheStatus.CANCELED,
                        speedBps = 0L,
                        errorMessage = "已取消"
                    )
                }
            } catch (t: Throwable) {
                updateTask(taskId) {
                    it.copy(
                        status = VideoCacheStatus.FAILED,
                        speedBps = 0L,
                        errorMessage = t.localizedMessage ?: "下载失败"
                    )
                }
            } finally {
                activeJobs.remove(taskId)
                runCatching { tempDir.deleteRecursively() }
                persistTasks()
            }
        }
        activeJobs[taskId] = job
        return initial
    }

    fun retryTask(taskId: String) {
        val old = _tasks.value.firstOrNull { it.id == taskId } ?: return
        cancelTask(taskId)
        _tasks.update { list -> list.filterNot { it.id == taskId } }
        persistTasks()
        enqueueDownload(old.title, old.sourceUrl, old.referer)
    }

    fun cancelTask(taskId: String) {
        activeJobs.remove(taskId)?.cancel()
        updateTask(taskId) {
            if (it.status == VideoCacheStatus.PARSING ||
                it.status == VideoCacheStatus.DOWNLOADING ||
                it.status == VideoCacheStatus.MERGING
            ) {
                it.copy(status = VideoCacheStatus.CANCELED, speedBps = 0L)
            } else {
                it
            }
        }
        persistTasks()
    }

    suspend fun deleteTask(taskId: String, deleteFile: Boolean = true) = withContext(Dispatchers.IO) {
        activeJobs.remove(taskId)?.cancel()
        val task = _tasks.value.firstOrNull { it.id == taskId }
        if (deleteFile && task != null && task.playableUri.isNotBlank()) {
            deleteLocalOutput(task.playableUri)
        }
        _tasks.update { list -> list.filterNot { it.id == taskId } }
        persistTasks()
    }

    // ==================== M3U8 多线程并发下载与解密 ====================

    private data class HlsKeySpec(
        val method: String,
        val uri: String,
        val ivHex: String?
    )

    private data class HlsSegmentSpec(
        val index: Int,
        val mediaSequence: Long,
        val url: String,
        val key: HlsKeySpec?
    )

    private suspend fun downloadHlsTask(task: VideoCacheTask, tempDir: File) {
        val headers = buildHeaders(task.referer)
        var playlistUrl = task.sourceUrl
        var playlistText = fetchText(playlistUrl, headers)

        // Resolve master multivariant playlist to highest-bandwidth variant
        if (playlistText.contains("#EXT-X-STREAM-INF")) {
            val variantUrl = pickBestVariantUrl(playlistText, playlistUrl)
                ?: throw IOException("无法解析 M3U8 子播放列表")
            playlistUrl = variantUrl
            playlistText = fetchText(playlistUrl, headers)
        }

        // Strip spliced ads automatically when ad filter is enabled
        var filteredAds = 0
        if (M3u8AdFilterPrefs.isEnabled(appContext)) {
            val adResult = M3u8AdFilter.filter(playlistText)
            playlistText = adResult.playlist
            filteredAds = adResult.removedSegments
        }

        val (initMapUrl, segments) = parseMediaPlaylist(playlistText, playlistUrl)
        if (segments.isEmpty()) {
            throw IOException("未在 M3U8 中解析到可下载的视频分片")
        }

        if (!tempDir.exists()) tempDir.mkdirs()

        // Download optional fMP4 #EXT-X-MAP init segment
        val initFile = if (initMapUrl != null) {
            val f = File(tempDir, "init.mp4")
            f.writeBytes(fetchBytesWithRetry(initMapUrl, headers))
            f
        } else {
            null
        }

        updateTask(task.id) {
            it.copy(
                status = VideoCacheStatus.DOWNLOADING,
                totalSegments = segments.size,
                filteredAdSegments = filteredAds
            )
        }

        val keyCache = ConcurrentHashMap<String, ByteArray>()
        val completedSegs = AtomicInteger(0)
        val totalDownloadedBytes = AtomicLong(0L)
        val lastTickTime = AtomicLong(System.currentTimeMillis())
        val lastTickBytes = AtomicLong(0L)
        val semaphore = Semaphore(MAX_CONCURRENT_SEGMENTS)

        coroutineScope {
            segments.map { seg ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        val rawBytes = fetchBytesWithRetry(seg.url, headers)
                        val finalBytes = if (seg.key != null && seg.key.method.equals("AES-128", ignoreCase = true)) {
                            val keyBytes = keyCache[seg.key.uri] ?: fetchBytesWithRetry(seg.key.uri, headers).also {
                                keyCache[seg.key.uri] = it
                            }
                            decryptAes128(rawBytes, keyBytes, seg.key.ivHex, seg.mediaSequence)
                        } else {
                            rawBytes
                        }
                        val segFile = File(tempDir, "seg_${seg.index.toString().padStart(6, '0')}.bin")
                        segFile.writeBytes(finalBytes)

                        val doneCount = completedSegs.incrementAndGet()
                        val bytesNow = totalDownloadedBytes.addAndGet(finalBytes.size.toLong())
                        val now = System.currentTimeMillis()
                        val prevTime = lastTickTime.get()
                        if (doneCount == segments.size || now - prevTime >= 450L) {
                            if (lastTickTime.compareAndSet(prevTime, now) || doneCount == segments.size) {
                                val prevBytes = lastTickBytes.getAndSet(bytesNow)
                                val elapsedMs = (now - prevTime).coerceAtLeast(1L)
                                val speed = ((bytesNow - prevBytes).coerceAtLeast(0L) * 1000L) / elapsedMs
                                updateTask(task.id) {
                                    it.copy(
                                        downloadedSegments = doneCount,
                                        totalSegments = segments.size,
                                        downloadedBytes = bytesNow,
                                        progress = (doneCount.toFloat() / segments.size.toFloat()).coerceIn(0f, 0.96f),
                                        speedBps = speed
                                    )
                                }
                            }
                        }
                    }
                }
            }.awaitAll()
        }

        // Merge into target output file (SAF / SD card / MediaStore)
        updateTask(task.id) {
            it.copy(
                status = VideoCacheStatus.MERGING,
                progress = 0.98f,
                speedBps = 0L
            )
        }

        val ext = if (initFile != null) "mp4" else "ts"
        val mimeType = if (ext == "mp4") "video/mp4" else "video/mp2t"
        val safeFileName = "${sanitizeFileName(task.title)}.$ext"

        val outputTarget = openVideoOutput(safeFileName, mimeType)
        var finalBytesWritten = 0L
        try {
            BufferedOutputStream(outputTarget.stream, 256 * 1024).use { out ->
                val buffer = ByteArray(128 * 1024)
                if (initFile != null && initFile.exists()) {
                    initFile.inputStream().use { inp ->
                        while (true) {
                            val r = inp.read(buffer)
                            if (r <= 0) break
                            out.write(buffer, 0, r)
                            finalBytesWritten += r
                        }
                    }
                }
                for (i in segments.indices) {
                    val segFile = File(tempDir, "seg_${i.toString().padStart(6, '0')}.bin")
                    if (!segFile.exists()) continue
                    segFile.inputStream().use { inp ->
                        while (true) {
                            val r = inp.read(buffer)
                            if (r <= 0) break
                            out.write(buffer, 0, r)
                            finalBytesWritten += r
                        }
                    }
                }
                out.flush()
            }
            outputTarget.onCommit()
        } catch (t: Throwable) {
            outputTarget.onAbort()
            throw t
        }

        updateTask(task.id) {
            it.copy(
                status = VideoCacheStatus.COMPLETED,
                progress = 1f,
                downloadedSegments = segments.size,
                totalSegments = segments.size,
                downloadedBytes = finalBytesWritten,
                totalBytes = finalBytesWritten,
                speedBps = 0L,
                playableUri = outputTarget.playableUri,
                displayPath = outputTarget.displayPath,
                errorMessage = ""
            )
        }
    }

    // ==================== 直链 MP4 / MKV 下载 ====================

    private suspend fun downloadDirectVideoTask(task: VideoCacheTask) = withContext(Dispatchers.IO) {
        val headers = buildHeaders(task.referer)
        val reqBuilder = Request.Builder().url(task.sourceUrl)
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }

        val cleanPath = task.sourceUrl.substringBefore('?').substringBefore('#')
        val ext = cleanPath.substringAfterLast('.', "mp4").lowercase().let {
            if (it in setOf("mp4", "mkv", "webm", "mov", "ts", "flv")) it else "mp4"
        }
        val mimeType = when (ext) {
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "ts" -> "video/mp2t"
            else -> "video/mp4"
        }
        val safeFileName = "${sanitizeFileName(task.title)}.$ext"

        downloadClient.newCall(reqBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}: ${response.message}")
            }
            val body = response.body
            val totalLen = body.contentLength().coerceAtLeast(0L)
            updateTask(task.id) {
                it.copy(
                    status = VideoCacheStatus.DOWNLOADING,
                    totalBytes = totalLen
                )
            }

            val outputTarget = openVideoOutput(safeFileName, mimeType)
            var downloaded = 0L
            var lastTime = System.currentTimeMillis()
            var lastBytes = 0L
            try {
                BufferedOutputStream(outputTarget.stream, 256 * 1024).use { out ->
                    body.byteStream().use { inp ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = inp.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastTime >= 450L) {
                                val elapsed = (now - lastTime).coerceAtLeast(1L)
                                val speed = ((downloaded - lastBytes) * 1000L) / elapsed
                                lastTime = now
                                lastBytes = downloaded
                                updateTask(task.id) {
                                    it.copy(
                                        downloadedBytes = downloaded,
                                        totalBytes = totalLen,
                                        progress = if (totalLen > 0L) {
                                            (downloaded.toFloat() / totalLen.toFloat()).coerceIn(0f, 0.99f)
                                        } else 0f,
                                        speedBps = speed
                                    )
                                }
                            }
                        }
                    }
                    out.flush()
                }
                outputTarget.onCommit()
            } catch (t: Throwable) {
                outputTarget.onAbort()
                throw t
            }

            updateTask(task.id) {
                it.copy(
                    status = VideoCacheStatus.COMPLETED,
                    progress = 1f,
                    downloadedBytes = downloaded,
                    totalBytes = if (totalLen > 0L) totalLen else downloaded,
                    speedBps = 0L,
                    playableUri = outputTarget.playableUri,
                    displayPath = outputTarget.displayPath,
                    errorMessage = ""
                )
            }
        }
    }

    // ==================== 存储输出抽象（SAF/SD卡/MediaStore） ====================

    private data class OutputTarget(
        val stream: OutputStream,
        val playableUri: String,
        val displayPath: String,
        val onCommit: () -> Unit,
        val onAbort: () -> Unit
    )

    private fun openVideoOutput(fileName: String, mimeType: String): OutputTarget {
        val customTreeUri = getCustomFolderUri()
        if (customTreeUri != null) {
            val resolver = appContext.contentResolver
            val parentDocId = DocumentsContract.getTreeDocumentId(customTreeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(customTreeUri, parentDocId)
            val docUri = DocumentsContract.createDocument(resolver, parentDocUri, mimeType, fileName)
                ?: throw IOException("无法在自定义目录/SD 卡中创建视频文件，请重新授权下载路径")
            val stream = resolver.openOutputStream(docUri)
                ?: throw IOException("无法打开自定义目录输出流")
            val display = "${AppDownloadManager.formatTreeUriDisplayPath(customTreeUri)}/$fileName"
            return OutputTarget(
                stream = stream,
                playableUri = docUri.toString(),
                displayPath = display,
                onCommit = {},
                onAbort = { runCatching { DocumentsContract.deleteDocument(resolver, docUri) } }
            )
        }

        if (isUseSdCardAppStorage()) {
            val sdRoot = findMountedSdCardDir()
            if (sdRoot != null) {
                val videoDir = File(sdRoot, "Videos").apply { if (!exists()) mkdirs() }
                val file = uniqueFile(videoDir, fileName)
                val vol = extractSdVolumeLabel(sdRoot)
                return OutputTarget(
                    stream = file.outputStream(),
                    playableUri = "file://${file.absolutePath}",
                    displayPath = "$vol/Android/data/${appContext.packageName}/files/Videos/${file.name}",
                    onCommit = {},
                    onAbort = { runCatching { file.delete() } }
                )
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = appContext.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$DEFAULT_SUBDIR")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("无法在系统 Download 目录创建视频文件")
            val stream = resolver.openOutputStream(uri)
                ?: throw IOException("无法打开 MediaStore 输出流")
            return OutputTarget(
                stream = stream,
                playableUri = uri.toString(),
                displayPath = "内部存储/Download/$DEFAULT_SUBDIR/$fileName",
                onCommit = {
                    val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                    runCatching { resolver.update(uri, done, null, null) }
                },
                onAbort = { runCatching { resolver.delete(uri, null, null) } }
            )
        } else {
            @Suppress("DEPRECATION")
            val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val dir = File(base, DEFAULT_SUBDIR).apply { if (!exists()) mkdirs() }
            val file = uniqueFile(dir, fileName)
            return OutputTarget(
                stream = file.outputStream(),
                playableUri = "file://${file.absolutePath}",
                displayPath = file.absolutePath,
                onCommit = {},
                onAbort = { runCatching { file.delete() } }
            )
        }
    }

    private fun deleteLocalOutput(playableUri: String) {
        runCatching {
            when {
                playableUri.startsWith("content://") -> {
                    val uri = playableUri.toUri()
                    val deletedDoc = runCatching {
                        DocumentsContract.deleteDocument(appContext.contentResolver, uri)
                    }.getOrDefault(false)
                    if (!deletedDoc) {
                        appContext.contentResolver.delete(uri, null, null)
                    }
                }
                playableUri.startsWith("file://") -> {
                    File(playableUri.removePrefix("file://")).delete()
                }
                else -> File(playableUri).delete()
            }
        }
    }

    // ==================== M3U8 解析与解密工具 ====================

    private fun pickBestVariantUrl(masterText: String, masterUrl: String): String? {
        val lines = masterText.lines()
        var bestBandwidth = -1L
        var bestUrl: String? = null
        var pendingBandwidth = 0L
        var expectUrl = false

        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val bw = Regex("""BANDWIDTH=(\d+)""").find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                pendingBandwidth = bw
                expectUrl = true
            } else if (expectUrl && !line.startsWith("#")) {
                val resolved = resolveUrl(masterUrl, line)
                if (pendingBandwidth >= bestBandwidth) {
                    bestBandwidth = pendingBandwidth
                    bestUrl = resolved
                }
                expectUrl = false
            }
        }
        return bestUrl
    }

    private fun parseMediaPlaylist(
        playlistText: String,
        playlistUrl: String
    ): Pair<String?, List<HlsSegmentSpec>> {
        var mediaSequence = 0L
        var currentKey: HlsKeySpec? = null
        var initMapUrl: String? = null
        val segments = mutableListOf<HlsSegmentSpec>()
        var segIdx = 0

        for (raw in playlistText.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    mediaSequence = line.removePrefix("#EXT-X-MEDIA-SEQUENCE:").trim().toLongOrNull() ?: 0L
                }
                line.startsWith("#EXT-X-KEY:") -> {
                    val method = Regex("""METHOD=([^,\s]+)""").find(line)?.groupValues?.getOrNull(1).orEmpty()
                    if (method.equals("NONE", ignoreCase = true) || method.isBlank()) {
                        currentKey = null
                    } else {
                        val keyUriRaw = Regex("""URI="([^"]+)"""").find(line)?.groupValues?.getOrNull(1).orEmpty()
                        val ivHex = Regex("""IV=0[xX]([0-9a-fA-F]+)""").find(line)?.groupValues?.getOrNull(1)
                        if (keyUriRaw.isNotBlank()) {
                            currentKey = HlsKeySpec(
                                method = method,
                                uri = resolveUrl(playlistUrl, keyUriRaw),
                                ivHex = ivHex
                            )
                        }
                    }
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    if (initMapUrl == null) {
                        val mapRaw = Regex("""URI="([^"]+)"""").find(line)?.groupValues?.getOrNull(1).orEmpty()
                        if (mapRaw.isNotBlank()) {
                            initMapUrl = resolveUrl(playlistUrl, mapRaw)
                        }
                    }
                }
                !line.startsWith("#") -> {
                    val segUrl = resolveUrl(playlistUrl, line)
                    segments.add(
                        HlsSegmentSpec(
                            index = segIdx,
                            mediaSequence = mediaSequence + segIdx,
                            url = segUrl,
                            key = currentKey
                        )
                    )
                    segIdx++
                }
            }
        }
        return initMapUrl to segments
    }

    private fun decryptAes128(
        encrypted: ByteArray,
        keyBytes: ByteArray,
        ivHex: String?,
        mediaSequence: Long
    ): ByteArray {
        val iv = if (!ivHex.isNullOrBlank()) {
            val padded = ivHex.padStart(32, '0').takeLast(32)
            ByteArray(16) { idx ->
                padded.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
            }
        } else {
            ByteBuffer.allocate(16).putLong(0L).putLong(mediaSequence).array()
        }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(encrypted)
    }

    private fun fetchText(url: String, headers: Map<String, String>): String {
        val builder = Request.Builder().url(url)
        headers.forEach { (k, v) -> builder.header(k, v) }
        downloadClient.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}: $url")
            return resp.body.string()
        }
    }

    private fun fetchBytesWithRetry(url: String, headers: Map<String, String>): ByteArray {
        var lastError: Throwable? = null
        repeat(MAX_SEGMENT_RETRIES + 1) {
            try {
                val builder = Request.Builder().url(url)
                headers.forEach { (k, v) -> builder.header(k, v) }
                downloadClient.newCall(builder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                    return resp.body.bytes()
                }
            } catch (t: Throwable) {
                lastError = t
            }
        }
        throw IOException("分片下载失败: ${lastError?.message ?: url}", lastError)
    }

    private fun buildHeaders(referer: String): Map<String, String> {
        val map = linkedMapOf("User-Agent" to HttpClient.DEFAULT_USER_AGENT)
        if (referer.isNotBlank()) {
            map["Referer"] = referer
        }
        return map
    }

    private fun isHlsUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains(".m3u8") || lower.contains("m3u8")
    }

    private fun resolveUrl(base: String, relative: String): String {
        val trimmed = relative.trim()
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        return runCatching { URI(base).resolve(trimmed).toString() }.getOrElse { trimmed }
    }

    private fun sanitizeFileName(raw: String): String {
        return raw
            .replace(Regex("""[\\/:*?"<>|\r\n]+"""), "_")
            .trim()
            .take(80)
            .ifBlank { "video_${System.currentTimeMillis()}" }
    }

    private fun uniqueFile(dir: File, fileName: String): File {
        var candidate = File(dir, fileName)
        if (!candidate.exists()) return candidate
        val stem = fileName.substringBeforeLast('.')
        val ext = fileName.substringAfterLast('.', "")
        var idx = 1
        while (candidate.exists()) {
            val numbered = if (ext.isNotBlank()) "${stem}_$idx.$ext" else "${stem}_$idx"
            candidate = File(dir, numbered)
            idx++
        }
        return candidate
    }

    private fun findMountedSdCardDir(): File? {
        val dirs = runCatching { appContext.getExternalFilesDirs(null) }.getOrNull() ?: return null
        return dirs.drop(1).firstOrNull { dir ->
            dir != null && runCatching {
                Environment.isExternalStorageRemovable(dir) &&
                    Environment.getExternalStorageState(dir) == Environment.MEDIA_MOUNTED
            }.getOrDefault(false)
        } ?: dirs.drop(1).firstOrNull { dir ->
            dir != null && runCatching {
                Environment.getExternalStorageState(dir) == Environment.MEDIA_MOUNTED
            }.getOrDefault(false)
        }
    }

    private fun extractSdVolumeLabel(sdDir: File): String {
        val match = Regex("""^/storage/([^/]+)/""").find(sdDir.absolutePath)
        val vol = match?.groupValues?.getOrNull(1).orEmpty()
        return if (vol.isNotBlank() && !vol.equals("emulated", ignoreCase = true)) {
            "SD卡 ($vol)"
        } else {
            "外置 SD 卡"
        }
    }

    private fun updateTask(taskId: String, transform: (VideoCacheTask) -> VideoCacheTask) {
        _tasks.update { list ->
            list.map { if (it.id == taskId) transform(it) else it }
        }
    }

    private fun loadPersistedTasks(): List<VideoCacheTask> {
        val raw = prefs.getString(KEY_SAVED_TASKS, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<VideoCacheTask>>(raw).map { t ->
                // Any task interrupted by app kill is marked failed so user can retry cleanly
                if (t.status == VideoCacheStatus.PARSING ||
                    t.status == VideoCacheStatus.DOWNLOADING ||
                    t.status == VideoCacheStatus.MERGING
                ) {
                    t.copy(status = VideoCacheStatus.FAILED, speedBps = 0L, errorMessage = "任务已中断，请点击重试")
                } else {
                    t
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistTasks() {
        runCatching {
            val snapshot = _tasks.value.take(100)
            prefs.edit { putString(KEY_SAVED_TASKS, json.encodeToString(snapshot)) }
        }
    }
}
