package com.swd.callerid

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

class AppointmentReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return

        val channelId = "swd_appointments"
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                channelId,
                "Xusuusinta Ballamaha",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Ogeysiisyada waqtiga ballamaha SOM WATER APP"
                enableVibration(true)
            }
            manager.createNotificationChannel(channel)
        }

        val reminderId = intent.getStringExtra("reminder_id") ?: System.currentTimeMillis().toString()
        val title = intent.getStringExtra("reminder_title") ?: "SOM WATER APP — Ballan"
        val body = intent.getStringExtra("reminder_body") ?: "Waqtigii ballanta ayaa la gaaray."
        val openApp = PendingIntent.getActivity(
            context,
            reminderId.hashCode(),
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .setPriority(Notification.PRIORITY_HIGH)
            .build()
        manager.notify(reminderId.hashCode(), notification)
    }
}