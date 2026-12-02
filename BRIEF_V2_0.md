# Brief v2.0: clean-slate rebuild on AccessibilityService (drop the FGS/SAW/FSI patchwork)

## Decision (Rita approved a ground-up rethink)
On his One UI 9 / Android 17 device the specialUse foreground service gets killed / never reliably receives unlocks (diag: "Last unlock signal: none yet" despite toggles ON and permissions granted). Accessibility services are system-managed and not OEM-killable, and their overlay window type needs no SAW grant. Rebuild the unlock-alert feature on ONE foundation: an AccessibilityService. Remove the accumulated layers instead of patching them.

## REMOVE (code, manifest entries, permissions)
- UnlockWatchService (FGS) and all start/stop calls; BootReceiver; UnlockOverlay's SAW window path; full-screen intent on the alert notification.
- Permissions: FOREGROUND_SERVICE, FOREGROUND_SERVICE_SPECIAL_USE, RECEIVE_BOOT_COMPLETED, USE_FULL_SCREEN_INTENT, SYSTEM_ALERT_WINDOW.
- MainActivity UI tied to them: the SAW permission status/button, service start/stop logic.
- Delete now-unused files (service, boot receiver). Keep files that are still used.

## NEW: UnlockAccessibilityService
- `UnlockAccessibilityService : AccessibilityService`, manifest: permission BIND_ACCESSIBILITY_SERVICE, exported=true (required pattern for accessibility services; permission-protected), intent-filter action android.accessibilityservice.AccessibilityService, meta-data android.accessibilityservice -> res/xml/unlock_accessibility_config.xml.
- Config xml: android:accessibilityEventTypes="typeWindowStateChanged", android:accessibilityFlags="flagDefault", android:canRetrieveWindowContent="false", android:notificationTimeout="100", android:description="@string/accessibility_service_description". Add that string ("Shows your screen-time totals each time you unlock your phone.").
- onServiceConnected: register a context BroadcastReceiver for ACTION_USER_PRESENT (RECEIVER_NOT_EXPORTED on API 33+). Record service-connected state for MainActivity status (a companion flag or query via AccessibilityManager in the activity — implement in the activity by checking getEnabledAccessibilityServiceList for this service; no companion state needed).
- On USER_PRESENT:
  1. Record diag signal (existing keys diag_last_present_ms).
  2. If pref unlock_notify is OFF: stop here.
  3. Compute stats off the main thread (existing repository/notifier computation).
  4. Post the alert notification (existing UnlockNotifier alert path: channel unlock_alerts, HIGH, default sound, onlyAlertOnce false, timeoutAfter 10 s, autoCancel) and record diag post result (existing keys).
  5. Show the big overlay as a TYPE_ACCESSIBILITY_OVERLAY window (WindowManager from the service context): same visual design as v1.7 (full-width centered band, #B3000000, line1 `Time lost today` 20sp, line2 today's total 64sp bold, line3 unlocks + cap line 16sp, white/centered). Apply the v1.8 timing pattern: 600 ms delay, KeyguardManager.isKeyguardLocked retry (3 x 400 ms), attach-verify at +300 ms with one re-add. Tap dismisses; auto-dismiss 4 s. Record overlay diag (existing diag_overlay_* keys, result values SHOWN / SHOWN_AFTER_READD / KEYGUARD_TIMEOUT / ADD_FAILED(+detail)).
  6. Sound comes from the alert notification's channel (system-played). Do NOT play RingtoneManager audio in this version.
- onDestroy / onUnbind: unregister receiver, remove overlay view if present.

## MainActivity changes
- Accessibility section replacing the overlay-permission section: status line (`Accessibility service: ON/OFF` via getEnabledAccessibilityServiceList), button opening Settings.ACTION_ACCESSIBILITY_SETTINGS, and a hint text: "If Android blocks enabling it: Settings > Apps > Time Lost > top-right menu > Allow restricted settings, then try again."
- "Notify on every unlock" toggle stays (pref unlock_notify) and now only gates the service's behaviour; turning it OFF also cancels the alert notification.
- "Big overlay on unlock" toggle stays (pref overlay_on_unlock) gating step 5.
- Test button stays: posts the test notification only (it cannot trigger the service overlay); keep its existing diag behaviour.
- Diagnostics lines stay (signal / post result / overlay), same prefs keys.

## Unchanged
Widget + rotation patterns + cap + daily totals, usage-stats computation, strings for stats content.

## Version / deliverables
- versionCode 11, versionName "2.0"
- README: rewrite the unlock-notification section for the new architecture: why accessibility (system-managed lifecycle), exact user setup steps (Allow restricted settings -> enable service in Accessibility settings), what was removed (FGS, SAW overlay, boot receiver, FSI) and why.
- Do NOT run gradle/builds. Edit code only; report changed/removed files and anything not implemented as specified.
