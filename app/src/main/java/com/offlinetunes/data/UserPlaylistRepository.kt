package com.offlinetunes.data

import androidx.room.withTransaction
import com.offlinetunes.data.db.AppDatabase
import com.offlinetunes.data.db.UserPlaylistDao
import com.offlinetunes.data.db.UserPlaylistEntity
import com.offlinetunes.data.db.UserPlaylistItemEntity
import com.offlinetunes.playback.PlayableItem
import javax.inject.Inject
import javax.inject.Singleton

/** The user's own playlists / saved queues. Songs can come from any source. */
@Singleton
class UserPlaylistRepository @Inject constructor(
    private val db: AppDatabase,
    private val dao: UserPlaylistDao
) {
    fun observePlaylists() = dao.observeWithCount()
    fun observePlaylist(id: Long) = dao.observePlaylist(id)
    fun observeItems(id: Long) = dao.observeItems(id)
    suspend fun items(id: Long): List<UserPlaylistItemEntity> = dao.getItems(id)

    /** Creates a playlist, optionally filled with [items] (this is also how a queue is saved). */
    suspend fun create(name: String, items: List<PlayableItem> = emptyList()): Long = db.withTransaction {
        val now = System.currentTimeMillis()
        val id = dao.insertPlaylist(UserPlaylistEntity(name = name.trim().ifBlank { "New playlist" }, createdAt = now, updatedAt = now))
        append(id, items)
        id
    }

    /** Returns how many songs were really added (songs already in the playlist are skipped). */
    suspend fun add(playlistId: Long, items: List<PlayableItem>): Int = db.withTransaction { append(playlistId, items) }

    private suspend fun append(id: Long, items: List<PlayableItem>): Int {
        if (items.isEmpty()) return 0
        val seen = dao.getItems(id).map { it.trackKey }.toHashSet()
        var pos = (dao.maxPosition(id) ?: -1) + 1
        val rows = ArrayList<UserPlaylistItemEntity>()
        for (it in items) {
            if (!seen.add(it.key)) continue
            rows += UserPlaylistItemEntity(
                playlistId = id, position = pos++, trackKey = it.key, title = it.title,
                artist = it.artist, durationMs = it.durationMs, artworkUrl = it.artworkUrl, uri = it.uri
            )
        }
        if (rows.isNotEmpty()) {
            dao.insertItems(rows)
            dao.touch(id, System.currentTimeMillis())
        }
        return rows.size
    }

    suspend fun rename(id: Long, name: String) {
        if (name.isNotBlank()) dao.rename(id, name.trim(), System.currentTimeMillis())
    }

    suspend fun delete(id: Long) = db.withTransaction {
        dao.deleteItemsOf(id)
        dao.deletePlaylist(id)
    }

    suspend fun removeItem(playlistId: Long, itemId: Long) = db.withTransaction {
        dao.deleteItem(itemId)
        // keep positions 0..n-1
        dao.getItems(playlistId).forEachIndexed { i, it -> if (it.position != i) dao.setPosition(it.id, i) }
        dao.touch(playlistId, System.currentTimeMillis())
    }

    suspend fun move(playlistId: Long, from: Int, to: Int) = db.withTransaction {
        val list = dao.getItems(playlistId).toMutableList()
        if (from !in list.indices || to !in list.indices || from == to) return@withTransaction
        list.add(to, list.removeAt(from))
        list.forEachIndexed { i, it -> if (it.position != i) dao.setPosition(it.id, i) }
        dao.touch(playlistId, System.currentTimeMillis())
    }
}
