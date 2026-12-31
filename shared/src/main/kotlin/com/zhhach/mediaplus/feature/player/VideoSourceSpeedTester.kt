package com.zhhach.mediaplus.feature.player

import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.core.util.FormatUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed interface SourceSpeedState {
    data object Idle : SourceSpeedState
    data object Testing : SourceSpeedState
    data class Success(
        val speedBps: Long,
        val latencyMs: Long,
        val isLocal: Boolean = false
    ) : SourceSpeedState {
        fun shortLabel(): String {
            if (isLocal) return "本地直连"
            val speedText = if (speedBps > 0L) FormatUtil.formatSpeed(speedBps) else "${latencyMs}ms"
            return if (speedBps > 0L && latencyMs > 0L) "$speedText · ${latencyMs}ms" else speedText
        }

        fun compactLabel(): String {
            if (isLocal) return "本地"
            return if (speedBps > 0L) FormatUtil.formatSpeed(speedBps) else "${latencyMs}ms"
        }
    }

    data class Failed(val reason: String) : SourceSpeedState
}

/**
 * Measures real streaming throughput & latency for HLS (.m3u8) and direct video URLs
 * by sampling up to 512 KB (or 2.5s) from an actual media segment / byte range.
 */
object VideoSourceSpeedTester {

    private const val MAX_SAMPLE_BYTES = 512L * 1024L
    private const val MAX_SAMPLE_DURATION_MS = 2_500L

    private val speedClient by lazy {
        HttpClient.client.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(9, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    suspend fun testStream(
        url: String,
        referer: String = ""
    ): SourceSpeedState = withContext(Dispatchers.IO) {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return@withContext SourceSpeedState.Failed("无可用地址")

        val lower = trimmed.lowercase()
        if (lower.startsWith("file://") || lower.startsWith("content://") ||
            lower.startsWith("http://127.0.0.1") || lower.startsWith("http://localhost")
        ) {
            return@withContext SourceSpeedState.Success(
                speedBps = 100L * 1024L * 1024L,
                latencyMs = 1L,
                isLocal = true
            )
        }

        try {
            val looksLikeM3u8 = ".m3u8" in lower || "format=m3u8" in lower
            if (looksLikeM3u8) {
                measureHlsStream(trimmed, referer)
            } else {
                measureDirectStream(trimmed, referer)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            val msg = err.localizedMessage.orEmpty().lowercase()
            val label = when {
                "timeout" in msg || "timed out" in msg -> "连接超时"
                "unable to resolve host" in msg || "unknownhost" in msg -> "域名不可达"
                "ssl" in msg || "handshake" in msg -> "SSL 异常"
                else -> "不可用"
            }
            SourceSpeedState.Failed(label)
        }
    }

    private fun measureHlsStream(playlistUrl: String, referer: String): SourceSpeedState {
        val (firstText, finalUrl, firstLatencyMs) = fetchPlaylistText(playlistUrl, referer)
        if (!firstText.contains("#EXTM3U", ignoreCase = true)) {
            // URL didn't return an M3U8 playlist; try measuring it as a direct stream
            return measureDirectStream(playlistUrl, referer)
        }

        var mediaPlaylistText = firstText
        var mediaBaseUrl = finalUrl
        var latencyMs = firstLatencyMs

        // If master playlist, follow the first variant stream
        if (firstText.contains("#EXT-X-STREAM-INF", ignoreCase = true)) {
            val variantRel = extractFirstPlaylistUri(firstText)
            val variantUrl = variantRel?.let { resolveRelativeUrl(mediaBaseUrl, it) }
            if (variantUrl != null) {
                val (subText, subFinalUrl, subLatency) = fetchPlaylistText(variantUrl, referer)
                mediaPlaylistText = subText
                mediaBaseUrl = subFinalUrl
                latencyMs = minOf(latencyMs, subLatency).coerceAtLeast(1L)
            }
        }

        // Extract a real media segment (.ts / .m4s / etc.) to measure actual CDN throughput
        val segmentRel = extractSampleSegmentUri(mediaPlaylistText)
            ?: return SourceSpeedState.Success(speedBps = 0L, latencyMs = latencyMs)
        val segmentUrl = resolveRelativeUrl(mediaBaseUrl, segmentRel)
            ?: return SourceSpeedState.Success(speedBps = 0L, latencyMs = latencyMs)

        val segResult = measureDownloadSample(segmentUrl, referer, useRangeHeader = false)
        return when (segResult) {
            is SourceSpeedState.Success -> segResult.copy(
                latencyMs = if (segResult.latencyMs > 0L) segResult.latencyMs else latencyMs
            )
            is SourceSpeedState.Failed -> SourceSpeedState.Failed(segResult.reason)
            else -> segResult
        }
    }

    private fun measureDirectStream(url: String, referer: String): SourceSpeedState {
        return measureDownloadSample(url, referer, useRangeHeader = true)
    }

    private fun nowElapsedMs(): Long = System.nanoTime() / 1_000_000L

    private fun fetchPlaylistText(url: String, referer: String): Triple<String, HttpUrl, Long> {
        val req = buildRequest(url, referer, rangeHeader = null)
        val t0 = nowElapsedMs()
        speedClient.newCall(req).execute().use { resp ->
            val latency = (nowElapsedMs() - t0).coerceAtLeast(1L)
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code}")
            }
            val text = resp.body.string()
            return Triple(text, resp.request.url, latency)
        }
    }

    private fun measureDownloadSample(
        url: String,
        referer: String,
        useRangeHeader: Boolean
    ): SourceSpeedState {
        val range = if (useRangeHeader) "bytes=0-${MAX_SAMPLE_BYTES - 1}" else null
        val req = buildRequest(url, referer, rangeHeader = range)
        val tStart = nowElapsedMs()
        speedClient.newCall(req).execute().use { resp ->
            val latencyMs = (nowElapsedMs() - tStart).coerceAtLeast(1L)
            if (!resp.isSuccessful) {
                return SourceSpeedState.Failed("HTTP ${resp.code}")
            }
            val contentType = resp.header("Content-Type").orEmpty().lowercase()
            if ("text/html" in contentType) {
                return SourceSpeedState.Failed("地址失效")
            }

            val stream = resp.body.byteStream()
            val buffer = ByteArray(16 * 1024)
            var totalBytes = 0L
            val readStart = nowElapsedMs()
            while (totalBytes < MAX_SAMPLE_BYTES) {
                val n = stream.read(buffer)
                if (n <= 0) break
                totalBytes += n
                val elapsed = nowElapsedMs() - readStart
                if (elapsed >= MAX_SAMPLE_DURATION_MS) break
            }
            val readElapsedMs = (nowElapsedMs() - readStart).coerceAtLeast(1L)
            // Blend read time with minimal floor to avoid unrealistic spikes on tiny cached chunks
            val effectiveMs = if (totalBytes < 32 * 1024) {
                (readElapsedMs + latencyMs / 2L).coerceAtLeast(15L)
            } else {
                readElapsedMs.coerceAtLeast(10L)
            }
            val speedBps = if (totalBytes > 0L) (totalBytes * 1000L) / effectiveMs else 0L
            return SourceSpeedState.Success(
                speedBps = speedBps,
                latencyMs = latencyMs
            )
        }
    }

    private fun buildRequest(url: String, referer: String, rangeHeader: String?): Request {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", HttpClient.DEFAULT_USER_AGENT)
            .header("Accept", "*/*")
            .get()
        if (referer.isNotBlank()) {
            builder.header("Referer", referer)
        }
        if (!rangeHeader.isNullOrBlank()) {
            builder.header("Range", rangeHeader)
        }
        return builder.build()
    }

    private fun extractFirstPlaylistUri(m3u8: String): String? {
        var expectUri = false
        for (rawLine in m3u8.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                expectUri = true
            } else if (!line.startsWith("#")) {
                if (expectUri) return line
            }
        }
        return m3u8.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
    }

    private fun extractSampleSegmentUri(m3u8: String): String? {
        val segments = m3u8.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .take(4)
            .toList()
        // Pick the 2nd segment if available (1st is occasionally tiny or an intro stub), else 1st
        return segments.getOrNull(1) ?: segments.firstOrNull()
    }

    private fun resolveRelativeUrl(base: HttpUrl, relative: String): String? {
        val trimmed = relative.trim()
        if (trimmed.isBlank()) return null
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        return base.resolve(trimmed)?.toString() ?: trimmed.toHttpUrlOrNull()?.toString()
    }
}
