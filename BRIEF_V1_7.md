# Brief v1.7: big overlay + sound on unlock (notifications cannot guarantee pop-up/sound)

## Diagnosis / decision (Rita approved direction)
v1.6 works: stats notification updates on unlock. But the alerting notification produced no sound and no heads-up on his device — channel importance is HIGH, yet final behaviour depends on device state (ringer mode, One UI pop-up style, unlock timing), so notifications cannot guarantee it. Apps that show very large text use an overlay, not a notification. Add an app-controlled overlay on unlock; notifications stay as they are.

## Overlay (new)
- Permission: SYSTEM_ALERT_WINDOW in manifest. MainActivity: status line + button opening Settings.ACTION_MANAGE_OVERLAY_PERMISSION for this app when not granted (Settings.canDrawOverlays check). No overlay attempt when not granted (skip silently).
- Trigger: UnlockWatchService USER_PRESENT handler, same success conditions as the stats post (POSTED outcome), plus overlay toggle ON (below).
- Window: WindowManager addView, TYPE_APPLICATION_OVERLAY, flags: FLAG_NOT_TOUCH_MODAL off — the overlay SHOULD take the tap: use flags FLAG_LAYOUT_IN_SCREEN, format TRANSLUCENT. Gravity CENTER, width MATCH_PARENT, height WRAP_CONTENT with vertical margins; root background: semi-transparent black (#B3000000) full-width band; padding 32dp vertical.
- Content (white, centered, reuse computed stats strings):
  - Line1: `Time lost today` 20sp
  - Line2: today's total, 64sp bold (e.g. `3h 33m`)
  - Line3: `Unlocks today: <n> · <cap line>` 16sp, where cap line is `Cap remaining: 1h 05m left` / `Over your cap: +42m` / omitted entirely when cap unset (then line3 is just the unlocks part).
- Dismiss: tap anywhere on the overlay dismisses immediately; auto-dismiss after 4 seconds via Handler on the main looper. Remove view safely (check isAttached / try-catch). Only one overlay at a time (remove previous first).
- Sound: when the overlay shows, play the default notification ringtone once (RingtoneManager.getDefaultUri(TYPE_NOTIFICATION)) with AudioAttributes USAGE_NOTIFICATION / CONTENT_TYPE_SONIFICATION, ONLY if AudioManager.ringerMode == RINGER_MODE_NORMAL (respect silent/vibrate modes — do not override). Stop any previous playback first. Wrap in try/catch.
- Implementation location: new file `UnlockOverlay.kt` (object with show(context, stats)/dismiss()), called from the service. Stats values must be passed in (title/body components) — refactor UnlockNotifier's string computation only as much as needed to share the three values (todayTotalText, unlocks, capLineText) with the overlay; do not change notification behaviour.

## Toggle (MainActivity)
- Switch `Big overlay on unlock`, prefs `overlay_on_unlock` in "settings", default ON. Effective from next unlock. Overlay permission status line + grant button placed under this switch.

## Unchanged
Widget, rotation patterns, cap, stats notification (1001), alert notification (1002), diagnostics.

## Version / deliverables
- versionCode 9, versionName "1.7"
- README: overlay section (permission grant steps, 4-second display, tap to dismiss, sound respects ringer mode).
- Do NOT run gradle/builds. Edit code only; report changed files and anything not implemented as specified.
