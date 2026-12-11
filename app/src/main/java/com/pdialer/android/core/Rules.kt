package com.pdialer.android.core

/** Carries the STIR/SHAKEN verdict exactly as android.telecom.Connection defines it. */
object Verification {
    const val NOT_VERIFIED = 0
    const val PASSED = 1
    const val FAILED = 2
}

/** What should happen to a call. HANG_UP answers and drops the line so voicemail never engages. */
enum class CallAction { ALLOW, HANG_UP, REJECT }

enum class RuleList { BLOCK, ALLOW }

enum class DecisionSource { NONE, RULE, ALLOW_RULE, ALLOWLIST, UNKNOWN_NUMBER, VERIFICATION }

data class Rule(
    val id: Long,
    val list: RuleList,
    val pattern: String,
    val action: CallAction,
    val label: String,
    val enabled: Boolean,
)

data class CallInput(
    /** Normalised digits, or null when the caller withheld / has no number. */
    val number: String?,
    val presentationAllowed: Boolean,
    val isContact: Boolean,
    val verification: Int,
)

data class SpamSettings(
    val protectionEnabled: Boolean = true,
    val blockUnknown: Boolean = false,
    val blockUnverified: Boolean = false,
    val allowlistMode: Boolean = false,
    val spamAction: CallAction = CallAction.HANG_UP,
)

data class Decision(
    val action: CallAction,
    val source: DecisionSource = DecisionSource.NONE,
    val reason: String = "",
    val ruleId: Long? = null,
)

/**
 * The single place that decides what happens to an incoming call.
 * Both the call-screening service and the in-call service consult it, so they never disagree.
 */
object CallJudge {

    fun decide(input: CallInput, settings: SpamSettings, rules: List<Rule>): Decision {
        if (!settings.protectionEnabled) return Decision(CallAction.ALLOW)

        // Saved contacts always ring, whatever the rules say.
        if (input.isContact) return Decision(CallAction.ALLOW)

        // Private, payphone and unavailable numbers cannot be matched by pattern.
        if (!input.presentationAllowed || input.number == null) {
            return if (settings.blockUnknown) {
                Decision(settings.spamAction, DecisionSource.UNKNOWN_NUMBER, "Private or unknown number")
            } else {
                Decision(CallAction.ALLOW)
            }
        }

        val enabled = rules.filter { it.enabled }
        val number = input.number

        // An allow rule is an explicit override: it beats any block rule.
        enabled.firstOrNull { it.list == RuleList.ALLOW && Patterns.matches(it.pattern, number) }
            ?.let { return Decision(CallAction.ALLOW, DecisionSource.ALLOW_RULE, "", it.id) }

        enabled.firstOrNull { it.list == RuleList.BLOCK && Patterns.matches(it.pattern, number) }
            ?.let { rule ->
                val reason = if (rule.label.isBlank()) "Blocked by rule ${rule.pattern}" else "${rule.label} (${rule.pattern})"
                return Decision(rule.action, DecisionSource.RULE, reason, rule.id)
            }

        if (settings.allowlistMode) {
            return Decision(settings.spamAction, DecisionSource.ALLOWLIST, "Not in your allow list")
        }

        if (settings.blockUnverified && input.verification != Verification.PASSED) {
            val reason = when (input.verification) {
                Verification.FAILED -> "Failed STIR/SHAKEN verification (possibly spoofed number)"
                else -> "Not STIR/SHAKEN verified"
            }
            return Decision(settings.spamAction, DecisionSource.VERIFICATION, reason)
        }

        return Decision(CallAction.ALLOW)
    }

    /** Short label for the in-call UI, or null when the call is allowed. */
    fun warningText(decision: Decision): String? =
        if (decision.action == CallAction.ALLOW) null else decision.reason
}
