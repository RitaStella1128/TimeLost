package app.rei.timelost

import android.content.Context
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * v1.4: user-set daily cap and per-day total history (for pattern K).
 * Prefs file "settings": `daily_cap_minutes` (Int, absent = unset) and `total_<yyyy-MM-dd>` (Long ms).
 */
object CapStore {

    private const val PREFS = "settings"
    private const val KEY_CAP = "daily_cap_minutes"
    private const val TOTAL_PREFIX = "total_"
    private const val HISTORY_DAYS = 14L

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Cap in minutes, or null when unset (absent or negative). */
    fun capMinutes(context: Context): Int? =
        prefs(context).getInt(KEY_CAP, -1).takeIf { it >= 0 }

    fun setCap(context: Context, minutes: Int) {
        prefs(context).edit().putInt(KEY_CAP, minutes.coerceAtLeast(0)).apply()
    }

    fun clearCap(context: Context) {
        prefs(context).edit().remove(KEY_CAP).apply()
    }

    /** Compact cap text: 300 -> "5h", 330 -> "5h 30m", 305 -> "5h 05m", 45 -> "45m", 0 -> "0m". */
    fun formatCompact(minutes: Int): String {
        val m = minutes.coerceAtLeast(0)
        val hours = m / 60
        val rest = m % 60
        return when {
            hours == 0 -> "${rest}m"
            rest == 0 -> "${hours}h"
            else -> "${hours}h ${String.format(Locale.US, "%02d", rest)}m"
        }
    }

    private fun totalKey(date: LocalDate) = TOTAL_PREFIX + date.toString() // ISO yyyy-MM-dd

    /**
     * Store today's total as max(existing, [todayMillis]) and prune `total_` keys older than 14 days.
     * Totals only grow intraday, so the max is the best end-of-day approximation.
     */
    fun recordTodayTotal(context: Context, todayMillis: Long) {
        val p = prefs(context)
        val today = LocalDate.now()
        val key = totalKey(today)
        val edit = p.edit()
        val existing = p.getLong(key, -1L)
        if (todayMillis > existing) edit.putLong(key, todayMillis)
        val cutoff = today.minusDays(HISTORY_DAYS)
        for (k in p.all.keys) {
            if (!k.startsWith(TOTAL_PREFIX)) continue
            val date = try {
                LocalDate.parse(k.removePrefix(TOTAL_PREFIX))
            } catch (e: DateTimeParseException) {
                null
            }
            if (date == null || date.isBefore(cutoff)) edit.remove(k)
        }
        edit.apply()
    }

    private fun storedTotal(context: Context, date: LocalDate): Long? =
        prefs(context).getLong(totalKey(date), -1L).takeIf { it >= 0L }

    /** Whole minutes, floored (same rounding as UsageRepository.format). */
    fun minutesOf(millis: Long): Long = millis.coerceAtLeast(0L) / 60_000L

    /**
     * Pattern K: (n under-cap days, d counted days) for Monday..today.
     * Past days use stored totals; days without one are excluded. Today always counts in d.
     * Null when d == 0 (guard only).
     */
    fun underCapWeek(context: Context, todayMillis: Long, capMinutes: Int): Pair<Int, Int>? {
        val today = LocalDate.now()
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        var n = 0
        var d = 0
        var day = monday
        while (day.isBefore(today)) {
            storedTotal(context, day)?.let {
                d++
                if (minutesOf(it) <= capMinutes) n++
            }
            day = day.plusDays(1)
        }
        d++
        if (minutesOf(todayMillis) <= capMinutes) n++
        return if (d == 0) null else n to d
    }
}
