// ExoDownloadService.kt

package com.mochyy.mochymusic.playback

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.media3.common.util.NotificationUtil
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.PlatformScheduler
import androidx.media3.exoplayer.scheduler.Scheduler
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.guardian.GuardianGate
import com.mochyy.mochymusic.guardian.ProtectedDownloadCommand
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class ExoDownloadService : DownloadService(
    NOTIFICATION_ID,
    1000L,
    CHANNEL_ID,
    R.string.downloading,
    0
) {
    @Inject
    lateinit var downloadUtil: DownloadUtil

    override fun onCreate() {
        super.onCreate()
        if (GuardianGate.v2Enforced && !GuardianGate.isAllowed(this)) {
            downloadUtil.downloadManager.pauseDownloads()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val route = ProtectedDownloadCommand.route(
            GuardianGate.v2Enforced, !GuardianGate.v2Enforced || GuardianGate.isAllowed(this),
            intent?.action, intent?.getBooleanExtra(DownloadService.KEY_FOREGROUND, false) ?: false,
        )
        if (route.pauseOnly) {
            // Let Media3 fulfill its foreground-service lifecycle obligations,
            // but never forward a locked add/resume/remove command or its payload.
            val pause = Intent(this, ExoDownloadService::class.java)
                .setAction(DownloadService.ACTION_PAUSE_DOWNLOADS)
                .putExtra(DownloadService.KEY_FOREGROUND, route.foreground)
            return super.onStartCommand(pause, flags, startId)
        }
        if (intent?.action == REMOVE_ALL_PENDING_DOWNLOADS) {
            downloadManager.currentDownloads.forEach { download ->
                downloadManager.removeDownload(download.request.id)
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    // android 15 gives a download service six hours a day; when that runs out it has to stop at once or android ends the whole app with an error
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    override fun getDownloadManager() = downloadUtil.downloadManager

    override fun getScheduler(): Scheduler = PlatformScheduler(this, JOB_ID)

    override fun getForegroundNotification(
        downloads: MutableList<Download>,
        notMetRequirements: Int
    ): Notification {
        if (GuardianGate.v2Enforced && !GuardianGate.isAllowed(this)) {
            // Do not expose track names or a destructive cancel action on a
            // notification created while the protected library is locked.
            return downloadUtil.downloadNotificationHelper.buildProgressNotification(
                this, R.drawable.download, null, null, mutableListOf(), notMetRequirements,
            )
        }
        return Notification.Builder.recoverBuilder(
            this, downloadUtil.downloadNotificationHelper.buildProgressNotification(
                this,
                R.drawable.download,
                null,
                if (downloads.size == 1) Util.fromUtf8Bytes(downloads[0].request.data)
                else resources.getQuantityString(R.plurals.n_song, downloads.size, downloads.size),
                downloads,
                notMetRequirements
            )
        ).addAction(
            Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.close),
                getString(android.R.string.cancel),
                PendingIntent.getService(
                    this,
                    0,
                    Intent(this, ExoDownloadService::class.java).setAction(
                        REMOVE_ALL_PENDING_DOWNLOADS
                    ),
                    PendingIntent.FLAG_IMMUTABLE
                )
            ).build()
        ).build()
    }

    class TerminalStateNotificationHelper(
        private val context: Context,
        private val notificationHelper: DownloadNotificationHelper,
        private var nextNotificationId: Int,
    ) : DownloadManager.Listener {
        override fun onDownloadChanged(
            downloadManager: DownloadManager,
            download: Download,
            finalException: Exception?,
        ) {
            if (GuardianGate.v2Enforced && !GuardianGate.isAllowed(context)) return
            if (download.state == Download.STATE_FAILED) {
                val notification = notificationHelper.buildDownloadFailedNotification(
                    context,
                    R.drawable.error,
                    null,
                    Util.fromUtf8Bytes(download.request.data)
                )
                NotificationUtil.setNotification(context, nextNotificationId++, notification)
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "download"
        const val NOTIFICATION_ID = 1
        const val JOB_ID = 1
        const val REMOVE_ALL_PENDING_DOWNLOADS = "REMOVE_ALL_PENDING_DOWNLOADS"
    }
}
