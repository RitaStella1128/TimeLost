# Brief v1.2: rotating display patterns (decided by Rita)

## Decision
Rotate the widget's displayed metric on every update (system 30-min cadence AND tap-to-refresh). Base pattern appears every other step (50%). Cycle of 8 steps:
`A, B, A, C, A, D, A, E` then repeat. A=base.

## Patterns (line1 / line2, same visual style as now: white, centered, line2 big bold, transparent)
- A base: `Time lost today` / today's total, e.g. `4h 55m`
- B vs yesterday: `vs yesterday` / signed diff of (today so far) vs (yesterday from 00:00 to the same clock time as now), e.g. `+38m`, `-24m`, `+1h 05m`, `0m` when equal. Format absolute part like base duration; prefix `+` or `-`.
- C week: `Time lost this week` / total from Monday 00:00 local to now (may exceed 24h, e.g. `28h 13m`)
- D waking share: `Of waking hours today` / `31% lost`. Waking window constants: WAKE 04:30, SLEEP 20:45 local (Rita's fixed schedule; put as named constants with a comment). Denominator = waking minutes elapsed today: clamp(now, 04:30..20:45) - 04:30. Percent = round(todayTotal / elapsed * 100). If now < 04:30 (elapsed 0) -> pattern unavailable.
- E biggest drain: line1 `Biggest drain: <app label>` (truncate label to 16 chars), line2 = that app's today duration e.g. `1h 22m`. Top app by totalTimeInForeground today, EXCLUDING: own package app.rei.timelost, com.android.systemui, Samsung launcher (com.sec.android.app.launcher), com.android.settings, android. Label via PackageManager applicationLabel; fallback = package last segment.

## Mechanics
- Persist rotation step per widget id in SharedPreferences (key includes appWidgetId). Advance by 1 on each content computation for that widget (onUpdate, options-changed, refresh broadcast all count as one computation per call of the per-widget update function).
- Skip unavailable patterns: if the pattern at the current step has no data (no permission -> whole widget stays the existing no-permission display and do NOT advance; B: yesterday total == 0 and no usage recorded; D: before 04:30; E: no eligible app), advance to the next step (max 8 tries) until a displayable pattern is found; A is always displayable when permission exists.
- No permission: unchanged from v1.0/v1.1 behaviour (line2 `--`, tap opens MainActivity), rotation does not advance.
- Tap with permission: refresh broadcast -> advances rotation by one step (this is intended: tap = next pattern + fresh numbers). Keep MainActivity's Refresh button behaviour (it triggers widget update, so it also advances; fine).
- Responsive text sizing from v1.1 stays exactly as-is and applies to all patterns.
- UsageRepository: add functions as needed (totalForRange(start,end), yesterdaySameTimeTotal(), weekTotal(), topAppToday()). Reuse existing aggregation approach (queryAndAggregateUsageStats with daily fallback) per range.

## Version / deliverables
- versionCode 3, versionName "1.2"
- Do NOT run gradle/builds (blocked in your session). Edit code only; report changed files + how each pattern computes its numbers + any pattern you could not implement as specified and why.
