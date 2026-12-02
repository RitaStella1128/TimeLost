package app.rei.timelost

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * v2.0: the single foundation of the unlock feature. Accessibility services are bound and kept alive by the
 * system (not OEM-killable like the v1.6 FGS), and their TYPE_ACCESSIBILITY_OVERLAY window needs no SAW grant.
 * Unlocks come from a context-registered ACTION_USER_PRESENT receiver; accessibility events are not used.
 */
class UnlockAccessibilityService : AccessibilityService() {

    private var worker: ExecutorService? = null
    private var receiverRegistered = false
    /** False after cleanup: a worker task still running then must not schedule an overlay on a dead service. */
    @Volatile private var connected = false

    private val presentReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_USER_PRESENT) return
            onUserPresent()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        connected = true
        if (worker == null) {
            // Single thread: unlocks are serialized, so an older stats build never overwrites a newer one.
            worker = Executors.newSingleThreadExecutor()
        }
        if (!receiverRegistered) {
            val filter = IntentFilter(Intent.ACTION_USER_PRESENT)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    registerReceiver(presentReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    // The exported flag only exists from API 33; system broadcasts are delivered either way.
                    registerReceiver(presentReceiver, filter)
                }
                receiverRegistered = true
            } catch (e: Exception) {
                receiverRegistered = false
            }
        }
    }

    /** Main thread. Steps 1–2 here; 3–5 on the worker. */
    private fun onUserPresent() {
        val presentMs = System.currentTimeMillis()
        // 1. Diag signal.
        try {
            UnlockNotifier.recordSignal(this, presentMs)
        } catch (e: Exception) {
            // Never crash on diagnostics.
        }
        // 2. Toggle OFF: stop here.
        if (!UnlockNotifier.isEnabled(this)) return
        try {
            worker?.execute { handleUnlock() }
        } catch (e: Exception) {
            // Executor shut down (service unbinding): drop this event.
        }
    }

    /** Worker thread. */
    private fun handleUnlock() {
        // 3. Stats off the main thread.
        val (computeOutcome, content) = UnlockNotifier.computeStats(this)
        // 4. Alert notification (sound comes from its channel) + post-result diag.
        val outcome = if (content == null) computeOutcome else UnlockNotifier.postAlert(this, content)
        try {
            UnlockNotifier.recordPostResult(this, outcome)
        } catch (e: Exception) {
            // Never crash on diagnostics.
        }
        // 5. Big overlay (gated by overlay_on_unlock inside show; needs no notification permission).
        if (content != null && connected) UnlockOverlay.show(this, content.overlayStats)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Not used: unlock detection is the USER_PRESENT receiver.
    }

    override fun onInterrupt() {
        // No feedback to interrupt.
    }

    override fun onUnbind(intent: Intent?): Boolean {
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    /** Idempotent: unregister receiver, stop worker, remove overlay. Main thread. */
    private fun cleanup() {
        connected = false
        if (receiverRegistered) {
            try {
                unregisterReceiver(presentReceiver)
            } catch (e: IllegalArgumentException) {
                // Already unregistered.
            }
            receiverRegistered = false
        }
        worker?.shutdown()
        worker = null
        UnlockOverlay.dismissNow()
    }
}
