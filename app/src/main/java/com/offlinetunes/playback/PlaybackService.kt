package com.offlinetunes.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.offlinetunes.MainActivity
import com.offlinetunes.data.db.TrackDao
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import javax.inject.Inject

@AndroidEntryPoint
class PlaybackService : MediaSessionService() {

    @Inject lateinit var player: ExoPlayer
    @Inject lateinit var trackDao: TrackDao

    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        // MediaSession gives lock-screen, notification and Bluetooth/headset button controls for free.
        session = MediaSession.Builder(this, player).setSessionActivity(openApp).build()

        // Remember where you stopped in each track.
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { if (!isPlaying) savePosition() }
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) savePosition(reset = true)
            }
        })
    }

    private fun savePosition(reset: Boolean = false) {
        val id = player.currentMediaItem?.mediaId ?: return
        val pos = if (reset) 0L else player.currentPosition
        scope.launch(Dispatchers.IO) { trackDao.savePosition(id, pos) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    // Swiping the app away stops the service only if nothing is playing.
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        savePosition()
        scope.cancel()
        session?.release(); session = null
        player.release()
        super.onDestroy()
    }
}
