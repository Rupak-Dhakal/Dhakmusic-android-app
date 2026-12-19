package com.offlinetunes

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.offlinetunes.data.ytdlp.YtDlpEngine
import com.offlinetunes.sync.SyncScheduler
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class OfflineTunesApp : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var engine: YtDlpEngine
    @Inject lateinit var scheduler: SyncScheduler

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        // yt-dlp + FFmpeg extract their binaries on first run, so do it off the main thread.
        appScope.launch { engine.ensureInit() }
        // (Re)schedules the periodic sync now and whenever settings change.
        scheduler.observeSettings(appScope)
    }
}
