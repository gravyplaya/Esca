package com.pdialer.android.call

import android.telecom.Call
import android.telecom.CallScreeningService
import android.util.Log
import com.pdialer.android.core.CallAction

/**
 * Screens calls before they ring.
 *
 * A "hang up" decision is deliberately NOT rejected here when we are the default dialer:
 * the call is allowed through (silenced) so the InCallService can answer and drop it,
 * which keeps it out of voicemail. Only when we are not the dialer do we fall back to a
 * plain reject.
 */
class SpamScreeningService : CallScreeningService() {
    override fun onScreenCall(details: Call.Details) {
        val decision = CallDirector.judge(this, details)
        Log.d(TAG, "Screening ${CallDirector.rawNumber(details)} -> ${decision.action} (${decision.reason})")

        val builder = CallResponse.Builder()
        when (decision.action) {
            CallAction.ALLOW -> builder.setDisallowCall(false)

            CallAction.HANG_UP -> if (Roles.isDefaultDialer(this)) {
                builder.setDisallowCall(false).setSilenceCall(true)
            } else {
                builder.setDisallowCall(true).setRejectCall(true)
                CallDirector.recordBlocked(this, details, decision)
            }

            CallAction.REJECT -> {
                builder.setDisallowCall(true).setRejectCall(true)
                CallDirector.recordBlocked(this, details, decision)
            }
        }
        respondToCall(details, builder.build())
    }

    companion object {
        private const val TAG = "SpamScreening"
    }
}
