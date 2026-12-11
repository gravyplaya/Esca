package com.pdialer.android.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.pdialer.android.R
import com.pdialer.android.core.CallAction
import com.pdialer.android.core.Numbers
import com.pdialer.android.core.Patterns
import com.pdialer.android.core.Rule
import com.pdialer.android.core.RuleList
import com.pdialer.android.data.AppPrefs
import com.pdialer.android.data.RuleDb

/** Actions offered on a recent call: block, mark as spam, allow, unblock, call back, copy. */
object CallActions {
    fun show(fragment: Fragment, row: CallRow) {
        val ctx = fragment.requireContext()
        val raw = row.number
        val number = raw?.let { Numbers.formatForDisplay(it) }
        val db = RuleDb.get(ctx)
        val prefs = AppPrefs(ctx)
        val options = ArrayList<Pair<Int, () -> Unit>>()

        if (raw != null) {
            options += R.string.action_call_back to { MainActivity.dial(fragment, raw) }
            options += R.string.action_block to {
                db.addRule(RuleList.BLOCK, raw, prefs.spamAction, "Blocked manually")
                done(fragment, ctx.getString(R.string.msg_blocked, actionWord(ctx, prefs.spamAction)), row)
            }
            options += R.string.action_mark_spam to {
                db.addRule(RuleList.BLOCK, raw, prefs.spamAction, "Reported as spam")
                done(fragment, ctx.getString(R.string.msg_blocked, actionWord(ctx, prefs.spamAction)), row)
            }
        }

        val rules = if (raw != null) db.rulesMatching(raw) else emptyList()
        val blocking = rules.filter { it.list == RuleList.BLOCK }
        if (blocking.isNotEmpty()) {
            options += R.string.action_unblock to {
                blocking.forEach { db.deleteRule(it.id) }
                done(fragment, ctx.getString(R.string.msg_unblocked), row)
            }
        }
        if (raw != null) {
            options += R.string.action_allow to {
                db.addRule(RuleList.ALLOW, raw, CallAction.ALLOW, "Allowed manually")
                done(fragment, ctx.getString(R.string.msg_allowed), row)
            }
            options += R.string.action_copy to {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("phone", raw))
                Snackbar.make(fragment.requireView(), R.string.action_done, Snackbar.LENGTH_SHORT).show()
            }
        }

        MaterialAlertDialogBuilder(ctx)
            .setTitle(row.name?.takeIf { it.isNotBlank() } ?: number ?: ctx.getString(R.string.call_private_number))
            .setItems(options.map { ctx.getString(it.first) }.toTypedArray()) { _, which -> options[which].second() }
            .show()
    }

    private fun actionWord(ctx: Context, action: CallAction): String = when (action) {
        CallAction.HANG_UP -> ctx.getString(R.string.rules_action_hangup).lowercase()
        CallAction.REJECT -> ctx.getString(R.string.rules_action_reject).lowercase()
        CallAction.ALLOW -> ""
    }

    private fun done(fragment: Fragment, message: String, @Suppress("UNUSED_PARAMETER") row: CallRow) {
        Snackbar.make(fragment.requireView(), message, Snackbar.LENGTH_SHORT).show()
        (fragment as? ContactsFragment)?.reload()
    }

    /** Human-readable rule text for lists. */
    fun describeRule(ctx: Context, rule: Rule): String {
        val action = when (rule.action) {
            CallAction.HANG_UP -> ctx.getString(R.string.rules_action_hangup)
            CallAction.REJECT -> ctx.getString(R.string.rules_action_reject)
            CallAction.ALLOW -> ctx.getString(R.string.call_blocked_allowed)
        }
        val label = rule.label.takeIf { it.isNotBlank() }
        return listOfNotNull(label, Patterns.describe(rule.pattern), action).joinToString(" · ")
    }
}
