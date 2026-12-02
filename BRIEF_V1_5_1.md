# Brief v1.5.1: diagnostics for unlock notification not appearing

## Problem
On Rita's S25, no notification appears on unlock. Code review found no logic error. Silent-skip design makes the failing stage invisible. Add diagnostics; do NOT change the notification behaviour itself.

## Changes
1. `UnlockNotifier.postIfAllowed` returns a result enum instead of Unit: POSTED, SKIPPED_TOGGLE_OFF, SKIPPED_NO_USAGE_PERMISSION, SKIPPED_NO_NOTIF_PERMISSION, SKIPPED_NO_DATA (unlocks or today total null), FAILED_EXCEPTION (include exception simple name in a stored detail string). Keep all existing behaviour; just report.
2. UnlockReceiver: on every USER_PRESENT, write to "settings" prefs: `diag_last_present_ms` = now, `diag_last_result` = result name, `diag_last_detail` = exception name or "". Then finish.
3. MainActivity diagnostics section (below the unlock-notify switch):
   - Line 1: `Last unlock signal: <HH:mm:ss or "none yet">`
   - Line 2: `Last post result: <result name or "none yet">`
   - Button `Send test notification`: calls postIfAllowed directly (off main thread), then refreshes the two lines and shows the result in a Toast. The test call must NOT overwrite diag_last_present_ms, but DOES update diag_last_result with prefix `TEST: `.
   - Refresh these lines in onResume like the rest of the screen.
4. strings/layout as needed, same visual style.

## Version
versionCode 7, versionName "1.5.1". Edit code only; do NOT run builds. Report changed files.
