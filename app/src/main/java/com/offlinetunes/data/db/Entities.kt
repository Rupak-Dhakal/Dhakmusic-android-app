package com.offlinetunes.data.db

import androidx.room.Entity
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
