package com.zhhach.mediaplus.desktop.ui.music

import com.zhhach.mediaplus.core.storage.KeyValueStore
import com.zhhach.mediaplus.core.storage.edit
import com.zhhach.mediaplus.desktop.core.DesktopPaths
import com.zhhach.mediaplus.feature.music.model.MusicPlaylist
import com.zhhach.mediaplus.feature.music.model.PlaylistTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

class DesktopPlaylistRepository(
    private val prefs: KeyValueStore = DesktopPaths.prefs("desktop_music_playlists")
) {
    companion object {
        private const val KEY_PLAYLISTS = "playlists_json"
        private const val KEY_LOCAL_LIBRARY = "local_library_json"
        private val AUDIO_EXTS = setOf("mp3", "flac", "m4a", "wav", "ogg", "aac", "wma", "opus")
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _playlists = MutableStateFlow(loadPlaylists())
    val playlists: StateFlow<List<MusicPlaylist>> = _playlists.asStateFlow()

    private val _localLibrary = MutableStateFlow(loadLocalLibrary())
    val localLibrary: StateFlow<List<PlaylistTrack>> = _localLibrary.asStateFlow()

    fun createPlaylist(name: String, initialTracks: List<PlaylistTrack> = emptyList()): MusicPlaylist {
        val cleanName = name.trim().ifBlank { "新建歌单 ${_playlists.value.size + 1}" }
        val playlist = MusicPlaylist(
            id = UUID.randomUUID().toString().take(12),
            name = cleanName,
            tracks = initialTracks.distinctBy { it.id }
        )
        val updated = listOf(playlist) + _playlists.value
        _playlists.value = updated
        persistPlaylists(updated)
        return playlist
    }

    fun renamePlaylist(id: String, newName: String) {
        val clean = newName.trim()
        if (clean.isBlank()) return
        val updated = _playlists.value.map { if (it.id == id) it.copy(name = clean) else it }
        _playlists.value = updated
        persistPlaylists(updated)
    }

    fun deletePlaylist(id: String) {
        val updated = _playlists.value.filterNot { it.id == id }
        _playlists.value = updated
        persistPlaylists(updated)
    }

    fun addTracksToPlaylist(playlistId: String, tracks: List<PlaylistTrack>): Int {
        var addedCount = 0
        val updated = _playlists.value.map { pl ->
            if (pl.id != playlistId) pl
            else {
                val existingIds = pl.tracks.map { it.id }.toHashSet()
                val newOnes = tracks.filter { existingIds.add(it.id) }
                addedCount = newOnes.size
                pl.copy(tracks = pl.tracks + newOnes)
            }
        }
        _playlists.value = updated
        persistPlaylists(updated)
        return addedCount
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        val updated = _playlists.value.map { pl ->
            if (pl.id == playlistId) pl.copy(tracks = pl.tracks.filterNot { it.id == trackId }) else pl
        }
        _playlists.value = updated
        persistPlaylists(updated)
    }

    suspend fun scanFolderToLocalLibrary(folder: File): List<PlaylistTrack> = withContext(Dispatchers.IO) {
        if (!folder.exists()) return@withContext emptyList()
        val found = folder.walkTopDown()
            .filter { it.isFile && it.extension.lowercase() in AUDIO_EXTS }
            .map { fileToTrack(it) }
            .toList()
        mergeLocalLibrary(found)
        found
    }

    fun importFilesToLocalLibrary(files: List<File>): List<PlaylistTrack> {
        val found = files.filter { it.isFile && it.extension.lowercase() in AUDIO_EXTS }.map { fileToTrack(it) }
        mergeLocalLibrary(found)
        return found
    }

    fun removeFromLocalLibrary(trackId: String) {
        val updated = _localLibrary.value.filterNot { it.id == trackId }
        _localLibrary.value = updated
        persistLocalLibrary(updated)
    }

    private fun mergeLocalLibrary(newTracks: List<PlaylistTrack>) {
        if (newTracks.isEmpty()) return
        val map = LinkedHashMap<String, PlaylistTrack>()
        _localLibrary.value.forEach { map[it.uri] = it }
        newTracks.forEach { map[it.uri] = it }
        val merged = map.values.toList()
        _localLibrary.value = merged
        persistLocalLibrary(merged)
    }

    private fun fileToTrack(file: File): PlaylistTrack {
        val base = file.nameWithoutExtension
        val parts = base.split(" - ", limit = 2)
        val (artist, title) = if (parts.size == 2) parts[0].trim() to parts[1].trim() else "本地音乐" to base
        return PlaylistTrack(
            id = "local:${file.absolutePath.hashCode()}",
            name = title.ifBlank { base },
            artist = artist.ifBlank { "本地音乐" },
            uri = file.absolutePath,
            isLocal = true,
            platform = "local",
            fileName = file.name,
            qualityBadge = file.extension.uppercase()
        )
    }

    private fun loadPlaylists(): List<MusicPlaylist> {
        val raw = prefs.getString(KEY_PLAYLISTS, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<MusicPlaylist>>(raw) }.getOrDefault(emptyList())
    }

    private fun persistPlaylists(list: List<MusicPlaylist>) {
        runCatching { prefs.edit { putString(KEY_PLAYLISTS, json.encodeToString(list)) } }
    }

    private fun loadLocalLibrary(): List<PlaylistTrack> {
        val raw = prefs.getString(KEY_LOCAL_LIBRARY, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<PlaylistTrack>>(raw) }
            .getOrDefault(emptyList())
            .filter { File(it.uri).isFile }
    }

    private fun persistLocalLibrary(list: List<PlaylistTrack>) {
        runCatching { prefs.edit { putString(KEY_LOCAL_LIBRARY, json.encodeToString(list)) } }
    }
}
