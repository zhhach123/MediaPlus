package com.zhhach.mediaplus.feature.music.data

import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.feature.music.model.MusicPlatform
import com.zhhach.mediaplus.feature.music.model.MusicSong
import com.zhhach.mediaplus.feature.music.model.PlaylistTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

data class ImportSongCandidate(
    val rawLine: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val picUrl: String = "",
    /** True when the separator format (`A - B`) could be either `artist - title` or `title - artist`. */
    val ambiguousOrder: Boolean = false
) {
    val displayLabel: String
        get() = when {
            artist.isNotBlank() && title.isNotBlank() -> "$title - $artist"
            title.isNotBlank() -> title
            else -> rawLine
        }

    val searchQuery: String
        get() = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ").trim()
}

data class ImportInputPreview(
    val isLink: Boolean,
    val detectedUrl: String = "",
    val suggestedName: String = "",
    val candidateCount: Int = 0
)

data class ParsedPlaylistImport(
    val suggestedName: String,
    val sourceLabel: String,
    val candidates: List<ImportSongCandidate> = emptyList(),
    val directSongs: List<MusicSong> = emptyList()
) {
    val totalCount: Int
        get() = if (directSongs.isNotEmpty()) directSongs.size else candidates.size
}

data class PlaylistImportProgress(
    val stage: String,
    val processed: Int,
    val total: Int,
    val matched: Int,
    val currentSongLabel: String = ""
)

data class PlaylistImportResult(
    val suggestedName: String,
    val sourceLabel: String,
    val matchedTracks: List<PlaylistTrack>,
    val unmatchedLabels: List<String>
)

/**
 * Parses copied song text lists (e.g. `李健《贝加尔湖畔》`, `周杰伦 - 青花瓷`, numbered lists)
 * and playlist share links (NetEase Cloud Music, QQ Music, Kuwo, Kugou), then batch-matches
 * entries against online search sources into playable [PlaylistTrack] items.
 */
class PlaylistImportManager(
    private val musicRepository: MusicRepository
) {
    companion object {
        private const val MAX_IMPORT_SONGS = 200
        private val URL_REGEX = Regex("""https?://[^\s"'<>\]）】]+""", RegexOption.IGNORE_CASE)
        private val SHARE_TITLE_REGEX = Regex("""[「『《【]([^」』》】]{1,40})[」』》】]""")
        private val LEADING_INDEX_REGEX = Regex(
            """^\s*(?:(?:\[\d{1,4}]|\(\d{1,4}\)|（\d{1,4}）|\d{1,4}\s*[.、,)）:：\-\s])\s*|[•·▪▫►▶●○◆◇★☆♪♫🎵🎶\-–—]+\s*)+"""
        )
        private val TRAILING_NOISE_REGEX = Regex(
            """(?:\s*(?:\[(?:VIP|SQ|HQ|FLAC|无损|试听|高清|热歌|独家|原唱|版权)]|【(?:VIP|SQ|HQ|FLAC|无损|试听|独家)】|\b\d{1,2}:\d{2}\b))+\s*$""",
            RegexOption.IGNORE_CASE
        )
        private val ARTIST_BOOK_TITLE_REGEX = Regex("""^(.+?)\s*《([^》]+)》(?:\s*[-—–·/|]\s*(.*))?$""")
        private val BOOK_TITLE_ARTIST_REGEX = Regex("""^《([^》]+)》(?:\s*[-—–·/|byBY\s]+\s*(.+))?$""")
        private val IGNORE_LINE_REGEX = Regex(
            """^(?:.*推荐歌单|分享.+创建的歌单|共\s*\d+\s*首.*|歌单列表|歌曲列表|序号\s+歌曲.*|点击查看.*|复制这条.*|来自.*音乐)$""",
            RegexOption.IGNORE_CASE
        )
        private val UNWANTED_VARIANT_KEYWORDS = listOf(
            "伴奏", "纯音乐", "dj", "铃声", "翻唱", "cover", "live", "现场", "remix", "吉他谱", "钢琴版", "变速", "0.8x"
        )
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun inspectInput(rawInput: String): ImportInputPreview {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return ImportInputPreview(isLink = false)
        val url = extractUrl(trimmed)
        if (url != null) {
            val shareName = SHARE_TITLE_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            return ImportInputPreview(
                isLink = true,
                detectedUrl = url,
                suggestedName = shareName,
                candidateCount = 0
            )
        }
        val parsed = parseTextCandidates(trimmed)
        val firstHeader = trimmed.lines().firstOrNull { it.trim().isNotBlank() }?.trim().orEmpty()
        val headerName = if (IGNORE_LINE_REGEX.matches(firstHeader) && firstHeader.length <= 24) {
            firstHeader.replace(Regex("""^分享|创建的歌单$"""), "").trim()
        } else {
            ""
        }
        return ImportInputPreview(
            isLink = false,
            suggestedName = headerName,
            candidateCount = parsed.size
        )
    }

    suspend fun resolveInput(rawInput: String): ParsedPlaylistImport = withContext(Dispatchers.IO) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            throw IOException("请先粘贴歌单链接或歌曲文字")
        }

        val url = extractUrl(trimmed)
        if (url != null) {
            val shareNameHint = SHARE_TITLE_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            return@withContext resolvePlaylistLink(url, shareNameHint)
        }

        val candidates = parseTextCandidates(trimmed)
        if (candidates.isEmpty()) {
            throw IOException("未能识别出有效的歌曲信息，请确认每行一首歌曲（例如：李健《贝加尔湖畔》 或 晴天 - 周杰伦）")
        }
        ParsedPlaylistImport(
            suggestedName = "导入歌单 (${candidates.size}首)",
            sourceLabel = "文字歌单",
            candidates = candidates.take(MAX_IMPORT_SONGS)
        )
    }

    suspend fun matchAndBuildTracks(
        parsed: ParsedPlaylistImport,
        preferredPlatform: MusicPlatform,
        onProgress: (PlaylistImportProgress) -> Unit
    ): PlaylistImportResult = withContext(Dispatchers.IO) {
        if (parsed.directSongs.isNotEmpty()) {
            val tracks = parsed.directSongs.map { PlaylistTrack.fromMusicSong(it) }
            onProgress(
                PlaylistImportProgress(
                    stage = "已直接解析全部曲目",
                    processed = tracks.size,
                    total = tracks.size,
                    matched = tracks.size
                )
            )
            return@withContext PlaylistImportResult(
                suggestedName = parsed.suggestedName,
                sourceLabel = parsed.sourceLabel,
                matchedTracks = tracks,
                unmatchedLabels = emptyList()
            )
        }

        val candidates = parsed.candidates
        val total = candidates.size
        if (total == 0) {
            return@withContext PlaylistImportResult(
                suggestedName = parsed.suggestedName,
                sourceLabel = parsed.sourceLabel,
                matchedTracks = emptyList(),
                unmatchedLabels = emptyList()
            )
        }

        val fallbackOrder = listOf(
            preferredPlatform,
            MusicPlatform.MYHKW_WY,
            MusicPlatform.KUWO,
            MusicPlatform.MYHKW_KW
        ).distinct().filter { it != MusicPlatform.QUARK }

        val semaphore = Semaphore(3)
        val processedCount = AtomicInteger(0)
        val matchedCount = AtomicInteger(0)

        onProgress(
            PlaylistImportProgress(
                stage = "正在匹配在线曲库...",
                processed = 0,
                total = total,
                matched = 0,
                currentSongLabel = candidates.first().displayLabel
            )
        )

        val indexedResults: List<Pair<ImportSongCandidate, PlaylistTrack?>> = coroutineScope {
            candidates.map { candidate ->
                async {
                    semaphore.withPermit {
                        val matchedSong = matchSingleCandidate(candidate, fallbackOrder)
                        val track = matchedSong?.let { song ->
                            val mergedPic = song.picUrl.ifBlank { candidate.picUrl }
                            PlaylistTrack.fromMusicSong(
                                song = if (mergedPic != song.picUrl) song.copy(picUrl = mergedPic) else song
                            )
                        }
                        val done = processedCount.incrementAndGet()
                        val ok = if (track != null) matchedCount.incrementAndGet() else matchedCount.get()
                        onProgress(
                            PlaylistImportProgress(
                                stage = "正在匹配在线曲库...",
                                processed = done,
                                total = total,
                                matched = ok,
                                currentSongLabel = candidate.displayLabel
                            )
                        )
                        candidate to track
                    }
                }
            }.awaitAll()
        }

        val matchedTracks = mutableListOf<PlaylistTrack>()
        val seenIds = HashSet<String>()
        val unmatched = mutableListOf<String>()

        indexedResults.forEach { (candidate, track) ->
            if (track != null) {
                if (seenIds.add(track.id)) {
                    matchedTracks.add(track)
                }
            } else {
                unmatched.add(candidate.displayLabel)
            }
        }

        PlaylistImportResult(
            suggestedName = parsed.suggestedName,
            sourceLabel = parsed.sourceLabel,
            matchedTracks = matchedTracks,
            unmatchedLabels = unmatched
        )
    }

    // ---------- Link Resolution ----------

    private suspend fun resolvePlaylistLink(rawUrl: String, shareNameHint: String): ParsedPlaylistImport {
        val cleanedUrl = rawUrl.trim().trimEnd(',', '.', ')', '）', ']', '】', '」', '』', ';')
        val resolved = resolveFinalUrlAndHtml(cleanedUrl)
        val finalUrl = resolved.finalUrl
        val host = runCatching { URI(finalUrl).host?.lowercase(Locale.ROOT) }.getOrNull().orEmpty()

        return when {
            host.contains("kuwo.cn") -> parseKuwoPlaylist(finalUrl, shareNameHint)
            host.contains("163.com") -> parseNetEasePlaylist(finalUrl, shareNameHint)
            host.contains("qq.com") -> parseQqPlaylist(finalUrl, resolved.html, shareNameHint)
            host.contains("kugou.com") -> parseKugouPlaylist(resolved.html, shareNameHint)
            else -> parseGenericWebPlaylist(resolved.html, shareNameHint)
        }
    }

    private data class ResolvedUrlPayload(val finalUrl: String, val html: String = "")

    private fun resolveFinalUrlAndHtml(url: String): ResolvedUrlPayload {
        // Resolve redirects for short links (163cn.tv, c6.y.qq.com, t1.kugou.com, etc.)
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", HttpClient.DEFAULT_USER_AGENT)
                .header("Accept-Language", "zh-CN,zh;q=0.9")
                .build()
            HttpClient.client.newCall(req).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                val contentType = resp.header("Content-Type").orEmpty()
                val body = if (contentType.contains("html", ignoreCase = true) ||
                    contentType.contains("json", ignoreCase = true) ||
                    contentType.contains("text", ignoreCase = true) ||
                    contentType.isBlank()
                ) {
                    runCatching { resp.body.string() }.getOrDefault("")
                } else {
                    ""
                }
                ResolvedUrlPayload(finalUrl = finalUrl, html = body)
            }
        }.getOrDefault(ResolvedUrlPayload(finalUrl = url))
    }

    private suspend fun parseKuwoPlaylist(url: String, shareNameHint: String): ParsedPlaylistImport {
        val allSongs = mutableListOf<MusicSong>()
        val seenIds = HashSet<String>()
        var collectionName = ""

        for (page in 1..4) {
            val result = musicRepository.search(url, MusicPlatform.KUWO, page = page, size = 50)
            if (collectionName.isBlank()) {
                collectionName = result.collectionInfo?.name.orEmpty()
            }
            result.list.forEach { song ->
                if (seenIds.add(song.requestSongId)) {
                    allSongs.add(song)
                }
            }
            if (!result.hasMore || result.list.isEmpty() || allSongs.size >= MAX_IMPORT_SONGS) {
                break
            }
        }

        if (allSongs.isEmpty()) {
            throw IOException("未能从该酷我链接解析出歌曲，请确认链接是否为有效歌单或专辑链接")
        }
        return ParsedPlaylistImport(
            suggestedName = collectionName.ifBlank { shareNameHint }.ifBlank { "酷我导入歌单" },
            sourceLabel = "酷我歌单链接",
            directSongs = allSongs.take(MAX_IMPORT_SONGS)
        )
    }

    private suspend fun parseNetEasePlaylist(url: String, shareNameHint: String): ParsedPlaylistImport {
        val playlistId = extractNetEasePlaylistId(url)
            ?: throw IOException("未能从网易云链接中识别出歌单 ID，请确认粘贴的是歌单分享链接")

        val headers = mapOf(
            "Referer" to "https://music.163.com/",
            "Origin" to "https://music.163.com",
            "User-Agent" to HttpClient.DEFAULT_USER_AGENT
        )

        // 1. Try public v6 playlist detail JSON API
        val apiParsed = runCatching {
            val body = HttpClient.getString(
                "https://music.163.com/api/v6/playlist/detail?id=$playlistId&n=1000&s=0",
                headers = headers
            )
            val root = json.parseToJsonElement(body).jsonObject
            val playlistObj = root["playlist"] as? JsonObject ?: return@runCatching null
            val name = playlistObj["name"].asStringOrEmpty().trim()
            val tracksArr = playlistObj["tracks"] as? JsonArray ?: JsonArray(emptyList())
            val trackIdsArr = playlistObj["trackIds"] as? JsonArray ?: JsonArray(emptyList())

            val candidates = mutableListOf<ImportSongCandidate>()
            val loadedIds = HashSet<String>()

            tracksArr.forEach { elem ->
                val obj = elem as? JsonObject ?: return@forEach
                val idStr = obj["id"].asStringOrEmpty()
                if (idStr.isNotBlank()) loadedIds.add(idStr)
                parseNetEaseSongObject(obj)?.let { candidates.add(it) }
            }

            // If v6 API truncated `tracks` while returning full `trackIds`, batch-fetch remaining track metadata
            val remainingIds = trackIdsArr.mapNotNull { elem ->
                (elem as? JsonObject)?.get("id").asStringOrEmpty().takeIf { it.isNotBlank() && it !in loadedIds }
            }.take((MAX_IMPORT_SONGS - candidates.size).coerceAtLeast(0))

            if (remainingIds.isNotEmpty()) {
                remainingIds.chunked(80).forEach { chunk ->
                    runCatching {
                        val cParam = chunk.joinToString(prefix = "[", postfix = "]") { "{\"id\":$it}" }
                        val encoded = URLEncoder.encode(cParam, "UTF-8")
                        val detailBody = HttpClient.getString(
                            "https://music.163.com/api/v3/song/detail?c=$encoded",
                            headers = headers
                        )
                        val detailRoot = json.parseToJsonElement(detailBody).jsonObject
                        val songsArr = detailRoot["songs"] as? JsonArray ?: JsonArray(emptyList())
                        songsArr.forEach { sElem ->
                            (sElem as? JsonObject)?.let { parseNetEaseSongObject(it) }?.let { candidates.add(it) }
                        }
                    }
                }
            }

            if (candidates.isEmpty()) null
            else ParsedPlaylistImport(
                suggestedName = name.ifBlank { shareNameHint }.ifBlank { "网易云导入歌单" },
                sourceLabel = "网易云歌单链接",
                candidates = candidates.take(MAX_IMPORT_SONGS)
            )
        }.getOrNull()

        if (apiParsed != null && apiParsed.candidates.isNotEmpty()) {
            return apiParsed
        }

        // 2. Fallback: scrape playlist HTML page (`ul.f-hide li a`)
        val html = HttpClient.getString("https://music.163.com/playlist?id=$playlistId", headers = headers)
        val doc = Jsoup.parse(html)
        val ogTitle = doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim().orEmpty()
            .substringBefore(" - 歌单")
            .trim()
        val links = doc.select("ul.f-hide li a")
        val fallbackCandidates = links.mapNotNull { a ->
            val title = a.text().trim()
            if (title.isBlank()) null
            else ImportSongCandidate(rawLine = title, title = title)
        }.take(MAX_IMPORT_SONGS)

        if (fallbackCandidates.isEmpty()) {
            throw IOException("未能获取网易云歌单歌曲列表（可能为私密歌单或接口受限），可尝试复制歌单文字导入")
        }
        return ParsedPlaylistImport(
            suggestedName = ogTitle.ifBlank { shareNameHint }.ifBlank { "网易云导入歌单" },
            sourceLabel = "网易云歌单链接",
            candidates = fallbackCandidates
        )
    }

    private fun parseNetEaseSongObject(obj: JsonObject): ImportSongCandidate? {
        val title = obj["name"].asStringOrEmpty().trim()
        if (title.isBlank()) return null
        val artistsArr = (obj["ar"] as? JsonArray) ?: (obj["artists"] as? JsonArray)
        val artist = artistsArr?.mapNotNull { (it as? JsonObject)?.get("name").asStringOrEmpty().takeIf(String::isNotBlank) }
            ?.joinToString(" / ")
            .orEmpty()
        val albumObj = (obj["al"] as? JsonObject) ?: (obj["album"] as? JsonObject)
        val album = albumObj?.get("name").asStringOrEmpty().trim()
        val picUrl = albumObj?.get("picUrl").asStringOrEmpty().trim()
        return ImportSongCandidate(
            rawLine = if (artist.isNotBlank()) "$title - $artist" else title,
            title = title,
            artist = artist,
            album = album,
            picUrl = picUrl
        )
    }

    private suspend fun parseQqPlaylist(
        url: String,
        prefetchedHtml: String,
        shareNameHint: String
    ): ParsedPlaylistImport {
        val playlistId = extractQqPlaylistId(url)
            ?: Regex("""["']?(?:disstid|tid|id)["']?\s*[:=]\s*["']?(\d{6,16})["']?""")
                .find(prefetchedHtml)?.groupValues?.getOrNull(1)
            ?: throw IOException("未能从 QQ 音乐链接中识别出歌单 ID，请确认粘贴的是公开歌单链接")

        val headers = mapOf(
            "Referer" to "https://y.qq.com/",
            "Origin" to "https://y.qq.com",
            "User-Agent" to HttpClient.DEFAULT_USER_AGENT
        )

        // 1. Public QQ Music playlist API
        val apiParsed = runCatching {
            val apiUrl = "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg" +
                "?type=1&json=1&utf8=1&onlysong=0&disstid=$playlistId&format=json&inCharset=utf8&outCharset=utf-8"
            val rawBody = HttpClient.getString(apiUrl, headers = headers).trim()
            val jsonStr = rawBody
                .removePrefix("playlistinfoCallback(")
                .removePrefix("jsonCallback(")
                .removeSuffix(")")
                .trim()
            val root = json.parseToJsonElement(jsonStr).jsonObject
            val cdList = root["cdlist"] as? JsonArray ?: return@runCatching null
            val firstCd = cdList.firstOrNull() as? JsonObject ?: return@runCatching null
            val dissName = firstCd["dissname"].asStringOrEmpty().trim()
            val songList = firstCd["songlist"] as? JsonArray ?: JsonArray(emptyList())

            val candidates = songList.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val title = obj["songname"].asStringOrEmpty().ifBlank { obj["name"].asStringOrEmpty() }.trim()
                if (title.isBlank()) return@mapNotNull null
                val singers = (obj["singer"] as? JsonArray)?.mapNotNull {
                    (it as? JsonObject)?.get("name").asStringOrEmpty().takeIf(String::isNotBlank)
                }?.joinToString(" / ").orEmpty()
                val album = obj["albumname"].asStringOrEmpty().trim()
                ImportSongCandidate(
                    rawLine = if (singers.isNotBlank()) "$title - $singers" else title,
                    title = title,
                    artist = singers,
                    album = album
                )
            }.take(MAX_IMPORT_SONGS)

            if (candidates.isEmpty()) null
            else ParsedPlaylistImport(
                suggestedName = dissName.ifBlank { shareNameHint }.ifBlank { "QQ音乐导入歌单" },
                sourceLabel = "QQ音乐歌单链接",
                candidates = candidates
            )
        }.getOrNull()

        if (apiParsed != null && apiParsed.candidates.isNotEmpty()) {
            return apiParsed
        }

        // 2. Fallback: parse mobile share page HTML (`__INITIAL_DATA__` or DOM)
        val html = prefetchedHtml.ifBlank {
            runCatching {
                HttpClient.getString(
                    "https://i.y.qq.com/n2/m/share/details/taoge.html?id=$playlistId",
                    headers = headers
                )
            }.getOrDefault("")
        }
        val htmlCandidates = extractSongsFromQqHtml(html)
        if (htmlCandidates.isEmpty()) {
            throw IOException("未能获取 QQ 音乐歌单内容（可能为私密歌单或风控限制），建议改用「复制歌曲文字」导入")
        }
        val docTitle = Jsoup.parse(html).title().substringBefore("-").trim()
        return ParsedPlaylistImport(
            suggestedName = docTitle.ifBlank { shareNameHint }.ifBlank { "QQ音乐导入歌单" },
            sourceLabel = "QQ音乐歌单链接",
            candidates = htmlCandidates.take(MAX_IMPORT_SONGS)
        )
    }

    private fun extractSongsFromQqHtml(html: String): List<ImportSongCandidate> {
        if (html.isBlank()) return emptyList()
        val result = mutableListOf<ImportSongCandidate>()
        // Try parsing embedded song objects (`"songname":"..."` / `"title":"..."`)
        val pairRegex = Regex(""""(?:songname|title)"\s*:\s*"([^"]{1,80})"[^}]{0,400}?"singer"\s*:\s*\[\s*\{[^}]*?"name"\s*:\s*"([^"]{1,60})"""")
        pairRegex.findAll(html).forEach { m ->
            val title = decodeJsonEscapes(m.groupValues[1]).trim()
            val artist = decodeJsonEscapes(m.groupValues[2]).trim()
            if (title.isNotBlank()) {
                result.add(ImportSongCandidate("$title - $artist", title = title, artist = artist))
            }
        }
        if (result.isNotEmpty()) return result.distinctBy { "${it.title}|${it.artist}" }

        val doc = Jsoup.parse(html)
        doc.select(".song_list__item, .qui_list__item, li[data-songname]").forEach { item ->
            val title = item.attr("data-songname").ifBlank {
                item.selectFirst(".song_list__name, .qui_list__tit, h3")?.text().orEmpty()
            }.trim()
            val artist = item.selectFirst(".song_list__desc, .qui_list__desc, p")?.text().orEmpty().trim()
            if (title.isNotBlank()) {
                result.add(ImportSongCandidate("$title - $artist", title = title, artist = artist))
            }
        }
        return result.distinctBy { "${it.title}|${it.artist}" }
    }

    private fun parseKugouPlaylist(
        prefetchedHtml: String,
        shareNameHint: String
    ): ParsedPlaylistImport {
        val doc = Jsoup.parse(prefetchedHtml)
        val candidates = mutableListOf<ImportSongCandidate>()

        // Kugou share pages often embed `"audio_name":"歌手 - 歌名"` or `"filename":"歌手 - 歌名"`
        val jsonNameRegex = Regex(""""(?:audio_name|filename|songname)"\s*:\s*"([^"]{2,120})"""")
        jsonNameRegex.findAll(prefetchedHtml).forEach { m ->
            val raw = decodeJsonEscapes(m.groupValues[1]).trim()
            parseSingleLine(raw)?.let { candidates.add(it) }
        }
        if (candidates.isEmpty()) {
            doc.select(".list_item, .song_name, li a[title]").forEach { el ->
                val text = el.attr("title").ifBlank { el.text() }.trim()
                parseSingleLine(text)?.let { candidates.add(it) }
            }
        }
        val unique = candidates.distinctBy { "${normalizeKey(it.title)}|${normalizeKey(it.artist)}" }.take(MAX_IMPORT_SONGS)
        if (unique.isEmpty()) {
            throw IOException("未能从该酷狗链接解析出歌曲，建议直接复制歌曲文字粘贴导入")
        }
        val title = doc.title().substringBefore("_").substringBefore("-").trim()
        return ParsedPlaylistImport(
            suggestedName = title.ifBlank { shareNameHint }.ifBlank { "酷狗导入歌单" },
            sourceLabel = "酷狗歌单链接",
            candidates = unique
        )
    }

    private fun parseGenericWebPlaylist(
        html: String,
        shareNameHint: String
    ): ParsedPlaylistImport {
        if (html.isBlank()) {
            throw IOException("无法打开该链接，请检查网络或改用文字导入")
        }
        val doc = Jsoup.parse(html)
        val lines = doc.select("li, p, tr").map { it.text().trim() }.joinToString("\n")
        val candidates = parseTextCandidates(lines).take(MAX_IMPORT_SONGS)
        if (candidates.isEmpty()) {
            throw IOException("暂不支持该链接格式，建议复制歌单内的歌曲文字粘贴导入")
        }
        val title = doc.title().trim().take(24)
        return ParsedPlaylistImport(
            suggestedName = title.ifBlank { shareNameHint }.ifBlank { "网页导入歌单" },
            sourceLabel = "网页歌单链接",
            candidates = candidates
        )
    }

    private fun extractNetEasePlaylistId(url: String): String? {
        val uri = runCatching { URI(url) }.getOrNull()
        val combined = listOfNotNull(uri?.rawQuery, uri?.rawFragment, url).joinToString("&")
        Regex("""(?:[?&#]|^)id=(\d{4,16})""").find(combined)?.groupValues?.getOrNull(1)?.let { return it }
        Regex("""/playlist/(\d{4,16})""").find(url)?.groupValues?.getOrNull(1)?.let { return it }
        return null
    }

    private fun extractQqPlaylistId(url: String): String? {
        val uri = runCatching { URI(url) }.getOrNull()
        val combined = listOfNotNull(uri?.rawQuery, uri?.rawFragment, url).joinToString("&")
        Regex("""(?:[?&#]|^)(?:id|tid|disstid)=(\d{4,16})""").find(combined)?.groupValues?.getOrNull(1)?.let { return it }
        Regex("""/(?:playlist|taoge)/(\d{4,16})""").find(url)?.groupValues?.getOrNull(1)?.let { return it }
        return null
    }

    private fun extractUrl(text: String): String? {
        return URL_REGEX.find(text)?.value
    }

    // ---------- Text List Parsing ----------

    fun parseTextCandidates(rawText: String): List<ImportSongCandidate> {
        val results = mutableListOf<ImportSongCandidate>()
        val seen = HashSet<String>()

        rawText.lines().forEach { rawLine ->
            val candidate = parseSingleLine(rawLine) ?: return@forEach
            val key = "${normalizeKey(candidate.title)}|${normalizeKey(candidate.artist)}"
            if (key.isNotBlank() && seen.add(key)) {
                results.add(candidate)
            }
        }
        return results
    }

    private fun parseSingleLine(rawLine: String): ImportSongCandidate? {
        var line = rawLine.replace('\u00A0', ' ').trim()
        if (line.isBlank()) return null
        if (URL_REGEX.containsMatchIn(line)) return null
        if (IGNORE_LINE_REGEX.matches(line)) return null

        // Strip leading numbering / bullets & trailing VIP/SQ/time badges
        line = line.replace(LEADING_INDEX_REGEX, "").trim()
        line = line.replace(TRAILING_NOISE_REGEX, "").trim()
        if (line.isBlank() || line.length > 140) return null
        if (IGNORE_LINE_REGEX.matches(line)) return null

        // Pattern 1: `李健《贝加尔湖畔》` (QQ Music / WeChat / Douban standard copied format)
        ARTIST_BOOK_TITLE_REGEX.matchEntire(line)?.let { m ->
            val artist = m.groupValues[1].trim()
            val title = m.groupValues[2].trim()
            if (title.isNotBlank()) {
                return ImportSongCandidate(
                    rawLine = rawLine.trim(),
                    title = title,
                    artist = artist,
                    ambiguousOrder = false
                )
            }
        }

        // Pattern 2: `《贝加尔湖畔》李健` or `《贝加尔湖畔》- 李健`
        BOOK_TITLE_ARTIST_REGEX.matchEntire(line)?.let { m ->
            val title = m.groupValues[1].trim()
            val artist = m.groupValues[2].trim()
            if (title.isNotBlank()) {
                return ImportSongCandidate(
                    rawLine = rawLine.trim(),
                    title = title,
                    artist = artist,
                    ambiguousOrder = false
                )
            }
        }

        // Pattern 3: Tab-separated (`晴天\t周杰伦`)
        if (line.contains('\t')) {
            val parts = line.split('\t').map { it.trim() }.filter { it.isNotBlank() }
            if (parts.size >= 2) {
                return ImportSongCandidate(
                    rawLine = rawLine.trim(),
                    title = parts[0],
                    artist = parts[1],
                    ambiguousOrder = true
                )
            }
        }

        // Pattern 4: `歌名 by 歌手`
        val bySplit = Regex("""^(.+?)\s+by\s+(.+)$""", RegexOption.IGNORE_CASE).matchEntire(line)
        if (bySplit != null) {
            return ImportSongCandidate(
                rawLine = rawLine.trim(),
                title = bySplit.groupValues[1].trim(),
                artist = bySplit.groupValues[2].trim(),
                ambiguousOrder = false
            )
        }

        // Pattern 5: Separator (` - `, ` — `, ` – `, ` － `, ` / `, ` | `, or tight `-` / `—`)
        val sepMatch = Regex("""^(.+?)\s+[-—–－|/]\s+(.+)$""").matchEntire(line)
            ?: Regex("""^(.+?)[—–－|](.+)$""").matchEntire(line)
            ?: Regex("""^([^-]{1,40})-([^-]{1,40})$""").matchEntire(line)
        if (sepMatch != null) {
            val left = sepMatch.groupValues[1].trim()
            val right = sepMatch.groupValues[2].trim()
            if (left.isNotBlank() && right.isNotBlank()) {
                return ImportSongCandidate(
                    rawLine = rawLine.trim(),
                    title = left,
                    artist = right,
                    ambiguousOrder = true
                )
            }
        }

        // Pattern 6: Plain song title (e.g. `青花瓷`)
        if (line.length <= 60) {
            return ImportSongCandidate(
                rawLine = rawLine.trim(),
                title = line,
                artist = "",
                ambiguousOrder = false
            )
        }
        return null
    }

    // ---------- Online Search Matching ----------

    private suspend fun matchSingleCandidate(
        candidate: ImportSongCandidate,
        platforms: List<MusicPlatform>
    ): MusicSong? {
        val primaryQuery = candidate.searchQuery
        if (primaryQuery.isBlank()) return null

        var bestSong: MusicSong? = null
        var bestScore = Int.MIN_VALUE

        for (platform in platforms) {
            val list = runCatching {
                musicRepository.search(primaryQuery, platform, page = 1, size = 6).list
            }.getOrDefault(emptyList())

            for (song in list) {
                val score = scoreMatch(candidate, song)
                if (score > bestScore) {
                    bestScore = score
                    bestSong = song
                }
            }
            // High-confidence match found on preferred platform -> stop early
            if (bestScore >= 110) {
                return bestSong
            }
        }

        // If combined query had low/no match and artist was present, try title-only on preferred platform
        if (bestSong == null && candidate.artist.isNotBlank()) {
            val fallbackTitle = candidate.title.trim()
            if (fallbackTitle.isNotBlank()) {
                val list = runCatching {
                    musicRepository.search(fallbackTitle, platforms.first(), page = 1, size = 5).list
                }.getOrDefault(emptyList())
                for (song in list) {
                    val score = scoreMatch(candidate, song)
                    if (score > bestScore) {
                        bestScore = score
                        bestSong = song
                    }
                }
            }
        }

        return if (bestScore >= 35) bestSong else null
    }

    private fun scoreMatch(candidate: ImportSongCandidate, song: MusicSong): Int {
        val direct = computeOrderScore(
            expectedTitle = candidate.title,
            expectedArtist = candidate.artist,
            rawExpected = candidate.rawLine,
            song = song
        )
        if (!candidate.ambiguousOrder || candidate.artist.isBlank()) {
            return direct
        }
        val swapped = computeOrderScore(
            expectedTitle = candidate.artist,
            expectedArtist = candidate.title,
            rawExpected = candidate.rawLine,
            song = song
        )
        return maxOf(direct, swapped)
    }

    private fun computeOrderScore(
        expectedTitle: String,
        expectedArtist: String,
        rawExpected: String,
        song: MusicSong
    ): Int {
        val targetTitle = normalizeKey(expectedTitle)
        val songTitle = normalizeKey(song.name)
        if (targetTitle.isBlank() || songTitle.isBlank()) return 0

        var score = 0
        score += when {
            songTitle == targetTitle -> 90
            songTitle.startsWith(targetTitle) || targetTitle.startsWith(songTitle) -> 68
            songTitle.contains(targetTitle) || targetTitle.contains(songTitle) -> 50
            else -> 0
        }

        val targetArtist = normalizeKey(expectedArtist)
        val songArtist = normalizeKey(song.artist)
        if (targetArtist.isNotBlank() && songArtist.isNotBlank()) {
            val targetParts = expectedArtist.split('/', '、', ',', '&', ' ').map { normalizeKey(it) }.filter { it.isNotBlank() }
            val exactArtist = songArtist == targetArtist || targetParts.any { it == songArtist }
            val partialArtist = songArtist.contains(targetArtist) || targetArtist.contains(songArtist) ||
                targetParts.any { part -> part.length >= 2 && (songArtist.contains(part) || part.contains(songArtist)) }
            score += when {
                exactArtist -> 45
                partialArtist -> 30
                else -> -25
            }
        }

        // Penalize unwanted covers/instrumentals/DJ remixes unless user explicitly requested them
        val rawLower = rawExpected.lowercase(Locale.ROOT)
        val songNameLower = song.name.lowercase(Locale.ROOT)
        for (kw in UNWANTED_VARIANT_KEYWORDS) {
            if (songNameLower.contains(kw) && !rawLower.contains(kw)) {
                score -= 22
            }
        }

        // Small quality bonus for HQ/SQ tracks
        if (song.hasSq) score += 4
        else if (song.hasHq) score += 2

        return score
    }

    private fun normalizeKey(raw: String): String {
        return raw.lowercase(Locale.ROOT)
            .replace(Regex("""[（(\[【].*?[）)\]】]"""), "")
            .replace(Regex("""[\s\-_·.,!！?？《》"'“”`~]"""), "")
            .trim()
    }

    private fun decodeJsonEscapes(raw: String): String {
        return runCatching {
            val unicodeFixed = Regex("""\\u([0-9a-fA-F]{4})""").replace(raw) { m ->
                m.groupValues[1].toInt(16).toChar().toString()
            }
            unicodeFixed.replace("\\/", "/").replace("\\\"", "\"")
        }.getOrDefault(raw)
    }

    private fun JsonElement?.asStringOrEmpty(): String =
        (this as? JsonPrimitive)?.contentOrNull ?: ""
}
