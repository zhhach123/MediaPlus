package com.zhhach.mediaplus.core.player

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.zhhach.mediaplus.MainActivity
import com.zhhach.mediaplus.MediaPlusApp

/**
 * Foreground Media3 [MediaSessionService] that keeps audio playback alive in the background
 * (including screen-off and app switching) and provides system notification bar, lockscreen,
 * and Bluetooth/headset media controls.
 */
@OptIn(UnstableApi::class)
class MediaPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val audioManager = MediaPlusApp.getInstance().audioPlayerManager

        // Route MediaSession notification Previous/Next actions to AudioPlayerManager's queue
        val queueAwarePlayer = object : ForwardingPlayer(audioManager.player) {
            override fun getAvailableCommands(): Player.Commands {
                return super.getAvailableCommands().buildUpon()
                    .add(COMMAND_SEEK_TO_NEXT)
                    .add(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    .add(COMMAND_SEEK_TO_PREVIOUS)
                    .add(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .build()
            }

            override fun isCommandAvailable(command: Int): Boolean {
                return when (command) {
                    COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> audioManager.canSkipNext()
                    COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> audioManager.canSkipPrevious()
                    else -> super.isCommandAvailable(command)
                }
            }

            override fun hasNextMediaItem(): Boolean = audioManager.canSkipNext()

            override fun hasPreviousMediaItem(): Boolean = audioManager.canSkipPrevious()

            override fun seekToNext() {
                audioManager.skipToNext(userInitiated = true)
            }

            override fun seekToNextMediaItem() {
                audioManager.skipToNext(userInitiated = true)
            }

            override fun seekToPrevious() {
                audioManager.skipToPrevious()
            }

            override fun seekToPreviousMediaItem() {
                audioManager.skipToPrevious()
            }
        }

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivityIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSession.Builder(this, queueAwarePlayer)
            .setSessionActivity(sessionActivityIntent)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        // Keep playing in background if user swipes the task away while music is active;
        // stop cleanly only when playback is paused/stopped.
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }
}
