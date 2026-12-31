package com.zhhach.mediaplus.desktop.core

import com.zhhach.mediaplus.core.storage.KeyValueStore
import com.zhhach.mediaplus.core.storage.edit
import com.zhhach.mediaplus.core.torrent.LocalTorrentHttpServer
import com.zhhach.mediaplus.core.torrent.TrackerListManager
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
import org.libtorrent4j.AnnounceEntry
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

/**
 * Desktop BitTorrent engine powered by libtorrent4j + shared [LocalTorrentHttpServer]
 * for sequential magnet streaming (边下边播) and offline BT downloads.
 */
class DesktopTorrentEngine(
    private val prefs: KeyValueStore = DesktopPaths.prefs("desktop_torrent_prefs")
) {
    companion object {
        private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "avi", "webm", "mov", "m4v", "ts", "flv", "wmv")
        private const val KEY_SAVE_DIR = "bt_save_dir"
    }

    private val trackerListManager = TrackerListManager(DesktopPaths.prefs(TrackerListManager.PREFS_NAME))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val startLock = Any()
    private val nativeLock = Any()
    private val started = AtomicBoolean(false)

    private var sessionManager: SessionManager? = null
    private val httpServer = LocalTorrentHttpServer()

    private val _tasks = MutableStateFlow<List<TorrentTask>>(emptyList())
    val tasks: StateFlow<List<TorrentTask>> = _tasks.asStateFlow()

    private val streamingHashes = ConcurrentHashMap.newKeySet<String>()
    private val registeredStreamHashes = ConcurrentHashMap.newKeySet<String>()

    fun getSaveDir(): File {
        val saved = prefs.getString(KEY_SAVE_DIR, "").orEmpty().trim()
        val dir = if (saved.isNotBlank()) File(saved) else DesktopPaths.defaultTorrentDownloadDir
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun setSaveDir(dir: File) {
        if (!dir.exists()) dir.mkdirs()
        prefs.edit { putString(KEY_SAVE_DIR, dir.absolutePath) }
    }

    private fun ensureStarted() {
        if (started.get()) return
        synchronized(startLock) {
            if (started.get()) return
            httpServer.start()
            val sm = SessionManager()
            sm.addListener(object : AlertListener {
                override fun types(): IntArray = intArrayOf(
                    AlertType.METADATA_RECEIVED.swig(),
                    AlertType.TORRENT_FINISHED.swig(),
                    AlertType.TORRENT_ERROR.swig()
                )

                override fun alert(alert: Alert<*>) {
                    when (alert) {
                        is MetadataReceivedAlert -> {
                            val hash = runCatching { alert.handle().infoHash().toHex().lowercase() }.getOrNull()
                            if (!hash.isNullOrBlank()) {
                                scope.launch { configureTorrentAfterMetadata(hash) }
                            }
                        }
                        is TorrentFinishedAlert -> {
                            val hash = runCatching { alert.handle().infoHash().toHex().lowercase() }.getOrNull()
                            if (!hash.isNullOrBlank()) {
                                updateTask(hash) { it.copy(state = TorrentTaskState.COMPLETED, progress = 1f) }
                            }
                        }
                        is TorrentErrorAlert -> {
                            val hash = runCatching { alert.handle().infoHash().toHex().lowercase() }.getOrNull()
                            val msg = runCatching { alert.error()?.getMessage() }.getOrNull().orEmpty().ifBlank { "下载出错" }
                            if (!hash.isNullOrBlank()) {
                                updateTask(hash) { it.copy(state = TorrentTaskState.ERROR, errorMessage = msg) }
                            }
                        }
                    }
                }
            })

            val sp = SettingsPack().apply {
                setBoolean(settings_pack.bool_types.enable_dht.swigValue(), true)
                setBoolean(settings_pack.bool_types.enable_lsd.swigValue(), true)
                setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), true)
                setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), true)
                setInteger(settings_pack.int_types.connections_limit.swigValue(), 250)
                setInteger(settings_pack.int_types.active_downloads.swigValue(), 6)
                setString(
                    settings_pack.string_types.dht_bootstrap_nodes.swigValue(),
                    "router.bittorrent.com:6881,router.utorrent.com:6881,dht.transmissionbt.com:6881,dht.aelitis.com:6881"
                )
            }
            sm.start(SessionParams(sp))
            sessionManager = sm
            started.set(true)

            scope.launch {
                runCatching { trackerListManager.refreshIfNeeded() }
            }
            scope.launch { pollLoop() }
        }
    }

    suspend fun startStreaming(magnetUri: String, title: String): Result<TorrentTask> = withContext(Dispatchers.IO) {
        startTorrentInternal(magnetUri = magnetUri, title = title, forStreaming = true)
    }

    suspend fun startDownload(magnetUri: String, title: String): Result<TorrentTask> = withContext(Dispatchers.IO) {
        startTorrentInternal(magnetUri = magnetUri, title = title, forStreaming = false)
    }

    private fun startTorrentInternal(
        magnetUri: String,
        title: String,
        forStreaming: Boolean
    ): Result<TorrentTask> = runCatching {
        ensureStarted()
        val infoHash = MagnetUtils.extractInfoHash(magnetUri)
        if (infoHash.isBlank()) error("无效的磁力链接或 InfoHash")
        val enrichedMagnet = MagnetUtils.buildMagnetUri(infoHash, title.ifBlank { infoHash })
        if (forStreaming) streamingHashes.add(infoHash)

        val saveDir = getSaveDir()
        val existingTask = _tasks.value.firstOrNull { it.infoHash.equals(infoHash, true) }
        val initialTask = existingTask ?: TorrentTask(
            infoHash = infoHash,
            title = title.ifBlank { infoHash },
            magnetUri = enrichedMagnet,
            state = TorrentTaskState.FETCHING_METADATA
        )
        upsertTask(initialTask)

        synchronized(nativeLock) {
            val sm = sessionManager ?: error("BT 引擎未启动")
            val sha1 = Sha1Hash.parseHex(infoHash)
            val existingHandle = runCatching { sm.find(sha1) }.getOrNull()
            if (existingHandle == null || !existingHandle.isValid) {
                sm.download(enrichedMagnet, saveDir, TorrentFlags.SEQUENTIAL_DOWNLOAD)
            } else {
                existingHandle.resume()
            }
        }

        scope.launch {
            delay(600)
            injectTrackers(infoHash)
            configureTorrentAfterMetadata(infoHash)
        }
        _tasks.value.firstOrNull { it.infoHash.equals(infoHash, true) } ?: initialTask
    }

    private fun injectTrackers(infoHash: String) {
        synchronized(nativeLock) {
            val sm = sessionManager ?: return
            val handle = runCatching { sm.find(Sha1Hash.parseHex(infoHash)) }.getOrNull() ?: return
            if (!handle.isValid) return
            MagnetUtils.activeTrackers().take(35).forEach { tracker ->
                runCatching { handle.addTracker(AnnounceEntry(tracker)) }
            }
        }
    }

    private fun configureTorrentAfterMetadata(infoHash: String) {
        var streamTarget: LocalTorrentHttpServer.StreamTarget? = null
        var videoName = ""
        var videoPath = ""
        var totalSize = 0L

        synchronized(nativeLock) {
            val sm = sessionManager ?: return
            val handle = runCatching { sm.find(Sha1Hash.parseHex(infoHash)) }.getOrNull() ?: return
            if (!handle.isValid) return
            val ti = runCatching { handle.torrentFile() }.getOrNull() ?: return
            val files = ti.files()
            val numFiles = files.numFiles()
            if (numFiles <= 0) return

            // Pick largest video file (or largest file overall)
            var bestIdx = 0
            var bestSize = -1L
            var foundVideo = false
            for (i in 0 until numFiles) {
                val path = files.filePath(i)
                val ext = path.substringAfterLast('.', "").lowercase()
                val size = files.fileSize(i)
                val isVideo = ext in VIDEO_EXTENSIONS
                if (isVideo && (!foundVideo || size > bestSize)) {
                    foundVideo = true
                    bestIdx = i
                    bestSize = size
                } else if (!foundVideo && size > bestSize) {
                    bestIdx = i
                    bestSize = size
                }
            }

            if (streamingHashes.contains(infoHash)) {
                val priorities = Array(numFiles) { idx ->
                    if (idx == bestIdx) Priority.TOP_PRIORITY else Priority.IGNORE
                }
                runCatching { handle.prioritizeFiles(priorities) }
                runCatching { handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD) }
            }

            val relPath = files.filePath(bestIdx)
            val targetFile = File(getSaveDir(), relPath)
            videoName = targetFile.name
            videoPath = targetFile.absolutePath
            totalSize = files.fileSize(bestIdx)
            val fileOffset = files.fileOffset(bestIdx)
            val pieceLength = ti.pieceLength().toLong().coerceAtLeast(16 * 1024L)
            val numPieces = ti.numPieces().coerceAtLeast(1)

            // Prioritize head & tail pieces for instant MP4/MKV moov atom readiness
            if (streamingHashes.contains(infoHash)) {
                val startPiece = (fileOffset / pieceLength).toInt().coerceIn(0, numPieces - 1)
                val endPiece = ((fileOffset + totalSize - 1).coerceAtLeast(0L) / pieceLength).toInt().coerceIn(0, numPieces - 1)
                for (p in startPiece..minOf(endPiece, startPiece + 8)) {
                    runCatching { handle.piecePriority(p, Priority.TOP_PRIORITY) }
                    runCatching { handle.setPieceDeadline(p, (p - startPiece) * 300) }
                }
                for (p in max(startPiece, endPiece - 3)..endPiece) {
                    runCatching { handle.piecePriority(p, Priority.TOP_PRIORITY) }
                    runCatching { handle.setPieceDeadline(p, 500) }
                }
            }

            streamTarget = LocalTorrentHttpServer.StreamTarget(
                infoHash = infoHash,
                file = targetFile,
                fileSize = totalSize,
                fileOffsetInTorrent = fileOffset,
                pieceLength = pieceLength,
                totalPieces = numPieces,
                bridge = pieceBridge
            )
        }

        val target = streamTarget ?: return
        val url = httpServer.registerTarget(target)
        registeredStreamHashes.add(infoHash)
        updateTask(infoHash) { old ->
            val nextState = when {
                old.state == TorrentTaskState.COMPLETED -> TorrentTaskState.COMPLETED
                streamingHashes.contains(infoHash) -> TorrentTaskState.READY_TO_STREAM
                else -> TorrentTaskState.DOWNLOADING
            }
            old.copy(
                state = nextState,
                totalSize = totalSize,
                videoFileName = videoName,
                videoFilePath = videoPath,
                streamUrl = url
            )
        }
    }

    private val pieceBridge = object : LocalTorrentHttpServer.PieceBridge {
        override fun isTorrentValid(infoHash: String): Boolean = synchronized(nativeLock) {
            val sm = sessionManager ?: return false
            val handle = runCatching { sm.find(Sha1Hash.parseHex(infoHash)) }.getOrNull() ?: return false
            handle.isValid
        }

        override fun havePiece(infoHash: String, pieceIndex: Int): Boolean = synchronized(nativeLock) {
            val sm = sessionManager ?: return false
            val handle = runCatching { sm.find(Sha1Hash.parseHex(infoHash)) }.getOrNull() ?: return false
            if (!handle.isValid) return false
            runCatching { handle.havePiece(pieceIndex) }.getOrDefault(false)
        }

        override fun prioritizeWindow(infoHash: String, startPiece: Int, totalPieces: Int, lookahead: Int) {
            synchronized(nativeLock) {
                val sm = sessionManager ?: return
                val handle = runCatching { sm.find(Sha1Hash.parseHex(infoHash)) }.getOrNull() ?: return
                if (!handle.isValid) return
                val end = (startPiece + lookahead).coerceAtMost(totalPieces - 1)
                for (p in startPiece.coerceAtLeast(0)..end) {
                    runCatching {
                        if (!handle.havePiece(p)) {
                            handle.piecePriority(p, Priority.TOP_PRIORITY)
                            handle.setPieceDeadline(p, (p - startPiece) * 250)
                        }
                    }
                }
            }
        }
    }

    private suspend fun pollLoop() {
        while (scope.isActive && started.get()) {
            val currentTasks = _tasks.value
            if (currentTasks.isNotEmpty()) {
                val updated = currentTasks.map { task ->
                    refreshTaskStatus(task)
                }
                _tasks.value = updated
                // Try configuring tasks that recently received metadata
                updated.filter { it.streamUrl.isBlank() && it.state != TorrentTaskState.ERROR }.forEach { t ->
                    val hasMeta = synchronized(nativeLock) {
                        val h = runCatching { sessionManager?.find(Sha1Hash.parseHex(t.infoHash)) }.getOrNull()
                        h != null && h.isValid && runCatching { h.torrentFile() != null }.getOrDefault(false)
                    }
                    if (hasMeta) configureTorrentAfterMetadata(t.infoHash)
                }
            }
            delay(1000L)
        }
    }

    private fun refreshTaskStatus(task: TorrentTask): TorrentTask {
        return synchronized(nativeLock) {
            val sm = sessionManager ?: return task
            val handle: TorrentHandle = runCatching { sm.find(Sha1Hash.parseHex(task.infoHash)) }.getOrNull()
                ?: return task
            if (!handle.isValid) return task
            val st = runCatching { handle.status() }.getOrNull() ?: return task
            val progress = st.progress().coerceIn(0f, 1f)
            val isPaused = st.flags().and_(TorrentFlags.PAUSED).non_zero()
            val nextState = when {
                progress >= 0.999f || st.isFinished -> TorrentTaskState.COMPLETED
                isPaused -> TorrentTaskState.PAUSED
                !st.hasMetadata() -> TorrentTaskState.FETCHING_METADATA
                streamingHashes.contains(task.infoHash) && task.streamUrl.isNotBlank() -> TorrentTaskState.READY_TO_STREAM
                else -> TorrentTaskState.DOWNLOADING
            }
            task.copy(
                state = nextState,
                progress = progress,
                downloadRateBps = st.downloadPayloadRate().toLong().coerceAtLeast(0L),
                uploadRateBps = st.uploadPayloadRate().toLong().coerceAtLeast(0L),
                numPeers = st.numPeers().coerceAtLeast(0),
                downloadedSize = st.totalWantedDone().coerceAtLeast(0L),
                totalSize = st.totalWanted().takeIf { it > 0L } ?: task.totalSize
            )
        }
    }

    fun togglePause(infoHash: String) {
        synchronized(nativeLock) {
            val sm = sessionManager ?: return
            val handle = runCatching { sm.find(Sha1Hash.parseHex(infoHash)) }.getOrNull() ?: return
            if (!handle.isValid) return
            val paused = handle.status().flags().and_(TorrentFlags.PAUSED).non_zero()
            if (paused) handle.resume() else handle.pause()
        }
    }

    fun removeTask(infoHash: String, deleteFiles: Boolean = false) {
        httpServer.unregisterTarget(infoHash)
        streamingHashes.remove(infoHash)
        registeredStreamHashes.remove(infoHash)
        synchronized(nativeLock) {
            val sm = sessionManager
            val handle = runCatching { sm?.find(Sha1Hash.parseHex(infoHash)) }.getOrNull()
            if (sm != null && handle != null && handle.isValid) {
                if (deleteFiles) {
                    runCatching { sm.remove(handle, SessionHandle.DELETE_FILES) }
                } else {
                    runCatching { sm.remove(handle) }
                }
            }
        }
        _tasks.update { list -> list.filterNot { it.infoHash.equals(infoHash, true) } }
    }

    private fun upsertTask(task: TorrentTask) {
        _tasks.update { list ->
            val idx = list.indexOfFirst { it.infoHash.equals(task.infoHash, true) }
            if (idx >= 0) list.toMutableList().apply { this[idx] = task } else listOf(task) + list
        }
    }

    private fun updateTask(infoHash: String, transform: (TorrentTask) -> TorrentTask) {
        _tasks.update { list ->
            list.map { if (it.infoHash.equals(infoHash, true)) transform(it) else it }
        }
    }

    fun shutdown() {
        started.set(false)
        httpServer.stop()
        synchronized(nativeLock) {
            runCatching { sessionManager?.stop() }
            sessionManager = null
        }
    }
}
