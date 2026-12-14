package me.Integer.WorkTimer.data

/**
 * Encodes and decodes the punch list to and from a single `SharedPreferences` string.
 *
 * Deliberately pure Kotlin (no `Context`) so it can be unit tested on the JVM. Decoding is
 * hostile to malformed input: a corrupted or hand-edited preference degrades to a partial or
 * empty list rather than throwing and taking the app down with it.
 */
object PunchCodec {

    /**
     * Hard cap on stored punches.
     *
     * 1000 punches is 500 full enter/leave cycles. The cap bounds the size of the preference
     * string and the cost of every decode, so a long-lived install cannot grow unbounded.
     */
    const val MAX_PUNCHES: Int = 1000

    private const val SEPARATOR = ","

    /**
     * Encodes [timestamps] into a storable string.
     *
     * Only the most recent [MAX_PUNCHES] entries are kept.
     */
    fun encode(timestamps: List<Long>): String {
        if (timestamps.isEmpty()) return ""
        return timestamps.takeLast(MAX_PUNCHES).joinToString(SEPARATOR)
    }

    /**
     * Decodes a stored string back into a sorted list of epoch millis.
     *
     * Returns an empty list for `null`, blank, or wholly malformed input. Unparseable tokens and
     * non-positive timestamps are skipped individually rather than failing the whole decode.
     */
    fun decode(raw: String?): List<Long> {
        if (raw.isNullOrBlank()) return emptyList()

        val decoded = raw.split(SEPARATOR)
            .mapNotNull { token -> token.trim().toLongOrNull() }
            .filter { timestamp -> timestamp > 0L }
            .sorted()

        return if (decoded.size > MAX_PUNCHES) decoded.takeLast(MAX_PUNCHES) else decoded
    }
}
