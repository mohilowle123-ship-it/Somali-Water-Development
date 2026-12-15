package com.swd.callerid

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.telecom.Call
import android.telecom.InCallService
import java.util.concurrent.ConcurrentHashMap

object ActiveCallSession {
    @Volatile var call: Call? = null
}

class SwdInCallService : InCallService() {
    private val callbacks = ConcurrentHashMap<Call, Call.Callback>()

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        ActiveCallSession.call = call
        val callback = object : Call.Callback() {
            override fun onStateChanged(call: Call, state: Int) {
                if (state == Call.STATE_DISCONNECTED || state == Call.STATE_DISCONNECTING) {
                    getSystemService(NotificationManager::class.java).cancel(CALL_NOTIFICATION_ID)
                } else {
                    showCallBanner(call)
                }
            }
        }
        callbacks[call] = callback
        call.registerCallback(callback)
        showCallBanner(call)
        // Android's platform in-call UI remains in control; do not launch a full-screen Activity.
    }

    override fun onCallRemoved(call: Call) {
        callbacks.remove(call)?.let { call.unregisterCallback(it) }
        if (ActiveCallSession.call === call) ActiveCallSession.call = null
        if (callbacks.isEmpty()) {
            getSystemService(NotificationManager::class.java).cancel(CALL_NOTIFICATION_ID)
        }
        super.onCallRemoved(call)
    }

    private fun showCallBanner(call: Call) {
        val channelId = CALL_CHANNEL_ID
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, "SWD Caller ID", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val number = call.details.handle?.schemeSpecificPart.orEmpty().ifBlank { "Lambar qarsoon" }
        val stateText = when (call.state) {
            Call.STATE_RINGING -> "Wicitaan soo socda"
            Call.STATE_DIALING, Call.STATE_CONNECTING -> "Wicitaan baxaya • sugaya jawaab"
            Call.STATE_ACTIVE -> "Wicitaanku wuu socdaa"
            Call.STATE_HOLDING -> "Wicitaanku waa la hakiyey"
            Call.STATE_DISCONNECTING -> "Wicitaanku wuu dhammaanayaa"
            else -> "Wicitaan"
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setSmallIcon(android.R.drawable.sym_call_outgoing)
            .setCategory(Notification.CATEGORY_CALL)
            .setPriority(Notification.PRIORITY_MAX)
            .setContentTitle("SOM WATER APP • $number")
            .setContentText(stateText)
            .setStyle(Notification.BigTextStyle().bigText("$stateText\nTel: $number"))
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .build()
        manager.notify(CALL_NOTIFICATION_ID, notification)
    }

    companion object {
        private const val CALL_CHANNEL_ID = "swd_calls"
        private const val CALL_NOTIFICATION_ID = 93051
    }
}
