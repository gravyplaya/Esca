package com.pdialer.android.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.pdialer.android.core.CallAction
import com.pdialer.android.core.Patterns
import com.pdialer.android.core.Rule
import com.pdialer.android.core.RuleList

data class CallEvent(
    val id: Long,
    val number: String?,
    val name: String?,
    val timestamp: Long,
    val action: CallAction,
    val reason: String,
    val ruleId: Long?,
    val verification: Int,
)

/** Stores rules and a log of blocked calls. Deliberately a small hand-written store: no ORM needed. */
class RuleDb private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "pdialer.db", null, VERSION) {

    companion object {
        private const val VERSION = 1

        @Volatile
        private var instance: RuleDb? = null

        fun get(context: Context): RuleDb = instance ?: synchronized(this) {
            instance ?: RuleDb(context).also { instance = it }
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE rules (id INTEGER PRIMARY KEY AUTOINCREMENT, list TEXT NOT NULL, " +
                "pattern TEXT NOT NULL, action TEXT NOT NULL, label TEXT NOT NULL DEFAULT '', " +
                "enabled INTEGER NOT NULL DEFAULT 1, created INTEGER NOT NULL)"
        )
        db.execSQL(
            "CREATE TABLE events (id INTEGER PRIMARY KEY AUTOINCREMENT, number TEXT, name TEXT, " +
                "timestamp INTEGER NOT NULL, action TEXT NOT NULL, reason TEXT NOT NULL, " +
                "rule_id INTEGER, verification INTEGER NOT NULL DEFAULT 0)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    // ---- rules -----------------------------------------------------------------

    fun rules(): List<Rule> {
        val out = ArrayList<Rule>()
        readableDatabase.query("rules", null, null, null, null, null, "created ASC").use { c ->
            while (c.moveToNext()) out.add(readRule(c))
        }
        return out
    }

    fun addRule(list: RuleList, pattern: String, action: CallAction, label: String): Long {
        val cv = ContentValues().apply {
            put("list", list.name)
            put("pattern", Patterns.sanitize(pattern))
            put("action", action.name)
            put("label", label.trim())
            put("enabled", 1)
            put("created", System.currentTimeMillis())
        }
        return writableDatabase.insert("rules", null, cv).also { notifyRulesChanged() }
    }

    fun setRuleEnabled(id: Long, enabled: Boolean) {
        writableDatabase.update("rules", ContentValues().apply { put("enabled", if (enabled) 1 else 0) }, "id=?", arrayOf(id.toString()))
        notifyRulesChanged()
    }

    fun deleteRule(id: Long) {
        writableDatabase.delete("rules", "id=?", arrayOf(id.toString()))
        notifyRulesChanged()
    }

    /** Screens showing rules register here so a rule added anywhere appears everywhere. */
    private val listeners = ArrayList<Runnable>()

    fun addListener(listener: Runnable) {
        listeners.add(listener)
    }

    fun removeListener(listener: Runnable) {
        listeners.remove(listener)
    }

    private fun notifyRulesChanged() {
        listeners.toList().forEach { it.run() }
    }

    /** Rules (any list, enabled) that match a raw phone number. */
    fun rulesMatching(rawNumber: String?): List<Rule> {
        val n = com.pdialer.android.core.Numbers.normalize(rawNumber) ?: return emptyList()
        return rules().filter { it.enabled && Patterns.matches(it.pattern, n) }
    }

    private fun readRule(c: android.database.Cursor): Rule = Rule(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        list = RuleList.valueOf(c.getString(c.getColumnIndexOrThrow("list"))),
        pattern = c.getString(c.getColumnIndexOrThrow("pattern")),
        action = CallAction.valueOf(c.getString(c.getColumnIndexOrThrow("action"))),
        label = c.getString(c.getColumnIndexOrThrow("label")),
        enabled = c.getInt(c.getColumnIndexOrThrow("enabled")) == 1,
    )

    // ---- blocked-call log ------------------------------------------------------

    fun logEvent(number: String?, name: String?, action: CallAction, reason: String, ruleId: Long?, verification: Int) {
        val cv = ContentValues().apply {
            put("number", number)
            put("name", name)
            put("timestamp", System.currentTimeMillis())
            put("action", action.name)
            put("reason", reason)
            put("rule_id", ruleId)
            put("verification", verification)
        }
        writableDatabase.insert("events", null, cv)
    }

    fun events(limit: Int = 500): List<CallEvent> {
        val out = ArrayList<CallEvent>()
        readableDatabase.query("events", null, null, null, null, null, "timestamp DESC", limit.toString()).use { c ->
            while (c.moveToNext()) {
                out.add(
                    CallEvent(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        number = c.getString(c.getColumnIndexOrThrow("number")),
                        name = c.getString(c.getColumnIndexOrThrow("name")),
                        timestamp = c.getLong(c.getColumnIndexOrThrow("timestamp")),
                        action = CallAction.valueOf(c.getString(c.getColumnIndexOrThrow("action"))),
                        reason = c.getString(c.getColumnIndexOrThrow("reason")),
                        ruleId = if (c.isNull(c.getColumnIndexOrThrow("rule_id"))) null else c.getLong(c.getColumnIndexOrThrow("rule_id")),
                        verification = c.getInt(c.getColumnIndexOrThrow("verification")),
                    )
                )
            }
        }
        return out
    }
}
