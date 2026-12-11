package com.pdialer.android.core

/** Normalises phone numbers for matching and display. */
object Numbers {
    private const val NANP_LENGTH = 10

    /**
     * Reduces a number to bare digits. North American numbers lose the leading country
     * code so that an area-code rule like "616" matches "+1 (616) 555-1234".
     */
    fun normalize(raw: String?): String? {
        if (raw == null) return null
        val digits = StringBuilder()
        for (c in raw) if (c in '0'..'9') digits.append(c)
        if (digits.isEmpty()) return null
        if (digits.length == NANP_LENGTH + 1 && digits[0] == '1') return digits.substring(1)
        return digits.toString()
    }

    /** Human-friendly form for display. */
    fun formatForDisplay(raw: String?): String {
        val n = normalize(raw) ?: return raw?.trim().orEmpty()
        return when {
            n.length == NANP_LENGTH -> "(${n.substring(0, 3)}) ${n.substring(3, 6)}-${n.substring(6)}"
            n.length > NANP_LENGTH -> "+$n"
            else -> n
        }
    }
}
