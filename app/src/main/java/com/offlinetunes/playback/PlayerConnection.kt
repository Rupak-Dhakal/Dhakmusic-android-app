package com.offlinetunes.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.offlinetunes.data.Messenger
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

data class PlayerUi(
    val connected: Boolean = false,
    val hasMedia: Boolean = false,
    val isPlaying: Boolean = false,
    val mediaId: String? = null,
    val title: String = "",
    val artist: String = "",
    val artworkUrl: String? = null,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val speed: Float = 1f,
    val currentIndex: Int = -1,
    val queueSize: Int = 0
)

private const val EXTRA_URI = "uri"

/**
 * Connects the UI to PlaybackService through a MediaController.
 * Besides playback it owns the QUEUE: play next, add to queue, remove, reorder, jump, shuffle, clear.
 */
@Singleton
class PlayerConnection @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val messenger: Messenger
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(PlayerUi())
    val state: StateFlow<PlayerUi> = _state.asStateFlow()

    private val _queue = MutableStateFlow<List<PlayableItem>>(emptyList())
    /** Everything in the player right now, in play order. The current song is at state.currentIndex. */
    val queue: StateFlow<List<PlayableItem>> = _queue.asStateFlow()

    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var ticker: Job? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.contains(Player.EVENT_TIMELINE_CHANGED)) rebuildQueue()
            refresh()
        }
    }

    fun connect() {
        if (future != null) return
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val f = MediaController.Builder(ctx, token).buildAsync()
        future = f
        f.addListener({
            try {
                controller = f.get().also { it.addListener(listener) }
                rebuildQueue()
                refresh()
            } catch (e: Exception) {
                future = null
            }
        }, ContextCompat.getMainExecutor(ctx))
    }

    // ---------- State ----------

    private fun refresh() {
        val c = controller ?: return
        val md = c.mediaMetadata
        _state.value = PlayerUi(
            connected = true,
            hasMedia = c.mediaItemCount > 0,
            isPlaying = c.isPlaying,
            mediaId = c.currentMediaItem?.mediaId,
            title = md.title?.toString().orEmpty(),
            artist = md.artist?.toString().orEmpty(),
            artworkUrl = md.artworkUri?.toString(),
            positionMs = c.currentPosition.coerceAtLeast(0),
            durationMs = c.duration.takeIf { it != C.TIME_UNSET } ?: 0,
            repeatMode = c.repeatMode,
            speed = c.playbackParameters.speed,
            currentIndex = if (c.mediaItemCount > 0) c.currentMediaItemIndex else -1,
            queueSize = c.mediaItemCount
        )
        if (c.isPlaying) startTicker() else ticker?.cancel()
    }

    private fun rebuildQueue() {
        _queue.value = currentQueue()
    }

    private fun currentQueue(): List<PlayableItem> {
        val c = controller ?: return emptyList()
        return List(c.mediaItemCount) { toPlayable(c.getMediaItemAt(it)) }
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                delay(500)
                val c = controller ?: break
                _state.update { it.copy(positionMs = c.currentPosition.coerceAtLeast(0)) }
            }
        }
    }

    // ---------- Conversion ----------

    private fun toItem(p: PlayableItem) = MediaItem.Builder()
        .setMediaId(p.key)
        .setUri(p.uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(p.title)
                .setArtist(p.artist)
                .setArtworkUri(p.artworkUrl?.let { Uri.parse(it) })
                .setDurationMs(p.durationMs.takeIf { it > 0 })
                .setIsPlayable(true)
                // The session strips the URI when it sends items back to us, so carry it here.
                .setExtras(Bundle().apply { putString(EXTRA_URI, p.uri) })
                .build()
        ).build()

    private fun toPlayable(m: MediaItem): PlayableItem {
        val md = m.mediaMetadata
        return PlayableItem(
            key = m.mediaId,
            title = md.title?.toString().orEmpty(),
            artist = md.artist?.toString(),
            durationMs = md.durationMs ?: 0L,
            artworkUrl = md.artworkUri?.toString(),
            uri = md.extras?.getString(EXTRA_URI) ?: m.localConfiguration?.uri?.toString().orEmpty()
        )
    }

    // ---------- Starting playback ----------

    /**
     * Replaces the queue with [items]. [startKey] = the tapped song (resumes where you stopped).
     * With [shuffle] the list is really reordered, so the Queue screen shows the true order.
     */
    fun playAll(items: List<PlayableItem>, startKey: String? = null, shuffle: Boolean = false) {
        val c = controller ?: return
        var list = items.filter { it.exists() }
        if (list.isEmpty()) { messenger.show("Nothing to play"); return }
        var idx = if (startKey != null) list.indexOfFirst { it.key == startKey }.coerceAtLeast(0) else 0
        if (shuffle) {
            if (startKey != null) {
                val first = list[idx]
                val rest = list.toMutableList().also { it.removeAt(idx) }.shuffled()
                list = listOf(first) + rest
            } else list = list.shuffled()
            idx = 0
        }
        val startPos = if (startKey != null) list[idx].startPositionMs else 0L
        c.shuffleModeEnabled = false
        c.setMediaItems(list.map(::toItem), idx, startPos)
        c.prepare()
        c.play()
    }

    // ---------- Queue editing ----------

    /** Inserts right after the song that's playing now. */
    fun playNext(items: List<PlayableItem>) {
        val c = controller ?: return
        val list = items.filter { it.exists() }
        if (list.isEmpty()) return
        if (c.mediaItemCount == 0) { playAll(list); return }
        val at = (c.currentMediaItemIndex + 1).coerceAtMost(c.mediaItemCount)
        c.addMediaItems(at, list.map(::toItem))
        messenger.show(if (list.size == 1) "Will play next" else "${list.size} songs will play next")
    }

    /** Appends to the end of the queue. */
    fun addToQueue(items: List<PlayableItem>) {
        val c = controller ?: return
        val list = items.filter { it.exists() }
        if (list.isEmpty()) return
        if (c.mediaItemCount == 0) { playAll(list); return }
        c.addMediaItems(list.map(::toItem))
        messenger.show(if (list.size == 1) "Added to queue" else "${list.size} songs added to queue")
    }

    fun jumpTo(index: Int) {
        val c = controller ?: return
        if (index !in 0 until c.mediaItemCount) return
        c.seekToDefaultPosition(index)
        c.play()
    }

    fun removeAt(index: Int) {
        val c = controller ?: return
        if (index in 0 until c.mediaItemCount) c.removeMediaItem(index)
    }

    fun move(from: Int, to: Int) {
        val c = controller ?: return
        val n = c.mediaItemCount
        if (from !in 0 until n || to !in 0 until n || from == to) return
        c.moveMediaItem(from, to)
    }

    /** Moves a queue entry to just after the current song. */
    fun moveToPlayNext(index: Int) {
        val c = controller ?: return
        val cur = c.currentMediaItemIndex
        if (index == cur || index !in 0 until c.mediaItemCount) return
        move(index, if (index > cur) cur + 1 else cur)
    }

    /** Reorders only what comes after the current song (like the shuffle button in YouTube Music). */
    fun shuffleUpcoming() {
        val c = controller ?: return
        val cur = c.currentMediaItemIndex
        val n = c.mediaItemCount
        if (n - cur - 1 < 2) return
        val upcoming = currentQueue().subList(cur + 1, n).shuffled()
        c.removeMediaItems(cur + 1, n)
        c.addMediaItems(upcoming.map(::toItem))
        messenger.show("Queue shuffled")
    }

    /** Clears everything except the song that's playing. */
    fun clearQueue() {
        val c = controller ?: return
        val n = c.mediaItemCount
        if (n <= 1) return
        val cur = c.currentMediaItemIndex
        if (cur + 1 < n) c.removeMediaItems(cur + 1, n)
        if (cur > 0) c.removeMediaItems(0, cur)
    }

    fun snapshotQueue(): List<PlayableItem> = currentQueue()

    // ---------- Transport ----------

    fun togglePlay() { controller?.let { if (it.isPlaying) it.pause() else it.play() } }
    fun next() { controller?.seekToNext() }
    fun previous() { controller?.seekToPrevious() }
    fun seekTo(ms: Long) { controller?.seekTo(ms); _state.update { it.copy(positionMs = ms) } }
    fun setSpeed(speed: Float) { controller?.setPlaybackSpeed(speed) }
    fun cycleRepeat() {
        controller?.let {
            it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }
}
