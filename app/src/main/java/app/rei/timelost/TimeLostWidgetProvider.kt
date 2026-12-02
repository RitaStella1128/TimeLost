package app.rei.timelost

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.util.TypedValue
import android.widget.RemoteViews
import java.util.Calendar

class TimeLostWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        updateWidgets(context, manager, appWidgetIds)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, manager, appWidgetId, newOptions)
        updateWidgets(context, manager, intArrayOf(appWidgetId))
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        appWidgetIds.forEach { prefs.remove(stepKey(it)) }
        prefs.apply()
    }

    override fun onEnabled(context: Context) {
        refreshAll(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) refreshAll(context)
    }

    companion object {
        const val ACTION_REFRESH = "app.rei.timelost.ACTION_REFRESH"

        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, TimeLostWidgetProvider::class.java))
            if (ids.isNotEmpty()) updateWidgets(context, manager, ids)
        }

        private fun updateWidgets(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val hasPermission = UsageRepository.hasUsagePermission(context)
            // Sizes and rotation step differ per widget instance, so build and push RemoteViews per id.
            for (id in ids) {
                val (line1, line2) = if (hasPermission) {
                    nextDisplay(context, id)
                } else {
                    // v1.0/v1.1 no-permission display; rotation does not advance.
                    context.getString(R.string.line1) to context.getString(R.string.no_data)
                }
                val (line1Sp, line2Sp) = textSizesFor(manager.getAppWidgetOptions(id))
                val views = RemoteViews(context.packageName, R.layout.widget_time_lost).apply {
                    setTextViewText(R.id.line1, line1)
                    setTextViewText(R.id.line2, line2)
                    setTextViewTextSize(R.id.line1, TypedValue.COMPLEX_UNIT_SP, line1Sp)
                    setTextViewTextSize(R.id.line2, TypedValue.COMPLEX_UNIT_SP, line2Sp)
                    setOnClickPendingIntent(R.id.widget_root, tapIntent(context, hasPermission))
                }
                manager.updateAppWidget(id, views)
            }
        }

        // ---- v1.4 rotation ----

        private enum class Pattern {
            BASE, VS_YESTERDAY, WEEK, WAKING_SHARE, BIGGEST_DRAIN, UNLOCKS, LONGEST_BREAK,
            CAP_REMAINING, CAP_QUESTION, CAP_WEEK
        }

        /**
         * 18-step cycle A,B,A,C,A,D,A,E,A,F,A,G,A,I,A,J,A,K; BASE every other step.
         * v1.3 step indices (0..11) map positionally into this cycle; no migration.
         */
        private val CYCLE = listOf(
            Pattern.BASE, Pattern.VS_YESTERDAY,
            Pattern.BASE, Pattern.WEEK,
            Pattern.BASE, Pattern.WAKING_SHARE,
            Pattern.BASE, Pattern.BIGGEST_DRAIN,
            Pattern.BASE, Pattern.UNLOCKS,
            Pattern.BASE, Pattern.LONGEST_BREAK,
            Pattern.BASE, Pattern.CAP_REMAINING,
            Pattern.BASE, Pattern.CAP_QUESTION,
            Pattern.BASE, Pattern.CAP_WEEK,
        )

        private const val PREFS = "rotation"
        private fun stepKey(appWidgetId: Int) = "step_$appWidgetId"

        /**
         * One content computation for one widget: show the pattern at the stored step, skipping
         * unavailable ones (max CYCLE.size tries), then store the step after the one shown.
         * Call only with permission.
         */
        private fun nextDisplay(context: Context, appWidgetId: Int): Pair<String, String> {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val start = prefs.getInt(stepKey(appWidgetId), 0).mod(CYCLE.size)
            // Computed eagerly (v1.4) so every content computation records today's total for pattern K.
            val today = UsageRepository.todayForegroundMillis(context)
            today?.let { CapStore.recordTodayTotal(context, it) }
            for (i in CYCLE.indices) {
                val step = (start + i) % CYCLE.size
                val display = render(context, CYCLE[step]) { today } ?: continue
                prefs.edit().putInt(stepKey(appWidgetId), (step + 1) % CYCLE.size).apply()
                return display
            }
            // Not reachable (BASE always renders); fall back without touching the step.
            return baseLine1(context) to UsageRepository.format(today)
        }

        /** Pattern H: base line1 on the 1st of the month / Mondays (month wins), else the usual line1. */
        private fun baseLine1(context: Context): String {
            val cal = Calendar.getInstance()
            return when {
                cal.get(Calendar.DAY_OF_MONTH) == 1 -> context.getString(R.string.line1_fresh_month)
                cal.get(Calendar.DAY_OF_WEEK) == Calendar.MONDAY -> context.getString(R.string.line1_fresh_week)
                else -> context.getString(R.string.line1)
            }
        }

        /** (line1, line2) for [pattern], or null if the pattern has no data right now. */
        private fun render(context: Context, pattern: Pattern, today: () -> Long?): Pair<String, String>? =
            when (pattern) {
                Pattern.BASE ->
                    baseLine1(context) to UsageRepository.format(today())

                Pattern.VS_YESTERDAY -> {
                    val yesterdayFull = UsageRepository.yesterdayTotal(context)
                    if (yesterdayFull == null || yesterdayFull == 0L) {
                        null // no usage recorded yesterday
                    } else {
                        val yesterdaySame = UsageRepository.yesterdaySameTimeTotal(context)
                        val todaySoFar = UsageRepository.todaySoFarFromEvents(context)
                        if (yesterdaySame == null || todaySoFar == null) null
                        else context.getString(R.string.line1_vs_yesterday) to
                            UsageRepository.formatSigned(todaySoFar - yesterdaySame)
                    }
                }

                Pattern.WEEK -> UsageRepository.weekTotal(context)?.let {
                    context.getString(R.string.line1_week) to UsageRepository.format(it)
                }

                Pattern.WAKING_SHARE -> {
                    val now = System.currentTimeMillis()
                    UsageRepository.sinceWakeTotal(context, now)
                        ?.let { UsageRepository.wakingSharePercent(it, now) }
                        ?.let {
                            context.getString(R.string.line1_waking) to context.getString(R.string.line2_waking, it)
                        }
                }

                Pattern.BIGGEST_DRAIN -> UsageRepository.topAppToday(context)?.let {
                    context.getString(R.string.line1_drain, it.label) to UsageRepository.format(it.millis)
                }

                Pattern.UNLOCKS -> UsageRepository.unlockCountToday(context)?.takeIf { it > 0 }?.let {
                    context.getString(R.string.line1_unlocks) to it.toString()
                }

                Pattern.LONGEST_BREAK -> UsageRepository.longestBreakMillisToday(context)?.let {
                    context.getString(R.string.line1_longest_break) to UsageRepository.format(it)
                }

                // Cap patterns: unavailable (skipped) when no cap is set or today's total is unknown.
                // Comparisons use whole minutes so the verdict matches the displayed (floored) numbers.
                Pattern.CAP_REMAINING -> capAndToday(context, today)?.let { (cap, todayMs) ->
                    val todayMin = CapStore.minutesOf(todayMs)
                    if (todayMin <= cap) {
                        context.getString(R.string.line1_cap_remaining) to
                            context.getString(R.string.line2_cap_left, UsageRepository.format((cap - todayMin) * 60_000L))
                    } else {
                        context.getString(R.string.line1_cap_over) to
                            context.getString(R.string.line2_cap_over, UsageRepository.format((todayMin - cap) * 60_000L))
                    }
                }

                Pattern.CAP_QUESTION -> capAndToday(context, today)?.let { (cap, todayMs) ->
                    context.getString(R.string.line1_cap_question, CapStore.formatCompact(cap)) to
                        UsageRepository.format(todayMs)
                }

                Pattern.CAP_WEEK -> capAndToday(context, today)?.let { (cap, todayMs) ->
                    CapStore.underCapWeek(context, todayMs, cap)?.let { (n, d) ->
                        context.getString(R.string.line1_cap_week) to context.getString(R.string.line2_cap_week, n, d)
                    }
                }
            }

        private fun capAndToday(context: Context, today: () -> Long?): Pair<Int, Long>? {
            val cap = CapStore.capMinutes(context) ?: return null
            val todayMs = today() ?: return null
            return cap to todayMs
        }

        private const val DEFAULT_LINE1_SP = 14f
        private const val DEFAULT_LINE2_SP = 36f

        /**
         * line2Sp = clamp(min(H * 0.45, W * 0.22), 26, 88)
         * line1Sp = clamp(line2Sp * 0.38, 11, 30)
         * No usable size -> v1.0 defaults (14sp / 36sp).
         */
        private fun textSizesFor(options: Bundle?): Pair<Float, Float> {
            val (w, h) = widgetSizeDp(options) ?: return DEFAULT_LINE1_SP to DEFAULT_LINE2_SP
            val line2 = minOf(h * 0.45f, w * 0.22f).coerceIn(26f, 88f)
            val line1 = (line2 * 0.38f).coerceIn(11f, 30f)
            return line1 to line2
        }

        /** Widget size in dp as (W, H); null if the host reports none. */
        private fun widgetSizeDp(options: Bundle?): Pair<Float, Float>? {
            if (options == null) return null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                @Suppress("DEPRECATION")
                val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                val best = sizes
                    ?.filter { it.width > 0f && it.height > 0f }
                    ?.maxByOrNull { it.width * it.height }
                if (best != null) return best.width to best.height
            }
            val w = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
            val h = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
            return if (w > 0 && h > 0) w.toFloat() to h.toFloat() else null
        }

        /** With permission: broadcast ACTION_REFRESH. Without: open MainActivity to grant it. */
        private fun tapIntent(context: Context, hasPermission: Boolean): PendingIntent =
            if (hasPermission) {
                val intent = Intent(context, TimeLostWidgetProvider::class.java).setAction(ACTION_REFRESH)
                PendingIntent.getBroadcast(
                    context, 0, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            } else {
                val intent = Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                PendingIntent.getActivity(
                    context, 1, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }
    }
}
