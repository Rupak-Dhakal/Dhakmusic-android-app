package com.offlinetunes.sync

import android.content.Context
import androidx.work.*
import com.offlinetunes.data.AppSettings
import com.offlinetunes.data.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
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
    }

    /** Re-applies the schedule at startup and every time a sync-related setting changes. */
    fun observeSettings(scope: CoroutineScope) {
        scope.launch {
            settings.flow.distinctUntilChanged().collect { schedulePeriodic(it) }
        }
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

    /** "Sync Now" button. Pass a playlistId to sync just one playlist. Ignores the Wi-Fi-only rule on purpose. */
    fun syncNow(playlistId: String? = null) {
        val req = OneTimeWorkRequestBuilder<PlaylistSyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .apply {
                if (playlistId != null) setInputData(workDataOf(PlaylistSyncWorker.KEY_PLAYLIST to playlistId))
            }
            .build()
        wm.enqueueUniqueWork(NOW, ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    fun cancelSync() {
        wm.cancelUniqueWork(NOW)
        wm.cancelUniqueWork(PERIODIC)
        schedulePeriodic()   // cancel the running job, keep the schedule
    }
}
