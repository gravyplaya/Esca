package com.pdialer.android.ui

import android.graphics.Rect
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import androidx.core.content.ContextCompat
import androidx.core.view.doOnNextLayout
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.pdialer.android.R
import com.pdialer.android.core.CallAction
import com.pdialer.android.core.CallInput
import com.pdialer.android.core.CallJudge
import com.pdialer.android.core.Numbers
import com.pdialer.android.core.Patterns
import com.pdialer.android.core.RuleList
import com.pdialer.android.core.Verification
import com.pdialer.android.data.AppPrefs
import com.pdialer.android.data.RuleDb
import com.pdialer.android.databinding.DialogRuleBinding
import com.pdialer.android.databinding.RowSwitchBinding
import com.pdialer.android.databinding.ViewRulesBinding

/**
 * Spam protection controls: switches, block and allow rules, and a pattern tester.
 * Shown at the top of the Settings page. Call [attach] once the view exists and [release] when
 * it is gone.
 */
class RulesSection(private val owner: Fragment, private val v: ViewRulesBinding) {
    private val ctx get() = v.root.context
    private val prefs by lazy { AppPrefs(ctx.applicationContext) }
    private var released = false

    /** Rules can be added or removed anywhere (this page, the contacts list, a call). */
    private val ruleListener = Runnable { v.root.post { refreshLists() } }

    fun attach() {
        bindSwitches()

        v.rgAction.check(if (prefs.spamAction == CallAction.REJECT) R.id.rb_reject else R.id.rb_hangup)
        v.rgAction.setOnCheckedChangeListener { _, _ ->
            prefs.spamAction = if (v.rbReject.isChecked) CallAction.REJECT else CallAction.HANG_UP
            refreshLists()
        }

        RuleDb.get(ctx).addListener(ruleListener)
        v.btnAddBlock.setOnClickListener { showRuleDialog(RuleList.BLOCK) }
        v.btnAddAllow.setOnClickListener { showRuleDialog(RuleList.ALLOW) }
        v.btnTest.setOnClickListener { runTest() }
        v.inputTest.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = runTest()
        })
        refresh()
    }

    /** Stops listening. Safe to call more than once. */
    fun release() {
        if (released) return
        released = true
        RuleDb.get(ctx).removeListener(ruleListener)
    }

    fun refresh() {
        if (released) return
        bindSwitches()
        refreshLists()
    }

    private fun bindSwitches() {
        bindSwitch(v.rowMaster, R.string.rules_master, R.string.rules_master_sub) { prefs.protectionEnabled }
        bindSwitch(v.rowUnknown, R.string.rules_unknown, R.string.rules_unknown_sub) { prefs.blockUnknown }
        bindSwitch(v.rowUnverified, R.string.rules_unverified, R.string.rules_unverified_sub) { prefs.blockUnverified }
        bindSwitch(v.rowAllowlist, R.string.rules_allowlist, R.string.rules_allowlist_sub) { prefs.allowlistMode }
    }

    private fun bindSwitch(row: RowSwitchBinding, title: Int, sub: Int, get: () -> Boolean) {
        row.title.setText(title)
        row.subtitle.setText(sub)
        row.switchWidget.setOnCheckedChangeListener(null)
        row.switchWidget.isChecked = get()
        row.switchWidget.setOnCheckedChangeListener { _, value ->
            when (title) {
                R.string.rules_master -> prefs.protectionEnabled = value
                R.string.rules_unknown -> prefs.blockUnknown = value
                R.string.rules_unverified -> prefs.blockUnverified = value
                else -> prefs.allowlistMode = value
            }
            refreshLists()
        }
    }

    /** Reads the rules from storage and redraws both lists. */
    private fun refreshLists() {
        if (released) return
        val rules = RuleDb.get(ctx).rules()
        draw(rules)
        runTest()
    }

    /** Redraws both lists from [rules] and returns the last row of the given list. */
    private fun draw(rules: List<com.pdialer.android.core.Rule>): Map<RuleList, View?> {
        val blocks = rules.filter { it.list == RuleList.BLOCK }
        val allows = rules.filter { it.list == RuleList.ALLOW }
        val lastBlock = RuleRows.fill(v.listBlock, blocks)
        val lastAllow = RuleRows.fill(v.listAllow, allows)
        v.emptyBlock.visibility = if (blocks.isEmpty()) View.VISIBLE else View.GONE
        v.emptyAllow.visibility = if (allows.isEmpty()) View.VISIBLE else View.GONE
        return mapOf(RuleList.BLOCK to lastBlock, RuleList.ALLOW to lastAllow)
    }

    private fun showRuleDialog(list: RuleList) {
        val d = DialogRuleBinding.inflate(LayoutInflater.from(ctx))
        d.rgAction.visibility = if (list == RuleList.BLOCK) View.VISIBLE else View.GONE
        d.inputPattern.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                d.preview.text = s?.toString()?.let { Patterns.describe(it) } ?: ""
            }
        })
        val dialog = MaterialAlertDialogBuilder(ctx)
            .setTitle(if (list == RuleList.BLOCK) R.string.rules_add_block else R.string.rules_add_allow)
            .setView(d.root)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN,
        )
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val pattern = Patterns.sanitize(d.inputPattern.text?.toString())
                if (pattern == null) {
                    d.tilPattern.error = ctx.getString(R.string.rules_test_invalid)
                    return@setOnClickListener
                }
                val action = if (d.rbReject.isChecked) CallAction.REJECT else CallAction.HANG_UP
                RuleDb.get(ctx).addRule(list, pattern, action, d.inputLabel.text?.toString().orEmpty())
                dialog.dismiss()
                // Draw the rule now, then bring it into view and say so, so the result is never
                // in doubt when the list runs past the bottom of the screen.
                val lastRow = draw(RuleDb.get(ctx).rules())[list]
                lastRow?.doOnNextLayout { row ->
                    row.requestRectangleOnScreen(Rect(0, 0, row.width, row.height), false)
                }
                Snackbar.make(v.root, ctx.getString(R.string.rules_added, pattern), Snackbar.LENGTH_SHORT).show()
            }
        }
        dialog.show()
    }

    private fun runTest() {
        if (released) return
        val normalized = Numbers.normalize(v.inputTest.text?.toString())
        if (normalized == null) {
            v.testResult.text = ctx.getString(R.string.rules_test_note)
            v.testResult.setTextColor(
                ContextCompat.getColor(ctx, com.google.android.material.R.color.material_on_surface_emphasis_medium),
            )
            return
        }
        val decision = CallJudge.decide(
            CallInput(normalized, presentationAllowed = true, isContact = false, verification = Verification.NOT_VERIFIED),
            prefs.settings(),
            RuleDb.get(ctx).rules(),
        )
        val display = Numbers.formatForDisplay(normalized)
        v.testResult.text = if (decision.action == CallAction.ALLOW) {
            ctx.getString(R.string.rules_test_result_allow, display)
        } else {
            val verb = if (decision.action == CallAction.REJECT) ctx.getString(R.string.call_blocked_reject)
            else ctx.getString(R.string.call_blocked_hangup)
            ctx.getString(R.string.rules_test_result_block, display, verb, decision.reason)
        }
        val color = if (decision.action == CallAction.ALLOW) R.color.verified_green else R.color.blocked_red
        v.testResult.setTextColor(ContextCompat.getColor(ctx, color))
    }
}
