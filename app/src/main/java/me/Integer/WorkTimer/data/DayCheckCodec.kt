package me.Integer.WorkTimer.data

import java.time.LocalDate

/**
 * Pure-Kotlin serializer for daily checks and per-day schedule overrides stored in
 * `SharedPreferences`.
 *
 * Resilient to malformed input: corrupted entries are skipped individually and both maps are
 * strictly bounded so storage stays compact and deterministic.
 */
object DayCheckCodec {

    const val MAX_DAY_CHECKS: Int = 600
    const val MAX_SCHEDULE_OVERRIDES: Int = 400

    private const val ENTRY_SEPARATOR = ","
    private const val PAIR_SEPARATOR = ":"

    private const val CODE_OFFICE = "O"
    private const val CODE_REMOTE = "R"
    private const val CODE_ADD_OFFICE = "+"
    private const val CODE_REMOVE_OFFICE = "-"

    fun encodeChecks(checks: Map<LocalDate, DayCheckType>): String {
        if (checks.isEmpty()) return ""
        return checks.entries
            .sortedBy { it.key }
            .takeLast(MAX_DAY_CHECKS)
            .joinToString(ENTRY_SEPARATOR) { (date, type) ->
                val code = when (type) {
                    DayCheckType.OFFICE -> CODE_OFFICE
                    DayCheckType.REMOTE -> CODE_REMOTE
                }
                "$date$PAIR_SEPARATOR$code"
            }
    }

    fun decodeChecks(raw: String?): Map<LocalDate, DayCheckType> {
        if (raw.isNullOrBlank()) return emptyMap()

        val parsed = ArrayList<Pair<LocalDate, DayCheckType>>()
        for (token in raw.split(ENTRY_SEPARATOR)) {
            val trimmed = token.trim()
            val sepIndex = trimmed.indexOf(PAIR_SEPARATOR)
            if (sepIndex <= 0 || sepIndex >= trimmed.length - 1) continue

            val date = runCatching { LocalDate.parse(trimmed.substring(0, sepIndex)) }.getOrNull()
                ?: continue
            val type = when (trimmed.substring(sepIndex + 1)) {
                CODE_OFFICE -> DayCheckType.OFFICE
                CODE_REMOTE -> DayCheckType.REMOTE
                else -> null
            } ?: continue

            parsed.add(date to type)
        }

        val bounded = parsed.sortedBy { it.first }.takeLast(MAX_DAY_CHECKS)
        val map = LinkedHashMap<LocalDate, DayCheckType>(bounded.size)
        for ((date, type) in bounded) {
            map[date] = type
        }
        return map
    }

    fun encodeOverrides(overrides: Map<LocalDate, ScheduleOverride>): String {
        if (overrides.isEmpty()) return ""
        return overrides.entries
            .sortedBy { it.key }
            .takeLast(MAX_SCHEDULE_OVERRIDES)
            .joinToString(ENTRY_SEPARATOR) { (date, override) ->
                val code = when (override) {
                    ScheduleOverride.ADD_OFFICE -> CODE_ADD_OFFICE
                    ScheduleOverride.REMOVE_OFFICE -> CODE_REMOVE_OFFICE
                }
                "$date$PAIR_SEPARATOR$code"
            }
    }

    fun decodeOverrides(raw: String?): Map<LocalDate, ScheduleOverride> {
        if (raw.isNullOrBlank()) return emptyMap()

        val parsed = ArrayList<Pair<LocalDate, ScheduleOverride>>()
        for (token in raw.split(ENTRY_SEPARATOR)) {
            val trimmed = token.trim()
            val sepIndex = trimmed.indexOf(PAIR_SEPARATOR)
            if (sepIndex <= 0 || sepIndex >= trimmed.length - 1) continue

            val date = runCatching { LocalDate.parse(trimmed.substring(0, sepIndex)) }.getOrNull()
                ?: continue
            val override = when (trimmed.substring(sepIndex + 1)) {
                CODE_ADD_OFFICE -> ScheduleOverride.ADD_OFFICE
                CODE_REMOVE_OFFICE -> ScheduleOverride.REMOVE_OFFICE
                else -> null
            } ?: continue

            parsed.add(date to override)
        }

        val bounded = parsed.sortedBy { it.first }.takeLast(MAX_SCHEDULE_OVERRIDES)
        val map = LinkedHashMap<LocalDate, ScheduleOverride>(bounded.size)
        for ((date, override) in bounded) {
            map[date] = override
        }
        return map
    }
}
