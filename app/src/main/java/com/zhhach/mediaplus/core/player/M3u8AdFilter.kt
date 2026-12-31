package com.zhhach.mediaplus.core.player

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.content.edit
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistParserFactory
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory
import androidx.media3.exoplayer.upstream.ParsingLoadable
import java.io.ByteArrayInputStream
import java.io.InputStream
import kotlin.math.roundToInt

object M3u8AdFilterPrefs {
    private const val PREFS_NAME = "player_settings_prefs"
    private const val KEY_AD_FILTER_ENABLED = "m3u8_ad_filter_enabled"

    fun isEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AD_FILTER_ENABLED, true)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_AD_FILTER_ENABLED, enabled) }
    }
}

/**
 * Media3 [HlsPlaylistParserFactory] that transparently runs [M3u8AdFilter] on downloaded HLS
 * media playlists before handing them to Media3's default parser.
 */
@OptIn(UnstableApi::class)
class AdFilteringHlsPlaylistParserFactory(
    private val isEnabled: () -> Boolean,
    private val onAdsFiltered: ((M3u8AdFilterResult) -> Unit)? = null
) : HlsPlaylistParserFactory {

    private val delegateFactory = DefaultHlsPlaylistParserFactory()

    override fun createPlaylistParser(): ParsingLoadable.Parser<HlsPlaylist> {
        return wrapParser(delegateFactory.createPlaylistParser())
    }

    override fun createPlaylistParser(
        multivariantPlaylist: HlsMultivariantPlaylist,
        previousMediaPlaylist: androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist?
    ): ParsingLoadable.Parser<HlsPlaylist> {
        return wrapParser(
            delegateFactory.createPlaylistParser(multivariantPlaylist, previousMediaPlaylist)
        )
    }

    private fun wrapParser(
        delegate: ParsingLoadable.Parser<HlsPlaylist>
    ): ParsingLoadable.Parser<HlsPlaylist> {
        return ParsingLoadable.Parser { uri: Uri, inputStream: InputStream ->
            if (!isEnabled()) {
                return@Parser delegate.parse(uri, inputStream)
            }
            val rawText = inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val result = M3u8AdFilter.filter(rawText)
            if (result.hasRemovals) {
                Log.i(
                    "M3u8AdFilter",
                    "Filtered ${result.removedBlocks} ad block(s): ${result.removedSegments} segments " +
                        "(~${result.removedSeconds.roundToInt()}s / ${result.totalSeconds.roundToInt()}s)"
                )
                onAdsFiltered?.invoke(result)
            }
            val filteredBytes = result.playlist.toByteArray(Charsets.UTF_8)
            delegate.parse(uri, ByteArrayInputStream(filteredBytes))
        }
    }
}
