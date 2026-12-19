package com.offlinetunes.data.db

import androidx.room.*
import androidx.room.Embedded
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
interface DeletedTrackDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(d: DeletedTrackEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertAll(d: List<DeletedTrackEntity>)
    @Query("SELECT trackId FROM deleted_tracks WHERE playlistId = :playlistId")
    suspend fun idsOf(playlistId: String): List<String>
    @Query("SELECT COUNT(*) FROM deleted_tracks")
    fun observeCount(): Flow<Int>
    @Query("SELECT COUNT(*) FROM deleted_tracks WHERE playlistId = :playlistId")
    fun observeCountOf(playlistId: String): Flow<Int>
    @Query("DELETE FROM deleted_tracks WHERE playlistId = :playlistId")
    suspend fun clearPlaylist(playlistId: String)
    @Query("DELETE FROM deleted_tracks")
    suspend fun clearAll()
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

@Dao
interface LocalDao {
    @Query("SELECT * FROM local_tracks ORDER BY title COLLATE NOCASE")
    fun observeTracks(): Flow<List<LocalTrackEntity>>
    @Query("SELECT * FROM local_sources ORDER BY name COLLATE NOCASE")
    fun observeSources(): Flow<List<LocalSourceEntity>>
    @Query("SELECT uri FROM local_tracks WHERE sourceUri = :source")
    suspend fun urisOf(source: String): List<String>
    @Upsert suspend fun upsertTracks(tracks: List<LocalTrackEntity>)
    @Upsert suspend fun upsertSource(source: LocalSourceEntity)
    @Query("DELETE FROM local_tracks WHERE uri IN (:uris)")
    suspend fun deleteTracks(uris: List<String>)
    @Query("DELETE FROM local_tracks WHERE sourceUri = :source")
    suspend fun deleteBySource(source: String)
    @Query("DELETE FROM local_sources WHERE treeUri = :treeUri")
    suspend fun deleteSource(treeUri: String)
    @Query("SELECT * FROM local_sources")
    suspend fun getSources(): List<LocalSourceEntity>
}

data class UserPlaylistWithCount(
    @Embedded val playlist: UserPlaylistEntity,
    val itemCount: Int,
    val cover: String?
)

@Dao
interface UserPlaylistDao {
    @Query(
        "SELECT p.*, " +
        "(SELECT COUNT(*) FROM user_playlist_items i WHERE i.playlistId = p.id) AS itemCount, " +
        "(SELECT i.artworkUrl FROM user_playlist_items i WHERE i.playlistId = p.id AND i.artworkUrl IS NOT NULL ORDER BY i.position LIMIT 1) AS cover " +
        "FROM user_playlists p ORDER BY p.updatedAt DESC"
    )
    fun observeWithCount(): Flow<List<UserPlaylistWithCount>>
    @Query("SELECT * FROM user_playlists WHERE id = :id")
    fun observePlaylist(id: Long): Flow<UserPlaylistEntity?>
    @Query("SELECT * FROM user_playlist_items WHERE playlistId = :id ORDER BY position")
    fun observeItems(id: Long): Flow<List<UserPlaylistItemEntity>>
    @Query("SELECT * FROM user_playlist_items WHERE playlistId = :id ORDER BY position")
    suspend fun getItems(id: Long): List<UserPlaylistItemEntity>
    @Query("SELECT MAX(position) FROM user_playlist_items WHERE playlistId = :id")
    suspend fun maxPosition(id: Long): Int?
    @Insert suspend fun insertPlaylist(p: UserPlaylistEntity): Long
    @Insert suspend fun insertItems(items: List<UserPlaylistItemEntity>)
    @Query("UPDATE user_playlists SET name = :name, updatedAt = :t WHERE id = :id")
    suspend fun rename(id: Long, name: String, t: Long)
    @Query("UPDATE user_playlists SET updatedAt = :t WHERE id = :id")
    suspend fun touch(id: Long, t: Long)
    @Query("UPDATE user_playlist_items SET position = :pos WHERE id = :id")
    suspend fun setPosition(id: Long, pos: Int)
    @Query("DELETE FROM user_playlist_items WHERE id = :id")
    suspend fun deleteItem(id: Long)
    @Query("DELETE FROM user_playlist_items WHERE playlistId = :id")
    suspend fun deleteItemsOf(id: Long)
    @Query("DELETE FROM user_playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)
}
