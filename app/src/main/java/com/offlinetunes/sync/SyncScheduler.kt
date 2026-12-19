package com.offlinetunes.sync

import android.content.Context
import androidx.work.*
import com.offlinetunes.data.AppSettings
import com.offlinetunes.data.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SyncScheduler @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val settings: SettingsRepository
) {
    private val wm get() = WorkManager.getInstance(ctx)

    companion object {
        const val PERIODIC = "periodic_sync"
        const val NOW = "sync_now"
        const val CONT = "sync_continue"
    }

    /** Re-applies the schedule at startup and whenever settings change (StateFlow is already distinct). */
    fun observeSettings(scope: CoroutineScope) {
        scope.launch { settings.flow.collect { schedulePeriodic(it) } }
    }

    fun schedulePeriodic(s: AppSettings = settings.flow.value) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (s.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .setRequiresStorageNotLow(true)
            .setRequiresCharging(s.chargingOnly)
            .build()
        val req = PeriodicWorkRequestBuilder<PlaylistSyncWorker>(s.syncIntervalHours.toLong(), TimeUnit.HOURS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    private fun oneTime(playlistId: String?, restoreDeleted: Boolean = false): OneTimeWorkRequest =
        OneTimeWorkRequestBuilder<PlaylistSyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInputData(
                Data.Builder()
                    .apply { if (playlistId != null) putString(PlaylistSyncWorker.KEY_PLAYLIST, playlistId) }
                    .putBoolean(PlaylistSyncWorker.KEY_RESTORE, restoreDeleted)
                    .build()
            )
            .build()

    /**
     * "Sync Now". REPLACE (not append): if an older run is stuck, it is cancelled (its yt-dlp process
     * is killed) and a fresh one starts, so refreshing always works.
     */
    fun syncNow(playlistId: String? = null, restoreDeleted: Boolean = false) {
        wm.cancelUniqueWork(CONT)
        // A running background (periodic) sync holds the sync lock; stop it so this manual sync starts at once.
        wm.cancelUniqueWork(PERIODIC)
        schedulePeriodic()
        wm.enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, oneTime(playlistId, restoreDeleted))
    }

    /** Used by the worker itself when its time budget runs out: keep going in a new job. */
    fun continueSync() {
        wm.enqueueUniqueWork(CONT, ExistingWorkPolicy.APPEND_OR_REPLACE, oneTime(null))
    }

    fun cancelSync() {
        wm.cancelUniqueWork(NOW)
        wm.cancelUniqueWork(CONT)
        wm.cancelUniqueWork(PERIODIC)
        schedulePeriodic()   // stops a running periodic job but keeps the schedule
    }
}
