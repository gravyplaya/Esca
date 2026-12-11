package com.pdialer.android.call

import android.app.KeyguardManager
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.telecom.PhoneAccountHandle
import android.telecom.VideoProfile
import android.util.Log
import com.pdialer.android.core.CallAction
import com.pdialer.android.core.Decision
import com.pdialer.android.core.Numbers
import com.pdialer.android.data.AppPrefs
import com.pdialer.android.incall.InCallActivity
import java.util.IdentityHashMap

/**
 * The dialer's in-call engine. It is bound by Android for every call once the app holds
 * the default-dialer role, so it sees 100% of calls, including private and unknown numbers
 * that a screening-only app never receives.
 *
 * Spam handling: when the rules engine says HANG_UP, the service answers the call with the
 * microphone muted and disconnects the moment the line is up. Because the call was answered,
 * the carrier never routes it to voicemail.
 *
 * Several calls can exist at once (call waiting, a held call, a conference). Each is tracked
 * separately and the UI addresses them by the id stored in its snapshot.
 */
class DialerInCallService : InCallService(), CallActions {
    private val handler = Handler(Looper.getMainLooper())
    private val callbacks = IdentityHashMap<Call, Call.Callback>()
    private val droppers = IdentityHashMap<Call, AutoDropper>()
    private val judged = IdentityHashMap<Call, Boolean>()
    private val uiLaunched = IdentityHashMap<Call, Boolean>()
    private var audio: CallAudioState? = null

    override val muted: Boolean get() = audio?.isMuted == true
    override val speakerOn: Boolean get() = CallController.isSpeakerState(audio)

    override fun onCreate() {
        super.onCreate()
        CallController.actions = this
        CallRecorder.purgeAbandoned(this)
        CallRecorder.onChange = {
            CallController.notifyChanged()
            sync()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        CallRecorder.onChange = null
        CallRecorder.stop(this)
        Ringer.stop(this)
        Notifications.cancelIncoming(this)
        Notifications.cancelOngoing(this)
        CallController.actions = null
        CallController.clear()
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        Log.d(TAG, "onCallAdded ${id(call)} state=${call.state} number=${CallDirector.rawNumber(call.details)} parent=${call.parent != null}")
        val callback = object : Call.Callback() {
            override fun onStateChanged(c: Call, state: Int) {
                track(c)
                if (isRinging(c)) handleIncoming(c)
                sync()
            }

            override fun onDetailsChanged(c: Call, details: Call.Details) {
                track(c)
                if (isRinging(c)) handleIncoming(c)
            }

            override fun onChildrenChanged(c: Call, children: MutableList<Call>) {
                track(c)
                // A merge turns two calls into one conference; refresh the members too.
                children.forEach { if (it in callbacks) track(it) }
                sync()
            }

            override fun onParentChanged(c: Call, parent: Call?) {
                track(c)
                sync()
            }
        }
        callbacks[call] = callback
        call.registerCallback(callback)
        track(call)
        if (isRinging(call)) handleIncoming(call)
        sync()
    }

    override fun onCallRemoved(call: Call) {
        Log.d(TAG, "onCallRemoved ${id(call)}")
        callbacks.remove(call)?.let { runCatching { call.unregisterCallback(it) } }
        droppers.remove(call)?.close()
        judged.remove(call)
        uiLaunched.remove(call)
        CallController.remove(id(call))
        if (callbacks.isEmpty()) {
            // Every call is over: save any recording and leave the microphone open for the next one.
            CallRecorder.stop(this)
            savedAudio = null
            handler.removeCallbacks(restoreAudio)
            Ringer.stop(this)
            runCatching { setMuted(false) }
        } else if (droppers.isEmpty()) {
            scheduleAudioRestore()
        }
        // A conference that lost a member must be redrawn with the remaining ones.
        call.parent?.let { if (it in callbacks) track(it) }
        call.children.forEach { if (it in callbacks) track(it) }
        sync()
    }

    @Deprecated("Deprecated in Java")
    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        Log.i(TAG, "Audio muted=${audioState.isMuted} route=${audioState.route}")
        audio = audioState
        // Keep the microphone shut while a spam call is being answered and dropped.
        if (droppersActive() && !audioState.isMuted) runCatching { setMuted(true) }
        CallController.notifyChanged()
    }

    override fun onBringToForeground(showUi: Boolean) {
        if (showUi) launchUi()
    }

    override fun onUiVisibilityChanged() = sync()

    // ---- spam handling ---------------------------------------------------------

    private fun isRinging(call: Call): Boolean =
        call.state == Call.STATE_RINGING || call.state == Call.STATE_SIMULATED_RINGING

    private fun id(call: Call): Int = System.identityHashCode(call)

    private fun droppersActive(): Boolean = droppers.values.any { !it.finished }

    /**
     * Muting for a spam call must not change how the user's own call sounds. The mute state
     * and audio route (earpiece, speaker, Bluetooth) from before are kept here and put back
     * once the spam call is gone.
     */
    private var savedAudio: CallAudioState? = null
    private val restoreAudio = Runnable { restoreAudio() }

    private fun rememberAudio() {
        if (savedAudio == null) savedAudio = audio
    }

    /** Puts the mute state and audio route back. Called twice: once the blocked call has gone,
     * and again after the remaining call has become active again. */
    private fun restoreAudio() {
        val saved = savedAudio ?: return
        // Wait until every spam call is fully off the line, so nothing is unmuted for it.
        if (droppers.keys.any { it.state != Call.STATE_DISCONNECTED }) return
        runCatching { if ((audio?.isMuted == true) != saved.isMuted) setMuted(saved.isMuted) }
        runCatching { if (audio?.route != saved.route) setAudioRoute(saved.route) }
        Log.i(TAG, "Audio restored to muted=${saved.isMuted} route=${saved.route}")
        // The second pass is the last one; after it a new blocked call starts fresh.
        if (++restoreAttempts >= 2) savedAudio = null
    }

    private var restoreAttempts = 0

    private fun scheduleAudioRestore() {
        handler.removeCallbacks(restoreAudio)
        if (savedAudio == null || callbacks.isEmpty()) return
        restoreAttempts = 0
        handler.postDelayed(restoreAudio, RESTORE_FIRST_MS)
        handler.postDelayed(restoreAudio, RESTORE_SECOND_MS)
    }

    private fun handleIncoming(call: Call) {
        if (judged.put(call, true) != null) return
        val decision = CallDirector.judge(this, call.details)
        Log.i(TAG, "Incoming ${CallDirector.rawNumber(call.details)} -> ${decision.action}: ${decision.reason}")
        when (decision.action) {
            CallAction.HANG_UP -> AutoDropper(call, decision).also { droppers[call] = it }.start()
            CallAction.REJECT -> {
                CallDirector.recordBlocked(this, call.details, decision)
                runCatching { call.reject(false, null) }
            }
            CallAction.ALLOW -> Ringer.start(this)
        }
    }

    /** Answers a spam call muted, then disconnects as soon as the line is connected. */
    private inner class AutoDropper(private val call: Call, private val decision: Decision) : Call.Callback() {
        var finished = false
        private val timeout = Runnable { finish() }

        fun start() {
            CallDirector.recordBlocked(this@DialerInCallService, call.details, decision)
            call.registerCallback(this)
            rememberAudio()
            runCatching { setMuted(true) }
            try {
                call.answer(VideoProfile.STATE_AUDIO_ONLY)
            } catch (e: Exception) {
                Log.w(TAG, "Could not answer spam call", e)
                finish()
                return
            }
            handler.postDelayed(timeout, ANSWER_TIMEOUT_MS)
        }

        override fun onStateChanged(c: Call, state: Int) {
            when (state) {
                Call.STATE_ACTIVE, Call.STATE_HOLDING, Call.STATE_AUDIO_PROCESSING -> finish()
                Call.STATE_DISCONNECTED -> close()
            }
        }

        private fun finish() {
            if (finished) return
            finished = true
            runCatching { setMuted(true) }
            runCatching { call.disconnect() }
            close()
        }

        fun close() {
            finished = true
            handler.removeCallbacks(timeout)
            runCatching { call.unregisterCallback(this) }
            // Once the last spam call has been dealt with, put the caller's own audio back.
            if (!droppersActive()) scheduleAudioRestore()
        }
    }

    // ---- state published to the UI -------------------------------------------

    private fun track(call: Call) {
        val d = call.details
        val raw = CallDirector.rawNumber(d)
        val name = d.contactDisplayName?.takeIf { it.isNotBlank() } ?: ContactLookup.displayName(this, raw)
        CallController.update(
            CallSnapshot(
                id = id(call),
                number = Numbers.normalize(raw),
                name = name,
                state = call.state,
                verification = d.callerNumberVerificationStatus,
                connectTimeMillis = d.connectTimeMillis,
                childCount = call.children.size,
                participants = call.children.mapNotNull { Numbers.normalize(CallDirector.rawNumber(it.details)) },
                isChild = call.parent != null,
                canHold = d.callCapabilities and Call.Details.CAPABILITY_HOLD != 0,
                canMerge = d.callCapabilities and Call.Details.CAPABILITY_MERGE_CONFERENCE != 0,
                canSwap = d.callCapabilities and Call.Details.CAPABILITY_SWAP_CONFERENCE != 0,
                simLabel = simLabel(d.accountHandle),
            ),
        )
    }

    /** Label of the SIM a call is on, such as "SIM 1 · T-Mobile". Null when it cannot be found. */
    private fun simLabel(handle: PhoneAccountHandle?): String? {
        if (handle == null) return null
        return try {
            Dialing.label(this, handle).takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            null
        }
    }

    /** Reconciles ringer, notifications and the in-call screen with the current calls. */
    fun sync() {
        val live = CallController.snapshots().filter { it.state != Call.STATE_DISCONNECTED }
        val ringing = live.firstOrNull { it.isRinging }
        val ongoing = live.firstOrNull { !it.isRinging }
        if (live.isEmpty()) {
            Ringer.stop(this)
            Notifications.cancelIncoming(this)
            Notifications.cancelOngoing(this)
            return
        }
        // A call waiting during another call gets both notifications.
        if (ringing != null && !CallController.uiVisible) Notifications.showIncoming(this, ringing)
        else Notifications.cancelIncoming(this)
        if (ongoing != null) Notifications.showOngoing(this, ongoing) else Notifications.cancelOngoing(this)
        if (ringing == null) Ringer.stop(this)
        if (!CallController.uiVisible) maybeLaunchUi()
    }

    private fun maybeLaunchUi() {
        // With popups chosen, a ringing call stays a banner; the call screen opens once it is answered.
        val popup = AppPrefs(this).incomingPopup
        val call = callbacks.keys.firstOrNull { !(popup && isRinging(it)) && uiLaunched.put(it, true) == null } ?: return
        val screenOn = getSystemService(PowerManager::class.java)?.isInteractive == true
        val locked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        // When the screen is off or locked the full-screen notification takes over.
        if (!screenOn || locked) return
        if (!isRinging(call) && call.state == Call.STATE_DISCONNECTED) return
        launchUi()
    }

    private fun launchUi() {
        runCatching {
            startActivity(
                Intent(this, InCallActivity::class.java)
                    // Reorder: the dialer pages may sit on top of an older call screen.
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            )
        }
    }

    // ---- UI actions -----------------------------------------------------------

    private fun call(id: Int): Call? = callbacks.keys.firstOrNull { id(it) == id && it.state != Call.STATE_DISCONNECTED }
    private fun firstRinging(): Call? = callbacks.keys.firstOrNull { isRinging(it) && it !in droppers }

    override fun answer(id: Int) {
        val call = call(id) ?: firstRinging() ?: return
        Ringer.stop(this)
        runCatching { call.answer(VideoProfile.STATE_AUDIO_ONLY) }
        sync()
    }

    override fun decline(id: Int) {
        val call = call(id) ?: firstRinging() ?: return
        Ringer.stop(this)
        runCatching { call.reject(false, null) }
        sync()
    }

    override fun hangUp(id: Int) {
        val target = call(id) ?: callbacks.keys.firstOrNull { it.state != Call.STATE_DISCONNECTED } ?: return
        runCatching { target.disconnect() }
    }

    override fun hold(id: Int) {
        val target = call(id) ?: return
        runCatching { target.hold() }
    }

    override fun unhold(id: Int) {
        val target = call(id) ?: return
        runCatching { target.unhold() }
    }

    override fun merge(id: Int) {
        val target = call(id) ?: return
        runCatching { target.mergeConference() }
    }

    override fun toggleMute() {
        runCatching { setMuted(!muted) }
    }

    override fun setSpeaker(on: Boolean) {
        runCatching {
            setAudioRoute(if (on) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_EARPIECE)
        }
    }

    override fun dtmf(ch: Char) {
        val target = callbacks.keys.firstOrNull { it.state == Call.STATE_ACTIVE } ?: return
        runCatching {
            target.playDtmfTone(ch)
            handler.postDelayed({ runCatching { target.stopDtmfTone() } }, 160)
        }
    }

    companion object {
        private const val TAG = "DialerInCall"
        private const val ANSWER_TIMEOUT_MS = 2500L
        private const val RESTORE_FIRST_MS = 300L
        private const val RESTORE_SECOND_MS = 1500L
    }
}
