package com.offlinetunes.ui

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.offlinetunes.data.LocalRepository
import com.offlinetunes.data.Messenger
import com.offlinetunes.data.UserPlaylistRepository
import com.offlinetunes.data.db.LocalDao
import com.offlinetunes.data.db.LocalTrackEntity
import com.offlinetunes.data.db.UserPlaylistItemEntity
import com.offlinetunes.playback.PlayableItem
import com.offlinetunes.playback.PlayerConnection
import com.offlinetunes.playback.toPlayable
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Shared by every ⋮ menu: play next, add to queue, add to playlist. */
@HiltViewModel
class ActionsViewModel @Inject constructor(
    private val player: PlayerConnection,
    private val repo: UserPlaylistRepository,
    private val messenger: Messenger
) : ViewModel() {
    val playlists = repo.observePlaylists().state(viewModelScope, emptyList())

    fun playNext(items: List<PlayableItem>) = player.playNext(items)
    fun addToQueue(items: List<PlayableItem>) = player.addToQueue(items)

    fun addTo(playlistId: Long, name: String, items: List<PlayableItem>) {
        viewModelScope.launch {
            val n = repo.add(playlistId, items)
            messenger.show(
                when {
                    n == 0 -> "Already in “$name”"
                    n == 1 -> "Added to “$name”"
                    else -> "Added $n songs to “$name”"
                }
            )
        }
    }

    fun createAndAdd(name: String, items: List<PlayableItem>) {
        viewModelScope.launch {
            repo.create(name, items)
            messenger.show("Saved to “${name.trim()}”")
        }
    }
}

@HiltViewModel
class LocalViewModel @Inject constructor(
    private val repo: LocalRepository,
    dao: LocalDao,
    private val player: PlayerConnection
) : ViewModel() {
    val tracks = dao.observeTracks().state(viewModelScope, emptyList())
    val sources = dao.observeSources().state(viewModelScope, emptyList())
    val busy: StateFlow<String?> = repo.busy

    fun addFiles(uris: List<Uri>) = repo.addFiles(uris)
    fun addFolder(uri: Uri) = repo.addFolder(uri)
    fun rescan(treeUri: String) = repo.rescan(treeUri)
    fun rescanAll() = repo.rescanAll()
    fun removeFolder(treeUri: String) = repo.removeFolder(treeUri)
    fun removeTrack(uri: String) = repo.removeTrack(uri)

    fun play(list: List<LocalTrackEntity>, start: LocalTrackEntity?, shuffle: Boolean) =
        player.playAll(list.map { it.toPlayable() }, start?.toPlayable()?.key, shuffle)
    fun playNext(list: List<LocalTrackEntity>) = player.playNext(list.map { it.toPlayable() })
    fun addToQueue(list: List<LocalTrackEntity>) = player.addToQueue(list.map { it.toPlayable() })
}

@HiltViewModel
class MyPlaylistsViewModel @Inject constructor(
    private val repo: UserPlaylistRepository,
    private val player: PlayerConnection
) : ViewModel() {
    val playlists = repo.observePlaylists().state(viewModelScope, emptyList())

    fun create(name: String) { viewModelScope.launch { repo.create(name) } }
    fun rename(id: Long, name: String) { viewModelScope.launch { repo.rename(id, name) } }
    fun delete(id: Long) { viewModelScope.launch { repo.delete(id) } }
    fun play(id: Long, shuffle: Boolean) {
        viewModelScope.launch { player.playAll(repo.items(id).map { it.toPlayable() }, null, shuffle) }
    }
    fun playNext(id: Long) { viewModelScope.launch { player.playNext(repo.items(id).map { it.toPlayable() }) } }
    fun addToQueue(id: Long) { viewModelScope.launch { player.addToQueue(repo.items(id).map { it.toPlayable() }) } }
}

@HiltViewModel
class MyPlaylistViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repo: UserPlaylistRepository,
    private val player: PlayerConnection
) : ViewModel() {
    val playlistId: Long = checkNotNull(savedState.get<Long>("id"))
    val playlist = repo.observePlaylist(playlistId).state(viewModelScope, null)
    val items = repo.observeItems(playlistId).state(viewModelScope, emptyList())

    private fun playable() = items.value.map { it.toPlayable() }

    fun play(item: UserPlaylistItemEntity) = player.playAll(playable(), item.trackKey, false)
    fun playAll(shuffle: Boolean) = player.playAll(playable(), null, shuffle)
    fun playNextAll() = player.playNext(playable())
    fun addAllToQueue() = player.addToQueue(playable())
    fun remove(item: UserPlaylistItemEntity) { viewModelScope.launch { repo.removeItem(playlistId, item.id) } }
    fun move(from: Int, to: Int) { viewModelScope.launch { repo.move(playlistId, from, to) } }
    fun rename(name: String) { viewModelScope.launch { repo.rename(playlistId, name) } }
    fun delete() { viewModelScope.launch { repo.delete(playlistId) } }
}
