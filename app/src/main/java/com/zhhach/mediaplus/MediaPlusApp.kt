package com.zhhach.mediaplus

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.zhhach.mediaplus.core.analytics.UmamiAnalytics
import com.zhhach.mediaplus.core.cast.DlnaCastManager
import com.zhhach.mediaplus.core.download.AppDownloadManager
import com.zhhach.mediaplus.core.download.VideoCacheDownloadManager
import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.core.player.AudioPlayerManager
import com.zhhach.mediaplus.core.torrent.TorrentEngine
import com.zhhach.mediaplus.core.update.PgyerUpdateManager
import com.zhhach.mediaplus.feature.anime.data.AnimeRepository
import com.zhhach.mediaplus.feature.catalog.data.CatalogRepository
import com.zhhach.mediaplus.feature.movie.data.LibvioRepository
import com.zhhach.mediaplus.feature.movie.data.MagnetSearchRepository
import com.zhhach.mediaplus.feature.movie.data.OnlineMovieRepository
import com.zhhach.mediaplus.feature.music.data.LocalAudioCoverFetcherFactory
import com.zhhach.mediaplus.feature.music.data.LocalAudioCoverKeyer
import com.zhhach.mediaplus.feature.music.data.MusicPlaylistRepository
import com.zhhach.mediaplus.feature.music.data.MusicRepository

class MediaPlusApp : Application(), SingletonImageLoader.Factory {

    val musicRepository: MusicRepository by lazy { MusicRepository(this) }
    val musicPlaylistRepository: MusicPlaylistRepository by lazy { MusicPlaylistRepository(this) }
    val animeRepository: AnimeRepository by lazy { AnimeRepository(this) }
    val catalogRepository: CatalogRepository by lazy { CatalogRepository(this) }
    val magnetSearchRepository: MagnetSearchRepository by lazy { MagnetSearchRepository(this) }
    val libvioRepository: LibvioRepository by lazy { LibvioRepository(this) }
    val onlineMovieRepository: OnlineMovieRepository by lazy { OnlineMovieRepository(this) }
    val audioPlayerManager: AudioPlayerManager by lazy { AudioPlayerManager(this) }
    val dlnaCastManager: DlnaCastManager by lazy { DlnaCastManager(this) }
    val torrentEngine: TorrentEngine by lazy { TorrentEngine(this) }
    val appDownloadManager: AppDownloadManager by lazy { AppDownloadManager(this) }
    val videoCacheDownloadManager: VideoCacheDownloadManager by lazy { VideoCacheDownloadManager(this) }
    val pgyerUpdateManager: PgyerUpdateManager by lazy { PgyerUpdateManager(this) }
    val umamiAnalytics: UmamiAnalytics by lazy { UmamiAnalytics(this) }

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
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
        return ImageLoader.Builder(context)
            .components {
                add(LocalAudioCoverKeyer())
                add(LocalAudioCoverFetcherFactory(this@MediaPlusApp))
                add(OkHttpNetworkFetcherFactory(callFactory = { imageClient }))
            }
            .build()
    }

    override fun onTerminate() {
        audioPlayerManager.release()
        dlnaCastManager.release()
        torrentEngine.shutdown()
        super.onTerminate()
    }

    companion object {
        @Volatile
        private lateinit var instance: MediaPlusApp

        fun getInstance(): MediaPlusApp = instance
    }
}
