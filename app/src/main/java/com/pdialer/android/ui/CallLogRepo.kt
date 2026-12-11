package com.pdialer.android.ui

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import android.text.format.DateUtils
import androidx.core.content.ContextCompat
import com.pdialer.android.R
import com.pdialer.android.core.CallAction
import com.pdialer.android.core.Numbers
import com.pdialer.android.core.Rule
import com.pdialer.android.core.RuleList
import com.pdialer.android.data.CallEvent
import com.pdialer.android.data.RuleDb

/** Narrows the Recents list. */
enum class CallFilter { ALL, BLOCKED, MISSED, CONTACTS }

data class CallRow(
    val number: String?,
    val name: String?,
    val date: Long,
    val type: Int,
    val duration: Long,
    val event: CallEvent?,
    val blockRule: Rule?,
    val allowRule: Rule?,
)

/** Merges the system call log with PDialer's own blocked-call log. */
object CallLogRepo {
    const val INCOMING = CallLog.Calls.INCOMING_TYPE
    const val OUTGOING = CallLog.Calls.OUTGOING_TYPE
    const val MISSED = CallLog.Calls.MISSED_TYPE
    /** Call-log rows for calls the user declined. The SDK has no public name for this value. */
    const val REJECTED = 5

    /** How far back the Recents list goes. */
    const val RECENT_WINDOW_MS: Long = 7L * 24 * 60 * 60 * 1000

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED

    /** Calls from the last [RECENT_WINDOW_MS] only. */
    fun load(context: Context, filter: CallFilter): List<CallRow> {
        val db = RuleDb.get(context)
        val events = db.events(1000)
        val rules = db.rules().filter { it.enabled }
        val rows = ArrayList<CallRow>()
        val usedEvents = HashSet<Long>()
        val since = System.currentTimeMillis() - RECENT_WINDOW_MS

        if (hasPermission(context)) {
            val projection = arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.DATE, CallLog.Calls.DURATION, CallLog.Calls.TYPE)
            // Sort order and row limit go through the typed query arguments. Android 17 rejects
            // a raw "LIMIT" inside the sortOrder string with "Invalid token LIMIT".
            val queryArgs = android.os.Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "date DESC")
                putInt(ContentResolver.QUERY_ARG_LIMIT, 400)
            }
            // A provider refusal must never take the app down: fall back to PDialer's own log.
            try {
                context.contentResolver.query(CallLog.Calls.CONTENT_URI, projection, queryArgs, null)?.use { c ->
                    while (c.moveToNext()) {
                        val raw = c.getString(0)
                        val date = c.getLong(2)
                        if (date < since) break
                        val key = Numbers.normalize(raw)
                        val event = events.firstOrNull {
                            it.id !in usedEvents && it.number != null && Numbers.normalize(it.number) == key && kotlin.math.abs(it.timestamp - date) < 120_000
                        }
                        event?.let { usedEvents.add(it.id) }
                        var name = c.getString(1)?.takeIf { it.isNotBlank() }
                        if (name == null && raw != null) name = com.pdialer.android.call.ContactLookup.displayName(context, raw)
                        rows += makeRow(context, raw, name, date, c.getInt(4), c.getLong(3), event, rules)
                    }
                }
            } catch (e: Exception) {
                android.util.Log.w("CallLogRepo", "Could not read the system call log", e)
            }
        }

        for (e in events) {
            if (e.id in usedEvents || e.timestamp < since) continue
            rows += makeRow(context, e.number, e.name, e.timestamp, INCOMING, 0, e, rules)
        }

        val filtered = when (filter) {
            CallFilter.ALL -> rows
            CallFilter.BLOCKED -> rows.filter { it.event != null }
            CallFilter.MISSED -> rows.filter { it.type == MISSED }
            // Calls with a contact's name, meaning the caller is someone in the contacts.
            CallFilter.CONTACTS -> rows.filter { !it.name.isNullOrBlank() }
        }
        return filtered.filter { it.date >= since }.sortedByDescending { it.date }
    }

    private fun makeRow(context: Context, raw: String?, name: String?, date: Long, type: Int, duration: Long, event: CallEvent?, rules: List<Rule>): CallRow {
        val n = Numbers.normalize(raw)
        val matching = if (n == null) emptyList() else rules.filter { com.pdialer.android.core.Patterns.matches(it.pattern, n) }
        return CallRow(
            number = raw,
            name = name,
            date = date,
            type = type,
            duration = duration,
            event = event,
            blockRule = matching.firstOrNull { it.list == RuleList.BLOCK },
            allowRule = matching.firstOrNull { it.list == RuleList.ALLOW },
        )
    }

    fun typeLabel(context: Context, row: CallRow): String = when {
        row.event != null && row.event.action == CallAction.HANG_UP -> context.getString(R.string.call_blocked_hangup)
        row.event != null -> context.getString(R.string.call_blocked_reject)
        row.type == OUTGOING -> context.getString(R.string.call_outgoing)
        row.type == REJECTED -> context.getString(R.string.call_blocked_reject)
        row.type == MISSED -> context.getString(R.string.call_missed)
        else -> context.getString(R.string.call_incoming)
    }

    fun whenText(context: Context, date: Long): String =
        DateUtils.getRelativeTimeSpanString(date, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
}
