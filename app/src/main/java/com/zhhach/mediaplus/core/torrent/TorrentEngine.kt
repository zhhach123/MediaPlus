package com.zhhach.mediaplus.core.torrent

import android.content.Context
import android.os.Environment
import androidx.core.content.edit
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
import org.libtorrent4j.AlertListener
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionHandle
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.Sha1Hash
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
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

enum class TorrentStorageLocation(val label: String, val envType: String?) {
    APP_EXTERNAL_TORRENTS("应用外部数据目录 (推荐)", null),
    APP_EXTERNAL_MOVIES("应用外部 Movies 目录", Environment.DIRECTORY_MOVIES),
    APP_EXTERNAL_DOWNLOADS("应用外部 Download 目录", Environment.DIRECTORY_DOWNLOADS)
}

/**
 * Manages BitTorrent magnet downloads and sequential HTTP streaming via libtorrent4j.
 */
class TorrentEngine(private val appContext: Context) {

    companion object {
        private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "avi", "webm", "mov", "m4v", "ts", "flv", "wmv")
        private const val PREFS_NAME = "torrent_settings_prefs"
        private const val KEY_STORAGE_LOCATION = "storage_location"
        private const val KEY_SUBDIR = "subdir"
        const val DEFAULT_SUBDIR = "torrents"
    }

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun getStorageLocation(): TorrentStorageLocation {
        val name = prefs.getString(KEY_STORAGE_LOCATION, TorrentStorageLocation.APP_EXTERNAL_TORRENTS.name)
        return TorrentStorageLocation.entries.firstOrNull { it.name == name }
            ?: TorrentStorageLocation.APP_EXTERNAL_TORRENTS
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

    fun getSaveRootDir(): File {
        val location = getStorageLocation()
        val baseDir = appContext.getExternalFilesDir(location.envType) ?: appContext.filesDir
        return File(baseDir, getSubDirName()).apply {
            if (!exists()) mkdirs()
        }
    }

    private val sessionManager = SessionManager()
    private val httpServer = LocalTorrentHttpServer()
    private val started = AtomicBoolean(false)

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
        var streamUrl: String = "",
        var errorMessage: String = ""
    )

    private val activeEntries = ConcurrentHashMap<String, ActiveEntry>()

    private val _tasks = MutableStateFlow<List<TorrentTask>>(emptyList())
    val tasks: StateFlow<List<TorrentTask>> = _tasks.asStateFlow()

    fun ensureStarted() {
        if (!started.compareAndSet(false, true)) return
        try {
            val sp = SettingsPack().apply {
                activeDownloads(4)
                activeSeeds(2)
                activeLimit(8)
                connectionsLimit(120)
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
                    when (alert) {
                        is MetadataReceivedAlert -> {
                            val handle = alert.handle()
                            val hash = handle.infoHash().toHex().lowercase()
                            configureMetadataIfNeeded(hash, handle)
                        }

                        is TorrentFinishedAlert -> {
                            refreshAllTasks()
                        }

                        is TorrentErrorAlert -> {
                            val hash = alert.handle().infoHash().toHex().lowercase()
                            activeEntries[hash]?.errorMessage = alert.error().getMessage().orEmpty()
                            refreshAllTasks()
                        }
                    }
                }
            })
            sessionManager.start(SessionParams(sp))
            if (!sessionManager.isDhtRunning) {
                sessionManager.startDht()
            }
            httpServer.start()
            startPollingLoop()
        } catch (t: Throwable) {
            started.set(false)
            throw t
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
            findHandle(hash)?.let { handle ->
                if (handle.isValid) {
                    if (streamMode) {
                        handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
                    }
                    handle.resume()
                    configureMetadataIfNeeded(hash, handle)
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
        sessionManager.download(enriched, taskDir, flags)
        refreshAllTasks()
        return hash
    }

    fun togglePause(infoHash: String) {
        val hash = infoHash.lowercase()
        val handle = findHandle(hash) ?: return
        if (!handle.isValid) return
        val status = handle.status()
        if (status.flags().and_(TorrentFlags.PAUSED).non_zero()) {
            handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
            handle.resume()
        } else {
            handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
            handle.pause()
        }
        refreshAllTasks()
    }

    fun removeTask(infoHash: String, deleteFiles: Boolean = true) {
        val hash = infoHash.lowercase()
        httpServer.unregisterTarget(hash)
        val entry = activeEntries.remove(hash)
        findHandle(hash)?.let { handle ->
            if (handle.isValid) {
                if (deleteFiles) {
                    sessionManager.remove(handle, SessionHandle.DELETE_FILES)
                } else {
                    sessionManager.remove(handle)
                }
            }
        }
        if (deleteFiles) {
            entry?.saveDir?.deleteRecursively()
        }
        refreshAllTasks()
    }

    fun getTask(infoHash: String): TorrentTask? =
        _tasks.value.firstOrNull { it.infoHash.equals(infoHash, ignoreCase = true) }

    private fun findHandle(infoHash: String): TorrentHandle? {
        return runCatching {
            sessionManager.find(Sha1Hash.parseHex(infoHash))
        }.getOrNull()
    }

    private fun configureMetadataIfNeeded(hash: String, handle: TorrentHandle) {
        val entry = activeEntries[hash] ?: return
        if (entry.metadataConfigured || !handle.isValid) return
        val ti = runCatching { handle.torrentFile() }.getOrNull() ?: return
        if (!ti.isValid) return

        val files = ti.files()
        val numFiles = files.numFiles()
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
        val chosenFile = File(entry.saveDir, chosenPath)

        entry.videoFileIndex = chosenIdx
        entry.videoFileName = chosenFile.name
        entry.videoFile = chosenFile
        entry.videoFileSize = chosenSize

        if (entry.streamMode) {
            handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
            // Focus bandwidth on the main video file first
            if (numFiles > 1) {
                val priorities = Array(numFiles) { idx ->
                    if (idx == chosenIdx) Priority.DEFAULT else Priority.IGNORE
                }
                runCatching { handle.prioritizeFiles(priorities) }
            }
            prioritizeHeadAndTailPieces(handle, ti, chosenIdx, chosenSize)
        }

        entry.streamUrl = httpServer.registerTarget(
            LocalTorrentHttpServer.StreamTarget(
                infoHash = hash,
                handle = handle,
                torrentInfo = ti,
                fileIndex = chosenIdx,
                file = chosenFile,
                fileSize = chosenSize
            )
        )
        entry.metadataConfigured = true
    }

    private fun prioritizeHeadAndTailPieces(
        handle: TorrentHandle,
        ti: TorrentInfo,
        fileIndex: Int,
        fileSize: Long
    ) {
        if (fileSize <= 0L) return
        val firstPiece = ti.mapFile(fileIndex, 0L, 1).piece()
        val lastPiece = ti.mapFile(fileIndex, max(0L, fileSize - 1L), 1).piece()
        val totalVideoPieces = (lastPiece - firstPiece + 1).coerceAtLeast(1)

        // Prioritize first ~2% (min 3, max 12 pieces) and last 2 pieces (for MP4 moov atom)
        val headCount = (totalVideoPieces / 50).coerceIn(3, 12)
        for (p in firstPiece until (firstPiece + headCount).coerceAtMost(lastPiece + 1)) {
            runCatching {
                handle.piecePriority(p, Priority.TOP_PRIORITY)
                handle.setPieceDeadline(p, (p - firstPiece + 1) * 150)
            }
        }
        val tailStart = (lastPiece - 1).coerceAtLeast(firstPiece)
        for (p in tailStart..lastPiece) {
            runCatching {
                handle.piecePriority(p, Priority.TOP_PRIORITY)
                handle.setPieceDeadline(p, 300)
            }
        }
    }

    private fun isStreamReady(handle: TorrentHandle, ti: TorrentInfo, fileIndex: Int, fileSize: Long): Boolean {
        if (fileSize <= 0L) return false
        val firstPiece = ti.mapFile(fileIndex, 0L, 1).piece()
        val lastPiece = ti.mapFile(fileIndex, max(0L, fileSize - 1L), 1).piece()
        val secondPiece = (firstPiece + 1).coerceAtMost(lastPiece)
        return handle.havePiece(firstPiece) && handle.havePiece(secondPiece)
    }

    private fun startPollingLoop() {
        scope.launch {
            while (isActive) {
                refreshAllTasks()
                delay(1000)
            }
        }
    }

    private fun refreshAllTasks() {
        val list = activeEntries.values.map { entry ->
            val handle = findHandle(entry.infoHash)
            if (handle == null || !handle.isValid) {
                TorrentTask(
                    infoHash = entry.infoHash,
                    title = entry.title,
                    magnetUri = entry.magnetUri,
                    state = if (entry.errorMessage.isNotBlank()) TorrentTaskState.ERROR else TorrentTaskState.FETCHING_METADATA,
                    errorMessage = entry.errorMessage
                )
            } else {
                configureMetadataIfNeeded(entry.infoHash, handle)
                val status = handle.status()
                val isPaused = status.flags().and_(TorrentFlags.PAUSED).non_zero()
                val isFinished = status.isFinished || status.isSeeding
                val ti = runCatching { handle.torrentFile() }.getOrNull()
                val hasMetadata = ti != null && ti.isValid && entry.metadataConfigured

                val readyToStream = hasMetadata && entry.streamMode &&
                    isStreamReady(handle, ti, entry.videoFileIndex, entry.videoFileSize)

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
        _tasks.update { list }
    }

    fun shutdown() {
        httpServer.stop()
        if (started.compareAndSet(true, false)) {
            runCatching { sessionManager.stop() }
        }
    }
}
