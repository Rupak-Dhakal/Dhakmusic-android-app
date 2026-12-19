package com.offlinetunes.playback

import android.net.Uri
import com.offlinetunes.data.db.DownloadStatus
import com.offlinetunes.data.db.LocalTrackEntity
import com.offlinetunes.data.db.TrackEntity
import com.offlinetunes.data.db.UserPlaylistItemEntity
import java.io.File

/** Anything that can go into the queue: a downloaded YouTube song, a local file, a playlist entry. */
data class PlayableItem(
    val key: String,                 // unique id of the song (also the MediaItem id)
    val title: String,
    val artist: String?,
    val durationMs: Long,
    val artworkUrl: String?,
    val uri: String,
    val startPositionMs: Long = 0
)

/** file:// items can disappear (deleted download). content:// items are checked when played. */
fun PlayableItem.exists(): Boolean =
    if (uri.startsWith("file:")) Uri.parse(uri).path?.let { File(it).exists() } == true else true

fun TrackEntity.toPlayableOrNull(): PlayableItem? {
    val u = localUri ?: return null
    if (status != DownloadStatus.DOWNLOADED) return null
    return PlayableItem(id, title, uploader, durationMs, thumbnailUrl, u, lastPlayedPositionMs)
}

fun LocalTrackEntity.toPlayable() =
    PlayableItem("local:$uri", title, artist, durationMs, artUri, uri)

fun UserPlaylistItemEntity.toPlayable() =
    PlayableItem(trackKey, title, artist, durationMs, artworkUrl, uri)
