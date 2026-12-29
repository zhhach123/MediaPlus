package com.zhhach.mediaplus.feature.music.model

import com.zhhach.mediaplus.core.download.DownloadedMusicItem
import kotlinx.serialization.Serializable

@Serializable
data class PlaylistTrack(
    val id: String,
    val name: String,
    val artist: String = "",
    val albumName: String = "",
    val picUrl: String = "",
    val uri: String = "",
    val isLocal: Boolean = true,
    val durationMs: Long = 0L,
    val platform: String = "local",
    val songId: String = "",
    val time: String = "",
    val sign: String = "",
    val fileName: String = "",
    val qualityBadge: String = "",
    val addedAt: Long = System.currentTimeMillis()
) {
    fun toMusicSong(): MusicSong {
        val qualities = if (!isLocal && platform != "local" && platform != "quark") {
            listOf(
                MusicQuality(format = "mp3", bitrate = "320", size = ""),
                MusicQuality(format = "mp3", bitrate = "128", size = "")
            )
        } else {
            emptyList()
        }
        return MusicSong(
            id = songId.ifBlank { id },
            mediaId = songId.ifBlank { id },
            name = name,
            artist = artist.ifBlank { if (isLocal) "本地音乐" else "未知歌手" },
            albumName = albumName,
            albumId = "",
            picUrl = picUrl,
            platform = platform,
            hasSq = qualityBadge.equals("FLAC", ignoreCase = true) || fileName.endsWith(".flac", ignoreCase = true),
            hasHq = qualityBadge.contains("320"),
            time = time,
            sign = sign,
            qualities = qualities
        )
    }

    companion object {
        fun fromMusicSong(song: MusicSong, resolvedUri: String = ""): PlaylistTrack {
            return PlaylistTrack(
                id = "${song.platform}:${song.requestSongId}",
                name = song.name,
                artist = song.artist,
                albumName = song.albumName,
                picUrl = song.picUrl,
                uri = resolvedUri,
                isLocal = song.platform == "local",
                platform = song.platform,
                songId = song.requestSongId,
                time = song.time,
                sign = song.sign,
                qualityBadge = song.bestPreviewQuality?.badge.orEmpty()
            )
        }

        fun fromDownloadedItem(item: DownloadedMusicItem): PlaylistTrack {
            val rec = item.record
            return PlaylistTrack(
                id = "dl:${rec.id}",
                name = rec.songName,
                artist = rec.artist.ifBlank { "本地音乐" },
                albumName = rec.albumName,
                picUrl = rec.picUrl,
                uri = item.playableUri,
                isLocal = true,
                platform = "local",
                songId = rec.id,
                fileName = rec.fileName,
                qualityBadge = rec.qualityBadge.ifBlank { rec.extension.uppercase() }
            )
        }
    }
}

@Serializable
data class MusicPlaylist(
    val id: String,
    val name: String,
    val tracks: List<PlaylistTrack> = emptyList(),
    val createdAt: Long = System.currentTimeMillis()
)
