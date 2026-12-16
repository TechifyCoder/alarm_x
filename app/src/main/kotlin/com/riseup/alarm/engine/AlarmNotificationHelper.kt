package com.riseup.alarm.engine

import android.Manifest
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

const val ALARM_CHANNEL_ID = "alarm_ringing"
const val ERROR_NOTIFICATION_DENIED = "E_NOTIFICATION_DENIED"
private const val NOTIF_LOG_TAG = "AlarmNotify"
private const val ALARM_NOTIFICATION_ID = 1001

object AlarmNotificationHelper {
    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            ALARM_CHANNEL_ID,
            context.getString(R.string.notification_channel_alarm_ringing),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
    }

    fun showTemporaryAlarmNotification(context: Context, alarmId: Long) {
        ensureChannel(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                AppLog.log("E", NOTIF_LOG_TAG, ERROR_NOTIFICATION_DENIED)
                return
            }
        }

        val contentIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingContent = PendingIntent.getActivity(
            context,
            alarmId.toInt(),
            contentIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val notification = NotificationCompat.Builder(context, ALARM_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm_notification)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(R.string.notification_alarm_text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(pendingContent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(ALARM_NOTIFICATION_ID, notification)
        }.onFailure {
            AppLog.log("E", NOTIF_LOG_TAG, ERROR_NOTIFICATION_DENIED)
        }
    }
}
