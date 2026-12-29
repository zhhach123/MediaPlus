package com.zhhach.mediaplus.core.torrent

import android.content.Context
import androidx.core.content.edit
import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.feature.movie.model.MagnetUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Maintains an up-to-date, high-availability public BitTorrent tracker list cached locally
 * so magnet links immediately connect to the largest possible peer swarm.
 */
class TrackerListManager(appContext: Context) {

    companion object {
        private const val PREFS_NAME = "torrent_tracker_prefs"
        private const val KEY_TRACKERS = "cached_trackers"
        private const val KEY_LAST_FETCH_MS = "last_fetch_ms"
        private const val REFRESH_INTERVAL_MS = 12L * 60L * 60L * 1000L // 12 hours
        private const val MAX_ACTIVE_TRACKERS = 64

        // CN-friendly mirrors of XIU2/TrackersListCollection & ngosang/trackerslist
        private val TRACKER_SOURCES = listOf(
            "https://cf.trackerslist.com/best.txt",
            "https://fastly.jsdelivr.net/gh/XIU2/TrackersListCollection@master/best.txt",
            "https://gcore.jsdelivr.net/gh/XIU2/TrackersListCollection@master/best.txt",
            "https://cdn.jsdelivr.net/gh/ngosang/trackerslist@master/trackers_best.txt",
            "https://raw.githubusercontent.com/XIU2/TrackersListCollection/master/best.txt"
        )

        private val VALID_PREFIXES = listOf("udp://", "http://", "https://")
    }

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val fetchClient = HttpClient.client.newBuilder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    init {
        loadCachedIntoMagnetUtils()
    }

    fun getActiveTrackers(): List<String> = MagnetUtils.activeTrackers()

    fun getLastUpdatedMs(): Long = prefs.getLong(KEY_LAST_FETCH_MS, 0L)

    private fun loadCachedIntoMagnetUtils() {
        val raw = prefs.getString(KEY_TRACKERS, null).orEmpty()
        if (raw.isBlank()) return
        val cached = raw.lineSequence()
            .map { it.trim() }
            .filter { isValidTrackerUrl(it) }
            .distinct()
            .toList()
        if (cached.isNotEmpty()) {
            MagnetUtils.updateDynamicTrackers(mergeWithBuiltin(cached))
        }
    }

    /**
     * Fetches fresh public trackers if the local cache is older than 12 hours (or [force] is true).
     * Returns the resulting active tracker count.
     */
    suspend fun refreshIfNeeded(force: Boolean = false): Int = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val last = prefs.getLong(KEY_LAST_FETCH_MS, 0L)
        if (!force && last > 0L && (now - last) < REFRESH_INTERVAL_MS && MagnetUtils.activeTrackers().size > MagnetUtils.PUBLIC_TRACKERS.size) {
            return@withContext MagnetUtils.activeTrackers().size
        }

        for (sourceUrl in TRACKER_SOURCES) {
            val fetched = runCatching { fetchFromUrl(sourceUrl) }.getOrDefault(emptyList())
            if (fetched.size >= 8) {
                val merged = mergeWithBuiltin(fetched)
                MagnetUtils.updateDynamicTrackers(merged)
                prefs.edit {
                    putString(KEY_TRACKERS, merged.joinToString("\n"))
                    putLong(KEY_LAST_FETCH_MS, now)
                }
                return@withContext merged.size
            }
        }
        MagnetUtils.activeTrackers().size
    }

    private fun fetchFromUrl(url: String): List<String> {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", HttpClient.DEFAULT_USER_AGENT)
            .header("Cache-Control", "no-cache")
            .get()
            .build()
        fetchClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = resp.body.string()
            return body.lineSequence()
                .map { it.trim() }
                .filter { isValidTrackerUrl(it) }
                .distinct()
                .toList()
        }
    }

    private fun isValidTrackerUrl(url: String): Boolean {
        if (url.length !in 12..180) return false
        val lower = url.lowercase()
        return VALID_PREFIXES.any { lower.startsWith(it) } && !lower.contains(' ')
    }

    private fun mergeWithBuiltin(remote: List<String>): List<String> {
        val seen = LinkedHashSet<String>(MAX_ACTIVE_TRACKERS)
        // Prefer freshly verified live trackers first, then append built-in reliable fallbacks
        for (t in remote) {
            if (seen.size >= MAX_ACTIVE_TRACKERS) break
            seen.add(t)
        }
        for (t in MagnetUtils.PUBLIC_TRACKERS) {
            if (seen.size >= MAX_ACTIVE_TRACKERS) break
            seen.add(t)
        }
        return seen.toList()
    }
}
