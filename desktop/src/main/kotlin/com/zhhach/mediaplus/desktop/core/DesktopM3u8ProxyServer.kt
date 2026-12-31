package com.zhhach.mediaplus.desktop.core

import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.core.player.M3u8AdFilter
import com.zhhach.mediaplus.core.player.M3u8AdFilterResult
import okhttp3.Request
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Local HTTP proxy for Desktop playback that:
 * 1. Injects custom `Referer` / `User-Agent` headers when fetching M3U8 playlists & segments.
 * 2. Applies `:shared`'s [M3u8AdFilter] when enabled to strip spliced ads cleanly.
 * 3. Rewrites relative URIs inside playlists so libVLC / MPV / PotPlayer can fetch segments directly
 *    (or transparently through the proxy when custom headers are needed).
 */
class DesktopM3u8ProxyServer(
    private val isAdFilterEnabled: () -> Boolean
) {
    private data class ProxyEntry(
        val url: String,
        val headers: Map<String, String>,
        val onAdsFiltered: ((M3u8AdFilterResult) -> Unit)? = null
    )

    private val entries = ConcurrentHashMap<String, ProxyEntry>()
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val pool: ExecutorService = Executors.newCachedThreadPool()

    val port: Int
        get() = serverSocket?.localPort ?: 0

    fun ensureStarted(): Int {
        if (running.get() && serverSocket != null && serverSocket?.isClosed == false) {
            return serverSocket!!.localPort
        }
        synchronized(this) {
            if (running.get() && serverSocket != null && serverSocket?.isClosed == false) {
                return serverSocket!!.localPort
            }
            val sock = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
            serverSocket = sock
            running.set(true)
            acceptThread = Thread({
                while (running.get() && !sock.isClosed) {
                    val client = runCatching { sock.accept() }.getOrNull() ?: break
                    pool.execute { handleClient(client) }
                }
            }, "MediaPlus-M3u8Proxy").apply {
                isDaemon = true
                start()
            }
            return sock.localPort
        }
    }

    fun registerPlaylist(
        url: String,
        headers: Map<String, String> = emptyMap(),
        onAdsFiltered: ((M3u8AdFilterResult) -> Unit)? = null
    ): String {
        val listenPort = ensureStarted()
        val id = UUID.randomUUID().toString().replace("-", "").take(12)
        entries[id] = ProxyEntry(url = url, headers = headers, onAdsFiltered = onAdsFiltered)
        if (entries.size > 200) {
            entries.keys.take(entries.size - 120).forEach { entries.remove(it) }
        }
        return "http://127.0.0.1:$listenPort/m3u8/$id/index.m3u8"
    }

    fun registerDirectMedia(
        url: String,
        headers: Map<String, String> = emptyMap()
    ): String {
        val listenPort = ensureStarted()
        val id = UUID.randomUUID().toString().replace("-", "").take(12)
        entries[id] = ProxyEntry(url = url, headers = headers)
        if (entries.size > 200) {
            entries.keys.take(entries.size - 120).forEach { entries.remove(it) }
        }
        return "http://127.0.0.1:$listenPort/proxy/$id"
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        entries.clear()
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            runCatching {
                client.soTimeout = 20_000
                val reader = BufferedReader(InputStreamReader(client.getInputStream()))
                val requestLine = reader.readLine() ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0]
                val path = parts[1].substringBefore("?")
                var rangeHeader: String? = null
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    if (line.startsWith("Range:", ignoreCase = true)) {
                        rangeHeader = line.substringAfter(":").trim()
                    }
                }
                val out = client.getOutputStream()
                when {
                    path.startsWith("/m3u8/") -> {
                        val id = path.removePrefix("/m3u8/").substringBefore("/")
                        val entry = entries[id]
                        if (entry == null) {
                            writeStatus(out, 404, "Not Found")
                        } else {
                            serveM3u8(out, entry)
                        }
                    }
                    path.startsWith("/proxy/") -> {
                        val id = path.removePrefix("/proxy/").substringBefore("/")
                        val entry = entries[id]
                        if (entry == null) {
                            writeStatus(out, 404, "Not Found")
                        } else {
                            serveBinary(out, entry, rangeHeader, isHead = method.equals("HEAD", true))
                        }
                    }
                    else -> writeStatus(out, 404, "Not Found")
                }
            }
        }
    }

    private fun serveM3u8(out: OutputStream, entry: ProxyEntry) {
        val reqBuilder = Request.Builder().url(entry.url)
        val hasUa = entry.headers.keys.any { it.equals("User-Agent", true) }
        if (!hasUa) reqBuilder.header("User-Agent", HttpClient.DEFAULT_USER_AGENT)
        entry.headers.forEach { (k, v) -> if (v.isNotBlank()) reqBuilder.header(k, v) }

        HttpClient.client.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                writeStatus(out, resp.code, "Upstream HTTP ${resp.code}")
                return
            }
            val finalUrl = resp.request.url.toString()
            val rawBody = resp.body?.string().orEmpty()
            val filtered = if (isAdFilterEnabled()) {
                M3u8AdFilter.filter(rawBody).also { res ->
                    if (res.hasRemovals) entry.onAdsFiltered?.invoke(res)
                }.playlist
            } else {
                rawBody
            }

            val rewritten = rewritePlaylist(filtered, finalUrl, entry.headers, entry.onAdsFiltered)
            val bytes = rewritten.toByteArray(Charsets.UTF_8)
            val header = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: application/vnd.apple.mpegurl; charset=utf-8\r\n")
                append("Content-Length: ${bytes.size}\r\n")
                append("Access-Control-Allow-Origin: *\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(header.toByteArray(Charsets.US_ASCII))
            out.write(bytes)
            out.flush()
        }
    }

    private fun rewritePlaylist(
        content: String,
        baseUrl: String,
        headers: Map<String, String>,
        onAdsFiltered: ((M3u8AdFilterResult) -> Unit)?
    ): String {
        val hasCustomHeaders = headers.any { (k, v) ->
            v.isNotBlank() && (k.equals("Referer", true) || k.equals("Cookie", true) || k.equals("Origin", true))
        }
        val lines = content.split("\n")
        val uriAttrRegex = Regex("""URI="([^"]+)"""")
        return lines.joinToString("\n") { rawLine ->
            val trimmed = rawLine.trim()
            when {
                trimmed.isEmpty() -> rawLine
                trimmed.startsWith("#") -> {
                    if (trimmed.contains("URI=\"")) {
                        uriAttrRegex.replace(rawLine) { m ->
                            val resolved = resolveUrl(baseUrl, m.groupValues[1])
                            val finalRef = if (hasCustomHeaders) registerDirectMedia(resolved, headers) else resolved
                            "URI=\"$finalRef\""
                        }
                    } else {
                        rawLine
                    }
                }
                else -> {
                    val resolved = resolveUrl(baseUrl, trimmed)
                    when {
                        resolved.substringBefore("?").endsWith(".m3u8", ignoreCase = true) ||
                            content.contains("#EXT-X-STREAM-INF") -> {
                            registerPlaylist(resolved, headers, onAdsFiltered)
                        }
                        hasCustomHeaders -> registerDirectMedia(resolved, headers)
                        else -> resolved
                    }
                }
            }
        }
    }

    private fun serveBinary(out: OutputStream, entry: ProxyEntry, rangeHeader: String?, isHead: Boolean) {
        val reqBuilder = Request.Builder().url(entry.url)
        val hasUa = entry.headers.keys.any { it.equals("User-Agent", true) }
        if (!hasUa) reqBuilder.header("User-Agent", HttpClient.DEFAULT_USER_AGENT)
        entry.headers.forEach { (k, v) -> if (v.isNotBlank()) reqBuilder.header(k, v) }
        if (!rangeHeader.isNullOrBlank()) reqBuilder.header("Range", rangeHeader)

        HttpClient.client.newCall(reqBuilder.build()).execute().use { resp ->
            val statusLine = "HTTP/1.1 ${resp.code} ${resp.message.ifBlank { "OK" }}\r\n"
            val sb = StringBuilder(statusLine)
            resp.header("Content-Type")?.let { sb.append("Content-Type: $it\r\n") }
            resp.header("Content-Length")?.let { sb.append("Content-Length: $it\r\n") }
            resp.header("Content-Range")?.let { sb.append("Content-Range: $it\r\n") }
            resp.header("Accept-Ranges")?.let { sb.append("Accept-Ranges: $it\r\n") }
            sb.append("Access-Control-Allow-Origin: *\r\n")
            sb.append("Connection: close\r\n\r\n")
            out.write(sb.toString().toByteArray(Charsets.US_ASCII))
            if (!isHead) {
                resp.body?.byteStream()?.use { input ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
            }
            out.flush()
        }
    }

    private fun resolveUrl(baseUrl: String, relative: String): String {
        if (relative.startsWith("http://", true) || relative.startsWith("https://", true)) {
            return relative
        }
        return runCatching { URI(baseUrl).resolve(relative).toString() }.getOrDefault(relative)
    }

    private fun writeStatus(out: OutputStream, code: Int, message: String) {
        val body = message.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $code $message\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        out.write(header.toByteArray(Charsets.US_ASCII))
        out.write(body)
        out.flush()
    }
}
