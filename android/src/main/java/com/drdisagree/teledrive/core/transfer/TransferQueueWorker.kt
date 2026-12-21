package com.drdisagree.teledrive.core.transfer

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.core.common.AppNotifications
import com.drdisagree.teledrive.core.telegram.TelegramSession
import com.drdisagree.teledrive.data.local.dao.TransferDao
import com.drdisagree.teledrive.data.local.entity.TransferEntity
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferType
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.MainActivity
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Expedited with a dataSync foreground service, so long transfers survive app death and support Live Alerts. */
class TransferQueueWorker(
    appContext: Context,
    params: WorkerParameters,
    private val drainer: TransferQueueDrainer,
    private val settingsRepository: SettingsRepository,
    private val appNotifications: AppNotifications,
    private val transferDao: TransferDao,
    private val telegramSession: TelegramSession
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!drainer.hasRunnableWork()) return Result.success()
        if (!telegramSession.ensureReady()) return Result.retry()
        appNotifications.createChannels()
        runCatching { setForeground(getForegroundInfo()) }

        val result = coroutineScope {
            val progress = launch { showProgress() }
            drainer.drain(
                isStopped = { isStopped },
                onTerminalFailure = { transfer ->
                    if (settingsRepository.preferences.first().failureNotifications) {
                        appNotifications.notifyFailure(
                            title = applicationContext.getString(
                                when (transfer.type) {
                                    TransferType.UPLOAD,
                                    TransferType.BACKUP -> R.string.notification_upload_failed

                                    TransferType.DOWNLOAD,
                                    TransferType.RESTORE -> R.string.notification_download_failed
                                }
                            ),
                            message = transfer.displayName
                        )
                    }
                }
            ).also { progress.cancel() }
        }
        return when (result) {
            TransferDrainResult.COMPLETED ->
                // A transfer queued while the drain was finishing would otherwise sit
                // QUEUED until the next kick, which may never come (the unique-work chain
                // can be cancelled as a whole when the system stops this worker).
                if (drainer.hasRunnableWork()) Result.retry() else Result.success()

            TransferDrainResult.INTERRUPTED -> Result.retry()
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notif = if (Build.VERSION.SDK_INT >= 36) {
            buildApi36Notification(
                title = applicationContext.getString(R.string.notification_transfers_active),
                text = applicationContext.getString(R.string.notification_transfers_active),
                chipText = "···",
                percent = 0,
                indeterminate = true,
                pauseIntent = actionIntent(TransferActionReceiver.ACTION_PAUSE_TRANSFERS, REQ_PAUSE),
                cancelIntent = confirmCancelIntent(REQ_CANCEL)
            )
        } else {
            baseNotification()
                .setContentTitle(applicationContext.getString(R.string.notification_transfers_active))
                .setProgress(0, 0, true)
                .addAction(
                    android.R.drawable.ic_media_pause,
                    applicationContext.getString(R.string.notification_action_pause),
                    actionIntent(TransferActionReceiver.ACTION_PAUSE_TRANSFERS, REQ_PAUSE)
                )
                .addAction(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    applicationContext.getString(R.string.notification_action_cancel),
                    confirmCancelIntent(REQ_CANCEL)
                )
                .build()
        }
        return foregroundInfo(notif)
    }

    private suspend fun showProgress() {
        val seen = mutableMapOf<String, TransferEntity>()
        transferDao.observeActive(PROGRESS_ROW_LIMIT).conflate().collect { active ->
            active.forEach { seen[it.id] = it }
            progressNotification(active, seen.values)?.let { notification ->
                runCatching { setForeground(foregroundInfo(notification)) }
            }
            delay(PROGRESS_INTERVAL_MS.milliseconds)
        }
    }

    private fun progressNotification(
        active: List<TransferEntity>,
        seen: Collection<TransferEntity>
    ): Notification? {
        val running = active.filter { it.state == TransferState.RUNNING }
        if (running.isEmpty()) return null
        val activeIds = active.mapTo(HashSet()) { it.id }
        val finished = seen.filter { it.id !in activeIds }
        val total = seen.size
        val position = (finished.size + 1).coerceAtMost(total)
        // Only what is actually running decides the wording; a queued upload must not make a
        // running download look like an upload.
        val uploading = running.any { it.type.isUpload }
        val downloading = running.any { !it.type.isUpload }

        val title = com.reiux.lumen.util.TransferLabel.active ?: when {
            uploading && downloading -> applicationContext.getString(
                R.string.notification_transferring_many, position, total
            )

            total == 1 && uploading ->
                applicationContext.getString(R.string.notification_uploading_one)

            total == 1 -> applicationContext.getString(R.string.notification_downloading_one)
            uploading -> applicationContext.getString(
                R.string.notification_uploading_many, position, total
            )

            else -> applicationContext.getString(
                R.string.notification_downloading_many, position, total
            )
        }
        val current = running.first().displayName
        val text = if (running.size > 1) {
            applicationContext.getString(
                R.string.notification_transfer_and_more, current, running.size - 1
            )
        } else {
            current
        }

        val totalBytes = seen.sumOf { it.sizeBytes }
        val doneBytes = finished.sumOf { it.sizeBytes } +
                running.sumOf { it.transferredBytes.coerceAtMost(it.sizeBytes) }
        val percent = if (totalBytes > 0) (doneBytes * 100 / totalBytes).toInt().coerceIn(0, 100) else 0
        val speed = running.sumOf { it.speedBytesPerSecond }
        val subText = if (speed > 0) "$percent% · ${Formatters.speed(speed)}" else "$percent%"

        val pauseIntent = actionIntent(TransferActionReceiver.ACTION_PAUSE_TRANSFERS, REQ_PAUSE)
        val cancelIntent = confirmCancelIntent(REQ_CANCEL)

        if (Build.VERSION.SDK_INT >= 36) {
            return buildApi36Notification(
                title = title,
                text = text,
                chipText = "$percent%",
                percent = percent,
                indeterminate = false,
                pauseIntent = pauseIntent,
                cancelIntent = cancelIntent,
                subText = subText
            )
        }

        return baseNotification()
            .setContentTitle(title)
            .setContentText(text)
            .setSubText(subText)
            .setProgress(100, percent, false)
            .addAction(
                android.R.drawable.ic_media_pause,
                applicationContext.getString(R.string.notification_action_pause),
                pauseIntent
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                applicationContext.getString(R.string.notification_action_cancel),
                cancelIntent
            )
            .build()
    }

    @RequiresApi(36)
    private fun buildApi36Notification(
        title: String,
        text: String,
        chipText: String,
        percent: Int,
        indeterminate: Boolean,
        pauseIntent: PendingIntent,
        cancelIntent: PendingIntent,
        subText: String? = null
    ): Notification {
        val builder = Notification.Builder(applicationContext, AppNotifications.CHANNEL_TRANSFERS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setProgress(100, percent, indeterminate)
            .setContentIntent(
                appNotifications.screenIntent(
                    AppNotifications.DESTINATION_TRANSFERS,
                    QUEUE_REQUEST_CODE
                )
            )
            .setShortCriticalText(chipText)
            .addExtras(Bundle().apply {
                putBoolean("android.requestPromotedOngoing", true)
            })
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(applicationContext, android.R.drawable.ic_media_pause),
                    applicationContext.getString(R.string.notification_action_pause),
                    pauseIntent
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(applicationContext, android.R.drawable.ic_menu_close_clear_cancel),
                    applicationContext.getString(R.string.notification_action_cancel),
                    cancelIntent
                ).build()
            )

        if (!indeterminate) {
            builder.setSubText(subText ?: "$percent%")
        }

        if (Build.VERSION.SDK_INT >= 37) {
            builder.setRequestPromotedOngoing(true)
        } else {
            try {
                builder.javaClass
                    .getMethod("setRequestPromotedOngoing", Boolean::class.javaPrimitiveType)
                    .invoke(builder, true)
            } catch (_: Exception) {}
        }

        return builder.build()
    }

    private fun actionIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(applicationContext, TransferActionReceiver::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            applicationContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** Cancel opens the app so the existing confirmation dialog decides, instead of acting at once. */
    private fun confirmCancelIntent(requestCode: Int): PendingIntent {
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            action = AppNotifications.ACTION_CONFIRM_CANCEL
            putExtra(
                AppNotifications.EXTRA_CANCEL_TARGET,
                AppNotifications.CANCEL_TARGET_TRANSFERS
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        return PendingIntent.getActivity(
            applicationContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun baseNotification(): NotificationCompat.Builder =
        NotificationCompat.Builder(applicationContext, AppNotifications.CHANNEL_TRANSFERS)
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(
                appNotifications.screenIntent(
                    AppNotifications.DESTINATION_TRANSFERS,
                    QUEUE_REQUEST_CODE
                )
            )
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

    private fun foregroundInfo(notification: Notification): ForegroundInfo {
        val id = AppNotifications.NOTIFICATION_ID_TRANSFER_QUEUE
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(id, notification)
        }
    }

    private val TransferType.isUpload: Boolean
        get() = this == TransferType.UPLOAD || this == TransferType.BACKUP

    companion object {
        const val UNIQUE_NAME = "transfer_queue"
        private const val QUEUE_REQUEST_CODE = 3
        private const val REQ_PAUSE = 301
        private const val REQ_CANCEL = 302
        private const val PROGRESS_ROW_LIMIT = 1000
        private const val PROGRESS_INTERVAL_MS = 900L
    }
}

