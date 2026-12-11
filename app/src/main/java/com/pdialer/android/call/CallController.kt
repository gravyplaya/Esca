package com.pdialer.android.call

import android.telecom.Call
import android.telecom.CallAudioState
import java.util.LinkedHashMap
import java.util.concurrent.CopyOnWriteArraySet

/**
 * A plain-data view of a live call, safe to hand to the UI.
 * A conference appears as one snapshot whose [participants] lists the merged calls.
 */
data class CallSnapshot(
    val id: Int,
    val number: String?,
    val name: String?,
    val state: Int,
    val verification: Int,
    val connectTimeMillis: Long,
    val childCount: Int,
    val participants: List<String>,
    val isChild: Boolean,
    val canHold: Boolean,
    val canMerge: Boolean,
    val canSwap: Boolean,
    val simLabel: String?,
) {
    val isRinging: Boolean get() = state == Call.STATE_RINGING || state == Call.STATE_SIMULATED_RINGING
    val isActive: Boolean get() = state == Call.STATE_ACTIVE
    val isOnHold: Boolean get() = state == Call.STATE_HOLDING
    val isOnHoldish: Boolean get() = isOnHold || state == Call.STATE_AUDIO_PROCESSING
    val isConference: Boolean get() = childCount > 0 || participants.isNotEmpty()
}

/** Actions the in-call UI can request; implemented by the bound InCallService. */
interface CallActions {
    val muted: Boolean
    val speakerOn: Boolean
    fun answer(id: Int)
    fun decline(id: Int)
    fun hangUp(id: Int)
    fun hold(id: Int)
    fun unhold(id: Int)
    fun merge(id: Int)
    fun toggleMute()
    fun setSpeaker(on: Boolean)
    fun dtmf(ch: Char)

    /** Called when the in-call screen comes to the foreground or leaves it. */
    fun onUiVisibilityChanged()
}

/**
 * Bridge between the InCallService (which owns the real Call objects) and the UI.
 * The service is the only writer; the activity only reads snapshots and requests actions.
 */
object CallController {
    interface Listener {
        fun onCallsChanged()
    }

    private val listeners = CopyOnWriteArraySet<Listener>()
    private val calls = LinkedHashMap<Int, CallSnapshot>()

    @Volatile
    var actions: CallActions? = null

    /** True while InCallActivity is in the foreground. */
    @Volatile
    var uiVisible: Boolean = false

    fun addListener(l: Listener) { listeners.add(l) }
    fun removeListener(l: Listener) { listeners.remove(l) }

    fun notifyChanged() { listeners.forEach { it.onCallsChanged() } }

    fun update(snapshot: CallSnapshot) {
        calls[snapshot.id] = snapshot
        notifyChanged()
    }

    fun remove(id: Int) {
        calls.remove(id)
        notifyChanged()
    }

    fun clear() {
        calls.clear()
        notifyChanged()
    }

    fun isBusy(): Boolean = calls.values.any { it.state != Call.STATE_DISCONNECTED }

    fun snapshots(): List<CallSnapshot> = calls.values.toList()

    /** Calls worth showing to the user: top-level calls only, never the members of a conference. */
    fun visibleCalls(): List<CallSnapshot> = calls.values.filter { !it.isChild }

    /** The call to show first: a ringing call wins over an active one. */
    fun primary(): CallSnapshot? =
        visibleCalls().firstOrNull { it.isRinging }
            ?: visibleCalls().firstOrNull { it.isActive }
            ?: visibleCalls().firstOrNull()

    // ---- UI actions (no-ops when no service is bound) ---------------------------

    fun answer(id: Int) { actions?.answer(id) }
    fun decline(id: Int) { actions?.decline(id) }
    fun hangUp(id: Int) { actions?.hangUp(id) }
    fun hold(id: Int) { actions?.hold(id) }
    fun unhold(id: Int) { actions?.unhold(id) }
    fun merge(id: Int) { actions?.merge(id) }
    fun toggleMute() { actions?.toggleMute() }
    fun setSpeaker(on: Boolean) { actions?.setSpeaker(on) }
    fun dtmf(ch: Char) { actions?.dtmf(ch) }

    fun isSpeakerState(audio: CallAudioState?): Boolean =
        audio?.route == CallAudioState.ROUTE_SPEAKER || audio?.route == CallAudioState.ROUTE_BLUETOOTH
}
