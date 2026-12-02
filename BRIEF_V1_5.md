# Brief v1.5: fixed notification on every unlock

## Decision (Rita)
On EVERY unlock, post a notification showing unlock count, screen time, and remaining cap time. Deterministic fixed format every time — NOT random, NOT rotating (unlike the widget).

## Receiver
- Manifest-registered BroadcastReceiver for `android.intent.action.USER_PRESENT` (exported=false). It is on Android's implicit-broadcast exemption list; do not add a foreground service.
- onReceive: use goAsync() and compute stats off the main thread, then post/update the notification, then finish the pending result.
- If usage-access permission is missing: post nothing.
- If the unlock-notifications toggle (below) is OFF: post nothing.

## Notification (single, updated in place)
- Fixed notification ID (e.g. 1001): every unlock UPDATES the same notification, never stacks new ones.
- Channel id `unlock_stats`, name `Unlock stats`, IMPORTANCE_LOW, no sound, no vibration, setOnlyAlertOnce(true), no heads-up.
- Content (BigTextStyle), all values as of this unlock:
  - Title: `Unlocks today: <n>`
  - Big text, 3 lines:
    - `Time lost: <today total base format>`
    - `Cap remaining: <cap-today> left` OR `Over your cap: +<diff>` OR (cap unset) `Cap: not set`
    - `Unlocks today: <n>` is already the title; third line instead: `Longest break: <G pattern value>` — NO. Keep exactly Rita's 3 items: unlock count (title), screen time, remaining. Big text lines = `Time lost: ...` and `Cap remaining: ...` only. Do not invent extra lines.
- Unlock count: same KEYGUARD_HIDDEN count as pattern F. Note in code comment: the current unlock's event may not be recorded yet, count can lag by one occasionally.
- Tap notification -> opens MainActivity. AutoCancel=false. Small icon: use a built-in android drawable (e.g. android.R.drawable.ic_lock_idle_alarm).
- Notification permission: add POST_NOTIFICATIONS to the manifest (runtime permission on API 33+). MainActivity: if not granted, show a short status line + button to request it (ActivityCompat.requestPermissions). Notification posting checks ContextCompat permission first and silently skips if not granted (except pre-33 where it is install-time).

## Toggle (MainActivity)
- Switch in MainActivity: `Notify on every unlock`, prefs key `unlock_notify` in the "settings" prefs file, default ON. Changing it takes effect from the next unlock. If turned ON while notification permission missing, still request permission via the existing flow.

## Unchanged
Widget rotation, cap logic, all patterns, responsive sizing. No other new permissions (POST_NOTIFICATIONS is the only addition).

## Version / deliverables
- versionCode 6, versionName "1.5"
- README: add the unlock-notification behaviour, the battery note (if notifications stop arriving, set the app to "Never sleeping" / exclude from battery optimization in One UI settings), and the count-lag caveat.
- Do NOT run gradle/builds (blocked in your session). Edit code only; report changed files and anything not implemented as specified.
