# Brief v1.6 delta: alerting notification (sound + heads-up) on every unlock

## Decision (Rita, after v1.6 brief was written)
On every unlock the notification must also RING and pop up (heads-up). The v1.6 foreground-service stats notification (ID 1001, silent, ongoing) stays as-is. Add a SECOND, alerting notification:

## Alert notification
- New channel `unlock_alerts`, name `Unlock alerts`, IMPORTANCE_HIGH, default notification sound (do not silence it), vibration enabled with default pattern, lockscreen visibility public.
- ID 1002. Same content as the stats notification (title `Unlocks today: <n>`, big text time lost + cap line) — reuse the same computed strings; factor the string-building so both notifications share it.
- setOnlyAlertOnce(false) so it alerts on EVERY unlock even though the ID is reused. setAutoCancel(true). setTimeoutAfter(10_000) so it removes itself from the shade after 10 s (the persistent stats notification remains). Category: CATEGORY_REMINDER. Priority PRIORITY_HIGH for pre-26 fallback.
- Posted by UnlockWatchService's USER_PRESENT handler right after the stats notification (1001) update, only when the stats computation succeeded (same conditions as a POSTED outcome). Not posted by the boot receiver or service start.
- Test button in MainActivity: after the existing test post, ALSO post the alert once (same conditions) so Rita can preview sound + pop-up from the app.
- Toggle OFF suppresses both notifications (service is stopped anyway; test button respects the same outcome logic — if postIfAllowed does not return POSTED, no alert either).

## Version stays
Keep versionCode 8 / versionName "1.6" (this delta is part of v1.6, not yet shipped). README: mention the alert briefly. Edit code only; do NOT run builds. Report changed files and anything not implemented as specified.
