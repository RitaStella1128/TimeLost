# Brief v2.4: fix waking-share pattern (D) denominator semantics

## Problem (observed on device, 2026-12-01 04:34)
Pattern D showed "67% lost" four minutes after wake time. Current implementation: numerator = today's total since midnight; denominator = minutes elapsed since WAKE (4:30) clamped at SLEEP (20:45). Two defects: (1) tiny denominator right after wake makes the percentage meaningless; (2) numerator includes pre-wake usage and denominator stops at 20:45, so the value can exceed 100% in the evening.

## Fix (UsageRepository + pattern D caller)
- Pattern D's share must mean: of the time since wake-up until now, how much was screen time.
  - Numerator: foreground total for [today at WAKE_HOUR:WAKE_MINUTE, now] using the existing event-based total function (totalForRange over that window).
  - Denominator: (now - wake) in whole minutes, NO upper clamp at SLEEP.
  - Return/skip (pattern unavailable) when elapsed < 30 minutes, or now <= wake.
  - With union event totals the result cannot exceed 100; still clamp the final percent to 100 defensively.
- Rework wakingSharePercent accordingly (change its inputs to accept the since-wake millis; keep the percent rounding as-is). Update its only caller (pattern D) to pass the since-wake total. If other callers exist, adapt them the same way.
- WAKE/SLEEP constants: SLEEP is no longer used by this pattern; keep the constant if other code uses it, otherwise leave it (do not churn unrelated code).

## Unchanged
All other patterns, widget visuals, accessibility feature, cap logic.

## Version / deliverables
- versionCode 15, versionName "2.4"
- README: one line in the pattern D description reflecting since-wake semantics + 30-minute minimum.
- Do NOT run gradle/builds. Edit code only; report changed files and anything not implemented as specified.
