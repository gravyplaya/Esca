package com.pdialer.android.data

import android.content.Context
import com.pdialer.android.core.CallAction
import com.pdialer.android.core.SpamSettings

/** User-facing spam settings. Services read this on every call, so changes apply immediately. */
class AppPrefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("pdialer_prefs", Context.MODE_PRIVATE)

    fun settings(): SpamSettings = SpamSettings(
        protectionEnabled = protectionEnabled,
        blockUnknown = blockUnknown,
        blockUnverified = blockUnverified,
        allowlistMode = allowlistMode,
        spamAction = spamAction,
    )

    var protectionEnabled: Boolean
        get() = sp.getBoolean("protection_enabled", true)
        set(v) = sp.edit().putBoolean("protection_enabled", v).apply()

    var blockUnknown: Boolean
        get() = sp.getBoolean("block_unknown", false)
        set(v) = sp.edit().putBoolean("block_unknown", v).apply()

    var blockUnverified: Boolean
        get() = sp.getBoolean("block_unverified", false)
        set(v) = sp.edit().putBoolean("block_unverified", v).apply()

    var allowlistMode: Boolean
        get() = sp.getBoolean("allowlist_mode", false)
        set(v) = sp.edit().putBoolean("allowlist_mode", v).apply()

    var spamAction: CallAction
        get() = if (sp.getString("spam_action", "HANG_UP") == "REJECT") CallAction.REJECT else CallAction.HANG_UP
        set(v) = sp.edit().putString("spam_action", v.name).apply()

    /** Whether the first-run permission and role prompts have been shown. */
    var setupShown: Boolean
        get() = sp.getBoolean("setup_shown", false)
        set(v) = sp.edit().putBoolean("setup_shown", v).apply()

    /** Show a quiet notification whenever a call is blocked. */
    var notifyBlocked: Boolean
        get() = sp.getBoolean("notify_blocked", true)
        set(v) = sp.edit().putBoolean("notify_blocked", v).apply()

    /** Incoming calls arrive as a banner with Answer and Decline instead of a full-screen page. */
    var incomingPopup: Boolean
        get() = sp.getBoolean("incoming_popup", false)
        set(v) = sp.edit().putBoolean("incoming_popup", v).apply()

    /** The user has read the notice about telling the other person before recording. */
    var recordConsent: Boolean
        get() = sp.getBoolean("record_consent", false)
        set(v) = sp.edit().putBoolean("record_consent", v).apply()

    /** SIM for outgoing calls: "ask", or a key identifying the chosen phone account. */
    var simChoice: String?
        get() = sp.getString("sim_choice", "ask")
        set(v) = sp.edit().putString("sim_choice", v ?: "ask").apply()
}
