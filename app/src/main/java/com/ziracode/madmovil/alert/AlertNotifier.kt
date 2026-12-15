package com.ziracode.madmovil.alert

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.TaskStackBuilder
import com.ziracode.madmovil.R
import com.ziracode.madmovil.domain.AlertStep
import com.ziracode.madmovil.domain.ArrivalAlert
import com.ziracode.madmovil.ui.common.Display
import com.ziracode.madmovil.ui.stop.StopActivity
import java.time.Duration
import java.time.Instant

/**
 * Notifications of the arrival alert. Two channels: a silent one for the
 * ongoing countdown (the system chronometer moves it without the network)
 * and a loud one for the moment that matters, which follows the phone's
 * sound, vibration and Do Not Disturb settings.
 */
class AlertNotifier(private val context: Context) {

    private val manager = NotificationManagerCompat.from(context)

    init {
        createChannels()
    }

    /** Whether the user will see anything at all. */
    fun canNotify(): Boolean = manager.areNotificationsEnabled()

    fun ongoing(alert: ArrivalAlert): Notification {
        val builder = NotificationCompat.Builder(context, CHANNEL_TRACKING)
            .setSmallIcon(R.drawable.ic_notifications)
            .setContentTitle(title(alert))
            .setContentText(trackingText(alert))
            .setSubText(alert.stopName)
            // Counts down to the arrival by itself, also offline.
            .setWhen(alert.estimatedAt.toEpochMilli())
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            // Android 16: a Live Update (status bar chip with the countdown, top of the lock screen).
            // Elsewhere the extra is ignored. Needs: ongoing, a title, no custom views, not colorized.
            .setRequestPromotedOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openStop(alert))
            .addAction(0, context.getString(R.string.alert_cancel), cancelIntent(alert))
        return builder.build()
    }

    fun update(alert: ArrivalAlert) = post(alert.id, ongoing(alert))

    /** The alert ended: ring (due, lost, cancelled trip) or just say so (expired). */
    fun finished(step: AlertStep, now: Instant) {
        val alert = step.alert
        val loud = step !is AlertStep.Expired
        val (title, text) = when (step) {
            is AlertStep.Due -> dueTitle(alert, now) to dueText(alert)
            is AlertStep.Lost -> context.getString(R.string.alert_ended_title, alert.line) to
                context.getString(R.string.alert_lost_text)
            is AlertStep.Canceled -> context.getString(R.string.alert_ended_title, alert.line) to
                context.getString(R.string.alert_canceled_text, Display.clock(alert.estimatedAt))
            is AlertStep.Expired -> context.getString(R.string.alert_ended_title, alert.line) to
                context.getString(R.string.alert_expired_text, alert.thresholdMin)
            is AlertStep.Track -> return
        }
        val notification = NotificationCompat.Builder(context, if (loud) CHANNEL_DUE else CHANNEL_TRACKING)
            .setSmallIcon(R.drawable.ic_notifications)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSubText(alert.stopName)
            .setPriority(if (loud) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setDefaults(if (loud) NotificationCompat.DEFAULT_ALL else 0)
            .setAutoCancel(true)
            .setContentIntent(openStop(alert))
            .build()
        post(finalId(alert.id), notification)
    }

    /** The service could not come back after the system stopped it. */
    fun restartFailed(alert: ArrivalAlert) {
        val text = context.getString(R.string.alert_restart_failed)
        post(
            finalId(alert.id),
            NotificationCompat.Builder(context, CHANNEL_DUE)
                .setSmallIcon(R.drawable.ic_notifications)
                .setContentTitle(context.getString(R.string.alert_ended_title, alert.line))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(openStop(alert))
                .build(),
        )
    }

    fun cancelOngoing(id: Int) = manager.cancel(id)

    private fun post(id: Int, notification: Notification) {
        if (!canNotify()) return
        try {
            manager.notify(id, notification)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS revoked between the check and the call.
        }
    }

    private fun title(alert: ArrivalAlert): String = alert.destination
        ?.let { context.getString(R.string.alert_title, alert.line, it) }
        ?: context.getString(R.string.alert_title_no_destination, alert.line)

    private fun trackingText(alert: ArrivalAlert): String {
        val text = context.resources.getQuantityString(
            R.plurals.alert_tracking_text,
            alert.thresholdMin,
            alert.thresholdMin,
            Display.clock(alert.estimatedAt),
        )
        return if (alert.realtime) text else context.getString(R.string.alert_scheduled, text)
    }

    private fun dueTitle(alert: ArrivalAlert, now: Instant): String {
        // Rounded up: 4 min 59 s left reads "5 min", matching the threshold the user chose.
        val minutes = (Duration.between(now, alert.estimatedAt).seconds + 59) / 60
        return if (minutes <= 0) {
            context.getString(R.string.alert_due_now_title, alert.line)
        } else {
            context.getString(R.string.alert_due_title, alert.line, minutes.toInt())
        }
    }

    private fun dueText(alert: ArrivalAlert): String = alert.destination
        ?.let { context.getString(R.string.alert_due_text, it, Display.clock(alert.estimatedAt)) }
        ?: context.getString(R.string.alert_due_text_no_destination, Display.clock(alert.estimatedAt))

    private fun openStop(alert: ArrivalAlert): PendingIntent? =
        TaskStackBuilder.create(context)
            .addNextIntentWithParentStack(StopActivity.intent(context, alert.stop, alert.stopName))
            .getPendingIntent(alert.id, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun cancelIntent(alert: ArrivalAlert): PendingIntent = PendingIntent.getService(
        context,
        alert.id,
        Intent(context, ArrivalAlertService::class.java)
            .setAction(ArrivalAlertService.ACTION_CANCEL)
            .putExtra(ArrivalAlertService.EXTRA_ID, alert.id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun createChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val system = context.getSystemService(NotificationManager::class.java) ?: return
        system.createNotificationChannel(
            NotificationChannel(
                CHANNEL_TRACKING,
                context.getString(R.string.alert_channel_tracking),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.alert_channel_tracking_desc)
                setShowBadge(false)
            },
        )
        system.createNotificationChannel(
            NotificationChannel(
                CHANNEL_DUE,
                context.getString(R.string.alert_channel_due),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.alert_channel_due_desc)
                enableVibration(true)
            },
        )
    }

    companion object {
        const val CHANNEL_TRACKING = "alert_tracking"
        const val CHANNEL_DUE = "alert_due"

        /** The final notification never replaces the ongoing one of the same alert. */
        fun finalId(id: Int) = FINAL_OFFSET + id

        private const val FINAL_OFFSET = 1_000_000
    }
}
