package com.riseup.alarm.engine

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.riseup.alarm.MainActivity
import com.riseup.alarm.R
import com.riseup.alarm.diag.AppLog

private const val WAKE_NOTIF_TAG = "WakeCheckNotify"

object WakeUpCheckNotificationHelper {
    fun ensureWakeWaitChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            WAKE_WAIT_CHANNEL_ID,
            context.getString(R.string.notification_channel_wake_wait),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }

    fun ensureWakeCheckChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            WAKE_CHECK_CHANNEL_ID,
            context.getString(R.string.notification_channel_wake_check),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }

    fun showWakeWaitNotification(context: Context, wakeWaitEndsAtMillis: Long) {
        ensureWakeWaitChannel(context)
        if (!hasPostNotificationPermission(context)) {
            AppLog.log("E", WAKE_NOTIF_TAG, ERROR_NOTIFICATION_DENIED)
            return
        }
        val minutes = formatWakeWaitMinutes(wakeWaitEndsAtMillis - System.currentTimeMillis())
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingOpen = PendingIntent.getActivity(
            context,
            WAKE_WAIT_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val turnOffIntent = Intent(context, MainActivity::class.java).apply {
            putExtra(EXTRA_OPEN_TURN_OFF_SHEET, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingTurnOff = PendingIntent.getActivity(
            context,
            WAKE_WAIT_NOTIFICATION_ID + 100,
            turnOffIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, WAKE_WAIT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(R.string.notification_wake_wait_body, minutes))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setSilent(true)
            .setSound(null)
            .setContentIntent(pendingOpen)
            .addAction(
                0,
                context.getString(R.string.wake_wait_turn_off),
                pendingTurnOff,
            )
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(WAKE_WAIT_NOTIFICATION_ID, notification)
        }.onFailure {
            AppLog.log("E", WAKE_NOTIF_TAG, ERROR_NOTIFICATION_DENIED)
        }
    }

    fun cancelWakeWaitNotification(context: Context) {
        NotificationManagerCompat.from(context).cancel(WAKE_WAIT_NOTIFICATION_ID)
    }

    fun showWakeCheckNotification(context: Context) {
        ensureWakeCheckChannel(context)
        if (!hasPostNotificationPermission(context)) {
            AppLog.log("E", WAKE_NOTIF_TAG, ERROR_NOTIFICATION_DENIED)
            return
        }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val canFullScreen = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            manager.canUseFullScreenIntent().also { allowed ->
                if (!allowed) AppLog.log("E", WAKE_NOTIF_TAG, ERROR_FSI_DENIED)
            }
        } else {
            true
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            putExtra(EXTRA_FROM_WAKE_CHECK, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingOpen = PendingIntent.getActivity(
            context,
            WAKE_CHECK_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(context, WAKE_CHECK_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(context.getString(R.string.wake_check_notif_title))
            .setContentText(context.getString(R.string.wake_check_notif_body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setSilent(true)
            .setSound(null)
            .setVibrate(null)
            .setDefaults(0)
            .setContentIntent(pendingOpen)

        if (canFullScreen) {
            builder.setFullScreenIntent(pendingOpen, true)
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(WAKE_CHECK_NOTIFICATION_ID, builder.build())
        }.onFailure {
            AppLog.log("E", WAKE_NOTIF_TAG, ERROR_NOTIFICATION_DENIED)
        }
    }

    fun cancelWakeCheckNotification(context: Context) {
        NotificationManagerCompat.from(context).cancel(WAKE_CHECK_NOTIFICATION_ID)
    }

    private fun hasPostNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }
}
