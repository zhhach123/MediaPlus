package com.zhhach.mediaplus

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.zhhach.mediaplus.core.download.AppDownloadManager
import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.core.player.AudioPlayerManager
import com.zhhach.mediaplus.core.torrent.TorrentEngine
import com.zhhach.mediaplus.core.update.PgyerUpdateManager
import com.zhhach.mediaplus.feature.anime.data.AnimeRepository
import com.zhhach.mediaplus.feature.movie.data.LibvioRepository
import com.zhhach.mediaplus.feature.movie.data.MagnetSearchRepository
import com.zhhach.mediaplus.feature.music.data.MusicRepository

class MediaPlusApp : Application(), SingletonImageLoader.Factory {

    val musicRepository: MusicRepository by lazy { MusicRepository(this) }
    val animeRepository: AnimeRepository by lazy { AnimeRepository(this) }
    val magnetSearchRepository: MagnetSearchRepository by lazy { MagnetSearchRepository() }
    val libvioRepository: LibvioRepository by lazy { LibvioRepository(this) }
    val audioPlayerManager: AudioPlayerManager by lazy { AudioPlayerManager(this) }
    val torrentEngine: TorrentEngine by lazy { TorrentEngine(this) }
    val appDownloadManager: AppDownloadManager by lazy { AppDownloadManager(this) }
    val pgyerUpdateManager: PgyerUpdateManager by lazy { PgyerUpdateManager(this) }

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { HttpClient.client }))
            }
            .build()
    }

    override fun onTerminate() {
        audioPlayerManager.release()
        torrentEngine.shutdown()
        super.onTerminate()
    }

    companion object {
        @Volatile
        private lateinit var instance: MediaPlusApp

        fun getInstance(): MediaPlusApp = instance
    }
}
