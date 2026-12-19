package com.offlinetunes.data

import android.net.Uri
import android.os.SystemClock
import android.util.Log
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** DONE = finished. RETRY = network/rate-limit, try again with backoff. PARTIAL = time budget used up, more to do. */
enum class SyncOutcome { DONE, RETRY, PARTIAL }

data class SyncProgress(
    val playlist: String, val trackTitle: String,
    val trackPercent: Int, val done: Int, val total: Int
)

private const val TAG = "OfflineTunes"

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

    /** Only one sync may run at a time (two yt-dlp runs on the same track corrupt each other). */
    private val syncLock = Mutex()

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
            if (trackDao.getById(t.id) == null) t.localUri?.let { engine.deleteFile(it) }
        }
    }

    /**
     * Syncs everything (or one playlist). Stops after [budgetMs] and reports PARTIAL so the worker can
     * continue in a fresh job (Android kills background jobs after ~10 minutes).
     */
    suspend fun sync(only: String? = null, budgetMs: Long = 8 * 60_000L): SyncOutcome {
        // A cancelled previous run may still be unwinding: wait briefly for the lock instead of giving up.
        withTimeoutOrNull(20_000) { syncLock.lock(); true } ?: return SyncOutcome.DONE
        try {
            val deadline = SystemClock.elapsedRealtime() + budgetMs
            engine.autoUpdateIfStale()
            jobDao.pruneBefore(System.currentTimeMillis() - 7 * 24 * 3600_000L)
            jobDao.clearFinished()

            val list = if (only != null) listOfNotNull(playlistDao.get(only)) else playlistDao.getAll()
            var partial = false
            for (p in list) {
                when (syncPlaylist(p, deadline)) {
                    SyncOutcome.RETRY -> return SyncOutcome.RETRY
                    SyncOutcome.PARTIAL -> { partial = true; break }
                    SyncOutcome.DONE -> {}
                }
            }
            return if (partial) SyncOutcome.PARTIAL else SyncOutcome.DONE
        } finally {
            syncLock.unlock()
        }
    }

    private suspend fun syncPlaylist(p: PlaylistEntity, deadline: Long): SyncOutcome {
        try {
            val remote = engine.fetchPlaylist(p.url)
            applyDiff(remote)
            playlistDao.upsert(
                p.copy(title = remote.title, thumbnailUrl = remote.thumbnail ?: p.thumbnailUrl, trackCount = remote.items.size)
            )
        } catch (e: EngineException) {
            Log.w(TAG, "fetch ${p.url}: ${e.kind} ${e.message}")
            if (e.kind == Kind.NETWORK || e.kind == Kind.RATE_LIMIT) return SyncOutcome.RETRY
            // Odd/private playlist: keep what we have and still download pending items.
        }
        val outcome = downloadPending(p, deadline)
        if (outcome == SyncOutcome.DONE) {
            playlistDao.get(p.id)?.let { playlistDao.upsert(it.copy(lastSyncedAt = System.currentTimeMillis())) }
        }
        return outcome
    }

    /** new -> PENDING, have it -> untouched, removed -> dropped (downloaded files are kept). */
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
                    old.status == DownloadStatus.UNAVAILABLE -> DownloadStatus.PENDING  // playlist says it's there: retry
                    old.status == DownloadStatus.DOWNLOADING -> DownloadStatus.PENDING  // stale after crash/kill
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

    private suspend fun downloadPending(p: PlaylistEntity, deadline: Long): SyncOutcome {
        val quality = settings.flow.value.quality
        val todo = trackDao.getByPlaylist(p.id)
            .filter { it.status == DownloadStatus.PENDING || it.status == DownloadStatus.FAILED || it.status == DownloadStatus.DOWNLOADING }
            .sortedBy { it.position }
        var done = 0
        var consecutiveRetries = 0

        for (t in todo) {
            currentCoroutineContext().ensureActive()
            if (SystemClock.elapsedRealtime() > deadline) return SyncOutcome.PARTIAL

            trackDao.setStatus(t.id, p.id, DownloadStatus.DOWNLOADING)
            val jobId = jobDao.insert(DownloadJobEntity(trackId = t.id, playlistId = p.id, state = JobState.RUNNING))
            _progress.value = SyncProgress(p.title, t.title, 0, done, todo.size)

            try {
                val res = engine.download(t.id, quality) { pct ->
                    _progress.value = SyncProgress(p.title, t.title, pct, done, todo.size)
                }
                when (res) {
                    is DownloadResult.Success -> {
                        consecutiveRetries = 0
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
                        // Leave it queued. One bad track/blip must not stop the whole queue.
                        trackDao.setStatus(t.id, p.id, DownloadStatus.PENDING)
                        finishJob(jobId, t.id, p.id, JobState.FAILED, 0, res.message)
                        if (res.kind == Kind.RATE_LIMIT) return SyncOutcome.RETRY
                        consecutiveRetries++
                        if (consecutiveRetries >= 3) return SyncOutcome.RETRY
                        delay(4000)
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
            delay(1500)
        }
        return SyncOutcome.DONE
    }

    private suspend fun finishJob(id: Long, trackId: String, playlistId: String, state: JobState, progress: Int, error: String?) {
        jobDao.update(DownloadJobEntity(id, trackId, playlistId, state, progress, error))
    }
}
