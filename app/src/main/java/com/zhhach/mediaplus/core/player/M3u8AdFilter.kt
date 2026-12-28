package com.zhhach.mediaplus.core.player

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.content.edit
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistParserFactory
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory
import androidx.media3.exoplayer.upstream.ParsingLoadable
import java.io.ByteArrayInputStream
import java.io.InputStream
import kotlin.math.roundToInt

data class M3u8AdFilterResult(
    val playlist: String,
    val removedBlocks: Int = 0,
    val removedSegments: Int = 0,
    val removedSeconds: Double = 0.0,
    val totalSeconds: Double = 0.0
) {
    val hasRemovals: Boolean get() = removedSegments > 0
}

object M3u8AdFilterPrefs {
    private const val PREFS_NAME = "player_settings_prefs"
    private const val KEY_AD_FILTER_ENABLED = "m3u8_ad_filter_enabled"

    fun isEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AD_FILTER_ENABLED, true)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_AD_FILTER_ENABLED, enabled) }
    }
}

/**
 * Smart HLS (M3U8) spliced-ad segment filter inspired by MoonTV's `ad-filter.ts`.
 *
 * Instead of naively stripping `#EXT-X-DISCONTINUITY` tags (which corrupts PTS timelines and causes
 * seek glitches), this filter removes only the actual ad segment entries (`#EXTINF` + segment URI)
 * while keeping `#EXT-X-KEY`, `#EXT-X-MAP`, and `#EXT-X-DISCONTINUITY` intact.
 *
 * Detection rules per discontinuity block (VOD playlists with `#EXT-X-ENDLIST` only):
 * 1. SCTE-35 ad window (`#EXT-X-CUE-OUT` .. `#EXT-X-CUE-IN`).
 * 2. Segment URLs matching ad path/filename boundary tokens (`/ad/`, `guanggao`, `preroll`, etc.).
 * 3. Sandwiched short mid-roll blocks (<= 35s) flanked by long content blocks (>= 4x longer).
 * 4. Short blocks (<= 35s) whose segment host/directory diverges from a dominant (>= 75%) content directory.
 *
 * Safety guards:
 * - Never touches live playlists or master multivariant playlists.
 * - Never classifies a block > 300s as an ad.
 * - Aborts if removal would delete all segments or exceed 50% of total duration.
 */
object M3u8AdFilter {
    private const val TAG = "M3u8AdFilter"
    private const val MAX_AD_BLOCK_SECONDS = 300.0
    private const val SHORT_BLOCK_SECONDS = 90.0
    private const val SANDWICHED_AD_SECONDS = 35.0
    private const val SANDWICHED_CONTENT_RATIO = 4.0
    private const val MAX_REMOVED_RATIO = 0.50
    private const val DOMINANT_DIR_RATIO = 0.75

    private val AD_URL_PATTERN = Regex(
        """(^|[/_.-])(ad|ads|adv|advert|advertisement|advertising|guanggao|preroll|pre-roll|midroll|mid-roll|commercial|cueout|cue-out|adjump)([/_.-]|$)""",
        RegexOption.IGNORE_CASE
    )

    private val SEGMENT_TAG_PREFIXES = listOf(
        "#EXTINF:",
        "#EXT-X-BYTERANGE:",
        "#EXT-X-PROGRAM-DATE-TIME:",
        "#EXT-X-GAP",
        "#EXT-X-BITRATE:"
    )

    private sealed interface Token {
        val lines: List<String>
    }

    private data class PlainToken(override val lines: List<String>) : Token

    private data class SegmentToken(
        override val lines: List<String>,
        val uri: String,
        val duration: Double,
        val blockId: Int
    ) : Token

    private data class BlockStats(
        val id: Int,
        var duration: Double = 0.0,
        val uris: MutableList<String> = mutableListOf(),
        var cueSegments: Int = 0,
        var segmentCount: Int = 0
    )

    fun filter(content: String): M3u8AdFilterResult {
        if (content.isBlank()) return M3u8AdFilterResult(content)
        // Skip master playlists and live playlists
        if (content.contains("#EXT-X-STREAM-INF") || !content.contains("#EXT-X-ENDLIST")) {
            return M3u8AdFilterResult(content)
        }

        val rawLines = content.split("\n")
        val tokens = mutableListOf<Token>()
        val blockMap = linkedMapOf<Int, BlockStats>()

        var blockId = 0
        var pending = mutableListOf<String>()
        var pendingDuration = 0.0
        var cueWindow = false

        fun ensureBlock(id: Int): BlockStats = blockMap.getOrPut(id) { BlockStats(id) }

        fun flushPending() {
            if (pending.isNotEmpty()) {
                tokens.add(PlainToken(pending))
                pending = mutableListOf()
                pendingDuration = 0.0
            }
        }

        for (rawLine in rawLines) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) {
                pending.add(rawLine)
                continue
            }

            if (trimmed.startsWith("#EXT-X-DISCONTINUITY")) {
                flushPending()
                blockId += 1
                tokens.add(PlainToken(listOf(rawLine)))
                continue
            }

            if (trimmed.startsWith("#EXT-X-CUE-OUT")) {
                cueWindow = true
                tokens.add(PlainToken(listOf(rawLine)))
                continue
            }

            if (trimmed.startsWith("#EXT-X-CUE-IN")) {
                cueWindow = false
                tokens.add(PlainToken(listOf(rawLine)))
                continue
            }

            if (trimmed.startsWith("#")) {
                val isSegTag = SEGMENT_TAG_PREFIXES.any { trimmed.startsWith(it) }
                if (isSegTag) {
                    if (trimmed.startsWith("#EXTINF:")) {
                        val durStr = trimmed.removePrefix("#EXTINF:").substringBefore(',').trim()
                        pendingDuration = durStr.toDoubleOrNull() ?: 0.0
                    }
                    pending.add(rawLine)
                } else {
                    flushPending()
                    tokens.add(PlainToken(listOf(rawLine)))
                }
                continue
            }

            // Media segment URI line
            val block = ensureBlock(blockId)
            block.duration += pendingDuration
            block.uris.add(trimmed)
            block.segmentCount += 1
            if (cueWindow) block.cueSegments += 1

            val segLines = ArrayList<String>(pending.size + 1).apply {
                addAll(pending)
                add(rawLine)
            }
            tokens.add(SegmentToken(segLines, trimmed, pendingDuration, blockId))
            pending = mutableListOf()
            pendingDuration = 0.0
        }
        flushPending()

        val blocks = blockMap.values.filter { it.segmentCount > 0 }.sortedBy { it.id }
        if (blocks.size <= 1) {
            // Single continuous block without discontinuity: still check SCTE-35 / explicit ad URLs
            val totalDur = blocks.sumOf { it.duration }
            val single = blocks.firstOrNull() ?: return M3u8AdFilterResult(content)
            if (!isDirectAdBlock(single)) {
                return M3u8AdFilterResult(content, totalSeconds = totalDur)
            }
        }

        val totalDuration = blocks.sumOf { it.duration }
        val totalSegments = blocks.sumOf { it.segmentCount }
        val adBlockIds = linkedSetOf<Int>()

        // Rules 1 & 2: CUE window and explicit ad URL keywords
        for (block in blocks) {
            if (isDirectAdBlock(block)) {
                adBlockIds.add(block.id)
            }
        }

        // Rule 3: Sandwiched short mid-roll blocks between long content blocks
        for (i in blocks.indices) {
            val block = blocks[i]
            if (block.id in adBlockIds) continue
            if (block.duration <= 0.0 || block.duration > SANDWICHED_AD_SECONDS) continue
            val prev = blocks.getOrNull(i - 1) ?: continue
            val next = blocks.getOrNull(i + 1) ?: continue
            if (prev.duration >= block.duration * SANDWICHED_CONTENT_RATIO &&
                next.duration >= block.duration * SANDWICHED_CONTENT_RATIO
            ) {
                adBlockIds.add(block.id)
            }
        }

        // Rule 4: Short block from foreign directory/host when a single dominant directory >= 75% duration
        if (blocks.size >= 2 && totalDuration > 120.0) {
            val dirDurations = mutableMapOf<String, Double>()
            for (block in blocks) {
                val key = dominantDirSignature(block.uris)
                if (key.isNotBlank()) {
                    dirDurations[key] = (dirDurations[key] ?: 0.0) + block.duration
                }
            }
            val topEntry = dirDurations.maxByOrNull { it.value }
            if (topEntry != null && topEntry.value / totalDuration >= DOMINANT_DIR_RATIO) {
                val mainDir = topEntry.key
                for (block in blocks) {
                    if (block.id in adBlockIds) continue
                    if (block.duration <= 0.0 || block.duration > SANDWICHED_AD_SECONDS) continue
                    val blockDir = dominantDirSignature(block.uris)
                    if (blockDir.isNotBlank() && blockDir != mainDir) {
                        adBlockIds.add(block.id)
                    }
                }
            }
        }

        if (adBlockIds.isEmpty()) {
            return M3u8AdFilterResult(content, totalSeconds = totalDuration)
        }

        val removedBlocksList = blocks.filter { it.id in adBlockIds }
        val removedSegments = removedBlocksList.sumOf { it.segmentCount }
        val removedDuration = removedBlocksList.sumOf { it.duration }

        // Safety guards: never remove all segments or > 50% of total video duration
        if (removedSegments == 0 || removedSegments >= totalSegments) {
            return M3u8AdFilterResult(content, totalSeconds = totalDuration)
        }
        if (totalDuration > 0.0 && removedDuration / totalDuration > MAX_REMOVED_RATIO) {
            return M3u8AdFilterResult(content, totalSeconds = totalDuration)
        }

        val keptLines = ArrayList<String>(rawLines.size)
        for (token in tokens) {
            if (token is SegmentToken && token.blockId in adBlockIds) continue
            keptLines.addAll(token.lines)
        }

        Log.i(
            TAG,
            "Filtered ${adBlockIds.size} ad block(s): $removedSegments/$totalSegments segments " +
                "(~${removedDuration.roundToInt()}s / ${totalDuration.roundToInt()}s)"
        )

        return M3u8AdFilterResult(
            playlist = keptLines.joinToString("\n"),
            removedBlocks = adBlockIds.size,
            removedSegments = removedSegments,
            removedSeconds = removedDuration,
            totalSeconds = totalDuration
        )
    }

    private fun isDirectAdBlock(block: BlockStats): Boolean {
        if (block.segmentCount == 0 || block.duration <= 0.0) return false
        if (block.duration > MAX_AD_BLOCK_SECONDS) return false
        if (block.cueSegments > 0 && block.cueSegments == block.segmentCount) return true
        val adHits = block.uris.count { AD_URL_PATTERN.containsMatchIn(it) }
        if (adHits == 0) return false
        return adHits == block.uris.size || block.duration <= SHORT_BLOCK_SECONDS
    }

    private fun dominantDirSignature(uris: List<String>): String {
        if (uris.isEmpty()) return ""
        val counts = mutableMapOf<String, Int>()
        for (uri in uris) {
            val clean = uri.substringBefore('?').substringBefore('#')
            val lastSlash = clean.lastIndexOf('/')
            val dir = if (lastSlash > 0) clean.substring(0, lastSlash) else "<root>"
            counts[dir] = (counts[dir] ?: 0) + 1
        }
        return counts.maxByOrNull { it.value }?.key.orEmpty()
    }
}

/**
 * Media3 [HlsPlaylistParserFactory] that transparently runs [M3u8AdFilter] on downloaded HLS
 * media playlists before handing them to Media3's default parser.
 */
@OptIn(UnstableApi::class)
class AdFilteringHlsPlaylistParserFactory(
    private val isEnabled: () -> Boolean,
    private val onAdsFiltered: ((M3u8AdFilterResult) -> Unit)? = null
) : HlsPlaylistParserFactory {

    private val delegateFactory = DefaultHlsPlaylistParserFactory()

    override fun createPlaylistParser(): ParsingLoadable.Parser<HlsPlaylist> {
        return wrapParser(delegateFactory.createPlaylistParser())
    }

    override fun createPlaylistParser(
        multivariantPlaylist: HlsMultivariantPlaylist,
        previousMediaPlaylist: androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist?
    ): ParsingLoadable.Parser<HlsPlaylist> {
        return wrapParser(
            delegateFactory.createPlaylistParser(multivariantPlaylist, previousMediaPlaylist)
        )
    }

    private fun wrapParser(
        delegate: ParsingLoadable.Parser<HlsPlaylist>
    ): ParsingLoadable.Parser<HlsPlaylist> {
        return ParsingLoadable.Parser { uri: Uri, inputStream: InputStream ->
            if (!isEnabled()) {
                return@Parser delegate.parse(uri, inputStream)
            }
            val rawText = inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val result = M3u8AdFilter.filter(rawText)
            if (result.hasRemovals) {
                onAdsFiltered?.invoke(result)
            }
            val filteredBytes = result.playlist.toByteArray(Charsets.UTF_8)
            delegate.parse(uri, ByteArrayInputStream(filteredBytes))
        }
    }
}
