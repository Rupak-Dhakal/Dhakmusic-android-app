package com.offlinetunes.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import java.util.UUID

object SyncNotifications {
    private const val CHANNEL = "sync"
    /** Media3's player notification uses id 1001; sharing it made the two notifications overwrite each other. */
    private const val ID = 7421

    fun build(ctx: Context, workId: UUID, text: String, percent: Int, indeterminate: Boolean): ForegroundInfo {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Playlist sync", NotificationManager.IMPORTANCE_LOW))
        val cancel = WorkManager.getInstance(ctx).createCancelPendingIntent(workId)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Syncing playlists")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent, indeterminate)
            .addAction(android.R.drawable.ic_delete, "Cancel", cancel)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            ForegroundInfo(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(ID, n)
    }
}
