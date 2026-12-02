# Brief v2.3: week total = sum of per-day event totals (fallback granularity + bounded scans)

## Why
v2.1 routes `weekTotal` through one `totalForRange(Monday 00:00, now)` call. Two problems with the single 7-day event scan:
1. The aggregate fallback only fires when the WHOLE range's event stream is empty. If an OEM build has purged events for the first days of the week but not the later ones, the week silently undercounts instead of falling back for the purged days.
2. One queryEvents pass over up to 7 days on the widget update path is the largest scan in the app; per-day passes bound each scan to a day (same as every other caller).

## Change (UsageRepository.weekTotal only, plus version)
- Rewrite `weekTotal` as the sum of per-day totals: for each day from Monday 00:00 through today, call the existing `totalForRange(dayStart, min(dayEnd, now))` and sum the results.
- If any day returns null (no permission / SecurityException), return null overall (same contract as today).
- Days are disjoint and each day's computation already clips intervals at the day boundary, so with complete data the result is identical to the single-range computation. Do not change `totalForRange`, `eventStatsForRange`, or any other function.
- app/build.gradle.kts: versionCode 14, versionName "2.3".
- No README change needed (the method description stays accurate). No other files.

## Constraints
- Edit code only; do NOT run gradle or any build.
- Report changed files and anything not implemented as specified.
