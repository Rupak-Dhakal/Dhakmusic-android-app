package com.offlinetunes.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY title")
    fun observeAll(): Flow<List<PlaylistEntity>>
    @Query("SELECT * FROM playlists")
    suspend fun getAll(): List<PlaylistEntity>
    @Query("SELECT * FROM playlists WHERE id = :id")
    suspend fun get(id: String): PlaylistEntity?
    @Upsert suspend fun upsert(p: PlaylistEntity)
    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks WHERE playlistId = :playlistId ORDER BY position")
    fun observeByPlaylist(playlistId: String): Flow<List<TrackEntity>>
    @Query("SELECT * FROM tracks WHERE playlistId = :playlistId")
    suspend fun getByPlaylist(playlistId: String): List<TrackEntity>
    @Query("SELECT * FROM tracks WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): TrackEntity?
    @Query("SELECT * FROM tracks")
    fun observeAll(): Flow<List<TrackEntity>>
    @Query("SELECT * FROM tracks")
    suspend fun getAll(): List<TrackEntity>
    @Query("DELETE FROM tracks WHERE id = :id AND playlistId = :playlistId")
    suspend fun delete(id: String, playlistId: String)
    @Query("UPDATE tracks SET status = 'PENDING' WHERE status = 'FAILED'")
    suspend fun resetFailed()
    @Upsert suspend fun upsertAll(tracks: List<TrackEntity>)
    @Query("UPDATE tracks SET status = :status, localUri = :uri WHERE id = :id AND playlistId = :playlistId")
    suspend fun setStatus(id: String, playlistId: String, status: DownloadStatus, uri: String? = null)
    @Query("UPDATE tracks SET lastPlayedPositionMs = :pos WHERE id = :id")
    suspend fun savePosition(id: String, pos: Long)
    @Query("DELETE FROM tracks WHERE playlistId = :playlistId AND id IN (:ids)")
    suspend fun deleteByIds(playlistId: String, ids: List<String>)
    @Query("DELETE FROM tracks WHERE playlistId = :playlistId")
    suspend fun deleteByPlaylist(playlistId: String)
}

@Dao
interface DownloadJobDao {
    @Query("SELECT * FROM download_jobs ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<DownloadJobEntity>>
    @Insert suspend fun insert(job: DownloadJobEntity): Long
    @Update suspend fun update(job: DownloadJobEntity)
    @Query("DELETE FROM download_jobs WHERE state IN ('DONE','CANCELLED')")
    suspend fun clearFinished()
    @Query("DELETE FROM download_jobs WHERE updatedAt < :before")
    suspend fun pruneBefore(before: Long)
}
