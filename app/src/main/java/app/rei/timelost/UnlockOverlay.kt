package app.rei.timelost

import android.app.KeyguardManager
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.atomic.AtomicInteger

/**
 * Big stats band shown on unlock. v2.0: a TYPE_ACCESSIBILITY_OVERLAY window owned by
 * UnlockAccessibilityService (no SYSTEM_ALERT_WINDOW); the WindowManager MUST come from the service context.
 * Full-width semi-transparent band; tap dismisses, auto-dismiss after 4 s. No sound (the alert channel plays it).
 * v1.8 timing: show delayed 600 ms, waits out the keyguard (3 × 400 ms), verifies attachment 300 ms after
 * addView and re-adds once if dropped; every attempt's result is recorded for the app's diagnostics line.
 * View work runs on the main looper; [show] may be called from any thread. Never throws.
 */
object UnlockOverlay {

    private const val PREFS = "settings"
    private const val KEY_OVERLAY_ON_UNLOCK = "overlay_on_unlock"
    private const val AUTO_DISMISS_MS = 4_000L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val autoDismiss = Runnable { removeViewNow() }

    // Main-thread only.
    private var currentView: View? = null
    private var windowManager: WindowManager? = null

    /** Values shared with the alert notification (computed once by UnlockNotifier). capLineText null = cap unset. */
    data class Stats(val todayTotalText: String, val unlocks: Int, val capLineText: String?)

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_OVERLAY_ON_UNLOCK, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_OVERLAY_ON_UNLOCK, enabled).apply()
    }

    // v1.8 diagnostics keys (prefs "settings").
    const val KEY_DIAG_OVERLAY_LAST_MS = "diag_overlay_last_ms"
    const val KEY_DIAG_OVERLAY_RESULT = "diag_overlay_result"
    const val KEY_DIAG_OVERLAY_DETAIL = "diag_overlay_detail"

    enum class OverlayResult { SHOWN, SHOWN_AFTER_READD, KEYGUARD_TIMEOUT, ADD_FAILED }

    private const val SHOW_DELAY_MS = 600L
    private const val KEYGUARD_RETRY_MS = 400L
    private const val KEYGUARD_MAX_RETRIES = 3
    private const val VERIFY_DELAY_MS = 300L

    /** Bumped on every show()/dismissNow(); pending delayed attempts from an older generation are dropped. */
    private val generation = AtomicInteger(0)

    /** Exception simple name from the last failed addView (main thread only). */
    private var lastAddFailure: String = ""

    /**
     * [serviceContext] must be the AccessibilityService itself (its window token backs the overlay type).
     * Toggle OFF: skips silently (not an attempt). Otherwise schedules the first attempt 600 ms later.
     */
    fun show(serviceContext: Context, stats: Stats) {
        if (!isEnabled(serviceContext)) return
        val attemptMs = System.currentTimeMillis()
        val gen = generation.incrementAndGet()
        mainHandler.postDelayed(
            { attempt(serviceContext, stats, gen, attemptMs, KEYGUARD_MAX_RETRIES, isReadd = false) },
            SHOW_DELAY_MS
        )
    }

    /** Main thread (service onUnbind/onDestroy): drops pending attempts and removes the view synchronously. */
    fun dismissNow() {
        generation.incrementAndGet()
        removeViewNow()
    }

    /** Main thread. Waits out the keyguard (up to [KEYGUARD_MAX_RETRIES] × 400 ms), then adds the window. */
    private fun attempt(context: Context, stats: Stats, gen: Int, attemptMs: Long, retriesLeft: Int, isReadd: Boolean) {
        if (gen != generation.get()) return
        if (isKeyguardLocked(context)) {
            if (retriesLeft > 0) {
                mainHandler.postDelayed(
                    { attempt(context, stats, gen, attemptMs, retriesLeft - 1, isReadd) },
                    KEYGUARD_RETRY_MS
                )
            } else {
                recordDiag(context, attemptMs, OverlayResult.KEYGUARD_TIMEOUT)
            }
            return
        }
        val view = showOnMain(context, stats)
        if (view == null) {
            recordDiag(context, attemptMs, OverlayResult.ADD_FAILED, lastAddFailure)
            return
        }
        recordDiag(context, attemptMs, if (isReadd) OverlayResult.SHOWN_AFTER_READD else OverlayResult.SHOWN)
        if (isReadd) return // Re-add once only.
        mainHandler.postDelayed({
            if (gen != generation.get()) return@postDelayed
            // Our own removals (tap / auto-dismiss / dismissNow()) clear currentView: don't re-add those.
            if (currentView !== view) return@postDelayed
            if (!view.isAttachedToWindow) {
                attempt(context, stats, gen, attemptMs, KEYGUARD_MAX_RETRIES, isReadd = true)
            }
        }, VERIFY_DELAY_MS)
    }

    private fun isKeyguardLocked(context: Context): Boolean =
        try {
            context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked ?: false
        } catch (e: Exception) {
            false
        }

    private fun recordDiag(context: Context, attemptMs: Long, result: OverlayResult, detail: String = "") {
        try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putLong(KEY_DIAG_OVERLAY_LAST_MS, attemptMs)
                .putString(KEY_DIAG_OVERLAY_RESULT, result.name)
                .putString(KEY_DIAG_OVERLAY_DETAIL, detail)
                .apply()
        } catch (e: Exception) {
            // Never crash on diagnostics.
        }
    }

    /** -1 when no overlay attempt has been recorded yet. */
    fun lastDiagMs(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_DIAG_OVERLAY_LAST_MS, -1L)

    /** Result name, with " (detail)" appended when a detail was recorded (ADD_FAILED). */
    fun lastDiagResult(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val result = prefs.getString(KEY_DIAG_OVERLAY_RESULT, null) ?: return null
        val detail = prefs.getString(KEY_DIAG_OVERLAY_DETAIL, null)
        return if (detail.isNullOrEmpty()) result else "$result ($detail)"
    }

    /** Main thread. Replaces any current overlay; returns the added view, or null on failure ([lastAddFailure] set). */
    private fun showOnMain(context: Context, stats: Stats): View? {
        lastAddFailure = ""
        try {
            removeViewNow()
            val wm = context.getSystemService(WindowManager::class.java)
            if (wm == null) {
                lastAddFailure = "WindowManagerUnavailable"
                return null
            }
            val view = buildView(context, stats)
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                // No FLAG_NOT_TOUCH_MODAL — the overlay takes the tap.
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.CENTER
            }
            view.setOnClickListener { removeViewNow() }
            wm.addView(view, params)
            currentView = view
            windowManager = wm
            mainHandler.postDelayed(autoDismiss, AUTO_DISMISS_MS)
            return view
        } catch (e: Exception) {
            // BadTokenException (service not connected), etc.: reported as ADD_FAILED.
            lastAddFailure = e.javaClass.simpleName
            removeViewNow()
            return null
        }
    }

    private fun buildView(context: Context, stats: Stats): View {
        val dm = context.resources.displayMetrics
        val pad = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 32f, dm).toInt()
        fun line(text: String, sp: Float, bold: Boolean = false) = TextView(context).apply {
            this.text = text
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            gravity = Gravity.CENTER
            if (bold) typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val unlocksPart = context.getString(R.string.notif_title_unlocks, stats.unlocks)
        val line3 = if (stats.capLineText == null) unlocksPart else "$unlocksPart · ${stats.capLineText}"
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(0xB3000000.toInt())
            setPadding(0, pad, 0, pad)
            isClickable = true
            addView(line(context.getString(R.string.line1), 20f))
            addView(line(stats.todayTotalText, 64f, bold = true))
            addView(line(line3, 16f))
        }
    }

    /** Main thread. Cancels auto-dismiss and removes the view (even if the system already detached it). */
    private fun removeViewNow() {
        mainHandler.removeCallbacks(autoDismiss)
        val view = currentView
        val wm = windowManager
        currentView = null
        windowManager = null
        if (view != null && wm != null) {
            try {
                wm.removeView(view)
            } catch (e: Exception) {
                // Already removed / never tracked.
            }
        }
    }
}
