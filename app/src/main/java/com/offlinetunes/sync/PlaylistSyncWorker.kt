package com.offlinetunes.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.offlinetunes.data.SyncOutcome
import com.offlinetunes.data.SyncRepository
import com.offlinetunes.data.ytdlp.YtDlpEngine
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

@HiltWorker
class PlaylistSyncWorker @AssistedInject constructor(
    @Assisted ctx: Context,
    @Assisted params: WorkerParameters,
    private val repo: SyncRepository,
    private val engine: YtDlpEngine
) : CoroutineWorker(ctx, params) {

    companion object { const val KEY_PLAYLIST = "playlistId" }

    // Used by expedited ("Sync Now") work on Android < 12.
    override suspend fun getForegroundInfo(): ForegroundInfo =
        SyncNotifications.build(applicationContext, id, "Starting…", 0, true)

    override suspend fun doWork(): Result {
        // Can be refused when started from the background on Android 12+; sync still runs.
        runCatching { setForeground(getForegroundInfo()) }

        if (!engine.ensureInit()) return if (runAttemptCount < 3) Result.retry() else Result.failure()

        val only = inputData.getString(KEY_PLAYLIST)
        val outcome = coroutineScope {
            val ui = launch {
                repo.progress.filterNotNull().conflate().collect { p ->
                    val pct = if (p.total > 0) ((p.done * 100 + p.trackPercent) / p.total).coerceIn(0, 100) else 0
                    runCatching {
                        setForeground(
                            SyncNotifications.build(
                                applicationContext, id,
                                "${p.trackTitle} (${p.done + 1}/${p.total})", pct, false
                            )
                        )
                    }
                    delay(1000)
                }
            }
            try {
                if (only != null) repo.syncPlaylistById(only) else repo.syncAll()
            } finally {
                ui.cancel()
            }
        }
        repo.clearProgress()

        return when (outcome) {
            SyncOutcome.DONE -> Result.success()
            // Exponential backoff (set in the scheduler). After 5 tries give up until the next periodic run.
            SyncOutcome.RETRY -> if (runAttemptCount < 5) Result.retry() else Result.success()
        }
    }
}
