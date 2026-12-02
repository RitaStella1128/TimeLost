package app.rei.timelost

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/**
 * Unlock alert notification (ID 1002, channel unlock_alerts) with today's stats.
 * v2.0: posted by UnlockAccessibilityService on every unlock. The v1.6 persistent stats notification 1001
 * (the FGS notification) and the v1.8 full-screen intent are gone.
 */
object UnlockNotifier {

    /** v1.5–v1.8 persistent stats notification; no longer posted, only cancelled (clears leftovers after upgrade). */
    private const val LEGACY_STATS_NOTIFICATION_ID = 1001

    /** v1.5 silent stats channel; unused since v2.0. Deleted in [ensureAlertChannel] (no-op when absent). */
    private const val LEGACY_STATS_CHANNEL_ID = "unlock_stats"

    private const val ALERT_CHANNEL_ID = "unlock_alerts"
    private const val ALERT_CHANNEL_NAME = "Unlock alerts"
    const val ALERT_NOTIFICATION_ID = 1002
    private const val ALERT_TIMEOUT_MS = 10_000L

    private const val PREFS = "settings"
    private const val KEY_UNLOCK_NOTIFY = "unlock_notify"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_UNLOCK_NOTIFY, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_UNLOCK_NOTIFY, enabled).apply()
    }

    /** POST_NOTIFICATIONS is a runtime permission on API 33+; install-time (always granted) before. */
    fun hasNotificationPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** v1.5.1 diagnostics: outcome of one post attempt. */
    enum class PostResult {
        POSTED,
        SKIPPED_TOGGLE_OFF,
        SKIPPED_NO_USAGE_PERMISSION,
        SKIPPED_NO_NOTIF_PERMISSION,
        SKIPPED_NO_DATA,
        FAILED_EXCEPTION,
    }

    /** Post result plus detail (exception simple name for FAILED_EXCEPTION, else ""). */
    data class PostOutcome(val result: PostResult, val detail: String = "")

    // v1.5.1 diagnostics keys (prefs "settings").
    const val KEY_DIAG_LAST_PRESENT_MS = "diag_last_present_ms"
    const val KEY_DIAG_LAST_RESULT = "diag_last_result"
    const val KEY_DIAG_LAST_DETAIL = "diag_last_detail"
    const val TEST_PREFIX = "TEST: "

    /** v2.0 unlock path step 1: records the USER_PRESENT signal time. */
    fun recordSignal(context: Context, presentMs: Long) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_DIAG_LAST_PRESENT_MS, presentMs)
            .apply()
    }

    /** v2.0 unlock path: records the alert post result name and detail (signal time recorded separately). */
    fun recordPostResult(context: Context, outcome: PostOutcome) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_DIAG_LAST_RESULT, outcome.result.name)
            .putString(KEY_DIAG_LAST_DETAIL, outcome.detail)
            .commit()
    }

    /** Test-button path: updates only diag_last_result (prefixed); diag_last_present_ms is left untouched. */
    fun recordTestDiag(context: Context, outcome: PostOutcome): String {
        val value = TEST_PREFIX + outcome.result.name
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_DIAG_LAST_RESULT, value)
            .commit()
        return value
    }

    /** -1 when no unlock signal has been recorded yet. */
    fun lastPresentMs(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_DIAG_LAST_PRESENT_MS, -1L)

    fun lastResult(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_DIAG_LAST_RESULT, null)

    /** Computed strings for the alert notification plus raw values for the overlay. */
    data class StatsContent(
        val title: String,
        val timeLine: String,
        val body: String,
        /** v1.7 overlay: raw values behind the strings above (capLineText null when cap unset). */
        val overlayStats: UnlockOverlay.Stats,
    )

    /**
     * Gates (toggle, usage access, data) + stats + strings. (POSTED, content) on success; else (skip/failure, null).
     * Notification permission is NOT checked here (the overlay doesn't need it); [postAlert] checks it.
     * Queries usage stats: call off the main thread. Never throws.
     */
    fun computeStats(context: Context): Pair<PostOutcome, StatsContent?> =
        try {
            computeInternal(context)
        } catch (e: Exception) {
            PostOutcome(PostResult.FAILED_EXCEPTION, e.javaClass.simpleName) to null
        }

    private fun computeInternal(context: Context): Pair<PostOutcome, StatsContent?> {
        if (!isEnabled(context)) return PostOutcome(PostResult.SKIPPED_TOGGLE_OFF) to null
        if (!UsageRepository.hasUsagePermission(context)) return PostOutcome(PostResult.SKIPPED_NO_USAGE_PERMISSION) to null

        // Same KEYGUARD_HIDDEN count as pattern F. The current unlock's event may not be recorded
        // yet when USER_PRESENT arrives, so the count can occasionally lag by one.
        val unlocks = UsageRepository.unlockCountToday(context)
            ?: return PostOutcome(PostResult.SKIPPED_NO_DATA) to null
        val todayMillis = UsageRepository.todayForegroundMillis(context)
            ?: return PostOutcome(PostResult.SKIPPED_NO_DATA) to null

        val todayTotalText = UsageRepository.format(todayMillis)
        val timeLine = context.getString(R.string.notif_time_lost, todayTotalText)
        val cap = CapStore.capMinutes(context)
        // v1.7: null when cap unset (overlay omits it); the notification still shows "Cap: not set".
        val capLineText = if (cap == null) {
            null
        } else {
            // Whole-minute comparison, same as widget pattern I.
            val todayMin = CapStore.minutesOf(todayMillis)
            if (todayMin <= cap) {
                context.getString(R.string.notif_cap_left, UsageRepository.format((cap - todayMin) * 60_000L))
            } else {
                context.getString(R.string.notif_cap_over, UsageRepository.format((todayMin - cap) * 60_000L))
            }
        }
        val capLine = capLineText ?: context.getString(R.string.cap_not_set)
        val title = context.getString(R.string.notif_title_unlocks, unlocks)
        val body = "$timeLine\n$capLine"
        val overlayStats = UnlockOverlay.Stats(todayTotalText, unlocks, capLineText)
        return PostOutcome(PostResult.POSTED) to StatsContent(title, timeLine, body, overlayStats)
    }

    /** Test button: computes stats and posts the alert once (same path as an unlock, minus the overlay). Never throws. */
    fun postTestAlert(context: Context): PostOutcome {
        val (outcome, content) = computeStats(context)
        return if (content == null) outcome else postAlert(context, content)
    }

    /**
     * Posts alerting notification 1002 (channel sound + vibration + heads-up). Alerts on every post even though
     * the ID is reused; removes itself after 10 s. Never throws; returns the post outcome for diagnostics.
     */
    fun postAlert(context: Context, content: StatsContent): PostOutcome {
        if (!hasNotificationPermission(context)) return PostOutcome(PostResult.SKIPPED_NO_NOTIF_PERMISSION)
        return try {
            val manager = context.getSystemService(NotificationManager::class.java)
                ?: return PostOutcome(PostResult.FAILED_EXCEPTION, "NotificationManagerUnavailable")
            ensureAlertChannel(manager)
            @Suppress("DEPRECATION") // setPriority: pre-26 fallback only; the channel governs on 26+.
            val notification = Notification.Builder(context, ALERT_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentIntent(tapIntent(context))
                .setContentTitle(content.title)
                .setContentText(content.timeLine)
                .setStyle(Notification.BigTextStyle().bigText(content.body))
                .setOnlyAlertOnce(false)
                .setAutoCancel(true)
                .setTimeoutAfter(ALERT_TIMEOUT_MS)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setPriority(Notification.PRIORITY_HIGH)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .build()
            manager.notify(ALERT_NOTIFICATION_ID, notification)
            PostOutcome(PostResult.POSTED)
        } catch (e: Exception) {
            // e.g. SecurityException if permission was revoked between check and post.
            PostOutcome(PostResult.FAILED_EXCEPTION, e.javaClass.simpleName)
        }
    }

    /** Tap action: open the app. */
    private fun tapIntent(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context, 2,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    /** Toggle OFF: removes a still-visible alert 1002 (and any leftover v1.8 notification 1001). */
    fun cancel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.cancel(ALERT_NOTIFICATION_ID)
        manager.cancel(LEGACY_STATS_NOTIFICATION_ID)
    }

    /** Alert channel: high importance, default sound, default vibration, public on lock screen. */
    private fun ensureAlertChannel(manager: NotificationManager) {
        // v2.2: delete the leftover v1.5 channel before the early return, so it is cleared even when the alert channel exists.
        manager.deleteNotificationChannel(LEGACY_STATS_CHANNEL_ID)
        if (manager.getNotificationChannel(ALERT_CHANNEL_ID) != null) return
        val channel = NotificationChannel(ALERT_CHANNEL_ID, ALERT_CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH).apply {
            // Sound left at the channel default (default notification sound) — intentionally not silenced.
            enableVibration(true) // no custom pattern set -> system default pattern
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }
}
