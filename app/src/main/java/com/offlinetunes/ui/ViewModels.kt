package com.offlinetunes.ui

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.offlinetunes.data.AppSettings
import com.offlinetunes.data.QualityPreset
import com.offlinetunes.data.SettingsRepository
import com.offlinetunes.data.SyncProgress
import com.offlinetunes.data.SyncRepository
import com.offlinetunes.data.db.*
import com.offlinetunes.data.ytdlp.YtDlpEngine
import com.offlinetunes.data.Messenger
import com.offlinetunes.playback.PlayableItem
import com.offlinetunes.playback.PlayerConnection
import com.offlinetunes.playback.toPlayableOrNull
import com.offlinetunes.sync.SyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

internal fun <T> Flow<T>.state(scope: kotlinx.coroutines.CoroutineScope, initial: T) =
    stateIn(scope, SharingStarted.WhileSubscribed(5000), initial)

@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val player: PlayerConnection,
    messenger: Messenger
) : ViewModel() {
    val ui = player.state
    val queue = player.queue
    val messages = messenger.flow
    fun toggle() = player.togglePlay()
    fun next() = player.next()
    fun previous() = player.previous()
    fun seekTo(ms: Long) = player.seekTo(ms)
    fun setSpeed(s: Float) = player.setSpeed(s)
    fun cycleRepeat() = player.cycleRepeat()
    // queue
    fun jumpTo(i: Int) = player.jumpTo(i)
    fun removeAt(i: Int) = player.removeAt(i)
    fun move(from: Int, to: Int) = player.move(from, to)
    fun moveToPlayNext(i: Int) = player.moveToPlayNext(i)
    fun shuffleQueue() = player.shuffleUpcoming()
    fun clearQueue() = player.clearQueue()
    fun snapshotQueue(): List<PlayableItem> = player.snapshotQueue()
}

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val repo: SyncRepository,
    playlistDao: PlaylistDao,
    private val trackDao: TrackDao,
    private val player: PlayerConnection,
    private val scheduler: SyncScheduler,
    deletedDao: DeletedTrackDao
) : ViewModel() {
    val playlists = playlistDao.observeAll().state(viewModelScope, emptyList())
    /** How many songs you deleted (a manual sync can offer to bring them back). */
    val deletedCount = deletedDao.observeCount().state(viewModelScope, 0)

    private suspend fun playableOf(id: String): List<PlayableItem> =
        trackDao.getByPlaylist(id).sortedBy { it.position }.mapNotNull { it.toPlayableOrNull() }
    fun play(id: String, shuffle: Boolean) { viewModelScope.launch { player.playAll(playableOf(id), null, shuffle) } }
    fun playNext(id: String) { viewModelScope.launch { player.playNext(playableOf(id)) } }
    fun addToQueue(id: String) { viewModelScope.launch { player.addToQueue(playableOf(id)) } }
    val progress: StateFlow<SyncProgress?> = repo.progress
    val adding = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)

    fun add(url: String) {
        if (url.isBlank()) return
        viewModelScope.launch {
            adding.value = true; error.value = null
            try {
                val id = repo.addPlaylist(url)
                scheduler.syncNow(id)               // start downloading right away
            } catch (e: Exception) {
                error.value = e.message ?: "Could not read that playlist"
            } finally { adding.value = false }
        }
    }
    fun remove(id: String, deleteFiles: Boolean) { viewModelScope.launch { repo.removePlaylist(id, deleteFiles) } }
    fun syncNow(restoreDeleted: Boolean = false) = scheduler.syncNow(null, restoreDeleted)
    fun clearError() { error.value = null }
}

@HiltViewModel
class PlaylistViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val trackDao: TrackDao,
    playlistDao: PlaylistDao,
    private val player: PlayerConnection,
    private val scheduler: SyncScheduler,
    private val repo: SyncRepository,
    deletedDao: DeletedTrackDao,
    jobDao: DownloadJobDao
) : ViewModel() {
    private val playlistId: String = checkNotNull(savedState["id"])
    /** trackId -> why the last download attempt failed / was "unavailable". */
    val errors = jobDao.observeAll()
        .map { jobs -> jobs.asReversed().filter { it.playlistId == playlistId && it.state == JobState.FAILED && it.error != null }.associate { it.trackId to it.error!! } }
        .state(viewModelScope, emptyMap())
    val deletedCount = deletedDao.observeCountOf(playlistId).state(viewModelScope, 0)
    val playlist = playlistDao.observeAll().map { l -> l.firstOrNull { it.id == playlistId } }.state(viewModelScope, null)
    val tracks = trackDao.observeByPlaylist(playlistId).state(viewModelScope, emptyList())
    val playingId = player.state.map { it.mediaId }.state(viewModelScope, null)

    private fun playable(): List<PlayableItem> = tracks.value.mapNotNull { it.toPlayableOrNull() }

    fun play(t: TrackEntity) = player.playAll(playable(), t.id, false)
    fun playAll(shuffle: Boolean) = player.playAll(playable(), null, shuffle)
    fun playNextAll() = player.playNext(playable())
    fun addAllToQueue() = player.addToQueue(playable())
    fun syncNow(restoreDeleted: Boolean = false) = scheduler.syncNow(playlistId, restoreDeleted)
    fun retry(t: TrackEntity) {
        viewModelScope.launch {
            trackDao.setStatus(t.id, playlistId, DownloadStatus.PENDING)
            scheduler.syncNow(playlistId)
        }
    }
    /** Removes the file and entry for good. Automatic syncs never bring it back; a manual sync only if you choose. */
    fun delete(t: TrackEntity) { viewModelScope.launch { repo.deleteTracks(playlistId, listOf(t)) } }

    /** Removes every song YouTube says is unavailable (deleted/private/blocked), and keeps them removed. */
    fun removeUnavailable() {
        viewModelScope.launch {
            repo.deleteTracks(playlistId, tracks.value.filter { it.status == DownloadStatus.UNAVAILABLE })
        }
    }
}

@HiltViewModel
class DownloadsViewModel @Inject constructor(
    private val trackDao: TrackDao,
    jobDao: DownloadJobDao,
    repo: SyncRepository,
    private val scheduler: SyncScheduler,
    deletedDao: DeletedTrackDao
) : ViewModel() {
    val deletedCount = deletedDao.observeCount().state(viewModelScope, 0)
    val progress: StateFlow<SyncProgress?> = repo.progress
    /** trackId -> latest error text, so you can see WHY something failed. */
    val errors = jobDao.observeAll()
        .map { jobs -> jobs.asReversed().filter { it.state == JobState.FAILED && it.error != null }.associate { it.trackId to it.error!! } }
        .state(viewModelScope, emptyMap())
    val queue = trackDao.observeAll()
        .map { l -> l.filter { it.status == DownloadStatus.PENDING || it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.FAILED } }
        .state(viewModelScope, emptyList())
    fun syncNow(restoreDeleted: Boolean = false) = scheduler.syncNow(null, restoreDeleted)
    fun cancel() = scheduler.cancelSync()
    fun retryFailed() { viewModelScope.launch { trackDao.resetFailed(); scheduler.syncNow() } }
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val ctx: android.content.Context,
    private val settingsRepo: SettingsRepository,
    private val engine: YtDlpEngine,
    private val trackDao: TrackDao,
    private val jobDao: DownloadJobDao,
    private val repo: SyncRepository
) : ViewModel() {
    val settings: StateFlow<AppSettings> = settingsRepo.flow
    val version = MutableStateFlow("…")
    val updating = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)
    val storageBytes = MutableStateFlow(0L)
    val cookiesImportedAt: StateFlow<Long?> = engine.cookiesImportedAt

    fun importCookies(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val text = try {
                ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            } catch (e: Exception) { null }
            message.value = if (text == null) "Could not read that file."
            else engine.importCookies(text)
                ?: "Cookies imported. Press Sync now: songs that said unavailable / sign in will be tried again."
        }
    }
    fun removeCookies() { engine.removeCookies(); message.value = "Cookies removed." }

    init {
        viewModelScope.launch {
            engine.ensureInit()
            version.value = withContext(Dispatchers.IO) { engine.version() }
            refreshStorage()
        }
    }

    fun update(block: (AppSettings) -> AppSettings) = settingsRepo.update(block)

    fun updateYtDlp() {
        viewModelScope.launch {
            updating.value = true
            message.value = engine.updateYtDlp()
            version.value = withContext(Dispatchers.IO) { engine.version() }
            updating.value = false
        }
    }

    fun refreshStorage() {
        viewModelScope.launch(Dispatchers.IO) {
            storageBytes.value = engine.outputDir(QualityPreset.AUDIO_M4A).listFiles()?.sumOf { it.length() } ?: 0L
        }
    }

    /** Deletes half-finished downloads and files that no track points to. */
    fun cleanUp() {
        viewModelScope.launch(Dispatchers.IO) {
            if (repo.progress.value != null) { message.value = "A sync is running. Try again when it finishes."; return@launch }
            val keep = trackDao.getAll().mapNotNull { it.localUri?.let { u -> Uri.parse(u).path } }.toSet()
            var freed = 0L
            engine.outputDir(QualityPreset.AUDIO_M4A).listFiles()?.forEach { f ->
                if (f.absolutePath !in keep) { freed += f.length(); f.delete() }
            }
            jobDao.clearFinished()
            message.value = "Freed %.1f MB".format(freed / 1_048_576.0)
            refreshStorage()
        }
    }
}
