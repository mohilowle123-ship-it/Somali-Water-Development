package com.swd.callerid

import android.telecom.Call
import android.telecom.InCallService
import android.content.Intent

class SwdInCallService : InCallService() {
    override fun onCreate() {
        super.onCreate()
        serviceInstance = this
    }

    override fun onDestroy() {
        if (serviceInstance === this) serviceInstance = null
        super.onDestroy()
    }
    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        activeCall = call
        call.registerCallback(callback)
        val screen = Intent(this, InCallActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        startActivity(screen)
    }

    override fun onCallRemoved(call: Call) {
        call.unregisterCallback(callback)
        if (activeCall === call) activeCall = null
        super.onCallRemoved(call)
    }

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            InCallActivity.refreshActiveScreen()
        }
        override fun onDetailsChanged(call: Call, details: Call.Details) {
            InCallActivity.refreshActiveScreen()
        }
    }

    companion object {
        @Volatile var serviceInstance: SwdInCallService? = null
        @Volatile var activeCall: Call? = null
            private set
        fun answer() { activeCall?.takeIf { it.state == Call.STATE_RINGING }?.answer(android.telecom.VideoProfile.STATE_AUDIO_ONLY) }
        fun hangup() { activeCall?.disconnect() }
        fun toggleHold() {
            val call = activeCall ?: return
            if (call.state == Call.STATE_HOLDING) call.unhold() else if (call.state == Call.STATE_ACTIVE) call.hold()
        }
        fun setMute(service: SwdInCallService, muted: Boolean) { service.setMuted(muted) }
        fun setSpeaker(service: SwdInCallService, enabled: Boolean) {
            service.setAudioRoute(if (enabled) android.telecom.CallAudioState.ROUTE_SPEAKER else android.telecom.CallAudioState.ROUTE_EARPIECE)
        }
    }
}