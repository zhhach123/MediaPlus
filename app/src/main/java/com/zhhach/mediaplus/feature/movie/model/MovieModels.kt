package com.zhhach.mediaplus.feature.movie.model

import java.net.URLEncoder

enum class MagnetSourceId(val displayName: String) {
    ALL("聚合搜索"),
    BITSEARCH("BitSearch"),
    APIBAY("ApiBay"),
    YTS("YTS高清影视"),
    BT4G("BT4G中文");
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
    val qualityTags: List<String> = emptyList()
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
        "udp://open.stealth.si:80/announce",
        "udp://tracker.torrent.eu.org:451/announce",
        "udp://tracker.bittor.pw:1337/announce",
        "udp://public.popcorn-tracker.org:6969/announce",
        "udp://tracker.dler.org:6969/announce",
        "udp://exodus.desync.com:6969/announce",
        "udp://open.demonii.com:1337/announce",
        "http://tracker.opentrackr.org:1337/announce"
    )

    private val btihRegex = Regex("""btih:([a-fA-F0-9]{40}|[a-zA-Z2-7]{32})""", RegexOption.IGNORE_CASE)

    fun extractInfoHash(magnetOrHash: String): String {
        val trimmed = magnetOrHash.trim()
        btihRegex.find(trimmed)?.groupValues?.getOrNull(1)?.let {
            return it.lowercase()
        }
        if (trimmed.matches(Regex("^[a-fA-F0-9]{40}$"))) {
            return trimmed.lowercase()
        }
        return ""
    }

    fun buildMagnetUri(infoHash: String, displayName: String): String {
        val encodedName = runCatching { URLEncoder.encode(displayName, "UTF-8") }.getOrDefault(displayName)
        val trackerParams = PUBLIC_TRACKERS.joinToString("") { tracker ->
            "&tr=${runCatching { URLEncoder.encode(tracker, "UTF-8") }.getOrDefault(tracker)}"
        }
        return "magnet:?xt=urn:btih:${infoHash.lowercase()}&dn=$encodedName$trackerParams"
    }

    fun enrichMagnetWithTrackers(magnetUri: String): String {
        val trimmed = magnetUri.trim()
        if (!trimmed.startsWith("magnet:?", ignoreCase = true)) return trimmed
        if (trimmed.contains("&tr=", ignoreCase = true)) return trimmed
        val trackerParams = PUBLIC_TRACKERS.joinToString("") { tracker ->
            "&tr=${runCatching { URLEncoder.encode(tracker, "UTF-8") }.getOrDefault(tracker)}"
        }
        return "$trimmed$trackerParams"
    }

    fun extractQualityTags(title: String): List<String> {
        val tags = mutableListOf<String>()
        val upper = title.uppercase()
        when {
            "2160P" in upper || "4K" in upper || "UHD" in upper -> tags.add("4K")
            "1080P" in upper -> tags.add("1080P")
            "720P" in upper -> tags.add("720P")
        }
        if ("BLURAY" in upper || "BLU-RAY" in upper || "REMUX" in upper) tags.add("蓝光")
        if ("HDR" in upper || "DV" in upper || "DOLBY" in upper) tags.add("HDR")
        if ("HEVC" in upper || "X265" in upper || "H265" in upper) tags.add("H265")
        if ("中字" in title || "双语" in title || "国语" in title || "CHS" in upper) tags.add("中字")
        return tags.take(3)
    }
}
