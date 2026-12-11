package com.pdialer.android.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Handles Answer / Decline / Hang up taps from notifications. */
class CallActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_ANSWER = "com.pdialer.android.action.ANSWER"
        const val ACTION_DECLINE = "com.pdialer.android.action.DECLINE"
        const val ACTION_HANGUP = "com.pdialer.android.action.HANGUP"
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_ANSWER -> CallController.primary()?.let { CallController.answer(it.id) }
            ACTION_DECLINE -> { Ringer.stop(context); CallController.primary()?.let { CallController.decline(it.id) } }
            ACTION_HANGUP -> CallController.visibleCalls().firstOrNull()?.let { CallController.hangUp(it.id) }
        }
    }
}
