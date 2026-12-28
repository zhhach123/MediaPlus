package com.zhhach.mediaplus.core.torrent

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.edit
import androidx.core.net.toUri
import com.zhhach.mediaplus.core.download.AppDownloadManager
import com.zhhach.mediaplus.feature.movie.model.MagnetUtils
import com.zhhach.mediaplus.feature.movie.model.TorrentTask
import com.zhhach.mediaplus.feature.movie.model.TorrentTaskState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.libtorrent4j.AlertListener
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionHandle
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.Sha1Hash
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.MetadataReceivedAlert
import org.libtorrent4j.alerts.TorrentErrorAlert
import org.libtorrent4j.alerts.TorrentFinishedAlert
import org.libtorrent4j.swig.settings_pack
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

data class SdCardStorageInfo(
    val rootDir: File,
    val volumeLabel: String,
    val freeBytes: Long,
    val totalBytes: Long
)

enum class TorrentStorageLocation(
    val label: String,
    val envType: String?,
    val useInternalStorage: Boolean = false,
    val useSdCard: Boolean = false
) {
    APP_INTERNAL_FILES("应用内部高速存储 (默认 · 防闪退)", null, useInternalStorage = true),
    SD_CARD_APP_FILES("外置 SD 卡存储 (大容量)", null, useInternalStorage = false, useSdCard = true),
    APP_EXTERNAL_TORRENTS("应用外部数据目录 (兼容模式)", null, useInternalStorage = false),
    APP_EXTERNAL_MOVIES("应用外部 Movies 目录", Environment.DIRECTORY_MOVIES, useInternalStorage = false),
    APP_EXTERNAL_DOWNLOADS("应用外部 Download 目录", Environment.DIRECTORY_DOWNLOADS, useInternalStorage = false)
}

/**
 * Manages BitTorrent magnet downloads and sequential HTTP streaming via libtorrent4j.
 *
 * - Defaults to app-private internal storage (`context.filesDir`) to bypass Android FUSE
 *   (MediaProvider), which can crash under libtorrent's concurrent native disk I/O on Android 15/16.
 * - Never retains SWIG `TorrentHandle` / `TorrentInfo` objects from Alert callbacks; all native
 *   operations resolve a fresh, owned handle via `sessionManager.find(sha1)` under [nativeLock].
 */
class TorrentEngine(private val appContext: Context) {

    companion object {
        private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "avi", "webm", "mov", "m4v", "ts", "flv", "wmv")
        private const val PREFS_NAME = "torrent_settings_prefs"
        // v2 key migrates existing installs away from FUSE external storage to crash-free internal storage
        private const val KEY_STORAGE_LOCATION = "storage_location_v2"
        private const val KEY_SUBDIR = "subdir"
        private const val KEY_CUSTOM_EXPORT_TREE_URI = "custom_export_tree_uri"
        const val DEFAULT_SUBDIR = "torrents"
    }

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val startLock = Any()
    private val nativeLock = Any()

    fun getStorageLocation(): TorrentStorageLocation {
        val name = prefs.getString(KEY_STORAGE_LOCATION, TorrentStorageLocation.APP_INTERNAL_FILES.name)
        return TorrentStorageLocation.entries.firstOrNull { it.name == name }
            ?: TorrentStorageLocation.APP_INTERNAL_FILES
    }

    fun getSubDirName(): String {
        val raw = prefs.getString(KEY_SUBDIR, DEFAULT_SUBDIR).orEmpty()
        return raw.replace(Regex("""[\\/:*?"<>|]"""), "").trim().ifBlank { DEFAULT_SUBDIR }
    }

    fun updateSaveLocation(location: TorrentStorageLocation, subDirName: String) {
        val clean = subDirName.replace(Regex("""[\\/:*?"<>|]"""), "").trim().ifBlank { DEFAULT_SUBDIR }
        prefs.edit {
            putString(KEY_STORAGE_LOCATION, location.name)
            putString(KEY_SUBDIR, clean)
        }
    }

    /**
     * Detects a mounted removable SD card app-specific directory (directly writable by native
     * libtorrent4j with zero extra runtime permissions on Android 9–17).
     */
    fun getSdCardStorageInfo(): SdCardStorageInfo? {
        val externalDirs = runCatching { appContext.getExternalFilesDirs(null) }.getOrNull() ?: return null
        val sdDir = externalDirs.drop(1).firstOrNull { dir ->
            dir != null &&
                runCatching {
                    Environment.isExternalStorageRemovable(dir) &&
                        Environment.getExternalStorageState(dir) == Environment.MEDIA_MOUNTED
                }.getOrDefault(false)
        } ?: externalDirs.drop(1).firstOrNull { dir ->
            dir != null &&
                runCatching { Environment.getExternalStorageState(dir) == Environment.MEDIA_MOUNTED }
                    .getOrDefault(false)
        } ?: return null

        if (!sdDir.exists()) sdDir.mkdirs()
        val (freeBytes, totalBytes) = runCatching {
            val stat = StatFs(sdDir.absolutePath)
            stat.availableBytes to stat.totalBytes
        }.getOrDefault(0L to 0L)

        val match = Regex("""^/storage/([^/]+)/""").find(sdDir.absolutePath)
        val volId = match?.groupValues?.getOrNull(1).orEmpty()
        val label = if (volId.isNotBlank() && !volId.equals("emulated", ignoreCase = true)) {
            "SD卡 ($volId)"
        } else {
            "外置 SD 卡"
        }
        return SdCardStorageInfo(
            rootDir = sdDir,
            volumeLabel = label,
            freeBytes = freeBytes,
            totalBytes = totalBytes
        )
    }

    fun getCustomExportTreeUri(): Uri? {
        val raw = prefs.getString(KEY_CUSTOM_EXPORT_TREE_URI, null)?.trim().orEmpty()
        if (raw.isBlank()) return null
        return runCatching { raw.toUri() }.getOrNull()
    }

    fun hasCustomExportFolder(): Boolean = getCustomExportTreeUri() != null

    fun setCustomExportTreeUri(treeUri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(treeUri, flags)
        }
        prefs.edit { putString(KEY_CUSTOM_EXPORT_TREE_URI, treeUri.toString()) }
    }

    fun clearCustomExportTreeUri() {
        prefs.edit { remove(KEY_CUSTOM_EXPORT_TREE_URI) }
    }

    fun getExportDisplayPath(): String {
        val customUri = getCustomExportTreeUri()
        return if (customUri != null) {
            AppDownloadManager.formatTreeUriDisplayPath(customUri)
        } else {
            "内部存储/Download/MediaPlus"
        }
    }

    fun getSaveDisplayPath(): String {
        val location = getStorageLocation()
        if (location.useSdCard) {
            val sdInfo = getSdCardStorageInfo()
            return if (sdInfo != null) {
                "${sdInfo.volumeLabel}/Android/data/${appContext.packageName}/files/${getSubDirName()}"
            } else {
                "外置 SD 卡 (未检测到挂载，临时回退至内部存储)"
            }
        }
        return getSaveRootDir().absolutePath
    }

    fun getSaveRootDir(): File {
        val location = getStorageLocation()
        val baseDir = when {
            location.useInternalStorage -> appContext.filesDir
            location.useSdCard -> getSdCardStorageInfo()?.rootDir ?: appContext.filesDir
            else -> appContext.getExternalFilesDir(location.envType) ?: appContext.filesDir
        }
        return File(baseDir, getSubDirName()).apply {
            if (!exists()) mkdirs()
        }
    }

    private val sessionManager = SessionManager()
    private val httpServer = LocalTorrentHttpServer()
    private val started = AtomicBoolean(false)

    fun exposeLocalFileForCast(file: File): String = httpServer.registerLocalFile(file)

    private data class ActiveEntry(
        val infoHash: String,
        val title: String,
        val magnetUri: String,
        val saveDir: File,
        var streamMode: Boolean,
        var metadataConfigured: Boolean = false,
        var videoFileIndex: Int = -1,
        var videoFileName: String = "",
        var videoFile: File? = null,
        var videoFileSize: Long = 0L,
        var fileOffsetInTorrent: Long = 0L,
        var pieceLength: Long = 0L,
        var totalPieces: Int = 0,
        var firstPiece: Int = -1,
        var lastPiece: Int = -1,
        var streamUrl: String = "",
        var errorMessage: String = ""
    )

    private val activeEntries = ConcurrentHashMap<String, ActiveEntry>()

    private val _tasks = MutableStateFlow<List<TorrentTask>>(emptyList())
    val tasks: StateFlow<List<TorrentTask>> = _tasks.asStateFlow()

    /**
     * Thread-safe bridge for [LocalTorrentHttpServer] that always resolves an owned [TorrentHandle]
     * via [sessionManager.find] instead of holding onto temporary JNI wrappers from Alerts.
     */
    private val pieceBridge = object : LocalTorrentHttpServer.PieceBridge {
        override fun isTorrentValid(infoHash: String): Boolean {
            if (!started.get()) return false
            val hash = infoHash.lowercase()
            if (!activeEntries.containsKey(hash)) return false
            return synchronized(nativeLock) {
                val handle = findHandleUnsafe(hash)
                handle != null && handle.isValid
            }
        }

        override fun havePiece(infoHash: String, pieceIndex: Int): Boolean {
            if (!started.get()) return false
            val hash = infoHash.lowercase()
            val entry = activeEntries[hash] ?: return false
            if (pieceIndex < 0 || pieceIndex >= entry.totalPieces) return false
            return synchronized(nativeLock) {
                runCatching {
                    val handle = findHandleUnsafe(hash) ?: return@runCatching false
                    if (!handle.isValid) return@runCatching false
                    val st = handle.status()
                    if (!st.hasMetadata()) return@runCatching false
                    handle.havePiece(pieceIndex)
                }.getOrDefault(false)
            }
        }

        override fun prioritizeWindow(infoHash: String, startPiece: Int, totalPieces: Int, lookahead: Int) {
            if (!started.get()) return
            val hash = infoHash.lowercase()
            val entry = activeEntries[hash] ?: return
            val maxPieces = entry.totalPieces.coerceAtMost(totalPieces)
            if (maxPieces <= 0) return
            synchronized(nativeLock) {
                runCatching {
                    val handle = findHandleUnsafe(hash) ?: return@runCatching
                    if (!handle.isValid) return@runCatching
                    val st = handle.status()
                    if (!st.hasMetadata()) return@runCatching
                    for (i in 0 until lookahead) {
                        val piece = startPiece + i
                        if (piece in 0 until maxPieces && !handle.havePiece(piece)) {
                            handle.piecePriority(piece, Priority.TOP_PRIORITY)
                            handle.setPieceDeadline(piece, (i + 1) * 200)
                        }
                    }
                }
            }
        }
    }

    fun ensureStarted() {
        if (started.get()) return
        synchronized(startLock) {
            if (started.get()) return
            try {
                val sp = SettingsPack().apply {
                    activeDownloads(3)
                    activeSeeds(1)
                    activeLimit(6)
                    connectionsLimit(100)
                    // Keep file descriptors & native disk I/O conservative for mobile stability
                    setInteger(settings_pack.int_types.file_pool_size.swigValue(), 16)
                    setInteger(settings_pack.int_types.aio_threads.swigValue(), 2)
                    setInteger(settings_pack.int_types.checking_mem_usage.swigValue(), 64)
                    setInteger(settings_pack.int_types.max_queued_disk_bytes.swigValue(), 8 * 1024 * 1024)
                    setString(
                        settings_pack.string_types.dht_bootstrap_nodes.swigValue(),
                        "router.bittorrent.com:6881,dht.transmissionbt.com:6881,router.utorrent.com:6881,dht.aelitis.com:6881"
                    )
                }
                sessionManager.addListener(object : AlertListener {
                    override fun types(): IntArray = intArrayOf(
                        AlertType.METADATA_RECEIVED.swig(),
                        AlertType.TORRENT_FINISHED.swig(),
                        AlertType.TORRENT_ERROR.swig()
                    )

                    override fun alert(alert: Alert<*>) {
                        runCatching {
                            when (alert) {
                                is MetadataReceivedAlert -> {
                                    // Never retain alert.handle(); schedule async refresh via owned findHandle()
                                    scope.launch { runCatching { refreshAllTasks() } }
                                }

                                is TorrentFinishedAlert -> {
                                    scope.launch { runCatching { refreshAllTasks() } }
                                }

                                is TorrentErrorAlert -> {
                                    val hash = alert.handle()?.infoHash()?.toHex()?.lowercase().orEmpty()
                                    val errMsg = alert.error()?.getMessage().orEmpty()
                                    if (hash.isNotBlank() && errMsg.isNotBlank()) {
                                        activeEntries[hash]?.errorMessage = errMsg
                                    }
                                    scope.launch { runCatching { refreshAllTasks() } }
                                }
                            }
                        }
                    }
                })
                sessionManager.start(SessionParams(sp))
                if (!sessionManager.isDhtRunning) {
                    sessionManager.startDht()
                }
                httpServer.start()
                started.set(true)
                startPollingLoop()
            } catch (t: Throwable) {
                started.set(false)
                throw t
            }
        }
    }

    /**
     * Starts downloading a magnet URI. If [streamMode] is true, enables sequential downloading
     * and prioritizes head/tail pieces of the largest video file so Media3 can play immediately.
     */
    fun startMagnet(magnetUri: String, title: String, streamMode: Boolean): String {
        ensureStarted()
        val enriched = MagnetUtils.enrichMagnetWithTrackers(magnetUri)
        val hash = MagnetUtils.extractInfoHash(enriched)
        require(hash.isNotBlank()) { "无效的磁力链接（无法提取 InfoHash）" }

        val taskDir = File(getSaveRootDir(), hash).apply { if (!exists()) mkdirs() }
        val existing = activeEntries[hash]
        if (existing != null) {
            existing.streamMode = existing.streamMode || streamMode
            synchronized(nativeLock) {
                findHandleUnsafe(hash)?.let { handle ->
                    if (handle.isValid) {
                        if (streamMode) {
                            handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
                        }
                        handle.resume()
                        configureMetadataIfNeededUnsafe(hash, handle)
                    }
                }
            }
            refreshAllTasks()
            return hash
        }

        val entry = ActiveEntry(
            infoHash = hash,
            title = title.ifBlank { "磁力任务 ${hash.take(8)}" },
            magnetUri = enriched,
            saveDir = taskDir,
            streamMode = streamMode
        )
        activeEntries[hash] = entry

        val flags = if (streamMode) {
            TorrentFlags.SEQUENTIAL_DOWNLOAD
        } else {
            org.libtorrent4j.swig.torrent_flags_t()
        }
        synchronized(nativeLock) {
            sessionManager.download(enriched, taskDir, flags)
        }
        refreshAllTasks()
        return hash
    }

    fun togglePause(infoHash: String) {
        val hash = infoHash.lowercase()
        synchronized(nativeLock) {
            val handle = findHandleUnsafe(hash) ?: return
            if (!handle.isValid) return
            val status = handle.status()
            if (status.flags().and_(TorrentFlags.PAUSED).non_zero()) {
                handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
                handle.resume()
            } else {
                handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
                handle.pause()
            }
        }
        refreshAllTasks()
    }

    fun removeTask(infoHash: String, deleteFiles: Boolean = true) {
        val hash = infoHash.lowercase()
        httpServer.unregisterTarget(hash)
        val entry = activeEntries.remove(hash)
        synchronized(nativeLock) {
            findHandleUnsafe(hash)?.let { handle ->
                if (handle.isValid) {
                    if (deleteFiles) {
                        sessionManager.remove(handle, SessionHandle.DELETE_FILES)
                    } else {
                        sessionManager.remove(handle)
                    }
                }
            }
        }
        if (deleteFiles) {
            entry?.saveDir?.deleteRecursively()
        }
        refreshAllTasks()
    }

    /**
     * Safely exports a completed torrent video file into either a user-selected custom SAF/SD-card
     * directory or public `Download/MediaPlus` via MediaStore, without exposing libtorrent's native
     * I/O directly to Android FUSE.
     */
    suspend fun exportVideoToPublicDownloads(infoHash: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val hash = infoHash.lowercase()
            val entry = activeEntries[hash]
                ?: error("未找到对应的 BT 任务")
            val sourceFile = entry.videoFile?.takeIf { it.exists() && it.isFile }
                ?: error("视频文件尚未就绪或已被移除")

            val fileName = sourceFile.name
            val ext = fileName.substringAfterLast('.', "mp4").lowercase()
            val mimeType = when (ext) {
                "mp4", "m4v" -> "video/mp4"
                "mkv" -> "video/x-matroska"
                "webm" -> "video/webm"
                "avi" -> "video/x-msvideo"
                "mov" -> "video/quicktime"
                else -> "video/*"
            }

            val customTreeUri = getCustomExportTreeUri()
            if (customTreeUri != null) {
                val resolver = appContext.contentResolver
                val parentDocId = DocumentsContract.getTreeDocumentId(customTreeUri)
                val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(customTreeUri, parentDocId)
                val docUri = DocumentsContract.createDocument(resolver, parentDocUri, mimeType, fileName)
                    ?: error("无法在自定义目录/SD 卡中创建文件，请重新授权下载路径")
                try {
                    resolver.openOutputStream(docUri)?.use { out ->
                        sourceFile.inputStream().use { input ->
                            input.copyTo(out, bufferSize = 256 * 1024)
                        }
                    } ?: error("无法打开自定义目录输出流")
                } catch (t: Throwable) {
                    runCatching { DocumentsContract.deleteDocument(resolver, docUri) }
                    throw t
                }
                return@runCatching "${AppDownloadManager.formatTreeUriDisplayPath(customTreeUri)}/$fileName"
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = appContext.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/MediaPlus")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("无法创建公共下载文件")
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        sourceFile.inputStream().use { input ->
                            input.copyTo(out, bufferSize = 256 * 1024)
                        }
                    } ?: error("无法打开输出流")
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                } catch (t: Throwable) {
                    resolver.delete(uri, null, null)
                    throw t
                }
                "Download/MediaPlus/$fileName"
            } else {
                @Suppress("DEPRECATION")
                val targetDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "MediaPlus"
                ).apply { if (!exists()) mkdirs() }
                val dest = File(targetDir, fileName)
                sourceFile.copyTo(dest, overwrite = true)
                dest.absolutePath
            }
        }
    }

    fun getTask(infoHash: String): TorrentTask? =
        _tasks.value.firstOrNull { it.infoHash.equals(infoHash, ignoreCase = true) }

    /**
     * Must be called while holding [nativeLock]. Returns a freshly owned [TorrentHandle].
     */
    private fun findHandleUnsafe(infoHash: String): TorrentHandle? {
        return runCatching {
            sessionManager.find(Sha1Hash.parseHex(infoHash))
        }.getOrNull()
    }

    /**
     * Must be called while holding [nativeLock] with an owned [TorrentHandle] from [findHandleUnsafe].
     */
    private fun configureMetadataIfNeededUnsafe(hash: String, handle: TorrentHandle) {
        val entry = activeEntries[hash] ?: return
        if (entry.metadataConfigured || !handle.isValid) return
        val status = runCatching { handle.status() }.getOrNull() ?: return
        if (!status.hasMetadata()) return
        val ti = runCatching { handle.torrentFile() }.getOrNull() ?: return
        if (!ti.isValid) return

        val files = ti.files()
        val numFiles = files.numFiles()
        if (numFiles <= 0) return

        var bestVideoIdx = -1
        var bestVideoSize = -1L
        var largestAnyIdx = 0
        var largestAnySize = -1L

        for (i in 0 until numFiles) {
            val size = files.fileSize(i)
            val path = files.filePath(i)
            val ext = path.substringAfterLast('.', "").lowercase()
            if (size > largestAnySize) {
                largestAnySize = size
                largestAnyIdx = i
            }
            if (ext in VIDEO_EXTENSIONS && size > bestVideoSize) {
                bestVideoSize = size
                bestVideoIdx = i
            }
        }

        val chosenIdx = if (bestVideoIdx >= 0) bestVideoIdx else largestAnyIdx
        val chosenPath = files.filePath(chosenIdx)
        val chosenSize = files.fileSize(chosenIdx)
        val chosenOffset = files.fileOffset(chosenIdx).coerceAtLeast(0L)
        val pieceLen = ti.pieceLength().toLong().coerceAtLeast(16_384L)
        val totalPieces = ti.numPieces().coerceAtLeast(1)
        val chosenFile = File(entry.saveDir, chosenPath)

        val firstPiece = (chosenOffset / pieceLen).toInt().coerceIn(0, totalPieces - 1)
        val lastByte = (chosenOffset + max(0L, chosenSize - 1L)).coerceAtLeast(chosenOffset)
        val lastPiece = (lastByte / pieceLen).toInt().coerceIn(firstPiece, totalPieces - 1)

        entry.videoFileIndex = chosenIdx
        entry.videoFileName = chosenFile.name
        entry.videoFile = chosenFile
        entry.videoFileSize = chosenSize
        entry.fileOffsetInTorrent = chosenOffset
        entry.pieceLength = pieceLen
        entry.totalPieces = totalPieces
        entry.firstPiece = firstPiece
        entry.lastPiece = lastPiece

        if (entry.streamMode) {
            handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
            // Focus bandwidth on the main video file first
            if (numFiles > 1) {
                val priorities = Array(numFiles) { idx ->
                    if (idx == chosenIdx) Priority.DEFAULT else Priority.IGNORE
                }
                runCatching { handle.prioritizeFiles(priorities) }
            }
            prioritizeHeadAndTailPiecesUnsafe(handle, firstPiece, lastPiece, totalPieces)
        }

        entry.streamUrl = httpServer.registerTarget(
            LocalTorrentHttpServer.StreamTarget(
                infoHash = hash,
                file = chosenFile,
                fileSize = chosenSize,
                fileOffsetInTorrent = chosenOffset,
                pieceLength = pieceLen,
                totalPieces = totalPieces,
                bridge = pieceBridge
            )
        )
        entry.metadataConfigured = true
    }

    private fun prioritizeHeadAndTailPiecesUnsafe(
        handle: TorrentHandle,
        firstPiece: Int,
        lastPiece: Int,
        totalPieces: Int
    ) {
        if (firstPiece < 0 || lastPiece < firstPiece || totalPieces <= 0) return
        val totalVideoPieces = (lastPiece - firstPiece + 1).coerceAtLeast(1)

        // Prioritize first ~2% (min 3, max 12 pieces) and last 2 pieces (for MP4 moov atom)
        val headCount = (totalVideoPieces / 50).coerceIn(3, 12)
        for (p in firstPiece until (firstPiece + headCount).coerceAtMost(lastPiece + 1)) {
            if (p in 0 until totalPieces) {
                runCatching {
                    handle.piecePriority(p, Priority.TOP_PRIORITY)
                    handle.setPieceDeadline(p, (p - firstPiece + 1) * 150)
                }
            }
        }
        val tailStart = (lastPiece - 1).coerceAtLeast(firstPiece)
        for (p in tailStart..lastPiece) {
            if (p in 0 until totalPieces) {
                runCatching {
                    handle.piecePriority(p, Priority.TOP_PRIORITY)
                    handle.setPieceDeadline(p, 300)
                }
            }
        }
    }

    private fun isStreamReadyUnsafe(handle: TorrentHandle, entry: ActiveEntry): Boolean {
        if (!entry.metadataConfigured || entry.videoFileSize <= 0L || entry.totalPieces <= 0) return false
        val first = entry.firstPiece
        val last = entry.lastPiece
        if (first < 0 || first >= entry.totalPieces) return false
        val second = (first + 1).coerceAtMost(last).coerceIn(0, entry.totalPieces - 1)
        return runCatching {
            handle.havePiece(first) && handle.havePiece(second)
        }.getOrDefault(false)
    }

    private fun startPollingLoop() {
        scope.launch {
            while (isActive) {
                runCatching { refreshAllTasks() }
                delay(1000)
            }
        }
    }

    private fun refreshAllTasks() {
        val list = activeEntries.values.map { entry ->
            synchronized(nativeLock) {
                val handle = findHandleUnsafe(entry.infoHash)
                if (handle == null || !handle.isValid) {
                    TorrentTask(
                        infoHash = entry.infoHash,
                        title = entry.title,
                        magnetUri = entry.magnetUri,
                        state = if (entry.errorMessage.isNotBlank()) TorrentTaskState.ERROR else TorrentTaskState.FETCHING_METADATA,
                        errorMessage = entry.errorMessage
                    )
                } else {
                    configureMetadataIfNeededUnsafe(entry.infoHash, handle)
                    val status = handle.status()
                    val isPaused = status.flags().and_(TorrentFlags.PAUSED).non_zero()
                    val isFinished = status.isFinished || status.isSeeding
                    val hasMetadata = status.hasMetadata() && entry.metadataConfigured

                    val readyToStream = hasMetadata && entry.streamMode &&
                        isStreamReadyUnsafe(handle, entry)

                    val state = when {
                        entry.errorMessage.isNotBlank() -> TorrentTaskState.ERROR
                        isFinished -> TorrentTaskState.COMPLETED
                        isPaused -> TorrentTaskState.PAUSED
                        !hasMetadata -> TorrentTaskState.FETCHING_METADATA
                        readyToStream -> TorrentTaskState.READY_TO_STREAM
                        entry.streamMode -> TorrentTaskState.BUFFERING
                        else -> TorrentTaskState.DOWNLOADING
                    }

                    TorrentTask(
                        infoHash = entry.infoHash,
                        title = entry.title,
                        magnetUri = entry.magnetUri,
                        state = state,
                        progress = status.progress(),
                        downloadRateBps = status.downloadPayloadRate().toLong(),
                        uploadRateBps = status.uploadPayloadRate().toLong(),
                        numPeers = status.numPeers(),
                        totalSize = if (entry.videoFileSize > 0L) entry.videoFileSize else status.totalWanted(),
                        downloadedSize = status.totalWantedDone(),
                        videoFileName = entry.videoFileName,
                        videoFilePath = entry.videoFile?.absolutePath.orEmpty(),
                        streamUrl = entry.streamUrl,
                        errorMessage = entry.errorMessage
                    )
                }
            }
        }
        _tasks.update { list }
    }

    fun shutdown() {
        httpServer.stop()
        if (started.compareAndSet(true, false)) {
            synchronized(nativeLock) {
                runCatching { sessionManager.stop() }
            }
        }
    }
}
