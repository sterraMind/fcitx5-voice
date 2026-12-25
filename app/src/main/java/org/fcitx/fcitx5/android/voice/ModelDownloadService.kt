package org.fcitx.fcitx5.android.voice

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

/**
 * Holds the model download while the screen is off or the app is in the background.
 *
 * Android 14+ only allows long transfers from a foreground service of a matching type, so the
 * download runs under the `dataSync` type ([ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC]) and
 * the matching [android.Manifest.permission.FOREGROUND_SERVICE_DATA_SYNC] permission. The
 * notification is informational: tapping it opens the model market where the card shows the
 * current progress.
 */
class ModelDownloadService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty()
        runCatching { startAsForeground(title) }.onFailure {
            // startForeground can fail when the app is no longer allowed to run in the
            // foreground; the download thread keeps running either way, so give up quietly.
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startAsForeground(title: String) {
        ensureChannel()
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(title),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.market_download_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        )
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(title: String): Notification {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            0
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, ModelMarketActivity::class.java),
            flags,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(getString(R.string.market_download_notification_title))
            .setContentText(title)
            .setContentIntent(contentIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val EXTRA_TITLE = "title"
        private const val NOTIFICATION_ID = 0x564F
        private const val CHANNEL_ID = "model_download"

        /** Starts (or reuses) the foreground service; safe to call on the main thread. */
        fun start(context: Context, title: String) {
            val intent = Intent(context, ModelDownloadService::class.java)
                .putExtra(EXTRA_TITLE, title)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ModelDownloadService::class.java))
        }
    }
}