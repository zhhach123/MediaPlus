package com.zhhach.mediaplus.desktop.core

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.zhhach.mediaplus.core.cloud.P115CloudManager
import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.core.storage.edit
import com.zhhach.mediaplus.feature.anime.data.AnimeRepository
import com.zhhach.mediaplus.feature.movie.data.DoubanWatchlistRepository
import com.zhhach.mediaplus.feature.movie.data.MagnetSearchRepository
import com.zhhach.mediaplus.feature.movie.data.OnlineMovieRepository
import com.zhhach.mediaplus.feature.music.data.MusicRepository
import com.zhhach.mediaplus.feature.music.data.PlaylistImportManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DesktopVideoSourceOption(
    val id: String,
    val label: String,
    val url: String = "",
    val headers: Map<String, String> = emptyMap(),
    val resolver: (suspend () -> Pair<String, Map<String, String>>)? = null
)

data class DesktopVideoPlayRequest(
    val title: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val sources: List<DesktopVideoSourceOption> = emptyList(),
    val activeSourceIndex: Int = 0,
    val torrentInfoHash: String = ""
)

object DesktopAppContainer {
    private val playerPrefs = DesktopPaths.prefs("desktop_player_prefs")
    private const val KEY_AD_FILTER = "m3u8_ad_filter_enabled"
    private const val KEY_EXT_PLAYER_PATH = "external_player_path"

    private val _adFilterEnabled = MutableStateFlow(playerPrefs.getBoolean(KEY_AD_FILTER, true))
    val adFilterEnabled: StateFlow<Boolean> = _adFilterEnabled.asStateFlow()

    private val _externalPlayerPath = MutableStateFlow(playerPrefs.getString(KEY_EXT_PLAYER_PATH, "").orEmpty())
    val externalPlayerPath: StateFlow<String> = _externalPlayerPath.asStateFlow()

    fun setAdFilterEnabled(enabled: Boolean) {
        playerPrefs.edit { putBoolean(KEY_AD_FILTER, enabled) }
        _adFilterEnabled.value = enabled
    }

    fun setExternalPlayerPath(path: String) {
        val cleaned = path.trim()
        playerPrefs.edit { putString(KEY_EXT_PLAYER_PATH, cleaned) }
        _externalPlayerPath.value = cleaned
    }

    val onlineMovieRepository: OnlineMovieRepository by lazy {
        OnlineMovieRepository(DesktopPaths.prefs(OnlineMovieRepository.PREFS_NAME))
    }
    val libvioRepository: DesktopLibvioRepository by lazy {
        DesktopLibvioRepository()
    }
    val magnetSearchRepository: MagnetSearchRepository by lazy {
        MagnetSearchRepository(DesktopPaths.prefs(MagnetSearchRepository.PREFS_NAME))
    }
    val doubanWatchlistRepository: DoubanWatchlistRepository by lazy {
        DoubanWatchlistRepository(DesktopPaths.prefs(DoubanWatchlistRepository.PREFS_NAME))
    }
    val p115CloudManager: P115CloudManager by lazy {
        P115CloudManager(DesktopPaths.prefs(P115CloudManager.PREFS_NAME))
    }
    val animeRepository: AnimeRepository by lazy {
        AnimeRepository(DesktopPaths.prefs(AnimeRepository.PREF_NAME))
    }
    val musicRepository: MusicRepository by lazy {
        MusicRepository(DesktopPaths.prefs(MusicRepository.PREFS_NAME))
    }
    val playlistImportManager: PlaylistImportManager by lazy {
        PlaylistImportManager(musicRepository)
    }
    private val m3u8ProxyServerLazy = lazy {
        DesktopM3u8ProxyServer(isAdFilterEnabled = { _adFilterEnabled.value })
    }
    val m3u8ProxyServer: DesktopM3u8ProxyServer by m3u8ProxyServerLazy

    private val audioPlayerManagerLazy = lazy {
        DesktopAudioPlayerManager(musicRepository)
    }
    val audioPlayerManager: DesktopAudioPlayerManager by audioPlayerManagerLazy

    private val torrentEngineLazy = lazy {
        DesktopTorrentEngine()
    }
    val torrentEngine: DesktopTorrentEngine by torrentEngineLazy

    val downloadManager: DesktopDownloadManager by lazy {
        DesktopDownloadManager(
            musicRepository = musicRepository,
            isAdFilterEnabled = { _adFilterEnabled.value }
        )
    }

    fun initImageLoader() {
        SingletonImageLoader.setSafe { context: PlatformContext ->
            val imageClient = HttpClient.client.newBuilder()
                .addInterceptor { chain ->
                    val original = chain.request()
                    val host = original.url.host.lowercase()
                    val builder = original.newBuilder()
                    if (original.header("User-Agent") == null) {
                        builder.header("User-Agent", HttpClient.DEFAULT_USER_AGENT)
                    }
                    if (original.header("Referer") == null) {
                        when {
                            host.endsWith("doubanio.com") -> builder.header("Referer", "https://movie.douban.com/")
                            host.endsWith("jdbstatic.com") -> builder.header("Referer", "https://javdb.com/")
                            host.endsWith("dmm.co.jp") -> builder.header("Referer", "https://www.dmm.co.jp/")
                        }
                    }
                    chain.proceed(builder.build())
                }
                .build()

            ImageLoader.Builder(context)
                .components {
                    add(OkHttpNetworkFetcherFactory(callFactory = { imageClient }))
                }
                .build()
        }
    }

    fun shutdown() {
        if (audioPlayerManagerLazy.isInitialized()) runCatching { audioPlayerManagerLazy.value.release() }
        if (torrentEngineLazy.isInitialized()) runCatching { torrentEngineLazy.value.shutdown() }
        if (m3u8ProxyServerLazy.isInitialized()) runCatching { m3u8ProxyServerLazy.value.stop() }
    }
}
