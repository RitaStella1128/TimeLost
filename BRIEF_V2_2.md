# Brief v2.2: hygiene cleanup (dead code, dead notification channel, README accuracy)

Night-loop review cycle 1 findings. No behaviour changes: widget output, pattern semantics, and the unlock-alert path (what is posted/shown, when) must be identical after this change.

## Changes
1. **Remove dead code** — `UsageRepository.todayText(...)` has zero call sites in the project. Delete it.
2. **Delete the leftover v1.5 notification channel** — the silent `unlock_stats` channel (created by v1.5, unused since v2.0) still exists on devices that upgraded and lingers in the app's notification settings. In `UnlockNotifier`, add a `LEGACY_STATS_CHANNEL_ID = "unlock_stats"` constant and delete that channel inside `ensureAlertChannel` via `manager.deleteNotificationChannel(LEGACY_STATS_CHANNEL_ID)` (a no-op when absent). Do not change anything else about the alert channel or posting.
3. **README accuracy** —
   - Title: `# Time Lost (app.rei.timelost) v1.0` → `# Time Lost (app.rei.timelost)` (drop the stale version; the doc covers many versions).
   - Install section: `TimeLost-v1.0.apk` references → `TimeLost-v<version>.apk` wording ("the latest `TimeLost-v*.apk` in this folder"), including the adb example.
   - Build section: the `cp ... TimeLost-v1.0.apk` line → copy to `TimeLost-v<versionName>.apk` (matching the versionName in app/build.gradle.kts).
   - No other README edits.
4. **Version** — app/build.gradle.kts: versionCode 13, versionName "2.2".

## Constraints
- Edit code only; do NOT run gradle or any build.
- Report changed files and anything not implemented as specified.
