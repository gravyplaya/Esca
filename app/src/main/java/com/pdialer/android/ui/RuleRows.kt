package com.pdialer.android.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.pdialer.android.R
import com.pdialer.android.core.Patterns
import com.pdialer.android.core.Rule
import com.pdialer.android.data.RuleDb
import com.pdialer.android.databinding.RowRuleBinding

/**
 * Draws rules as ordinary rows inside a plain vertical layout. The list lives on a scrolling
 * page, where a RecyclerView of unknown height did not reliably grow for a new row.
 * Returns the last row so the caller can scroll a newly added rule into view.
 */
object RuleRows {
    fun fill(container: ViewGroup, rules: List<Rule>): View? {
        val inflater = LayoutInflater.from(container.context)
        // Keep the existing rows when only their state changed, so a switch keeps its animation.
        if (container.childCount != rules.size) {
            container.removeAllViews()
            rules.forEach { container.addView(RowRuleBinding.inflate(inflater, container, false).root) }
        }
        var last: View? = null
        rules.forEachIndexed { index, rule ->
            val root = container.getChildAt(index)
            bind(RowRuleBinding.bind(root), rule)
            last = root
        }
        return last
    }

    private fun bind(b: RowRuleBinding, rule: Rule) {
        val ctx = b.root.context
        b.pattern.text = rule.pattern
        b.label.text = listOfNotNull(rule.label.takeIf { it.isNotBlank() }, Patterns.describe(rule.pattern)).joinToString(" · ")
        b.swEnabled.setOnCheckedChangeListener(null)
        b.swEnabled.isChecked = rule.enabled
        b.swEnabled.setOnCheckedChangeListener { _, on -> RuleDb.get(ctx).setRuleEnabled(rule.id, on) }
        b.btnDelete.setOnClickListener {
            MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.rules_delete)
                .setMessage(rule.pattern)
                .setPositiveButton(R.string.rules_delete) { _, _ -> RuleDb.get(ctx).deleteRule(rule.id) }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }
}
