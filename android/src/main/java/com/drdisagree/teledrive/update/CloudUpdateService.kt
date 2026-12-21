package com.drdisagree.teledrive.update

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
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.core.common.AppNotifications
import com.drdisagree.teledrive.core.common.NotificationDestinations
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.presentation.MainActivity
import com.drdisagree.teledrive.presentation.platform.CloudAppUpdateUiState
import com.drdisagree.teledrive.presentation.platform.CloudUpdatePhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Keeps in-app APK downloads alive when the user leaves the app (Android 15+ background network freeze)
 * and posts progress + Ready-to-install notifications.
 */
class CloudUpdateService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null
    private var notifications: NotificationManager? = null
    private var isForeground = false
    private var lastNotifyMs = 0L

    override fun onCreate() {
        super.onCreate()
        notifications = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager
        notifications?.let { createChannel(it) }
        val updater = CloudAppUpdater.get(this)
        observerJob = scope.launch {
            updater.state.collectLatest { s ->
                if (s.phase != CloudUpdatePhase.DOWNLOADING) {
                    stopForegroundAndSelf()
                    return@collectLatest
                }
                val now = SystemClock.elapsedRealtime()
                if (isForeground && now - lastNotifyMs >= 900L) {
                    lastNotifyMs = now
                    notifications?.notify(PROGRESS_NOTIFICATION_ID, buildProgressNotification(s))
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val updater = CloudAppUpdater.get(this)
        promoteForeground(buildProgressNotification(updater.state.value))
        if (intent?.action == ACTION_CANCEL) {
            updater.cancelDownload()
            stopForegroundAndSelf()
            return START_NOT_STICKY
        }
        if (updater.state.value.phase != CloudUpdatePhase.DOWNLOADING) {
            stopForegroundAndSelf()
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        SafeLog.w(TAG, "Update download service timed out")
        stopForegroundAndSelf()
    }

    override fun onDestroy() {
        observerJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun promoteForeground(notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(PROGRESS_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(PROGRESS_NOTIFICATION_ID, notification)
            }
            isForeground = true
        } catch (t: Throwable) {
            SafeLog.w(TAG, "Foreground start refused: ${t.message}")
        }
    }

    private fun stopForegroundAndSelf() {
        if (isForeground) {
            isForeground = false
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    private fun buildProgressNotification(state: CloudAppUpdateUiState): Notification {
        val version = state.latestTag.orEmpty()
        val total = state.totalBytes
        val bytes = state.downloadedBytes
        val percent = if (total > 0L) ((bytes * 100L) / total).toInt().coerceIn(0, 100) else -1

        val cancelIntent = Intent(this, CloudUpdateService::class.java).setAction(ACTION_CANCEL)
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val cancelPi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(this, 0, cancelIntent, piFlags)
        } else {
            PendingIntent.getService(this, 0, cancelIntent, piFlags)
        }

        val openIntent = Intent(this, MainActivity::class.java).apply {
            action = AppNotifications.ACTION_OPEN_DESTINATION
            putExtra(AppNotifications.EXTRA_DESTINATION, NotificationDestinations.UPDATE)
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val openPi = PendingIntent.getActivity(this, PROGRESS_NOTIFICATION_ID, openIntent, piFlags)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Downloading update")
            .setContentText(if (percent >= 0) "The Cloud $version · $percent%" else "The Cloud $version")
            .setProgress(100, percent.coerceAtLeast(0), percent < 0)
            .setContentIntent(openPi)
            .addAction(0, "Cancel", cancelPi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    companion object {
        private const val TAG = "CloudUpdateService"
        private const val CHANNEL_ID = "thecloud_updates"
        private const val PROGRESS_NOTIFICATION_ID = 0x544301
        private const val READY_NOTIFICATION_ID = 0x544302
        private const val ACTION_CANCEL = "com.thecloud.update.CANCEL"

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, CloudUpdateService::class.java))
            }
        }

        fun postReady(context: Context, versionTag: String) {
            val nm = context.getSystemService(NOTIFICATION_SERVICE) as? NotificationManager ?: return
            createChannel(nm)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                action = AppNotifications.ACTION_OPEN_DESTINATION
                putExtra(AppNotifications.EXTRA_DESTINATION, NotificationDestinations.UPDATE)
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val tap = PendingIntent.getActivity(
                context,
                READY_NOTIFICATION_ID,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            nm.notify(
                READY_NOTIFICATION_ID,
                NotificationCompat.Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle("Update ready to install")
                    .setContentText("The Cloud $versionTag — tap to install")
                    .setContentIntent(tap)
                    .setAutoCancel(true)
                    .setOnlyAlertOnce(true)
                    .build()
            )
        }

        fun clearReady(context: Context) {
            val nm = context.getSystemService(NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.cancel(READY_NOTIFICATION_ID)
        }

        private fun createChannel(nm: NotificationManager) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "App updates",
                        NotificationManager.IMPORTANCE_LOW
                    )
                )
            }
        }
    }
}
