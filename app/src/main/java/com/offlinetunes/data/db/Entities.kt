package com.offlinetunes.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class DownloadStatus { PENDING, DOWNLOADING, DOWNLOADED, FAILED, UNAVAILABLE }
enum class JobState { QUEUED, RUNNING, DONE, FAILED, CANCELLED }

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val id: String,          // YouTube playlist id
    val url: String,
    val title: String,
    val thumbnailUrl: String? = null,
    val trackCount: Int = 0,
    val lastSyncedAt: Long? = null
)

@Entity(tableName = "tracks", primaryKeys = ["id", "playlistId"])
data class TrackEntity(
    val id: String,                      // YouTube video id (also the filename)
    val playlistId: String,
    val title: String,
    val uploader: String? = null,
    val durationMs: Long = 0,
    val thumbnailUrl: String? = null,
    val position: Int = 0,               // order inside the playlist
    val status: DownloadStatus = DownloadStatus.PENDING,
    val localUri: String? = null,
    val lastPlayedPositionMs: Long = 0,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "download_jobs")
data class DownloadJobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackId: String,
    val playlistId: String,
    val state: JobState = JobState.QUEUED,
    val progress: Int = 0,               // 0..100
    val error: String? = null,
    val updatedAt: Long = System.currentTimeMillis()
)

/** A song the user deleted. Automatic syncs never bring it back; a manual sync may (user's choice). */
@Entity(tableName = "deleted_tracks", primaryKeys = ["trackId", "playlistId"])
data class DeletedTrackEntity(
    val trackId: String,
    val playlistId: String,
    val deletedAt: Long = System.currentTimeMillis()
)

/** A song the user added from their own storage (file picker or folder). */
@Entity(tableName = "local_tracks")
data class LocalTrackEntity(
    @PrimaryKey val uri: String,         // content:// URI (persisted permission)
    val title: String,
    val artist: String? = null,
    val durationMs: Long = 0,
    val artUri: String? = null,          // embedded cover art saved to app storage
    val sourceUri: String,               // folder tree URI it came from, or "files"
    val addedAt: Long = System.currentTimeMillis()
)

/** A folder the user added; it can be re-scanned for new songs. */
@Entity(tableName = "local_sources")
data class LocalSourceEntity(
    @PrimaryKey val treeUri: String,
    val name: String,
    val addedAt: Long = System.currentTimeMillis()
)

/** The user's own playlist. Can mix downloaded YouTube songs and local files. */
@Entity(tableName = "user_playlists")
data class UserPlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

/** One song in a user playlist. Stores a snapshot, so it works for any source. */
@Entity(tableName = "user_playlist_items", indices = [Index("playlistId")])
data class UserPlaylistItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val position: Int,
    val trackKey: String,
    val title: String,
    val artist: String? = null,
    val durationMs: Long = 0,
    val artworkUrl: String? = null,
    val uri: String
)
