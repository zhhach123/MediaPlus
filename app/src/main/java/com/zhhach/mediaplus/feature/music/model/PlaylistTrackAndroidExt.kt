package com.zhhach.mediaplus.feature.music.model

import com.zhhach.mediaplus.core.download.DownloadedMusicItem

fun PlaylistTrack.Companion.fromDownloadedItem(item: DownloadedMusicItem): PlaylistTrack {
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
