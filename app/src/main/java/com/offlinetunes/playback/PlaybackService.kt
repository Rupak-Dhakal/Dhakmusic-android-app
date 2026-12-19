package com.offlinetunes.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import org.json.JSONArray
import org.json.JSONObject
import androidx.media3.common.PlaybackException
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

        restoreQueue()

        // Remember where you stopped in each track.
        player.addListener(object : Player.Listener {
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) { saveQueue() }
            override fun onIsPlayingChanged(isPlaying: Boolean) { if (!isPlaying) { savePosition(); saveQueue() } }
            // A missing/unreadable file must not stall the queue: skip to the next song.
            override fun onPlayerError(error: PlaybackException) {
                if (player.hasNextMediaItem()) {
                    player.seekToNextMediaItem()
                    player.prepare()
                    player.play()
                }
            }
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                saveQueue()
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) savePosition(reset = true)
            }
        })
    }

    private val qPrefs by lazy { getSharedPreferences("queue", MODE_PRIVATE) }

    /** Saves the whole queue + current song + position, so it survives closing the app. */
    private fun saveQueue() {
        val arr = JSONArray()
        for (i in 0 until player.mediaItemCount) {
            val m = player.getMediaItemAt(i)
            val md = m.mediaMetadata
            arr.put(JSONObject()
                .put("k", m.mediaId).put("t", md.title?.toString() ?: "").put("a", md.artist?.toString() ?: "")
                .put("art", md.artworkUri?.toString() ?: "").put("d", md.durationMs ?: 0L)
                .put("u", m.localConfiguration?.uri?.toString() ?: ""))
        }
        qPrefs.edit().putString("q", arr.toString())
            .putInt("i", player.currentMediaItemIndex).putLong("p", player.currentPosition.coerceAtLeast(0)).apply()
    }

    /** Brings the last queue back, paused, at the same song and position. */
    private fun restoreQueue() {
        if (player.mediaItemCount > 0) return
        try {
            val arr = JSONArray(qPrefs.getString("q", null) ?: return)
            val items = (0 until arr.length()).mapNotNull { n ->
                val o = arr.getJSONObject(n)
                val u = o.optString("u")
                if (u.isEmpty()) return@mapNotNull null
                MediaItem.Builder().setMediaId(o.getString("k")).setUri(u)
                    .setMediaMetadata(
                        MediaMetadata.Builder().setTitle(o.optString("t")).setArtist(o.optString("a"))
                            .setArtworkUri(o.optString("art").takeIf { it.isNotEmpty() }?.let { Uri.parse(it) })
                            .setDurationMs(o.optLong("d").takeIf { it > 0 }).setIsPlayable(true)
                            .setExtras(Bundle().apply { putString("uri", u) }).build()
                    ).build()
            }
            if (items.isEmpty()) return
            player.setMediaItems(items, qPrefs.getInt("i", 0).coerceIn(0, items.size - 1), qPrefs.getLong("p", 0L))
            player.prepare()   // stays paused until you press play
        } catch (e: Exception) { /* corrupt save: start with an empty queue */ }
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
        saveQueue()
        savePosition()
        scope.cancel()
        session?.release(); session = null
        player.release()
        super.onDestroy()
    }
}
