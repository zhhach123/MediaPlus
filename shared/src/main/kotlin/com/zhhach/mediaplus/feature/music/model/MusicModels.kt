package com.zhhach.mediaplus.feature.music.model

enum class MusicPlatform(
    val id: String,
    val label: String,
    val description: String
) {
    KUWO("kuwo", "无损 K", "支持 FLAC 无损 / 320K / 专辑歌单链接"),
    MYHKW_KW("myhkw:kw", "线路 A", "快捷搜索试听"),
    MYHKW_WY("myhkw:wy", "线路 B", "快捷搜索试听"),
    QUARK("quark", "夸克网盘", "网盘无损资源分享");
}

data class MusicQuality(
    val format: String,
    val bitrate: String,
    val size: String
) {
    val label: String
        get() = when {
            format.equals("flac", ignoreCase = true) -> "无损音质"
            format.equals("mp3", ignoreCase = true) && bitrate == "320" -> "超高音质"
            bitrate.isNotEmpty() -> "标准音质"
            else -> "高品质 MP3"
        }

    val badge: String
        get() = when {
            format.equals("flac", ignoreCase = true) -> "FLAC"
            bitrate.isNotEmpty() -> "${bitrate}K"
            else -> format.uppercase()
        }

    val fileExtension: String
        get() = format.lowercase().ifBlank { "mp3" }
}

data class MusicSong(
    val id: String,
    val mediaId: String,
    val name: String,
    val artist: String,
    val albumName: String,
    val albumId: String,
    val picUrl: String,
    val platform: String,
    val hasSq: Boolean,
    val hasHq: Boolean,
    val time: String,
    val sign: String,
    val qualities: List<MusicQuality>
) {
    val requestSongId: String
        get() = mediaId.ifBlank { id }

    val displayFileName: String
        get() = if (artist.isNotBlank()) "$name - $artist" else name

    val bestPreviewQuality: MusicQuality?
        get() = qualities.firstOrNull { it.format.equals("mp3", ignoreCase = true) && it.bitrate == "320" }
            ?: qualities.firstOrNull { it.format.equals("mp3", ignoreCase = true) }
            ?: qualities.firstOrNull()
}

data class MusicCollectionInfo(
    val type: String,
    val name: String,
    val picUrl: String,
    val description: String
)

data class MusicSearchResult(
    val list: List<MusicSong>,
    val total: Int?,
    val hasMore: Boolean,
    val collectionInfo: MusicCollectionInfo? = null
)

data class QuarkShareResult(
    val url: String,
    val passcode: String,
    val codeRequired: Boolean = false
)

data class LrcLine(
    val timeMs: Long,
    val text: String
)

object LrcParser {
    private val lineRegex = Regex("""\[(\d{1,3}):(\d{2})(?:\.(\d{1,3}))?]""")

    fun parse(rawLrc: String): List<LrcLine> {
        if (rawLrc.isBlank()) return emptyList()
        val result = mutableListOf<LrcLine>()
        rawLrc.lines().forEach { line ->
            val matches = lineRegex.findAll(line).toList()
            if (matches.isNotEmpty()) {
                val text = line.replace(lineRegex, "").trim()
                if (text.isNotBlank()) {
                    matches.forEach { m ->
                        val min = m.groupValues[1].toLongOrNull() ?: 0L
                        val sec = m.groupValues[2].toLongOrNull() ?: 0L
                        val fracStr = m.groupValues[3]
                        val ms = when (fracStr.length) {
                            1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                            2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                            3 -> fracStr.toLongOrNull() ?: 0L
                            else -> 0L
                        }
                        result.add(LrcLine((min * 60 + sec) * 1000L + ms, text))
                    }
                }
            }
        }
        return result.sortedBy { it.timeMs }
    }
}
