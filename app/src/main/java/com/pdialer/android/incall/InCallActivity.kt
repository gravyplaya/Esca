package com.pdialer.android.incall

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.view.LayoutInflater
import android.view.View
import android.widget.GridLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.pdialer.android.R
import com.pdialer.android.call.CallController
import com.pdialer.android.call.CallRecorder
import com.pdialer.android.call.CallSnapshot
import com.pdialer.android.core.Numbers
import com.pdialer.android.core.Verification
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.pdialer.android.data.AppPrefs
import com.pdialer.android.databinding.ActivityIncallBinding
import com.pdialer.android.databinding.ItemKeyBinding
import com.pdialer.android.databinding.RowOtherCallBinding

/**
 * Full-screen in-call UI. Shows one call at a time with the others listed beneath it, so
 * call waiting, a held call and a conference (three-way call) can all be managed.
 */
class InCallActivity : AppCompatActivity(), CallController.Listener {
    private lateinit var b: ActivityIncallBinding
    private val handler = Handler(Looper.getMainLooper())
    private var keypadVisible = false

    /** Recording starts once the microphone permission has been granted for it. */
    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording() else Toast.makeText(this, R.string.record_need_mic, Toast.LENGTH_SHORT).show()
    }
    private var focusId = -1
    private var explicitlyFocused = false

    private val ticker = object : Runnable {
        override fun run() {
            render()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityIncallBinding.inflate(layoutInflater)
        setContentView(b.root)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }

        // Keep content clear of the status and navigation bars on edge-to-edge Android.
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(
                left = resources.getDimensionPixelSize(R.dimen.screen_side) + bars.left,
                top = bars.top,
                right = resources.getDimensionPixelSize(R.dimen.screen_side) + bars.right,
                bottom = bars.bottom,
            )
            insets
        }

        b.btnAnswer.setOnClickListener { CallController.answer(focusId) }
        b.btnDecline.setOnClickListener { CallController.decline(focusId) }
        b.btnHangup.setOnClickListener { CallController.hangUp(focusId) }
        b.muteAction.button.setOnClickListener { CallController.toggleMute() }
        b.speakerAction.button.setOnClickListener { CallController.setSpeaker(!(CallController.actions?.speakerOn ?: false)) }
        b.keypadAction.button.setOnClickListener {
            keypadVisible = !keypadVisible
            b.keypad.visibility = if (keypadVisible) View.VISIBLE else View.GONE
        }
        b.muteAction.button.contentDescription = getString(R.string.incall_mute)
        b.keypadAction.button.contentDescription = getString(R.string.incall_keypad)
        b.speakerAction.button.contentDescription = getString(R.string.incall_speaker)
        b.muteAction.caption.setText(R.string.incall_mute)
        b.keypadAction.caption.setText(R.string.incall_keypad)
        b.speakerAction.caption.setText(R.string.incall_speaker)
        b.keypadAction.button.setIconResource(R.drawable.ic_dialpad)
        b.speakerAction.button.setIconResource(R.drawable.ic_volume_up)
        b.btnSwap.setOnClickListener { swap() }
        b.btnRecord.setOnClickListener { toggleRecording() }
        b.btnMerge.setOnClickListener { CallController.merge(focusId) }
        // Add call opens the keypad over this screen; the call carries on in the background.
        b.btnAddCall.setOnClickListener {
            startActivity(
                Intent(this, com.pdialer.android.ui.MainActivity::class.java)
                    .putExtra(com.pdialer.android.ui.MainActivity.EXTRA_SHOW_KEYPAD, true)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
        buildKeypad()
    }

    private fun buildKeypad() {
        val letters = listOf("", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ", "", "+", "")
        val digits = listOf('1', '2', '3', '4', '5', '6', '7', '8', '9', '*', '0', '#')
        for (i in digits.indices) {
            val key = ItemKeyBinding.inflate(layoutInflater, b.keypad, false)
            key.digit.text = digits[i].toString()
            key.letters.text = letters[i]
            key.digit.setTextColor(getColor(R.color.z_ink))
            key.letters.setTextColor(getColor(R.color.z_muted))
            key.root.setOnClickListener { CallController.dtmf(digits[i]) }
            b.keypad.addView(
                key.root,
                GridLayout.LayoutParams().apply {
                    rowSpec = GridLayout.spec(i / 3, 1f)
                    columnSpec = GridLayout.spec(i % 3, 1f)
                    width = 0
                    height = 0
                },
            )
        }
    }

    // ---- recording the call ----------------------------------------------------

    private fun toggleRecording() {
        if (CallRecorder.isRecording) {
            CallRecorder.stop(this)
            return
        }
        val prefs = AppPrefs(this)
        if (!prefs.recordConsent) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.record_consent_title)
                .setMessage(R.string.record_consent_text)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.record_consent_ok) { _, _ ->
                    prefs.recordConsent = true
                    startRecording()
                }
                .show()
            return
        }
        startRecording()
    }

    private fun startRecording() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        val active = CallController.visibleCalls().firstOrNull { it.isActive } ?: CallController.primary()
        CallRecorder.start(this, active?.number)
    }

    private fun recordingStatus() {
        when {
            CallRecorder.isRecording -> {
                val secs = CallRecorder.elapsedSeconds()
                b.recordStatus.visibility = View.VISIBLE
                b.recordStatus.text = getString(
                    R.string.incall_recording,
                    "${secs / 60}:${(secs % 60).toString().padStart(2, '0')}",
                    CallRecorder.sourceLabel(this, CallRecorder.source),
                )
            }
            CallRecorder.lastError -> {
                CallRecorder.lastError = false
                b.recordStatus.visibility = View.VISIBLE
                b.recordStatus.text = getString(R.string.record_failed)
            }
            else -> b.recordStatus.visibility = View.INVISIBLE
        }
    }

    // ---- merging two calls into a three-way call -------------------------------

    /** Set when Merge is tapped, so a network that ignores the request can be reported. */
    private var mergePending = false
    private var mergeFailed = false
    private val mergeCheck = Runnable {
        mergePending = false
        val live = CallController.visibleCalls().filter { it.state != Call.STATE_DISCONNECTED }
        // Still two separate calls: nothing was joined.
        mergeFailed = live.size >= 2
        render()
    }

    private fun mergeHint() {
        val live = CallController.visibleCalls().filter { it.state != Call.STATE_DISCONNECTED }
        if (live.size < 2) mergeFailed = false
        if (live.size < 2 && !mergePending) handler.removeCallbacks(mergeCheck)
        b.mergeHint.visibility = if (mergeFailed || mergePending) View.VISIBLE else View.INVISIBLE
        b.mergeHint.text = getString(if (mergePending) R.string.incall_merging else R.string.incall_merge_failed)
    }

    override fun onStart() {
        super.onStart()
        CallController.uiVisible = true
        CallController.addListener(this)
        CallController.actions?.onUiVisibilityChanged()
        if (!CallController.isBusy()) {
            finish()
            return
        }
        render()
        handler.post(ticker)
    }

    override fun onStop() {
        handler.removeCallbacks(ticker)
        handler.removeCallbacks(mergeCheck)
        mergePending = false
        CallController.removeListener(this)
        CallController.uiVisible = false
        CallController.actions?.onUiVisibilityChanged()
        super.onStop()
    }

    override fun onCallsChanged() {
        if (!CallController.isBusy()) {
            finish()
            return
        }
        render()
    }

    private fun title(s: CallSnapshot): String {
        if (s.isConference && s.number == null) return getString(R.string.incall_conference)
        return s.name?.takeIf { it.isNotBlank() }
            ?: s.number?.let { Numbers.formatForDisplay(it) }
            ?: if (s.isRinging) getString(R.string.call_private_number) else getString(R.string.incall_unknown)
    }

    private fun swap() {
        val visible = CallController.visibleCalls()
        val top = visible.firstOrNull { it.id == focusId } ?: return
        when {
            top.isOnHold -> CallController.unhold(top.id)
            else -> {
                val held = visible.firstOrNull { it.id != top.id && it.isOnHold }
                if (held != null) CallController.unhold(held.id) else CallController.hold(top.id)
            }
        }
    }

    private fun render() {
        val visible = CallController.visibleCalls().filter { it.state != Call.STATE_DISCONNECTED }
        if (visible.isEmpty()) return
        val top = visible.firstOrNull { it.id == focusId && explicitlyFocused } ?: CallController.primary() ?: visible.first()
        if (top.id != focusId) explicitlyFocused = false
        focusId = top.id
        val others = visible.filter { it.id != top.id }

        val name = if (top.isConference) null else top.name?.takeIf { it.isNotBlank() }
        val numberText = when {
            top.isConference -> top.participants.joinToString(", ") { Numbers.formatForDisplay(it) }
            top.number != null -> Numbers.formatForDisplay(top.number)
            top.isRinging -> getString(R.string.call_private_number)
            else -> ""
        }
        b.name.text = title(top)
        b.number.text = if (name != null) numberText else (if (top.isConference) numberText else "")
        b.avatarText.text = if (top.isConference) "#" else
            (name?.firstOrNull { it.isLetter() } ?: numberText.firstOrNull { it.isDigit() } ?: '?').toString().uppercase()

        b.sim.text = top.simLabel?.let { getString(R.string.incall_via_sim, it) }
        b.sim.visibility = if (top.simLabel.isNullOrBlank()) View.GONE else View.VISIBLE

        val gray = getColor(R.color.z_muted)
        when {
            top.isConference -> b.badge.text = ""
            top.verification == Verification.PASSED -> {
                b.badge.text = getString(R.string.call_verification_passed)
                b.badge.setTextColor(getColor(R.color.verified_green))
            }
            top.verification == Verification.FAILED -> {
                b.badge.text = getString(R.string.call_verification_failed)
                b.badge.setTextColor(getColor(R.color.spam_amber))
            }
            else -> {
                b.badge.text = getString(R.string.call_verification_not)
                b.badge.setTextColor(gray)
            }
        }

        val elapsed = if (top.isActive && top.connectTimeMillis > 0) {
            val secs = (System.currentTimeMillis() - top.connectTimeMillis) / 1000
            "${secs / 60}:${(secs % 60).toString().padStart(2, '0')}"
        } else null
        b.status.text = when {
            top.isRinging -> getString(R.string.incall_incoming)
            top.isOnHold -> getString(R.string.incall_on_hold)
            elapsed != null -> elapsed
            else -> getString(R.string.incall_calling)
        }

        // Every other call gets its own row with the actions that make sense for it.
        b.otherCalls.removeAllViews()
        for (o in others) {
            val row = RowOtherCallBinding.inflate(layoutInflater, b.otherCalls, false)
            row.label.text = title(o)
            row.state.text = when {
                o.isRinging -> getString(R.string.incall_waiting)
                o.isOnHold -> getString(R.string.incall_on_hold)
                o.isActive -> getString(R.string.incall_active)
                else -> getString(R.string.incall_calling)
            }
            if (o.isRinging) {
                row.btnA.text = getString(R.string.incall_answer)
                row.btnA.setOnClickListener { CallController.answer(o.id) }
                row.btnB.text = getString(R.string.incall_decline)
                row.btnB.setOnClickListener { CallController.decline(o.id) }
            } else {
                row.btnA.text = getString(R.string.incalls_switch)
                row.btnA.setOnClickListener { focusId = o.id; explicitlyFocused = true; render() }
                row.btnB.text = getString(R.string.incalls_end)
                row.btnB.setOnClickListener { CallController.hangUp(o.id) }
            }
            row.root.setOnClickListener { focusId = o.id; explicitlyFocused = true; render() }
            b.otherCalls.addView(row.root)
        }

        if (top.isRinging) {
            b.recordStatus.visibility = View.INVISIBLE
            mergeHint()
            b.ringingControls.visibility = View.VISIBLE
            b.activeControls.visibility = View.GONE
            b.extraControls.visibility = View.GONE
            b.btnHangup.visibility = View.GONE
            b.keypad.visibility = View.GONE
        } else {
            b.ringingControls.visibility = View.GONE
            b.activeControls.visibility = View.VISIBLE
            b.btnHangup.visibility = View.VISIBLE
            b.keypad.visibility = if (keypadVisible) View.VISIBLE else View.GONE
            // Hold needs one call that the network can hold. With two calls, Swap switches
            // between them, which holds one and resumes the other. Merge needs the network to
            // support a conference, and the network flags it on one of the two calls.
            val single = others.isEmpty()
            b.btnHold.visibility = if (single && (top.canHold || top.isOnHoldish)) View.VISIBLE else View.GONE
            b.btnHold.text = getString(if (top.isOnHoldish) R.string.incall_resume else R.string.incall_hold)
            b.btnHold.setOnClickListener { if (top.isOnHoldish) CallController.unhold(top.id) else CallController.hold(top.id) }
            b.btnSwap.visibility = if (!single) View.VISIBLE else View.GONE
            // Merge needs two connected calls. The network reports whether it can join them,
            // but some carriers never report it, so the button is offered for every pair and
            // the network's answer is what decides.
            val pair = if (single) emptyList() else (visible.filter { !it.isRinging } + top).distinctBy { it.id }
            val canMerge = pair.size >= 2 && pair.none { it.isRinging || it.state == Call.STATE_DIALING || it.state == Call.STATE_PULLING_CALL }
            b.btnMerge.visibility = if (canMerge) View.VISIBLE else View.GONE
            b.btnMerge.setOnClickListener {
                val target = pair.firstOrNull { it.canMerge } ?: pair.firstOrNull { it.isActive } ?: pair.firstOrNull { it.id == top.id } ?: pair.first()
                if (target != null && !mergePending) {
                    mergePending = true
                    handler.postDelayed(mergeCheck, MERGE_WAIT_MS)
                }
                target?.let { CallController.merge(it.id) }
            }
            b.extraControls.visibility = View.VISIBLE
            val recording = CallRecorder.isRecording
            b.btnRecord.text = getString(if (recording) R.string.incall_stop_recording else R.string.incall_record)
            b.btnRecord.setTextColor(getColor(if (recording) R.color.record_red else R.color.z_ink))
            recordingStatus()
            mergeHint()
        }

        val actions = CallController.actions
        // An active control is shown at full strength, an inactive one slightly dimmed.
        val muted = actions?.muted == true
        b.muteAction.button.setIconResource(if (muted) R.drawable.ic_mic_off else R.drawable.ic_mic)
        setActive(b.muteAction.root, muted)
        setActive(b.keypadAction.root, keypadVisible)
        setActive(b.speakerAction.root, actions?.speakerOn == true)
    }

    private fun setActive(column: View, on: Boolean) {
        column.alpha = if (on) 1f else 0.65f
    }

    private companion object {
        /** How long Merge is given before the network is treated as having refused it. */
        const val MERGE_WAIT_MS = 5000L
    }
}
