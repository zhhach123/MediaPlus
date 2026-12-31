package com.zhhach.mediaplus.feature.movie.model

import java.net.URLEncoder

enum class MagnetSourceId(
    val displayName: String,
    val isAdult: Boolean = false
) {
    ALL("聚合搜索"),
    CUE_4K("Cue 4K"),
    KNABEN("Knaben"),
    NYAA("Nyaa"),
    MIKAN("蜜柑计划"),
    DMHY("动漫花园"),
    APIBAY("APIBay"),
    ACGRIP("ACG.RIP"),
    SUKEBEI("Sukebei", isAdult = true);
}

enum class MagnetSortMode(val label: String) {
    SMART("综合优选"),
    QUALITY_4K("4K 优先"),
    SEEDERS("做种最多")
}

data class MagnetItem(
    val title: String,
    val infoHash: String,
    val magnetUri: String,
    val sizeText: String,
    val seeders: Int,
    val leechers: Int,
    val dateText: String,
    val sourceName: String,
    val posterUrl: String = "",
    val qualityTags: List<String> = emptyList(),
    val sizeBytes: Long = 0L,
    val qualityScore: Int = 0
)

enum class TorrentTaskState(val label: String) {
    FETCHING_METADATA("解析磁力元数据..."),
    BUFFERING("缓冲视频头尾分片..."),
    READY_TO_STREAM("可边下边播"),
    DOWNLOADING("下载中"),
    PAUSED("已暂停"),
    COMPLETED("已完成"),
    ERROR("出错");
}

data class TorrentTask(
    val infoHash: String,
    val title: String,
    val magnetUri: String,
    val state: TorrentTaskState,
    val progress: Float = 0f,
    val downloadRateBps: Long = 0L,
    val uploadRateBps: Long = 0L,
    val numPeers: Int = 0,
    val totalSize: Long = 0L,
    val downloadedSize: Long = 0L,
    val videoFileName: String = "",
    val videoFilePath: String = "",
    val streamUrl: String = "",
    val errorMessage: String = ""
)

object MagnetUtils {
    val PUBLIC_TRACKERS = listOf(
        "udp://tracker.opentrackr.org:1337/announce",
        "http://tracker.opentrackr.org:1337/announce",
        "udp://open.stealth.si:80/announce",
        "udp://tracker.torrent.eu.org:451/announce",
        "udp://tracker.bittor.pw:1337/announce",
        "udp://tracker.dler.org:6969/announce",
        "http://tracker.dler.org:6969/announce",
        "udp://exodus.desync.com:6969/announce",
        "udp://open.demonii.com:1337/announce",
        "udp://tracker.openbittorrent.com:6969/announce",
        "udp://opentracker.io:6969/announce",
        "udp://tracker.tiny-vps.com:6969/announce",
        "udp://tracker.moeking.me:6969/announce",
        "udp://explodie.org:6969/announce",
        "udp://tracker.theoks.net:6969/announce",
        "udp://tracker-udp.gbitt.info:80/announce",
        "udp://p4p.arenabg.com:1337/announce",
        "udp://tracker.tryhackx.org:6969/announce",
        "http://nyaa.tracker.wf:7777/announce",
        "http://tracker.bt4g.com:2095/announce",
        "http://tracker.files.fm:6969/announce",
        "https://tracker.tamersunion.org:443/announce",
        "https://tracker.gbitt.info:443/announce",
        "https://tracker.lilithraws.org:443/announce",
        "http://t.nyaatracker.com:80/announce"
    )

    @Volatile
    private var dynamicTrackers: List<String> = PUBLIC_TRACKERS

    fun activeTrackers(): List<String> = dynamicTrackers

    fun updateDynamicTrackers(trackers: List<String>) {
        if (trackers.isNotEmpty()) {
            dynamicTrackers = trackers.distinct()
        }
    }

    private val btihRegex = Regex("""btih:([a-fA-F0-9]{40}|[a-zA-Z2-7]{32})""", RegexOption.IGNORE_CASE)
    private val hex40Regex = Regex("""^[a-fA-F0-9]{40}$""")
    private val base32Regex = Regex("""^[a-zA-Z2-7]{32}$""")
    private val trackerParamRegex = Regex("""(?:^|[?&])tr=([^&]+)""", RegexOption.IGNORE_CASE)

    /**
     * Extracts a 40-char lowercase hexadecimal InfoHash from a magnet URI, raw hex hash,
     * or 32-char Base32 hash (common in DMHY RSS feeds).
     */
    fun extractInfoHash(magnetOrHash: String): String {
        val trimmed = magnetOrHash.trim()
        val matched = btihRegex.find(trimmed)?.groupValues?.getOrNull(1) ?: trimmed
        return when {
            hex40Regex.matches(matched) -> matched.lowercase()
            base32Regex.matches(matched) -> base32ToHex(matched)
            else -> ""
        }
    }

    /**
     * Converts a 32-char RFC 4648 Base32 BTIH into a 40-char lowercase hexadecimal string.
     */
    fun base32ToHex(base32: String): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        val clean = base32.uppercase().trim()
        val out = ByteArray((clean.length * 5) / 8)
        var buffer = 0
        var bitsLeft = 0
        var outIndex = 0
        for (ch in clean) {
            val value = alphabet.indexOf(ch)
            if (value < 0) return ""
            buffer = (buffer shl 5) or value
            bitsLeft += 5
            if (bitsLeft >= 8) {
                bitsLeft -= 8
                if (outIndex < out.size) {
                    out[outIndex++] = ((buffer ushr bitsLeft) and 0xFF).toByte()
                }
            }
        }
        return out.joinToString("") { "%02x".format(it) }
    }

    fun buildMagnetUri(infoHash: String, displayName: String): String {
        val hexHash = extractInfoHash(infoHash).ifBlank { infoHash.lowercase() }
        val encodedName = runCatching { URLEncoder.encode(displayName, "UTF-8") }.getOrDefault(displayName)
        val trackerParams = dynamicTrackers.joinToString("") { tracker ->
            "&tr=${runCatching { URLEncoder.encode(tracker, "UTF-8") }.getOrDefault(tracker)}"
        }
        return "magnet:?xt=urn:btih:$hexHash&dn=$encodedName$trackerParams"
    }

    fun enrichMagnetWithTrackers(magnetUri: String): String {
        val trimmed = magnetUri.trim()
        if (!trimmed.startsWith("magnet:?", ignoreCase = true)) return trimmed
        // Normalize Base32 BTIH inside magnet URI to 40-char hex for maximum libtorrent compatibility
        val normalized = btihRegex.replace(trimmed) { m ->
            val raw = m.groupValues[1]
            val hex = if (base32Regex.matches(raw)) base32ToHex(raw) else raw.lowercase()
            "btih:$hex"
        }
        // Collect already-present trackers so we always merge fresh public trackers instead of skipping
        val existingTrackers = trackerParamRegex.findAll(normalized)
            .map { m ->
                runCatching { java.net.URLDecoder.decode(m.groupValues[1], "UTF-8") }
                    .getOrDefault(m.groupValues[1])
                    .trim()
                    .lowercase()
            }
            .toHashSet()
        val missingTrackers = dynamicTrackers.filter { it.trim().lowercase() !in existingTrackers }
        if (missingTrackers.isEmpty()) return normalized
        val trackerParams = missingTrackers.joinToString("") { tracker ->
            "&tr=${runCatching { URLEncoder.encode(tracker, "UTF-8") }.getOrDefault(tracker)}"
        }
        return "$normalized$trackerParams"
    }

    private val DV_REGEX = Regex("""(?:DOLBY[\s._-]*VISION|DOVI|杜比视界|(?<![A-Z0-9])DV(?![A-Z0-9]))""", RegexOption.IGNORE_CASE)
    private val HDR10_PLUS_REGEX = Regex("""HDR10\+|HDR10PLUS""", RegexOption.IGNORE_CASE)
    private val ATMOS_REGEX = Regex("""ATMOS|TRUEHD|全景声""", RegexOption.IGNORE_CASE)
    private val REMUX_REGEX = Regex("""REMUX""", RegexOption.IGNORE_CASE)
    private val DISC_REGEX = Regex("""BDMV|BDISO|原盘|BLU-?RAY[\s._-]*DISC""", RegexOption.IGNORE_CASE)
    private val CAM_REGEX = Regex("""(?<![A-Z0-9])(CAM|HDCAM|TS|HDTS|TC|HDTC|SCR|DVDSCR|抢先版|枪版)(?![A-Z0-9])""", RegexOption.IGNORE_CASE)
    private val SIZE_IN_TITLE_REGEX = Regex("""(\d+(?:\.\d+)?)\s*(TB|GB|MB|TiB|GiB|MiB|T|G|M)(?![A-Za-z])""", RegexOption.IGNORE_CASE)

    fun extractQualityTags(title: String, resolutionHint: Int = 0): List<String> {
        val tags = mutableListOf<String>()
        val upper = title.uppercase()
        when {
            resolutionHint >= 2160 || "2160P" in upper || "4K" in upper || "UHD" in upper -> tags.add("4K")
            resolutionHint >= 1080 || "1080P" in upper -> tags.add("1080P")
            resolutionHint >= 720 || "720P" in upper -> tags.add("720P")
        }
        if (DV_REGEX.containsMatchIn(title)) {
            tags.add("杜比视界")
        } else if (HDR10_PLUS_REGEX.containsMatchIn(title)) {
            tags.add("HDR10+")
        } else if ("HDR" in upper) {
            tags.add("HDR")
        }
        when {
            REMUX_REGEX.containsMatchIn(title) -> tags.add("REMUX")
            DISC_REGEX.containsMatchIn(title) -> tags.add("蓝光原盘")
            "BLURAY" in upper || "BLU-RAY" in upper || "BDRIP" in upper -> tags.add("蓝光")
            "WEB-DL" in upper || "WEBDL" in upper -> tags.add("WEB-DL")
        }
        if (ATMOS_REGEX.containsMatchIn(title)) tags.add("全景声")
        if ("中字" in title || "中英" in title || "双语" in title || "国语" in title ||
            "国粤" in title || "简日" in title || "繁日" in title || "简体" in title ||
            "繁体" in title || "简中" in title || "繁中" in title || "特效字幕" in title ||
            "CHS" in upper || "CHT" in upper
        ) {
            tags.add("中字")
        }
        if (tags.size < 4 && ("HEVC" in upper || "X265" in upper || "H265" in upper || "H.265" in upper)) {
            tags.add("H265")
        }
        return tags.take(5)
    }

    fun computeQualityScore(
        title: String,
        seeders: Int,
        sizeBytes: Long = 0L,
        resolutionHint: Int = 0,
        isCueSource: Boolean = false
    ): Int {
        var score = 0
        val upper = title.uppercase()
        when {
            resolutionHint >= 2160 || "2160P" in upper || "4K" in upper || "UHD" in upper -> score += 48
            resolutionHint >= 1080 || "1080P" in upper -> score += 28
            resolutionHint >= 720 || "720P" in upper -> score += 12
        }
        if (DV_REGEX.containsMatchIn(title)) score += 16
        else if (HDR10_PLUS_REGEX.containsMatchIn(title) || "HDR" in upper) score += 10
        when {
            REMUX_REGEX.containsMatchIn(title) -> score += 16
            DISC_REGEX.containsMatchIn(title) -> score += 12
            "BLURAY" in upper || "BLU-RAY" in upper -> score += 12
            "WEB-DL" in upper || "WEBDL" in upper -> score += 8
        }
        if (ATMOS_REGEX.containsMatchIn(title)) score += 6
        if ("中字" in title || "中英" in title || "双语" in title || "国粤" in title ||
            "简中" in title || "繁中" in title || "特效字幕" in title || "CHS" in upper || "CHT" in upper
        ) {
            score += 18
        }
        if ("HEVC" in upper || "X265" in upper || "H265" in upper) score += 4
        if (isCueSource) score += 12
        if (CAM_REGEX.containsMatchIn(title)) score -= 60
        // Moderate seeder contribution so dead 4K links don't bury active ones, while Cue (seeders=0) stays competitive
        score += when {
            seeders >= 100 -> 26
            seeders >= 30 -> 20
            seeders >= 10 -> 14
            seeders >= 3 -> 8
            seeders >= 1 -> 4
            else -> 0
        }
        // Slight preference for realistic movie file sizes (2GB - 60GB)
        val gb = sizeBytes / (1024.0 * 1024.0 * 1024.0)
        if (gb in 2.0..65.0) score += 4
        return score
    }

    /**
     * Parses a human-readable size string (e.g. "78.68 GB" or "12.5G") from a release title or size field.
     */
    fun parseSizeBytes(text: String): Pair<Long, String>? {
        val match = SIZE_IN_TITLE_REGEX.findAll(text).lastOrNull() ?: return null
        val value = match.groupValues[1].toDoubleOrNull() ?: return null
        val unit = match.groupValues[2].uppercase()
        val multiplier = when (unit) {
            "TB", "TIB", "T" -> 1024.0 * 1024.0 * 1024.0 * 1024.0
            "GB", "GIB", "G" -> 1024.0 * 1024.0 * 1024.0
            "MB", "MIB", "M" -> 1024.0 * 1024.0
            else -> return null
        }
        val bytes = (value * multiplier).toLong().coerceAtLeast(0L)
        val normalizedUnit = when (unit) {
            "T", "TIB" -> "TB"
            "G", "GIB" -> "GB"
            "M", "MIB" -> "MB"
            else -> unit
        }
        return bytes to "${match.groupValues[1]} $normalizedUnit"
    }
}
