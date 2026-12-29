package com.zhhach.mediaplus.feature.music.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.Size
import androidx.core.net.toUri
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.request.Options
import com.zhhach.mediaplus.core.network.HttpClient
import okhttp3.Request
import java.io.File

/**
 * Coil request model for local audio tracks.
 * Extracts embedded ID3/FLAC/M4A cover art via [MediaMetadataRetriever], falls back to Android 10+
 * [android.content.ContentResolver.loadThumbnail], and finally falls back to [fallbackUrl]
 * (e.g. saved online cover URL or legacy MediaStore albumart URI).
 */
data class LocalAudioCoverRequest(
    val audioUri: String,
    val fallbackUrl: String = ""
)

class LocalAudioCoverKeyer : Keyer<LocalAudioCoverRequest> {
    override fun key(data: LocalAudioCoverRequest, options: Options): String {
        return "local_audio_art:${data.audioUri}|${data.fallbackUrl}"
    }
}

class LocalAudioCoverFetcherFactory(
    private val appContext: Context
) : Fetcher.Factory<LocalAudioCoverRequest> {

    override fun create(
        data: LocalAudioCoverRequest,
        options: Options,
        imageLoader: ImageLoader
    ): Fetcher {
        return LocalAudioCoverFetcher(appContext, data)
    }
}

private class LocalAudioCoverFetcher(
    private val appContext: Context,
    private val request: LocalAudioCoverRequest
) : Fetcher {

    companion object {
        private const val TARGET_SIZE_PX = 360
    }

    override suspend fun fetch(): FetchResult? {
        // 1. Embedded artwork inside the local audio file (works offline for MP3/FLAC/M4A/OGG via SAF, MediaStore, or file://)
        if (request.audioUri.isNotBlank()) {
            extractEmbeddedPicture(request.audioUri)?.let { bmp ->
                return ImageFetchResult(
                    image = bmp.asImage(),
                    isSampled = true,
                    dataSource = DataSource.DISK
                )
            }
        }

        // 2. Android 10+ MediaStore ContentResolver.loadThumbnail (replaces deprecated albumart URI)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            request.audioUri.startsWith("content://", ignoreCase = true)
        ) {
            runCatching {
                appContext.contentResolver.loadThumbnail(
                    request.audioUri.toUri(),
                    Size(TARGET_SIZE_PX, TARGET_SIZE_PX),
                    null
                )
            }.getOrNull()?.let { bmp ->
                return ImageFetchResult(
                    image = bmp.asImage(),
                    isSampled = true,
                    dataSource = DataSource.DISK
                )
            }
        }

        // 3. Fallback URL: content:// (legacy albumart), file://, or http(s):// (saved online cover)
        val fallback = request.fallbackUrl.trim()
        if (fallback.isNotBlank()) {
            when {
                fallback.startsWith("content://", ignoreCase = true) -> {
                    runCatching {
                        appContext.contentResolver.openInputStream(fallback.toUri())?.use { stream ->
                            stream.readBytes()
                        }
                    }.getOrNull()?.let { bytes ->
                        decodeSampledBitmap(bytes)?.let { bmp ->
                            return ImageFetchResult(
                                image = bmp.asImage(),
                                isSampled = true,
                                dataSource = DataSource.DISK
                            )
                        }
                    }
                }

                fallback.startsWith("http://", ignoreCase = true) ||
                    fallback.startsWith("https://", ignoreCase = true) -> {
                    val bytes = runCatching {
                        val req = Request.Builder()
                            .url(fallback)
                            .header("User-Agent", HttpClient.DEFAULT_USER_AGENT)
                            .build()
                        HttpClient.client.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) resp.body.bytes() else null
                        }
                    }.getOrNull()
                    if (bytes != null) {
                        decodeSampledBitmap(bytes)?.let { bmp ->
                            return ImageFetchResult(
                                image = bmp.asImage(),
                                isSampled = true,
                                dataSource = DataSource.NETWORK
                            )
                        }
                    }
                }
            }
        }

        return null
    }

    private fun extractEmbeddedPicture(audioUriStr: String): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            val uri = audioUriStr.toUri()
            if (uri.scheme.equals("file", ignoreCase = true)) {
                val path = uri.path ?: return null
                if (!File(path).exists()) return null
                retriever.setDataSource(path)
            } else {
                retriever.setDataSource(appContext, uri)
            }
            val bytes = retriever.embeddedPicture ?: return null
            if (bytes.isEmpty()) return null
            decodeSampledBitmap(bytes)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun decodeSampledBitmap(bytes: ByteArray): Bitmap? {
        if (bytes.isEmpty()) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sampleSize = 1
            while (bounds.outWidth / (sampleSize * 2) >= TARGET_SIZE_PX &&
                bounds.outHeight / (sampleSize * 2) >= TARGET_SIZE_PX
            ) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        }.getOrNull()
    }
}
