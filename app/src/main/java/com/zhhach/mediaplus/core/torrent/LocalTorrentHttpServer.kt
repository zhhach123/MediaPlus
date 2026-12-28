package com.zhhach.mediaplus.core.torrent

import org.libtorrent4j.Priority
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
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
 */
class LocalTorrentHttpServer {

    data class StreamTarget(
        val infoHash: String,
        val handle: TorrentHandle,
        val torrentInfo: TorrentInfo,
        val fileIndex: Int,
        val file: File,
        val fileSize: Long
    )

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
                    clientPool.execute { handleClient(client) }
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
            if (target == null || !target.handle.isValid) {
                writeSimpleResponse(out, "404 Not Found", "Stream not ready")
                return
            }

            val totalLength = target.fileSize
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
        val ti = target.torrentInfo
        val handle = target.handle
        val pieceLength = ti.pieceLength().toLong().coerceAtLeast(16_384L)
        val totalPieces = ti.numPieces()

        // Prioritize the starting piece and a small lookahead window immediately
        val startPiece = ti.mapFile(target.fileIndex, rangeStart, 1).piece()
        prioritizeWindow(handle, startPiece, totalPieces)

        // Wait briefly for the backing file to be created by libtorrent
        var fileWait = 0
        while (!target.file.exists() && fileWait < 120 && running.get() && handle.isValid) {
            Thread.sleep(250)
            fileWait++
        }
        if (!target.file.exists()) return

        RandomAccessFile(target.file, "r").use { raf ->
            val buffer = ByteArray(64 * 1024)
            var currentPos = rangeStart
            while (currentPos <= rangeEnd && running.get() && handle.isValid) {
                val neededPiece = ti.mapFile(target.fileIndex, currentPos, 1).piece()
                if (!waitForPiece(handle, neededPiece, totalPieces)) {
                    break
                }

                // Determine how many contiguous bytes are ready within this piece
                val nextPieceBoundary = ((currentPos / pieceLength) + 1) * pieceLength
                val maxReadable = min(rangeEnd - currentPos + 1L, buffer.size.toLong())
                    .coerceAtMost((nextPieceBoundary - currentPos).coerceAtLeast(1L))
                    .toInt()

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

    private fun prioritizeWindow(handle: TorrentHandle, startPiece: Int, totalPieces: Int) {
        if (!handle.isValid) return
        val lookahead = 8
        for (i in 0 until lookahead) {
            val piece = startPiece + i
            if (piece in 0 until totalPieces && !handle.havePiece(piece)) {
                runCatching {
                    handle.piecePriority(piece, Priority.TOP_PRIORITY)
                    handle.setPieceDeadline(piece, (i + 1) * 200)
                }
            }
        }
    }

    private fun waitForPiece(handle: TorrentHandle, piece: Int, totalPieces: Int): Boolean {
        if (!handle.isValid) return false
        if (handle.havePiece(piece)) return true
        prioritizeWindow(handle, piece, totalPieces)
        val deadlineMs = System.currentTimeMillis() + 60_000L
        while (running.get() && handle.isValid && System.currentTimeMillis() < deadlineMs) {
            if (handle.havePiece(piece)) return true
            Thread.sleep(150)
        }
        return handle.isValid && handle.havePiece(piece)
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
