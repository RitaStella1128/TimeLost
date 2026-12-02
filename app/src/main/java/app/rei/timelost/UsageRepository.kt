package app.rei.timelost

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

object UsageRepository {

    // Rita's fixed daily schedule (local time). Waking-share pattern uses this window.
    private const val WAKE_HOUR = 4
    private const val WAKE_MINUTE = 30
    private const val SLEEP_HOUR = 20
    private const val SLEEP_MINUTE = 45

    /** Packages never reported as "biggest drain". */
    private val EXCLUDED_TOP_APP_PACKAGES = setOf(
        "app.rei.timelost",
        "com.android.systemui",
        "com.sec.android.app.launcher", // Samsung One UI launcher
        "com.android.settings",
        "android",
    )

    private const val TOP_APP_LABEL_MAX = 16

    fun hasUsagePermission(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun usm(context: Context) =
        context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager

    /** Local midnight today in the device's current timezone. */
    private fun startOfToday(): Long = midnight(Calendar.getInstance()).timeInMillis

    private fun midnight(cal: Calendar): Calendar = cal.apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

    private fun todayAt(hour: Int, minute: Int): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /**
     * Foreground ms per package for [start, end), via queryAndAggregateUsageStats with the
     * INTERVAL_DAILY fallback (same approach as v1.0). Null without permission.
     */
    private fun perPackageForRange(context: Context, start: Long, end: Long): Map<String, Long>? {
        if (!hasUsagePermission(context)) return null
        val usm = usm(context)
        return try {
            val aggregate = usm.queryAndAggregateUsageStats(start, end)
            if (!aggregate.isNullOrEmpty()) {
                aggregate.mapValues { it.value.totalTimeInForeground }
            } else {
                usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end)
                    .orEmpty()
                    .groupBy { it.packageName }
                    .mapValues { (_, list) -> list.sumOf { it.totalTimeInForeground } }
            }
        } catch (e: SecurityException) {
            null
        }
    }

    /**
     * Result of one UsageEvents pass over [start, end].
     * [unionMillis]: merged foreground time across all packages (overlaps counted once).
     * [perPackageMillis]: each package's own foreground time (no cross-package merge).
     * [sawAnyEvent]: the event stream contained at least one event of any type.
     */
    private data class EventStats(
        val unionMillis: Long,
        val perPackageMillis: Map<String, Long>,
        val sawAnyEvent: Boolean,
    )

    /**
     * Single-foreground reconstruction from one queryEvents pass (v2.6).
     * At most one package is foreground at a time: ACTIVITY_RESUMED of a different package closes
     * the current one; PAUSED/STOPPED closes it only if it is the current package.
     * SCREEN_NON_INTERACTIVE and DEVICE_SHUTDOWN close the current package.
     * Edge case: if nothing is current, nothing has been emitted yet, and a package's first
     * activity event in range is PAUSED/STOPPED, it counts as foreground since [start].
     * Robust against leaked activities (a RESUMED whose matching PAUSED never arrives), which
     * previously kept a package open until the next screen-off.
     * Timestamps are clamped into [start, end]; a package still current at [end] closes at [end].
     * Null without permission or on SecurityException.
     */
    private fun eventStatsForRange(context: Context, start: Long, end: Long): EventStats? {
        if (!hasUsagePermission(context)) return null
        val empty = EventStats(0L, emptyMap(), false)
        if (end <= start) return empty
        val events = try {
            usm(context).queryEvents(start, end)
        } catch (e: SecurityException) {
            return null
        } ?: return empty

        val intervals = HashMap<String, MutableList<LongRange>>()
        val seenActivityPkgs = HashSet<String>() // packages that had any activity event in range
        var emittedAny = false
        var currentPkg: String? = null
        var currentSince = 0L
        var sawAnyEvent = false

        fun emit(pkg: String, begin: Long, finish: Long) {
            emittedAny = true
            if (finish > begin) intervals.getOrPut(pkg) { ArrayList() }.add(begin..finish)
        }

        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            sawAnyEvent = true
            val pkg = e.packageName ?: continue
            val t = e.timeStamp.coerceIn(start, end)
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    seenActivityPkgs.add(pkg)
                    if (currentPkg != pkg) {
                        currentPkg?.let { emit(it, currentSince, t) }
                        currentPkg = pkg
                        currentSince = t
                    }
                }
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> {
                    val firstForPkg = seenActivityPkgs.add(pkg)
                    if (currentPkg == pkg) {
                        emit(pkg, currentSince, t)
                        currentPkg = null
                    } else if (currentPkg == null && !emittedAny && firstForPkg) {
                        // Already foreground when the range began.
                        emit(pkg, start, t)
                    }
                }
                UsageEvents.Event.SCREEN_NON_INTERACTIVE, UsageEvents.Event.DEVICE_SHUTDOWN -> {
                    currentPkg?.let { emit(it, currentSince, t) }
                    currentPkg = null
                }
                // SCREEN_INTERACTIVE opens nothing by itself.
            }
        }
        currentPkg?.let { emit(it, currentSince, end) }

        val perPackage = intervals.mapValues { (_, list) -> mergedLength(list) }
        val union = mergedLength(intervals.values.flatten())
        return EventStats(union, perPackage, sawAnyEvent)
    }

    /** Total length of the union of [ranges]. */
    private fun mergedLength(ranges: List<LongRange>): Long {
        var total = 0L
        var curStart = Long.MIN_VALUE
        var curEnd = Long.MIN_VALUE
        for (r in ranges.sortedBy { it.first }) {
            if (r.first > curEnd) {
                if (curEnd > curStart) total += curEnd - curStart
                curStart = r.first
                curEnd = r.last
            } else if (r.last > curEnd) {
                curEnd = r.last
            }
        }
        if (curEnd > curStart) total += curEnd - curStart
        return total
    }

    /**
     * Total foreground ms for [start, end], or null without permission.
     * Event-based union (overlapping apps counted once); falls back to the aggregate bucket sum
     * only when the event stream for the range is empty.
     */
    fun totalForRange(context: Context, start: Long, end: Long): Long? {
        val stats = eventStatsForRange(context, start, end) ?: return null
        if (stats.sawAnyEvent) return stats.unionMillis
        if (end <= start) return 0L
        return perPackageForRange(context, start, end)?.values?.sum()
    }

    /** Total foreground time today across all packages in ms, or null without permission. */
    fun todayForegroundMillis(context: Context): Long? =
        totalForRange(context, startOfToday(), System.currentTimeMillis())

    /** Yesterday 00:00 -> today 00:00 (via [totalForRange]). Used only to detect "no usage recorded". */
    fun yesterdayTotal(context: Context): Long? {
        val todayStart = startOfToday()
        val yesterdayStart = midnight(Calendar.getInstance()).apply { add(Calendar.DAY_OF_YEAR, -1) }.timeInMillis
        return totalForRange(context, yesterdayStart, todayStart)
    }

    /** Today 00:00 -> now, event-based union (same method as [yesterdaySameTimeTotal], for a fair diff). */
    fun todaySoFarFromEvents(context: Context): Long? =
        totalForRange(context, startOfToday(), System.currentTimeMillis())

    /** Yesterday 00:00 -> yesterday at the current clock time, event-based union. */
    fun yesterdaySameTimeTotal(context: Context): Long? {
        val start = midnight(Calendar.getInstance()).apply { add(Calendar.DAY_OF_YEAR, -1) }.timeInMillis
        val end = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }.timeInMillis
        return totalForRange(context, start, end)
    }

    /**
     * Monday 00:00 local -> now, as the sum of per-day [totalForRange] calls
     * (each day falls back to aggregates independently; each scan is bounded to one day).
     * Null if any day returns null.
     */
    fun weekTotal(context: Context): Long? {
        val now = System.currentTimeMillis()
        val cal = midnight(Calendar.getInstance())
        // DAY_OF_WEEK: SUNDAY=1 .. SATURDAY=7 -> days since Monday: Mon=0 .. Sun=6
        val daysSinceMonday = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
        cal.add(Calendar.DAY_OF_YEAR, -daysSinceMonday)
        var total = 0L
        var dayStart = cal.timeInMillis
        while (dayStart < now) {
            cal.add(Calendar.DAY_OF_YEAR, 1) // calendar day step, DST-safe
            val dayEnd = cal.timeInMillis
            total += totalForRange(context, dayStart, minOf(dayEnd, now)) ?: return null
            dayStart = dayEnd
        }
        return total
    }

    data class TopApp(val label: String, val millis: Long)

    /** App with the most foreground time today, excluding system/launcher/self; null if none. */
    fun topAppToday(context: Context): TopApp? {
        val start = startOfToday()
        val now = System.currentTimeMillis()
        val stats = eventStatsForRange(context, start, now) ?: return null
        val perPackage = if (stats.sawAnyEvent) {
            stats.perPackageMillis
        } else {
            perPackageForRange(context, start, now) ?: return null
        }
        val (pkg, millis) = perPackage
            .filterKeys { it !in EXCLUDED_TOP_APP_PACKAGES }
            .filterValues { it > 0L }
            .maxByOrNull { it.value } ?: return null
        return TopApp(appLabel(context, pkg).take(TOP_APP_LABEL_MAX), millis)
    }

    /**
     * v2.5 diagnostic breakdown of today's total.
     * [unionMillis]: same value as [todayForegroundMillis].
     * [perPackage]: every package with >0 ms today, sorted descending, no exclusions.
     */
    data class Breakdown(
        val unionMillis: Long,
        val perPackage: List<Pair<String, Long>>,
    )

    /**
     * Today 00:00 -> now from one event pass: union total plus per-package times.
     * Falls back to aggregate buckets (like [topAppToday] / [totalForRange]) when the event
     * stream is empty. Null without permission.
     */
    fun todayBreakdown(context: Context): Breakdown? {
        val start = startOfToday()
        val now = System.currentTimeMillis()
        val stats = eventStatsForRange(context, start, now) ?: return null
        val union: Long
        val perPackage: Map<String, Long>
        if (stats.sawAnyEvent) {
            union = stats.unionMillis
            perPackage = stats.perPackageMillis
        } else {
            perPackage = if (now <= start) emptyMap() else perPackageForRange(context, start, now) ?: return null
            union = perPackage.values.sum()
        }
        val sorted = perPackage
            .filterValues { it > 0L }
            .toList()
            .sortedByDescending { it.second }
        return Breakdown(union, sorted)
    }

    /** Display label for [pkg] (app label, else last package-name segment). */
    fun label(context: Context, pkg: String): String = appLabel(context, pkg)

    private fun appLabel(context: Context, pkg: String): String {
        val fallback = pkg.substringAfterLast('.')
        return try {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString().ifBlank { fallback }
        } catch (e: PackageManager.NameNotFoundException) {
            fallback
        }
    }

    /** Pattern D needs at least this many whole minutes since WAKE. */
    private const val MIN_WAKING_SHARE_MINUTES = 30L

    /**
     * Foreground total for [today WAKE, now] via [totalForRange] (event-based union).
     * Null without permission or when now <= WAKE.
     */
    fun sinceWakeTotal(context: Context, now: Long = System.currentTimeMillis()): Long? {
        val wake = todayAt(WAKE_HOUR, WAKE_MINUTE)
        if (now <= wake) return null
        return totalForRange(context, wake, now)
    }

    /**
     * Share of the time since wake-up that was screen time: round(sinceWakeMillis / elapsed * 100),
     * elapsed = now - WAKE in whole minutes (no upper clamp). Clamped to 100 defensively.
     * Null when now <= WAKE or elapsed < 30 minutes.
     */
    fun wakingSharePercent(sinceWakeMillis: Long, now: Long = System.currentTimeMillis()): Int? {
        val wake = todayAt(WAKE_HOUR, WAKE_MINUTE)
        if (now <= wake) return null
        val elapsedMinutes = (now - wake) / 60_000L
        if (elapsedMinutes < MIN_WAKING_SHARE_MINUTES) return null
        return (sinceWakeMillis.toDouble() / (elapsedMinutes * 60_000L) * 100).roundToInt().coerceAtMost(100)
    }

    /**
     * Per-activity foreground sessions [begin, end] reconstructed from UsageEvents in [start, end).
     * Used by pattern G (merged, gaps).
     * Sessions already open at [start] (first event is a pause/stop) count from [start];
     * sessions still open at [end] count until [end]. Null without permission.
     */
    private fun sessionsFromEvents(context: Context, start: Long, end: Long): List<LongRange>? {
        if (!hasUsagePermission(context)) return null
        if (end <= start) return emptyList()
        val events = try {
            usm(context).queryEvents(start, end)
        } catch (e: SecurityException) {
            return null
        } ?: return emptyList()
        val openSince = HashMap<String, Long>()
        val seen = HashSet<String>()
        val sessions = ArrayList<LongRange>()
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            // Keyed per activity so in-app activity transitions don't drop time.
            val key = "${e.packageName}/${e.className}"
            val t = e.timeStamp.coerceIn(start, end)
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    seen.add(key)
                    openSince.putIfAbsent(key, t)
                }
                UsageEvents.Event.ACTIVITY_PAUSED -> {
                    // First event is a pause -> it was already resumed at range start.
                    val began = openSince.remove(key) ?: if (seen.add(key)) start else null
                    if (began != null) sessions.add(began..t)
                }
                UsageEvents.Event.ACTIVITY_STOPPED -> {
                    // Normally follows PAUSED; only closes a session if PAUSED was missing.
                    seen.add(key)
                    openSince.remove(key)?.let { sessions.add(it..t) }
                }
                UsageEvents.Event.DEVICE_SHUTDOWN -> {
                    openSince.values.forEach { sessions.add(it..t) }
                    openSince.clear()
                }
            }
        }
        openSince.values.forEach { sessions.add(it..end) }
        return sessions
    }

    /** Number of KEYGUARD_HIDDEN events today 00:00 -> now. Null without permission. */
    fun unlockCountToday(context: Context): Int? {
        if (!hasUsagePermission(context)) return null
        val now = System.currentTimeMillis()
        val events = try {
            usm(context).queryEvents(startOfToday(), now)
        } catch (e: SecurityException) {
            return null
        } ?: return 0
        var count = 0
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.KEYGUARD_HIDDEN) count++
        }
        return count
    }

    /** Pattern G needs the window to extend more than this past WAKE. */
    private const val MIN_BREAK_WINDOW_MS = 5 * 60_000L

    /**
     * Longest phone-free gap in today's waking window [WAKE, min(now, SLEEP)], using the
     * per-activity sessions of [sessionsFromEvents], merged across packages. Includes the leading gap
     * (WAKE -> first session) and trailing gap (last session end -> window end).
     * Null when no permission, now <= WAKE + 5 min, or no sessions were reconstructed.
     */
    fun longestBreakMillisToday(context: Context): Long? {
        val wake = todayAt(WAKE_HOUR, WAKE_MINUTE)
        val now = System.currentTimeMillis()
        if (now <= wake + MIN_BREAK_WINDOW_MS) return null
        val windowEnd = minOf(now, todayAt(SLEEP_HOUR, SLEEP_MINUTE))
        val sessions = sessionsFromEvents(context, wake, windowEnd) ?: return null
        if (sessions.isEmpty()) return null
        var cursor = wake // end of the merged usage seen so far
        var longest = 0L
        for (s in sessions.sortedBy { it.first }) {
            if (s.first > cursor) longest = maxOf(longest, s.first - cursor)
            cursor = maxOf(cursor, s.last) // overlapping/adjacent sessions merge here
        }
        longest = maxOf(longest, windowEnd - cursor)
        return longest
    }

    /** >=1h -> "3h 42m" (minutes 2-digit); <1h -> "42m"; 0 -> "0m"; null -> "--". */
    fun format(millis: Long?): String {
        if (millis == null) return "--"
        val totalMinutes = (millis.coerceAtLeast(0L) / 60_000L)
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return if (hours >= 1) "${hours}h ${String.format(Locale.US, "%02d", minutes)}m" else "${minutes}m"
    }

    /** "+38m" / "-24m" / "+1h 05m"; "0m" when the minute-rounded difference is zero. */
    fun formatSigned(diffMillis: Long): String {
        val abs = format(kotlin.math.abs(diffMillis))
        return when {
            kotlin.math.abs(diffMillis) < 60_000L -> "0m"
            diffMillis > 0 -> "+$abs"
            else -> "-$abs"
        }
    }
}
