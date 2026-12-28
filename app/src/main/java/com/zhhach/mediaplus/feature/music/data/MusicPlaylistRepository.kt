package com.zhhach.mediaplus.feature.music.data

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.edit
import androidx.core.net.toUri
import com.zhhach.mediaplus.feature.music.model.MusicPlaylist
import com.zhhach.mediaplus.feature.music.model.PlaylistTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.util.UUID

class MusicPlaylistRepository(private val appContext: Context) {

    companion object {
        private const val PREFS_NAME = "music_playlists_prefs"
        private const val KEY_PLAYLISTS = "playlists_json_v1"
        private const val KEY_IMPORTED_LOCAL = "imported_local_tracks_json_v1"
        private const val ALBUM_ART_URI = "content://media/external/audio/albumart"
    }

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _playlists = MutableStateFlow(loadPlaylists())
    val playlists: StateFlow<List<MusicPlaylist>> = _playlists.asStateFlow()

    private fun loadPlaylists(): List<MusicPlaylist> {
        val raw = prefs.getString(KEY_PLAYLISTS, null)
        if (raw == null) {
            val defaultList = listOf(
                MusicPlaylist(
                    id = "default_favorites",
                    name = "我喜欢的音乐",
                    tracks = emptyList()
                )
            )
            savePlaylistsInternal(defaultList)
            return defaultList
        }
        return runCatching {
            json.decodeFromString<List<MusicPlaylist>>(raw)
        }.getOrDefault(emptyList())
    }

    private fun savePlaylistsInternal(list: List<MusicPlaylist>) {
        val encoded = json.encodeToString(list)
        prefs.edit { putString(KEY_PLAYLISTS, encoded) }
    }

    private fun updatePlaylists(transform: (List<MusicPlaylist>) -> List<MusicPlaylist>) {
        val updated = transform(_playlists.value)
        savePlaylistsInternal(updated)
        _playlists.value = updated
    }

    fun createPlaylist(name: String): MusicPlaylist {
        val clean = name.trim().ifBlank { "新建播放列表" }
        val playlist = MusicPlaylist(
            id = UUID.randomUUID().toString(),
            name = clean,
            tracks = emptyList(),
            createdAt = System.currentTimeMillis()
        )
        updatePlaylists { listOf(playlist) + it }
        return playlist
    }

    fun renamePlaylist(playlistId: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        updatePlaylists { list ->
            list.map { pl ->
                if (pl.id == playlistId) pl.copy(name = clean) else pl
            }
        }
    }

    fun deletePlaylist(playlistId: String) {
        updatePlaylists { list -> list.filterNot { it.id == playlistId } }
    }

    /**
     * Adds one or more tracks to the specified playlist, skipping duplicates.
     * Returns the number of newly added tracks.
     */
    fun addTracksToPlaylist(playlistId: String, tracks: List<PlaylistTrack>): Int {
        if (tracks.isEmpty()) return 0
        var addedCount = 0
        updatePlaylists { list ->
            list.map { pl ->
                if (pl.id != playlistId) {
                    pl
                } else {
                    val existingIds = pl.tracks.mapTo(HashSet()) { it.id }
                    val existingUris = pl.tracks.mapNotNullTo(HashSet()) { it.uri.takeIf { u -> u.isNotBlank() } }
                    val toAdd = mutableListOf<PlaylistTrack>()
                    tracks.forEach { t ->
                        val dupById = t.id in existingIds
                        val dupByUri = t.uri.isNotBlank() && t.uri in existingUris
                        if (!dupById && !dupByUri) {
                            existingIds.add(t.id)
                            if (t.uri.isNotBlank()) existingUris.add(t.uri)
                            toAdd.add(t.copy(addedAt = System.currentTimeMillis()))
                        }
                    }
                    addedCount = toAdd.size
                    pl.copy(tracks = pl.tracks + toAdd)
                }
            }
        }
        return addedCount
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        updatePlaylists { list ->
            list.map { pl ->
                if (pl.id == playlistId) {
                    pl.copy(tracks = pl.tracks.filterNot { it.id == trackId })
                } else {
                    pl
                }
            }
        }
    }

    fun getImportedLocalTracks(): List<PlaylistTrack> {
        val raw = prefs.getString(KEY_IMPORTED_LOCAL, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<PlaylistTrack>>(raw)
        }.getOrDefault(emptyList())
    }

    private fun saveImportedLocalTracks(tracks: List<PlaylistTrack>) {
        prefs.edit { putString(KEY_IMPORTED_LOCAL, json.encodeToString(tracks)) }
    }

    suspend fun importLocalAudioUris(uris: List<Uri>): List<PlaylistTrack> = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext emptyList()
        val existing = getImportedLocalTracks().toMutableList()
        val existingUris = existing.mapTo(HashSet()) { it.uri }
        val newlyImported = mutableListOf<PlaylistTrack>()

        for (uri in uris) {
            runCatching {
                appContext.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val uriStr = uri.toString()
            val track = extractTrackFromUri(uri)
            if (uriStr !in existingUris) {
                existingUris.add(uriStr)
                existing.add(0, track)
            }
            newlyImported.add(track)
        }
        saveImportedLocalTracks(existing)
        newlyImported
    }

    suspend fun scanDeviceLocalMusic(): List<PlaylistTrack> = withContext(Dispatchers.IO) {
        val result = mutableListOf<PlaylistTrack>()
        val seenUris = HashSet<String>()

        // 1. Include manually SAF-imported tracks first
        getImportedLocalTracks().forEach { track ->
            if (seenUris.add(track.uri)) {
                result.add(track)
            }
        }

        // 2. Scan MediaStore audio library
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DISPLAY_NAME
        )
        val selection = "${MediaStore.Audio.Media.DURATION} >= 5000"
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        runCatching {
            appContext.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val displayNameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        id
                    ).toString()
                    if (!seenUris.add(contentUri)) continue

                    val displayName = cursor.getString(displayNameCol).orEmpty()
                    val rawTitle = cursor.getString(titleCol).orEmpty().trim()
                    val title = rawTitle.ifBlank { displayName.substringBeforeLast('.') }.ifBlank { "未知歌曲" }
                    val rawArtist = cursor.getString(artistCol).orEmpty().trim()
                    val artist = if (rawArtist.equals("<unknown>", ignoreCase = true) || rawArtist.isBlank()) {
                        "本地音乐"
                    } else {
                        rawArtist
                    }
                    val rawAlbum = cursor.getString(albumCol).orEmpty().trim()
                    val album = if (rawAlbum.equals("<unknown>", ignoreCase = true)) "" else rawAlbum
                    val albumId = cursor.getLong(albumIdCol)
                    val durationMs = cursor.getLong(durationCol).coerceAtLeast(0L)
                    val artUri = if (albumId > 0L) {
                        ContentUris.withAppendedId(ALBUM_ART_URI.toUri(), albumId).toString()
                    } else {
                        ""
                    }
                    val ext = displayName.substringAfterLast('.', "").uppercase()
                        .takeIf { it.length in 2..5 }
                        .orEmpty()

                    result.add(
                        PlaylistTrack(
                            id = "ms:$id",
                            name = title,
                            artist = artist,
                            albumName = album,
                            picUrl = artUri,
                            uri = contentUri,
                            isLocal = true,
                            durationMs = durationMs,
                            platform = "local",
                            songId = "ms:$id",
                            fileName = displayName,
                            qualityBadge = ext
                        )
                    )
                }
            }
        }

        result
    }

    private fun extractTrackFromUri(uri: Uri): PlaylistTrack {
        var displayName = ""
        runCatching {
            appContext.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) displayName = cursor.getString(idx).orEmpty()
                }
            }
        }
        val fallbackName = displayName.substringBeforeLast('.').ifBlank {
            uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.').orEmpty()
        }.ifBlank { "本地音频" }

        var title = fallbackName
        var artist = "本地音乐"
        var album = ""
        var durationMs = 0L

        val retriever = MediaMetadataRetriever()
        runCatching {
            retriever.setDataSource(appContext, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?.let { title = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?.let { artist = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?.let { album = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.let { durationMs = it.coerceAtLeast(0L) }
        }
        runCatching { retriever.release() }

        val ext = displayName.substringAfterLast('.', "").uppercase()
            .takeIf { it.length in 2..5 }
            .orEmpty()

        val uriStr = uri.toString()
        return PlaylistTrack(
            id = "saf:${uriStr.hashCode().toUInt().toString(16)}",
            name = title,
            artist = artist,
            albumName = album,
            picUrl = "",
            uri = uriStr,
            isLocal = true,
            durationMs = durationMs,
            platform = "local",
            songId = "saf:${uriStr.hashCode().toUInt().toString(16)}",
            fileName = displayName,
            qualityBadge = ext.ifBlank { "本地" }
        )
    }
}
