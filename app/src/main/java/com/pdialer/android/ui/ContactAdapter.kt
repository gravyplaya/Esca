package com.pdialer.android.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.ChipGroup
import com.pdialer.android.R
import com.pdialer.android.core.Numbers
import com.pdialer.android.databinding.RowCallBinding
import com.pdialer.android.databinding.RowHeaderRecentsBinding
import com.pdialer.android.databinding.RowMessageBinding

/** One line of the Contacts page. The page has three tabs; each tab is a list of these. */
sealed class ContactRow {
    /** The All / Blocked / Missed / Contacts filters above the Recents list. */
    object RecentsHeader : ContactRow()
    data class Message(val text: String) : ContactRow()
    data class Person(val contact: ContactEntry) : ContactRow()
    data class Call(val call: CallRow) : ContactRow()
}

class ContactAdapter(
    private val onCallContact: (ContactEntry) -> Unit,
    private val onCallRow: (CallRow) -> Unit,
    private val onFilter: (CallFilter) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private var rows: List<ContactRow> = emptyList()
    private var filter: CallFilter = CallFilter.ALL

    fun submit(list: List<ContactRow>, filter: CallFilter) {
        this.filter = filter
        // These lists are short; redrawing in full keeps every tab and filter in step.
        rows = list
        notifyDataSetChanged()
    }

    override fun getItemViewType(position: Int): Int = when (rows[position]) {
        is ContactRow.RecentsHeader -> 1
        is ContactRow.Message -> 2
        is ContactRow.Person, is ContactRow.Call -> 3
    }

    override fun getItemCount(): Int = rows.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            1 -> RecentsHeaderVH(RowHeaderRecentsBinding.inflate(inflater, parent, false))
            2 -> MessageVH(RowMessageBinding.inflate(inflater, parent, false))
            else -> RowVH(RowCallBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val ctx = holder.itemView.context
        when (val row = rows[position]) {
            is ContactRow.Message -> (holder as MessageVH).b.message.text = row.text
            is ContactRow.RecentsHeader -> (holder as RecentsHeaderVH).bind(filter, onFilter)
            is ContactRow.Person -> (holder as RowVH).bindPerson(row.contact, ctx, onCallContact)
            is ContactRow.Call -> (holder as RowVH).bindCall(row.call, ctx, onCallRow)
        }
    }

    class MessageVH(val b: RowMessageBinding) : RecyclerView.ViewHolder(b.root)

    class RecentsHeaderVH(val b: RowHeaderRecentsBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(filter: CallFilter, onFilter: (CallFilter) -> Unit) {
            val group: ChipGroup = b.filters
            group.setOnCheckedStateChangeListener(null)
            group.check(
                when (filter) {
                    CallFilter.BLOCKED -> R.id.chip_blocked
                    CallFilter.MISSED -> R.id.chip_missed
                    CallFilter.CONTACTS -> R.id.chip_contacts
                    else -> R.id.chip_all
                },
            )
            group.setOnCheckedStateChangeListener { _, checked ->
                onFilter(
                    when (checked.firstOrNull()) {
                        R.id.chip_blocked -> CallFilter.BLOCKED
                        R.id.chip_missed -> CallFilter.MISSED
                        R.id.chip_contacts -> CallFilter.CONTACTS
                        else -> CallFilter.ALL
                    },
                )
            }
        }
    }

    /** A person or a recent call. Both use the same row layout. */
    class RowVH(val b: RowCallBinding) : RecyclerView.ViewHolder(b.root) {
        fun bindPerson(contact: ContactEntry, ctx: android.content.Context, onCall: (ContactEntry) -> Unit) {
            val name = contact.name.ifBlank { Numbers.formatForDisplay(contact.numbers.first()) }
            b.title.text = name
            b.subtitle.text = if (contact.numbers.size == 1) Numbers.formatForDisplay(contact.numbers.first())
            else contact.numbers.joinToString("  ·  ") { Numbers.formatForDisplay(it) }
            b.avatarText.text = (name.firstOrNull { it.isLetter() } ?: name.firstOrNull() ?: '?').toString().uppercase()
            b.reason.visibility = View.GONE
            b.status.visibility = View.GONE
            b.root.setOnClickListener { onCall(contact) }
        }

        fun bindCall(row: CallRow, ctx: android.content.Context, onCall: (CallRow) -> Unit) {
            val number = row.number?.let { Numbers.formatForDisplay(it) }
            val title = row.name?.takeIf { it.isNotBlank() } ?: number ?: ctx.getString(R.string.call_private_number)
            b.title.text = title
            b.avatarText.text = (row.name?.firstOrNull { it.isLetter() } ?: title.firstOrNull { it.isDigit() } ?: '#').toString().uppercase()

            var subtitle = "${CallLogRepo.typeLabel(ctx, row)} · ${CallLogRepo.whenText(ctx, row.date)}"
            if (row.duration > 0 && row.event == null) {
                subtitle += " · ${row.duration / 60}:${(row.duration % 60).toString().padStart(2, '0')}"
            }
            b.subtitle.text = subtitle

            if (row.event != null) {
                b.reason.text = row.event.reason
                b.reason.visibility = View.VISIBLE
            } else {
                b.reason.visibility = View.GONE
            }

            when {
                row.event != null -> status(ctx.getString(R.string.call_blocked), R.color.blocked_red)
                row.blockRule != null -> status(ctx.getString(R.string.call_blocked_by_rule), R.color.spam_amber)
                row.allowRule != null -> status(ctx.getString(R.string.call_blocked_allowed), R.color.verified_green)
                else -> b.status.visibility = View.GONE
            }
            b.root.setOnClickListener { onCall(row) }
        }

        private fun status(text: String, color: Int) {
            b.status.text = text
            b.status.setTextColor(ContextCompat.getColor(b.root.context, color))
            b.status.visibility = View.VISIBLE
        }
    }
}
