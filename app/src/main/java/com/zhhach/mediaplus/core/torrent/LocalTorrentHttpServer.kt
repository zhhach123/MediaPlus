package com.zhhach.mediaplus.core.torrent

import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min

/**
 * Embedded HTTP/1.1 range server on 127.0.0.1 that bridges libtorrent4j downloads
 * to Media3 ExoPlayer for true sequential torrent streaming (边下边播).
 *
 * Intentionally stores ONLY pure JVM metadata (no native SWIG TorrentHandle / TorrentInfo
 * pointers) to avoid use-after-free SIGSEGV crashes when libtorrent alerts are recycled.
 */
class LocalTorrentHttpServer {

    interface PieceBridge {
        fun isTorrentValid(infoHash: String): Boolean
        fun havePiece(infoHash: String, pieceIndex: Int): Boolean
        fun prioritizeWindow(infoHash: String, startPiece: Int, totalPieces: Int, lookahead: Int = 8)
    }

    data class StreamTarget(
        val infoHash: String,
        val file: File,
        val fileSize: Long,
        val fileOffsetInTorrent: Long,
        val pieceLength: Long,
        val totalPieces: Int,
        val bridge: PieceBridge
    ) {
        fun pieceForFileOffset(posInFile: Long): Int {
            val absOffset = (fileOffsetInTorrent + posInFile).coerceAtLeast(0L)
            return (absOffset / pieceLength).toInt().coerceIn(0, (totalPieces - 1).coerceAtLeast(0))
        }

        fun bytesRemainingInPiece(posInFile: Long): Long {
            val absOffset = (fileOffsetInTorrent + posInFile).coerceAtLeast(0L)
            val offsetInPiece = absOffset % pieceLength
            return (pieceLength - offsetInPiece).coerceAtLeast(1L)
        }
    }

    private val targets = ConcurrentHashMap<String, StreamTarget>()
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val clientPool: ExecutorService = Executors.newCachedThreadPool()

    @Volatile
    var port: Int = 0
        private set

    fun start() {
        if (!running.compareAndSet(false, true)) return
        val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        serverSocket = socket
        port = socket.localPort
        acceptThread = Thread({
            while (running.get()) {
                try {
                    val client = socket.accept()
                    clientPool.execute {
                        runCatching { handleClient(client) }
                    }
                } catch (_: Exception) {
                    if (!running.get()) break
                }
            }
        }, "TorrentHttpServer-Accept").apply {
            isDaemon = true
            start()
        }
    }

    fun registerTarget(target: StreamTarget): String {
        if (!running.get()) start()
        targets[target.infoHash.lowercase()] = target
        return "http://127.0.0.1:$port/stream/${target.infoHash.lowercase()}"
    }

    fun unregisterTarget(infoHash: String) {
        targets.remove(infoHash.lowercase())
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        targets.clear()
    }

    private fun handleClient(socket: Socket) {
        socket.use { sock ->
            sock.soTimeout = 30_000
            val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawPath = URLDecoder.decode(parts[1].substringBefore("?"), "UTF-8")

            var rangeHeader: String? = null
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                if (line.startsWith("Range:", ignoreCase = true)) {
                    rangeHeader = line.substringAfter(":").trim()
                }
            }

            val hash = rawPath.removePrefix("/stream/").lowercase()
            val target = targets[hash]
            val out = sock.getOutputStream()
            if (target == null || !target.bridge.isTorrentValid(hash)) {
                writeSimpleResponse(out, "404 Not Found", "Stream not ready")
                return
            }

            val totalLength = target.fileSize
            if (totalLength <= 0L) {
                writeSimpleResponse(out, "404 Not Found", "Empty media file")
                return
            }

            var rangeStart = 0L
            var rangeEnd = totalLength - 1L
            var isPartial = false

            if (rangeHeader != null && rangeHeader.startsWith("bytes=", ignoreCase = true)) {
                isPartial = true
                val spec = rangeHeader.removePrefix("bytes=").substringBefore(",")
                val bounds = spec.split("-")
                val startStr = bounds.getOrNull(0)?.trim().orEmpty()
                val endStr = bounds.getOrNull(1)?.trim().orEmpty()
                if (startStr.isNotEmpty()) {
                    rangeStart = startStr.toLongOrNull() ?: 0L
                    rangeEnd = endStr.toLongOrNull()?.coerceAtMost(totalLength - 1L) ?: (totalLength - 1L)
                } else if (endStr.isNotEmpty()) {
                    val suffixLen = endStr.toLongOrNull() ?: 0L
                    rangeStart = (totalLength - suffixLen).coerceAtLeast(0L)
                    rangeEnd = totalLength - 1L
                }
            }

            if (rangeStart >= totalLength || rangeStart > rangeEnd) {
                val header = buildString {
                    append("HTTP/1.1 416 Range Not Satisfiable\r\n")
                    append("Content-Range: bytes */$totalLength\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(header.toByteArray())
                out.flush()
                return
            }

            val contentLength = rangeEnd - rangeStart + 1L
            val mimeType = guessMimeType(target.file.name)
            val statusLine = if (isPartial) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"
            val headers = buildString {
                append("$statusLine\r\n")
                append("Content-Type: $mimeType\r\n")
                append("Accept-Ranges: bytes\r\n")
                append("Content-Length: $contentLength\r\n")
                if (isPartial) {
                    append("Content-Range: bytes $rangeStart-$rangeEnd/$totalLength\r\n")
                }
                append("Connection: close\r\n\r\n")
            }
            out.write(headers.toByteArray())
            out.flush()

            if (method == "HEAD") return

            streamRange(target, rangeStart, rangeEnd, out)
        }
    }

    private fun streamRange(
        target: StreamTarget,
        rangeStart: Long,
        rangeEnd: Long,
        out: OutputStream
    ) {
        val hash = target.infoHash
        val bridge = target.bridge

        // Prioritize the starting piece and a small lookahead window immediately
        val startPiece = target.pieceForFileOffset(rangeStart)
        bridge.prioritizeWindow(hash, startPiece, target.totalPieces)

        // Wait briefly for the backing file to be created by libtorrent
        var fileWait = 0
        while (!target.file.exists() && fileWait < 120 && running.get() && bridge.isTorrentValid(hash)) {
            Thread.sleep(250)
            fileWait++
        }
        if (!target.file.exists()) return

        RandomAccessFile(target.file, "r").use { raf ->
            val buffer = ByteArray(64 * 1024)
            var currentPos = rangeStart
            while (currentPos <= rangeEnd && running.get() && bridge.isTorrentValid(hash)) {
                val neededPiece = target.pieceForFileOffset(currentPos)
                if (!waitForPiece(target, neededPiece)) {
                    break
                }

                // Determine how many contiguous bytes are ready within this piece
                val bytesLeftInPiece = target.bytesRemainingInPiece(currentPos)
                val maxReadable = min(rangeEnd - currentPos + 1L, buffer.size.toLong())
                    .coerceAtMost(bytesLeftInPiece)
                    .toInt()
                    .coerceAtLeast(1)

                raf.seek(currentPos)
                val read = raf.read(buffer, 0, maxReadable)
                if (read <= 0) {
                    Thread.sleep(100)
                    continue
                }
                try {
                    out.write(buffer, 0, read)
                    out.flush()
                } catch (_: Exception) {
                    // Client closed connection (e.g., player seeked)
                    break
                }
                currentPos += read
            }
        }
    }

    private fun waitForPiece(target: StreamTarget, piece: Int): Boolean {
        val hash = target.infoHash
        val bridge = target.bridge
        if (!bridge.isTorrentValid(hash)) return false
        if (bridge.havePiece(hash, piece)) return true
        bridge.prioritizeWindow(hash, piece, target.totalPieces)
        val deadlineMs = System.currentTimeMillis() + 60_000L
        while (running.get() && bridge.isTorrentValid(hash) && System.currentTimeMillis() < deadlineMs) {
            if (bridge.havePiece(hash, piece)) return true
            Thread.sleep(150)
        }
        return bridge.isTorrentValid(hash) && bridge.havePiece(hash, piece)
    }

    private fun writeSimpleResponse(out: OutputStream, status: String, body: String) {
        val bytes = body.toByteArray()
        val resp = "HTTP/1.1 $status\r\nContent-Type: text/plain\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        out.write(resp.toByteArray())
        out.write(bytes)
        out.flush()
    }

    private fun guessMimeType(fileName: String): String {
        return when (fileName.substringAfterLast('.', "").lowercase()) {
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "avi" -> "video/x-msvideo"
            "mov" -> "video/quicktime"
            "ts", "m2ts" -> "video/mp2t"
            "flv" -> "video/x-flv"
            else -> "application/octet-stream"
        }
    }
}
