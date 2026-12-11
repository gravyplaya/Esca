package com.pdialer.android.core

/**
 * Wildcard pattern matching in the style of Call Control.
 *
 * A pattern is digits plus two wildcards: `*` (any run of digits) and `?` (exactly one digit).
 * Formatting such as "+1", spaces, dashes and brackets is ignored.
 *
 * Matching is prefix based, so "616" means "any number in area code 616".
 * A pattern that starts with `*` matches the END of the number instead, so "*1234" means
 * "any number ending in 1234".
 */
object Patterns {
    private val formatting = "+-() ./".toSet()

    /** Returns the cleaned pattern, or null if it is not a usable pattern. */
    fun sanitize(input: String?): String? {
        if (input == null) return null
        val cleaned = input.trim()
        var stripExplicitCountryCode = false
        var body = cleaned
        if (body.startsWith("+1")) {
            body = body.substring(2)
            stripExplicitCountryCode = true
        }
        val sb = StringBuilder()
        for (c in body) {
            when {
                c in '0'..'9' || c == '*' || c == '?' -> sb.append(c)
                c in formatting -> Unit
                else -> return null
            }
        }
        val pattern = sb.toString()
        if (pattern.none { it in '0'..'9' }) return null

        val literalOnly = pattern.none { it == '*' || it == '?' }
        val isNanpWithCountryCode = literalOnly && pattern.length == 11 && pattern.startsWith("1")
        return when {
            stripExplicitCountryCode && pattern.startsWith("1") -> pattern.substring(1)
            isNanpWithCountryCode -> pattern.substring(1)
            else -> pattern
        }
    }

    /** True when the already-normalised [normalizedNumber] satisfies [pattern]. */
    fun matches(pattern: String, normalizedNumber: String): Boolean {
        val p = sanitize(pattern) ?: return false
        if (normalizedNumber.isEmpty()) return false
        if (p.startsWith("*")) {
            val tail = expand(p.substring(1))
            return Regex("$tail$").containsMatchIn(normalizedNumber)
        }
        // Short patterns (area codes, prefixes) match on prefix. A pattern that pins down a
        // whole number (10+ fixed positions) must match exactly, so 616???1234 never matches
        // a longer number.
        val pinned = p.count { it != '*' }
        val end = if (pinned >= 10) "$" else ""
        return Regex("^${expand(p)}$end").containsMatchIn(normalizedNumber)
    }

    private fun expand(p: String): String {
        val sb = StringBuilder()
        for (c in p) {
            when (c) {
                '*' -> sb.append(".*")
                '?' -> sb.append("\\d")
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    /** Plain-English explanation shown next to the pattern editor. */
    fun describe(pattern: String): String {
        val p = sanitize(pattern) ?: return "Enter digits, * or ?"
        if (p.startsWith("*")) {
            val tail = p.substring(1).replace('?', '\u00B7')
            val note = if (tail.contains('\u00B7')) " (\u00B7 = any one digit)" else ""
            return "Ends with $tail$note"
        }
        val parts = ArrayList<String>()
        var i = 0
        while (i < p.length) {
            when (p[i]) {
                '*' -> { parts.add("any digits"); i++ }
                '?' -> {
                    var n = 0
                    while (i < p.length && p[i] == '?') { n++; i++ }
                    parts.add("any $n digit${if (n == 1) "" else "s"}")
                }
                else -> {
                    val lit = StringBuilder()
                    while (i < p.length && p[i] != '*' && p[i] != '?') { lit.append(p[i]); i++ }
                    parts.add((if (parts.isEmpty()) "starts with " else "") + lit.toString())
                }
            }
        }
        return parts.joinToString(", then ").replaceFirstChar { it.titlecase() }
    }
}
