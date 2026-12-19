package com.offlinetunes.data

import android.net.Uri
import com.offlinetunes.data.db.*
import com.offlinetunes.data.ytdlp.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

enum class SyncOutcome { DONE, RETRY }

data class SyncProgress(
    val playlist: String, val trackTitle: String,
    val trackPercent: Int, val done: Int, val total: Int
)

@Singleton
class SyncRepository @Inject constructor(
    private val engine: YtDlpEngine,
    private val playlistDao: PlaylistDao,
    private val trackDao: TrackDao,
    private val jobDao: DownloadJobDao,
    private val settings: SettingsRepository
) {
    private val _progress = MutableStateFlow<SyncProgress?>(null)
    val progress: StateFlow<SyncProgress?> = _progress.asStateFlow()
    fun clearProgress() { _progress.value = null }

    /** Paste-a-URL flow. Throws EngineException if the URL can't be read. */
    suspend fun addPlaylist(url: String): String {
        val remote = engine.fetchPlaylist(url.trim())
        playlistDao.upsert(PlaylistEntity(remote.id, url.trim(), remote.title, remote.thumbnail, remote.items.size))
        applyDiff(remote)
        return remote.id
    }

    suspend fun removePlaylist(id: String, deleteFiles: Boolean) {
        val old = trackDao.getByPlaylist(id)
        trackDao.deleteByPlaylist(id)
        playlistDao.delete(id)
        if (deleteFiles) old.forEach { t ->
            // keep the file if the same video is still in another playlist
            if (trackDao.getById(t.id) == null) t.localUri?.let { engine.deleteFile(it) }
        }
    }

    suspend fun syncAll(): SyncOutcome {
        jobDao.clearFinished()
        for (p in playlistDao.getAll()) {
            if (syncPlaylist(p) == SyncOutcome.RETRY) return SyncOutcome.RETRY  // stop hammering on rate limit / no network
        }
        return SyncOutcome.DONE
    }

    suspend fun syncPlaylistById(id: String): SyncOutcome =
        playlistDao.get(id)?.let { syncPlaylist(it) } ?: SyncOutcome.DONE

    private suspend fun syncPlaylist(p: PlaylistEntity): SyncOutcome {
        try {
            val remote = engine.fetchPlaylist(p.url)
            applyDiff(remote)
            playlistDao.upsert(
                p.copy(title = remote.title, thumbnailUrl = remote.thumbnail ?: p.thumbnailUrl, trackCount = remote.items.size)
            )
        } catch (e: EngineException) {
            if (e.kind == Kind.NETWORK || e.kind == Kind.RATE_LIMIT) return SyncOutcome.RETRY
            // Playlist itself private/deleted/odd: keep what we have, still download pending items.
        }
        val outcome = downloadPending(p)
        if (outcome == SyncOutcome.DONE) {
            playlistDao.get(p.id)?.let { playlistDao.upsert(it.copy(lastSyncedAt = System.currentTimeMillis())) }
        }
        return outcome
    }

    /** new -> PENDING, already have -> untouched, removed -> dropped (but downloaded files are kept). */
    private suspend fun applyDiff(remote: RemotePlaylist) {
        val pid = remote.id
        val local = trackDao.getByPlaylist(pid).associateBy { it.id }
        val remoteIds = remote.items.map { it.id }.toSet()

        val upserts = remote.items.mapIndexed { idx, r ->
            val old = local[r.id]
            if (old == null) {
                TrackEntity(
                    id = r.id, playlistId = pid, title = r.title, uploader = r.uploader,
                    durationMs = r.durationMs, thumbnailUrl = r.thumbnail, position = idx,
                    status = if (r.available) DownloadStatus.PENDING else DownloadStatus.UNAVAILABLE
                )
            } else {
                val fileOk = old.status != DownloadStatus.DOWNLOADED ||
                    old.localUri?.let { Uri.parse(it).path?.let(::File)?.exists() } == true
                val status = when {
                    old.status == DownloadStatus.DOWNLOADED && fileOk -> DownloadStatus.DOWNLOADED
                    !r.available -> DownloadStatus.UNAVAILABLE
                    old.status == DownloadStatus.DOWNLOADED -> DownloadStatus.PENDING   // file went missing
                    old.status == DownloadStatus.UNAVAILABLE -> DownloadStatus.PENDING  // came back
                    old.status == DownloadStatus.DOWNLOADING -> DownloadStatus.PENDING  // stale after crash
                    else -> old.status
                }
                old.copy(
                    position = idx,
                    title = if (r.available) r.title else old.title,
                    status = status,
                    localUri = if (status == DownloadStatus.DOWNLOADED) old.localUri else null
                )
            }
        }
        trackDao.upsertAll(upserts)

        val gone = local.values.filter { it.id !in remoteIds && it.status != DownloadStatus.DOWNLOADED }.map { it.id }
        if (gone.isNotEmpty()) trackDao.deleteByIds(pid, gone)
    }

    private suspend fun downloadPending(p: PlaylistEntity): SyncOutcome {
        val quality = settings.flow.value.quality
        val todo = trackDao.getByPlaylist(p.id)
            .filter { it.status in setOf(DownloadStatus.PENDING, DownloadStatus.FAILED, DownloadStatus.DOWNLOADING) }
            .sortedBy { it.position }
        var done = 0

        for (t in todo) {
            currentCoroutineContext().ensureActive()
            trackDao.setStatus(t.id, p.id, DownloadStatus.DOWNLOADING)
            val jobId = jobDao.insert(DownloadJobEntity(trackId = t.id, playlistId = p.id, state = JobState.RUNNING))
            _progress.value = SyncProgress(p.title, t.title, 0, done, todo.size)

            try {
                val res = engine.download(t.id, quality) { pct ->
                    _progress.value = SyncProgress(p.title, t.title, pct, done, todo.size)
                }
                when (res) {
                    is DownloadResult.Success -> {
                        trackDao.setStatus(t.id, p.id, DownloadStatus.DOWNLOADED, Uri.fromFile(res.file).toString())
                        finishJob(jobId, t.id, p.id, JobState.DONE, 100, null)
                    }
                    is DownloadResult.Unavailable -> {
                        trackDao.setStatus(t.id, p.id, DownloadStatus.UNAVAILABLE)
                        finishJob(jobId, t.id, p.id, JobState.FAILED, 0, res.message)
                    }
                    is DownloadResult.Failed -> {
                        trackDao.setStatus(t.id, p.id, DownloadStatus.FAILED)
                        finishJob(jobId, t.id, p.id, JobState.FAILED, 0, res.message)
                    }
                    is DownloadResult.Retry -> {
                        trackDao.setStatus(t.id, p.id, DownloadStatus.PENDING)
                        finishJob(jobId, t.id, p.id, JobState.FAILED, 0, res.message)
                        return SyncOutcome.RETRY    // WorkManager backs off exponentially, then resumes
                    }
                }
            } catch (e: CancellationException) {
                withContext(NonCancellable) {
                    trackDao.setStatus(t.id, p.id, DownloadStatus.PENDING)
                    finishJob(jobId, t.id, p.id, JobState.CANCELLED, 0, null)
                }
                throw e
            }
            done++
            delay(1500)   // be polite to avoid rate limits
        }
        return SyncOutcome.DONE
    }

    private suspend fun finishJob(id: Long, trackId: String, playlistId: String, state: JobState, progress: Int, error: String?) {
        jobDao.update(DownloadJobEntity(id, trackId, playlistId, state, progress, error))
    }
}
