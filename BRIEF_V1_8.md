# Brief v1.8: fix overlay timing race + overlay diagnostics + FSI fallback

## Background (researched, primary sources)
- USER_PRESENT is NOT on Google's implicit-broadcast exemption list; manifest receivers are barred, context-registered receivers in the FGS are the correct route (already working).
- v1.7 overlay showed NOTHING on device. Most likely cause: unlock-transition race — the overlay window is added while SystemUI is still animating the keyguard away / launcher coming forward, and gets dropped. Also possible: permission not actually granted. v1.8 must (a) apply the timing fix pattern, (b) record overlay diagnostics so the next failure is diagnosable from the app screen.
- FSI finding: an FSI posted when the device is already unlocked degrades to heads-up (no full-screen launch), but when locked it launches. Adding FSI to the alert notification is a harmless fallback — include it.

## Overlay timing fix (UnlockOverlay / UnlockWatchService)
On USER_PRESENT with POSTED outcome and overlay enabled:
1. Do NOT add the window immediately. Schedule the show attempt after a 600 ms delay (Handler on main looper, or service-side handler).
2. At show time, check KeyguardManager.isKeyguardLocked: if still locked, retry up to 3 times at 400 ms intervals; if still locked after the last retry, give up and record KEYGUARD_TIMEOUT.
3. After addView, schedule a verification 300 ms later: if the view is not attached (isAttachedToWindow == false) or was removed, re-add it once (full show path again, minus sound replay).
4. Sound: keep current behaviour (play once at first successful addView, ringer-mode normal only).

## Overlay diagnostics (same style as v1.5.1)
Record into "settings" prefs on every overlay attempt:
- `diag_overlay_last_ms` (attempt time), `diag_overlay_result` one of: SHOWN / SHOWN_AFTER_READD / NO_PERMISSION / KEYGUARD_TIMEOUT / ADD_FAILED (append exception class name in diag detail key `diag_overlay_detail`).
MainActivity: add a third diagnostics line `Last overlay: HH:mm:ss / <result>` under the existing two lines, refreshed in onResume.

## FSI fallback (alert notification 1002)
- Manifest: add USE_FULL_SCREEN_INTENT permission.
- Alert notification builder: setFullScreenIntent(PendingIntent.getActivity to MainActivity, FLAG_IMMUTABLE|FLAG_UPDATE_CURRENT, true).
- No other FSI changes; do not add a dedicated full-screen activity in this version.

## Unchanged
Widget, rotation, cap, stats notification 1001, alert content/timing otherwise, existing diagnostics.

## Version / deliverables
- versionCode 10, versionName "1.8"
- README: note the 600 ms delayed overlay + new diagnostics line.
- Do NOT run gradle/builds. Edit code only; report changed files and anything not implemented as specified.
