package com.zhhach.mediaplus.desktop.core

import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.core.player.M3u8AdFilter
import com.zhhach.mediaplus.core.storage.KeyValueStore
import com.zhhach.mediaplus.core.storage.edit
import com.zhhach.mediaplus.feature.music.data.MusicRepository
import com.zhhach.mediaplus.feature.music.model.MusicPlatform
import com.zhhach.mediaplus.feature.music.model.MusicQuality
import com.zhhach.mediaplus.feature.music.model.MusicSong
import com.zhhach.mediaplus.feature.music.model.PlaylistTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

enum class DesktopDownloadStatus(val label: String) {
    QUEUED("排队中"),
    DOWNLOADING("下载中"),
    COMPLETED("已完成"),
    FAILED("失败")
}

@Serializable
data class DesktopMusicDownloadItem(
    val id: String,
    val songName: String,
    val artist: String,
    val albumName: String = "",
    val picUrl: String = "",
    val qualityBadge: String = "",
    val filePath: String = "",
    val fileSizeBytes: Long = 0L,
    val progress: Float = 0f,
    val status: String = DesktopDownloadStatus.QUEUED.name,
    val errorMessage: String = "",
    val createdAt: Long = System.currentTimeMillis()
) {
    val statusEnum: DesktopDownloadStatus
        get() = runCatching { DesktopDownloadStatus.valueOf(status) }.getOrDefault(DesktopDownloadStatus.QUEUED)

    fun toPlaylistTrack(): PlaylistTrack = PlaylistTrack(
        id = "dl:$id",
        name = songName,
        artist = artist.ifBlank { "本地音乐" },
        albumName = albumName,
        picUrl = picUrl,
        uri = filePath,
        isLocal = true,
        platform = "local",
        songId = id,
        fileName = File(filePath).name,
        qualityBadge = qualityBadge
    )
}

@Serializable
data class DesktopVideoCacheItem(
    val id: String,
    val title: String,
    val sourceUrl: String,
    val filePath: String = "",
    val fileSizeBytes: Long = 0L,
    val progress: Float = 0f,
    val detailText: String = "",
    val status: String = DesktopDownloadStatus.QUEUED.name,
    val errorMessage: String = "",
    val createdAt: Long = System.currentTimeMillis()
) {
    val statusEnum: DesktopDownloadStatus
        get() = runCatching { DesktopDownloadStatus.valueOf(status) }.getOrDefault(DesktopDownloadStatus.QUEUED)
}

class DesktopDownloadManager(
    private val musicRepository: MusicRepository,
    private val isAdFilterEnabled: () -> Boolean,
    private val prefs: KeyValueStore = DesktopPaths.prefs("desktop_download_prefs")
) {
    companion object {
        private const val KEY_MUSIC_DIR = "music_download_dir"
        private const val KEY_VIDEO_DIR = "video_cache_dir"
        private const val KEY_MUSIC_ITEMS = "music_downloads_json"
        private const val KEY_VIDEO_ITEMS = "video_caches_json"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val musicSemaphore = Semaphore(3)
    private val videoSemaphore = Semaphore(2)

    private val _musicDownloads = MutableStateFlow<List<DesktopMusicDownloadItem>>(loadMusicItems())
    val musicDownloads: StateFlow<List<DesktopMusicDownloadItem>> = _musicDownloads.asStateFlow()

    private val _videoCaches = MutableStateFlow<List<DesktopVideoCacheItem>>(loadVideoItems())
    val videoCaches: StateFlow<List<DesktopVideoCacheItem>> = _videoCaches.asStateFlow()

    fun getMusicDownloadDir(): File {
        val saved = prefs.getString(KEY_MUSIC_DIR, "").orEmpty().trim()
        val dir = if (saved.isNotBlank()) File(saved) else DesktopPaths.defaultMusicDownloadDir
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun setMusicDownloadDir(dir: File) {
        if (!dir.exists()) dir.mkdirs()
        prefs.edit { putString(KEY_MUSIC_DIR, dir.absolutePath) }
    }

    fun getVideoCacheDir(): File {
        val saved = prefs.getString(KEY_VIDEO_DIR, "").orEmpty().trim()
        val dir = if (saved.isNotBlank()) File(saved) else DesktopPaths.defaultVideoCacheDir
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun setVideoCacheDir(dir: File) {
        if (!dir.exists()) dir.mkdirs()
        prefs.edit { putString(KEY_VIDEO_DIR, dir.absolutePath) }
    }

    fun enqueueMusicDownload(
        song: MusicSong,
        platform: MusicPlatform,
        quality: MusicQuality? = null
    ) {
        val chosenQuality = quality
            ?: song.qualities.firstOrNull { it.format.equals("flac", ignoreCase = true) }
            ?: song.bestPreviewQuality
            ?: MusicQuality(format = "mp3", bitrate = "320", size = "")
        val taskId = "${platform.id}_${song.requestSongId}_${chosenQuality.badge}"
        val existing = _musicDownloads.value.firstOrNull {
            it.id == taskId && it.statusEnum == DesktopDownloadStatus.COMPLETED && File(it.filePath).isFile
        }
        if (existing != null) return

        val item = DesktopMusicDownloadItem(
            id = taskId,
            songName = song.name,
            artist = song.artist,
            albumName = song.albumName,
            picUrl = song.picUrl,
            qualityBadge = chosenQuality.badge.ifBlank { chosenQuality.format.uppercase() },
            status = DesktopDownloadStatus.QUEUED.name
        )
        upsertMusic(item)

        scope.launch {
            musicSemaphore.withPermit {
                runCatching {
                    updateMusic(taskId) { it.copy(status = DesktopDownloadStatus.DOWNLOADING.name, errorMessage = "") }
                    val audioUrl = musicRepository.resolveAudioUrl(song, chosenQuality, platform)
                    if (audioUrl.isBlank()) error("未解析到下载地址")

                    val ext = guessAudioExt(audioUrl, chosenQuality.format)
                    val safeName = sanitizeFileName("${song.artist} - ${song.name}").take(100)
                    val outDir = getMusicDownloadDir()
                    val outFile = File(outDir, "$safeName.$ext")

                    val req = Request.Builder()
                        .url(audioUrl)
                        .header("User-Agent", HttpClient.DEFAULT_USER_AGENT)
                        .build()
                    HttpClient.client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) error("HTTP ${resp.code}")
                        val body = resp.body ?: error("响应体为空")
                        val total = body.contentLength()
                        var written = 0L
                        FileOutputStream(outFile).use { fos ->
                            body.byteStream().use { input ->
                                val buf = ByteArray(16 * 1024)
                                var lastEmit = 0L
                                while (true) {
                                    val n = input.read(buf)
                                    if (n <= 0) break
                                    fos.write(buf, 0, n)
                                    written += n
                                    val now = System.currentTimeMillis()
                                    if (total > 0 && now - lastEmit > 200) {
                                        lastEmit = now
                                        updateMusic(taskId) {
                                            it.copy(progress = (written.toFloat() / total).coerceIn(0f, 1f))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Also fetch and save sidecar .lrc lyrics if available
                    runCatching {
                        val lrc = musicRepository.getLyric(song, platform)
                        if (lrc.isNotBlank()) {
                            File(outDir, "$safeName.lrc").writeText(lrc, Charsets.UTF_8)
                        }
                    }

                    updateMusic(taskId) {
                        it.copy(
                            status = DesktopDownloadStatus.COMPLETED.name,
                            progress = 1f,
                            filePath = outFile.absolutePath,
                            fileSizeBytes = outFile.length(),
                            errorMessage = ""
                        )
                    }
                    persistMusicItems()
                }.onFailure { err ->
                    updateMusic(taskId) {
                        it.copy(
                            status = DesktopDownloadStatus.FAILED.name,
                            errorMessage = err.message ?: "下载失败"
                        )
                    }
                    persistMusicItems()
                }
            }
        }
    }

    fun removeMusicDownload(id: String, deleteFile: Boolean = false) {
        val item = _musicDownloads.value.firstOrNull { it.id == id }
        if (deleteFile && item != null && item.filePath.isNotBlank()) {
            val f = File(item.filePath)
            runCatching { f.delete() }
            runCatching { File(f.parentFile, f.nameWithoutExtension + ".lrc").delete() }
        }
        _musicDownloads.update { it.filterNot { d -> d.id == id } }
        persistMusicItems()
    }

    fun enqueueVideoCache(
        title: String,
        url: String,
        headers: Map<String, String> = emptyMap()
    ) {
        val id = UUID.randomUUID().toString().take(12)
        val item = DesktopVideoCacheItem(
            id = id,
            title = title,
            sourceUrl = url,
            detailText = "排队等待下载...",
            status = DesktopDownloadStatus.QUEUED.name
        )
        upsertVideo(item)

        scope.launch {
            videoSemaphore.withPermit {
                runCatching {
                    updateVideo(id) { it.copy(status = DesktopDownloadStatus.DOWNLOADING.name, detailText = "解析视频流...") }
                    val outDir = getVideoCacheDir()
                    val safeName = sanitizeFileName(title).take(90)
                    val isM3u8 = url.substringBefore("?").endsWith(".m3u8", ignoreCase = true) ||
                        url.contains(".m3u8", ignoreCase = true)
                    val outFile = if (isM3u8) {
                        downloadM3u8ToTs(id, url, headers, File(outDir, "$safeName.ts"))
                    } else {
                        val ext = url.substringBefore("?").substringAfterLast('.', "mp4")
                            .takeIf { it.length in 2..5 } ?: "mp4"
                        downloadDirectVideo(id, url, headers, File(outDir, "$safeName.$ext"))
                    }
                    updateVideo(id) {
                        it.copy(
                            status = DesktopDownloadStatus.COMPLETED.name,
                            progress = 1f,
                            filePath = outFile.absolutePath,
                            fileSizeBytes = outFile.length(),
                            detailText = "缓存完成",
                            errorMessage = ""
                        )
                    }
                    persistVideoItems()
                }.onFailure { err ->
                    updateVideo(id) {
                        it.copy(
                            status = DesktopDownloadStatus.FAILED.name,
                            detailText = "失败",
                            errorMessage = err.message ?: "缓存失败"
                        )
                    }
                    persistVideoItems()
                }
            }
        }
    }

    fun removeVideoCache(id: String, deleteFile: Boolean = true) {
        val item = _videoCaches.value.firstOrNull { it.id == id }
        if (deleteFile && item != null && item.filePath.isNotBlank()) {
            runCatching { File(item.filePath).delete() }
        }
        _videoCaches.update { it.filterNot { c -> c.id == id } }
        persistVideoItems()
    }

    private fun downloadDirectVideo(
        taskId: String,
        url: String,
        headers: Map<String, String>,
        outFile: File
    ): File {
        val reqBuilder = Request.Builder().url(url).header("User-Agent", HttpClient.DEFAULT_USER_AGENT)
        headers.forEach { (k, v) -> if (v.isNotBlank()) reqBuilder.header(k, v) }
        HttpClient.client.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            val body = resp.body ?: error("视频响应为空")
            val total = body.contentLength()
            var written = 0L
            FileOutputStream(outFile).use { fos ->
                body.byteStream().use { input ->
                    val buf = ByteArray(32 * 1024)
                    var lastEmit = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        fos.write(buf, 0, n)
                        written += n
                        val now = System.currentTimeMillis()
                        if (now - lastEmit > 300) {
                            lastEmit = now
                            val p = if (total > 0) (written.toFloat() / total).coerceIn(0f, 1f) else 0f
                            updateVideo(taskId) { it.copy(progress = p, detailText = "已下载 ${written / 1024 / 1024} MB") }
                        }
                    }
                }
            }
        }
        return outFile
    }

    private fun downloadM3u8ToTs(
        taskId: String,
        playlistUrl: String,
        headers: Map<String, String>,
        outFile: File
    ): File {
        var currentUrl = playlistUrl
        var playlistText = fetchText(currentUrl, headers)
        // Follow master playlist if needed
        if (playlistText.contains("#EXT-X-STREAM-INF")) {
            val variant = playlistText.lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                ?: error("未找到有效 M3U8 子流")
            currentUrl = resolveUri(currentUrl, variant)
            playlistText = fetchText(currentUrl, headers)
        }
        if (isAdFilterEnabled()) {
            playlistText = M3u8AdFilter.filter(playlistText).playlist
        }

        val segments = mutableListOf<String>()
        var aesKeyBytes: ByteArray? = null
        var aesIvBytes: ByteArray? = null
        val keyUriRegex = Regex("""URI="([^"]+)"""")
        val ivRegex = Regex("""IV=0x([0-9a-fA-F]+)""")

        for (rawLine in playlistText.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXT-X-KEY:") && line.contains("AES-128", ignoreCase = true)) {
                val keyUri = keyUriRegex.find(line)?.groupValues?.getOrNull(1)
                if (!keyUri.isNullOrBlank()) {
                    aesKeyBytes = fetchBytes(resolveUri(currentUrl, keyUri), headers)
                }
                val ivHex = ivRegex.find(line)?.groupValues?.getOrNull(1)
                aesIvBytes = ivHex?.let { hexTo16Bytes(it) }
            } else if (!line.startsWith("#")) {
                segments.add(resolveUri(currentUrl, line))
            }
        }
        if (segments.isEmpty()) error("M3U8 分片列表为空")

        FileOutputStream(outFile).use { fos ->
            segments.forEachIndexed { idx, segUrl ->
                var data = fetchBytes(segUrl, headers)
                val key = aesKeyBytes
                if (key != null && key.size == 16 && data.isNotEmpty()) {
                    val iv = aesIvBytes ?: seqToIv(idx)
                    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
                    data = runCatching { cipher.doFinal(data) }.getOrDefault(data)
                }
                fos.write(data)
                if (idx % 3 == 0 || idx == segments.lastIndex) {
                    val p = (idx + 1).toFloat() / segments.size
                    updateVideo(taskId) {
                        it.copy(progress = p, detailText = "分片 ${idx + 1}/${segments.size}")
                    }
                }
            }
        }
        return outFile
    }

    private fun fetchText(url: String, headers: Map<String, String>): String {
        return String(fetchBytes(url, headers), Charsets.UTF_8)
    }

    private fun fetchBytes(url: String, headers: Map<String, String>): ByteArray {
        val reqBuilder = Request.Builder().url(url).header("User-Agent", HttpClient.DEFAULT_USER_AGENT)
        headers.forEach { (k, v) -> if (v.isNotBlank()) reqBuilder.header(k, v) }
        HttpClient.client.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            return resp.body?.bytes() ?: ByteArray(0)
        }
    }

    private fun resolveUri(base: String, rel: String): String {
        if (rel.startsWith("http://", true) || rel.startsWith("https://", true)) return rel
        return runCatching { URI(base).resolve(rel).toString() }.getOrDefault(rel)
    }

    private fun hexTo16Bytes(hex: String): ByteArray {
        val clean = hex.padStart(32, '0').takeLast(32)
        return ByteArray(16) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    private fun seqToIv(seq: Int): ByteArray = ByteArray(16).apply {
        this[12] = ((seq ushr 24) and 0xFF).toByte()
        this[13] = ((seq ushr 16) and 0xFF).toByte()
        this[14] = ((seq ushr 8) and 0xFF).toByte()
        this[15] = (seq and 0xFF).toByte()
    }

    private fun guessAudioExt(url: String, fallbackFormat: String): String {
        val path = url.substringBefore("?").lowercase()
        return when {
            path.endsWith(".flac") -> "flac"
            path.endsWith(".m4a") -> "m4a"
            path.endsWith(".wav") -> "wav"
            path.endsWith(".ogg") -> "ogg"
            path.endsWith(".mp3") -> "mp3"
            fallbackFormat.equals("flac", true) -> "flac"
            else -> "mp3"
        }
    }

    private fun sanitizeFileName(raw: String): String {
        return raw.replace(Regex("""[\\/:*?"<>|]"""), "_").trim().ifBlank { "media_${System.currentTimeMillis()}" }
    }

    private fun upsertMusic(item: DesktopMusicDownloadItem) {
        _musicDownloads.update { list ->
            val idx = list.indexOfFirst { it.id == item.id }
            if (idx >= 0) list.toMutableList().apply { this[idx] = item } else listOf(item) + list
        }
    }

    private fun updateMusic(id: String, transform: (DesktopMusicDownloadItem) -> DesktopMusicDownloadItem) {
        _musicDownloads.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    private fun upsertVideo(item: DesktopVideoCacheItem) {
        _videoCaches.update { list -> listOf(item) + list.filterNot { it.id == item.id } }
    }

    private fun updateVideo(id: String, transform: (DesktopVideoCacheItem) -> DesktopVideoCacheItem) {
        _videoCaches.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    private fun loadMusicItems(): List<DesktopMusicDownloadItem> {
        val raw = prefs.getString(KEY_MUSIC_ITEMS, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<DesktopMusicDownloadItem>>(raw) }.getOrDefault(emptyList())
    }

    private fun persistMusicItems() {
        runCatching { prefs.edit { putString(KEY_MUSIC_ITEMS, json.encodeToString(_musicDownloads.value)) } }
    }

    private fun loadVideoItems(): List<DesktopVideoCacheItem> {
        val raw = prefs.getString(KEY_VIDEO_ITEMS, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<DesktopVideoCacheItem>>(raw) }.getOrDefault(emptyList())
    }

    private fun persistVideoItems() {
        runCatching { prefs.edit { putString(KEY_VIDEO_ITEMS, json.encodeToString(_videoCaches.value)) } }
    }
}
