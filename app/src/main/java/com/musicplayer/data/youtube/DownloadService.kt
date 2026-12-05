package com.musicplayer.data.youtube

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.musicplayer.MainActivity
import com.musicplayer.R
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Foreground service that keeps the app alive while downloads run in the background and
 * shows their progress. It only watches [YouTubeDownloadRepository], which does the work;
 * once nothing is left in the queue it posts a summary ("5 songs downloaded") and stops.
 */
@AndroidEntryPoint
class DownloadService : Service() {

    @Inject lateinit var repository: YouTubeDownloadRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching = false
    private var lastStartId = 0

    /** Downloads seen while this service ran, for "x of y" and the summary. */
    private val seen = mutableSetOf<Long>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        if (intent?.action == ACTION_CANCEL_ALL) {
            repository.cancelAll()
        }
        // Must be called promptly after startForegroundService(), every time.
        startInForeground(progressNotification(repository.downloads.value))
        if (!watching) {
            watching = true
            scope.launch { watch() }
        }
        return START_NOT_STICKY
    }

    private suspend fun watch() {
        repository.downloads.collect { all ->
            val active = all.filter { it.isActive }
            all.filter { it.isActive }.forEach { seen += it.id }
            if (active.isEmpty()) {
                finish(all)
                return@collect
            }
            notificationManager().notify(PROGRESS_ID, progressNotification(all))
            delay(500) // StateFlow keeps only the latest list: at most two updates a second
        }
    }

    private fun finish(all: List<DownloadItem>) {
        val mine = all.filter { it.id in seen }
        val done = mine.count { it.status == DownloadStatus.DONE }
        val failed = mine.count { it.status == DownloadStatus.FAILED }
        if (done + failed > 0) {
            notificationManager().notify(SUMMARY_ID, summaryNotification(done, failed))
        }
        seen.clear()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        // Only if no download was queued (and restarted us) since; otherwise keep watching.
        stopSelfResult(lastStartId)
    }

    // Android 15 caps dataSync services at 6 hours a day; the system then asks us to stop.
    override fun onTimeout(startId: Int, fgsType: Int) {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    // ── Notifications ───────────────────────────────────────────────────────

    private fun startInForeground(notification: Notification) {
        ServiceCompat.startForeground(
            this, PROGRESS_ID, notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
        )
    }

    private fun progressNotification(all: List<DownloadItem>): Notification {
        createChannel()
        val active = all.filter { it.isActive }
        val mine = all.filter { it.id in seen || it.isActive }
        val finished = mine.count { !it.isActive }
        val current = active.lastOrNull { it.status == DownloadStatus.DOWNLOADING }
            ?: active.lastOrNull()
        val progress = current?.progress ?: 0f

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(
                getString(
                    R.string.notification_downloading,
                    (finished + 1).coerceAtMost(mine.size.coerceAtLeast(1)).toString(),
                    mine.size.coerceAtLeast(1).toString(),
                )
            )
            .setContentText(current?.title ?: getString(R.string.status_fetching))
            .setProgress(100, (progress * 100).toInt().coerceIn(0, 100), current == null || progress <= 0f)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openDownloads())
            .addAction(
                0, getString(R.string.cancel_all),
                PendingIntent.getService(
                    this, 1,
                    Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL_ALL),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun summaryNotification(done: Int, failed: Int): Notification {
        createChannel()
        val title = resources.getQuantityString(R.plurals.notification_downloaded, done, done.toString())
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .apply {
                if (failed > 0) {
                    setContentText(resources.getQuantityString(R.plurals.notification_failed, failed, failed.toString()))
                }
            }
            .setAutoCancel(true)
            .setContentIntent(openDownloads())
            .build()
    }

    private fun openDownloads() = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java)
            .setAction(ACTION_OPEN_DOWNLOADS)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun createChannel() {
        notificationManager().createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.notification_channel_downloads), NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun notificationManager() = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    companion object {
        /** Intent action for MainActivity: open the Download tab. */
        const val ACTION_OPEN_DOWNLOADS = "com.musicplayer.OPEN_DOWNLOADS"
        private const val ACTION_CANCEL_ALL = "com.musicplayer.CANCEL_ALL_DOWNLOADS"
        private const val CHANNEL_ID = "downloads"
        private const val PROGRESS_ID = 1001
        private const val SUMMARY_ID = 1002
    }
}
