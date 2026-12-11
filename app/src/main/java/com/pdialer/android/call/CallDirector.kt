package com.pdialer.android.call

import android.content.Context
import android.telecom.Call
import android.telecom.TelecomManager
import com.pdialer.android.core.CallInput
import com.pdialer.android.core.CallJudge
import com.pdialer.android.core.Decision
import com.pdialer.android.core.Numbers
import com.pdialer.android.data.AppPrefs
import com.pdialer.android.data.RuleDb

/** Turns a platform Call.Details into a Decision, and records blocked calls. */
object CallDirector {

    /** The caller number as delivered, or null when presentation is not allowed. */
    fun rawNumber(details: Call.Details): String? {
        if (details.handlePresentation != TelecomManager.PRESENTATION_ALLOWED) return null
        val handle = details.handle ?: return null
        if (handle.scheme != "tel" && handle.scheme != "sip") return null
        return handle.schemeSpecificPart?.substringBefore(';')?.substringBefore('?')
    }

    fun isContact(context: Context, details: Call.Details): Boolean {
        if (!details.contactDisplayName.isNullOrBlank()) return true
        return ContactLookup.isContact(context, rawNumber(details))
    }

    fun judge(context: Context, details: Call.Details): Decision {
        val raw = rawNumber(details)
        val input = CallInput(
            number = Numbers.normalize(raw),
            presentationAllowed = details.handlePresentation == TelecomManager.PRESENTATION_ALLOWED,
            isContact = isContact(context, details),
            verification = details.callerNumberVerificationStatus,
        )
        return CallJudge.decide(input, AppPrefs(context).settings(), RuleDb.get(context).rules())
    }

    /** Stores a blocked call and shows a quiet notification about it. */
    fun recordBlocked(context: Context, details: Call.Details, decision: Decision) {
        val raw = rawNumber(details)
        val name = details.contactDisplayName?.takeIf { it.isNotBlank() } ?: ContactLookup.displayName(context, raw)
        RuleDb.get(context).logEvent(
            number = raw,
            name = name,
            action = decision.action,
            reason = decision.reason,
            ruleId = decision.ruleId,
            verification = details.callerNumberVerificationStatus,
        )
        Notifications.notifyBlocked(context, raw, name, decision.reason)
    }

    /** Convenience for the in-call service. */
    fun describe(call: Call): String = call.details.handle?.schemeSpecificPart.orEmpty()
}
