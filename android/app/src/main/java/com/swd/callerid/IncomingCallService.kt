package com.swd.callerid

import android.telecom.Call
import android.telecom.CallScreeningService

/**
 * Screening is used only to let Android continue the call.
 *
 * Caller details are posted by SwdInCallService, the single notification
 * owner for both incoming and outgoing calls. Keeping notification creation
 * out of this service prevents the screening callback from racing with,
 * replacing, or cancelling the active-call banner.
 */
class IncomingCallService : CallScreeningService() {
    override fun onScreenCall(details: Call.Details) {
        val response = CallResponse.Builder()
            .setDisallowCall(false)
            .setRejectCall(false)
            .setSkipCallLog(false)
            .setSkipNotification(false)
            .build()

        respondToCall(details, response)
    }
}
