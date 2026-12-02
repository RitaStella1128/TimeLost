package app.rei.timelost

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.NumberPicker
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var hoursPicker: NumberPicker
    private lateinit var minutesPicker: NumberPicker

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        findViewById<Button>(R.id.btn_settings).setOnClickListener {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
        findViewById<Button>(R.id.btn_refresh).setOnClickListener {
            render()
            TimeLostWidgetProvider.refreshAll(this)
            Toast.makeText(this, R.string.refreshed, Toast.LENGTH_SHORT).show()
        }

        // v1.4 daily cap: hours 0..16, minutes 0..55 in 5-minute steps.
        hoursPicker = findViewById<NumberPicker>(R.id.cap_hours).apply {
            minValue = 0
            maxValue = MAX_CAP_HOURS
        }
        minutesPicker = findViewById<NumberPicker>(R.id.cap_minutes).apply {
            minValue = 0
            maxValue = 60 / MINUTE_STEP - 1
            displayedValues = Array(60 / MINUTE_STEP) { String.format(Locale.US, "%02d", it * MINUTE_STEP) }
        }
        loadPickersFromCap()

        // Unlock notification toggle (prefs "settings"/unlock_notify, default ON).
        // v2.0: only gates UnlockAccessibilityService's behaviour (read on each unlock); OFF also cancels the alert.
        findViewById<Switch>(R.id.switch_unlock_notify).apply {
            isChecked = UnlockNotifier.isEnabled(this@MainActivity)
            setOnCheckedChangeListener { _, checked ->
                UnlockNotifier.setEnabled(this@MainActivity, checked)
                if (checked) {
                    if (!UnlockNotifier.hasNotificationPermission(this@MainActivity)) requestNotificationPermission()
                } else {
                    UnlockNotifier.cancel(this@MainActivity)
                }
            }
        }
        findViewById<Button>(R.id.btn_notif_permission).setOnClickListener { requestNotificationPermission() }

        // v1.7 big overlay toggle (prefs "settings"/overlay_on_unlock, default ON); read on each unlock.
        findViewById<Switch>(R.id.switch_overlay).apply {
            isChecked = UnlockOverlay.isEnabled(this@MainActivity)
            setOnCheckedChangeListener { _, checked -> UnlockOverlay.setEnabled(this@MainActivity, checked) }
        }

        // v2.0 accessibility section: opens the system Accessibility settings (status refreshed in onResume).
        findViewById<Button>(R.id.btn_accessibility_settings).setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } catch (e: Exception) {
                // Nothing to open.
            }
        }

        // v1.5.1 diagnostics: test post off the main thread; records "TEST: <result>" but not diag_last_present_ms.
        // v2.0: posts the unlock alert notification once (preview of sound + pop-up); cannot show the service overlay.
        findViewById<Button>(R.id.btn_test_notification).setOnClickListener {
            val appContext = applicationContext
            Thread {
                val outcome = UnlockNotifier.postTestAlert(appContext)
                val shown = UnlockNotifier.recordTestDiag(appContext, outcome)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    renderDiagnostics()
                    Toast.makeText(this, shown, Toast.LENGTH_SHORT).show()
                }
            }.start()
        }

        // v2.5 diagnostic breakdown: computed off the main thread; tap again to refresh.
        findViewById<Button>(R.id.btn_breakdown).setOnClickListener { button ->
            button.isEnabled = false
            val appContext = applicationContext
            Thread {
                val text = buildBreakdownText(appContext)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    findViewById<TextView>(R.id.breakdown_text).text = text
                    button.isEnabled = true
                }
            }.start()
        }

        findViewById<Button>(R.id.btn_cap_save).setOnClickListener {
            CapStore.setCap(this, hoursPicker.value * 60 + minutesPicker.value * MINUTE_STEP)
            onCapChanged(R.string.cap_saved)
        }
        findViewById<Button>(R.id.btn_cap_clear).setOnClickListener {
            CapStore.clearCap(this)
            onCapChanged(R.string.cap_cleared)
        }
    }

    override fun onResume() {
        super.onResume()
        // Returning from Settings may have changed the permission: update preview and widgets.
        render()
        TimeLostWidgetProvider.refreshAll(this)
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_NOTIFICATIONS) render()
    }

    /** v2.0: ON when the system lists UnlockAccessibilityService among enabled accessibility services. */
    private fun isAccessibilityServiceEnabled(): Boolean {
        return try {
            val manager = getSystemService(AccessibilityManager::class.java) ?: return false
            manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any { info ->
                val si = info.resolveInfo?.serviceInfo
                si != null && si.packageName == packageName && si.name == UnlockAccessibilityService::class.java.name
            }
        } catch (e: Exception) {
            false
        }
    }

    private fun onCapChanged(toastRes: Int) {
        render()
        TimeLostWidgetProvider.refreshAll(this)
        Toast.makeText(this, toastRes, Toast.LENGTH_SHORT).show()
    }

    /** Pickers start at the saved cap, or DEFAULT_PICKER_HOURS h 00m when unset. */
    private fun loadPickersFromCap() {
        val cap = CapStore.capMinutes(this)
        if (cap == null) {
            hoursPicker.value = DEFAULT_PICKER_HOURS
            minutesPicker.value = 0
        } else {
            hoursPicker.value = (cap / 60).coerceIn(0, MAX_CAP_HOURS)
            minutesPicker.value = ((cap % 60) / MINUTE_STEP).coerceIn(0, minutesPicker.maxValue)
        }
    }

    private fun render() {
        val granted = UsageRepository.hasUsagePermission(this)
        val todayMillis = UsageRepository.todayForegroundMillis(this)
        todayMillis?.let { CapStore.recordTodayTotal(this, it) }
        findViewById<TextView>(R.id.preview_line2).text = UsageRepository.format(todayMillis)
        findViewById<TextView>(R.id.status).setText(
            if (granted) R.string.perm_granted else R.string.perm_missing
        )
        val cap = CapStore.capMinutes(this)
        findViewById<TextView>(R.id.cap_status).text =
            if (cap == null) getString(R.string.cap_not_set)
            else getString(R.string.cap_current, UsageRepository.format(cap * 60_000L))
        val notifVisibility = if (UnlockNotifier.hasNotificationPermission(this)) View.GONE else View.VISIBLE
        findViewById<TextView>(R.id.notif_status).visibility = notifVisibility
        findViewById<Button>(R.id.btn_notif_permission).visibility = notifVisibility
        // v2.0 accessibility service status (refreshed in onResume after returning from Settings).
        findViewById<TextView>(R.id.accessibility_status).setText(
            if (isAccessibilityServiceEnabled()) R.string.accessibility_on else R.string.accessibility_off
        )
        renderDiagnostics()
    }

    /** v2.5: top 12 "<label> — <duration>" lines, then union total and sum of per-package times. */
    private fun buildBreakdownText(context: android.content.Context): String {
        val breakdown = UsageRepository.todayBreakdown(context)
            ?: return context.getString(R.string.breakdown_no_permission)
        val lines = breakdown.perPackage.take(BREAKDOWN_TOP_N).map { (pkg, millis) ->
            "${UsageRepository.label(context, pkg)} — ${UsageRepository.format(millis)}"
        }
        val sum = breakdown.perPackage.sumOf { it.second }
        return (lines + listOf(
            context.getString(R.string.breakdown_union_total, UsageRepository.format(breakdown.unionMillis)),
            context.getString(R.string.breakdown_sum_of_apps, UsageRepository.format(sum)),
        )).joinToString("\n")
    }

    private fun renderDiagnostics() {
        val none = getString(R.string.diag_none_yet)
        val presentMs = UnlockNotifier.lastPresentMs(this)
        val presentText =
            if (presentMs < 0) none
            else SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(presentMs))
        findViewById<TextView>(R.id.diag_last_present).text = getString(R.string.diag_last_present, presentText)
        findViewById<TextView>(R.id.diag_last_result).text =
            getString(R.string.diag_last_result, UnlockNotifier.lastResult(this) ?: none)
        // v1.8: "Last overlay: HH:mm:ss / <result>" (refreshed via render() in onResume).
        val overlayMs = UnlockOverlay.lastDiagMs(this)
        val overlayResult = UnlockOverlay.lastDiagResult(this)
        findViewById<TextView>(R.id.diag_last_overlay).text =
            if (overlayMs < 0 || overlayResult == null) getString(R.string.diag_last_overlay_none)
            else getString(
                R.string.diag_last_overlay,
                SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(overlayMs)),
                overlayResult
            )
    }

    private companion object {
        const val MAX_CAP_HOURS = 16
        const val MINUTE_STEP = 5
        const val DEFAULT_PICKER_HOURS = 3
        const val REQ_NOTIFICATIONS = 1
        const val BREAKDOWN_TOP_N = 12
    }
}
