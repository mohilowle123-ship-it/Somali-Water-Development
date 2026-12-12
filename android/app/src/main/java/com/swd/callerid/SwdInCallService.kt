package com.swd.callerid

import android.content.Intent
import android.telecom.Call
import android.telecom.InCallService

object ActiveCallSession {
    @Volatile var call: Call? = null
}

class SwdInCallService : InCallService() {
    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        ActiveCallSession.call = call
        call.registerCallback(object : Call.Callback() {
            override fun onStateChanged(call: Call, state: Int) {
                val update = Intent(InCallActivity.ACTION_CALL_UPDATED).setPackage(packageName)
                sendBroadcast(update)
                if (state == Call.STATE_DISCONNECTED) {
                    ActiveCallSession.call = null
                }
            }
        })
        val intent = Intent(this, InCallActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
    }

    override fun onCallRemoved(call: Call) {
        if (ActiveCallSession.call === call) ActiveCallSession.call = null
        super.onCallRemoved(call)
    }
}
