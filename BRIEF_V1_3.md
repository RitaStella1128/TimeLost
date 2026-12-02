# Brief v1.3: add patterns F (unlocks), G (longest break), H (fresh-start line1)

## Decision (Rita)
Add research patterns #1, #5, #3 to the v1.2 rotation. Everything from v1.1/v1.2 stays unless changed here.

## New rotation cycle (12 steps, base A every other step = 50%)
`A, B, A, C, A, D, A, E, A, F, A, G` then repeat.
Same mechanics: per-widget step in SharedPreferences, advance 1 per content computation, skip unavailable patterns (max tries = cycle length), no-permission display unchanged and does not advance.

## Pattern F — unlocks
- line1: `Unlocks today`
- line2: count as plain integer, e.g. `87`
- Count = number of UsageEvents.Event.KEYGUARD_HIDDEN events from today 00:00 local to now (queryEvents). Known caveat (accepted): unlocks without a lock screen are undercounted. If count == 0 -> unavailable, skip.

## Pattern G — longest break
- line1: `Longest break today`
- line2: duration in base format, e.g. `2h 15m`
- Definition: longest phone-free interval within today's waking window [04:30, min(now, 20:45)] (reuse WAKE/SLEEP constants). Build usage sessions from the same event-based reconstruction already used for pattern B (ACTIVITY_RESUMED/PAUSED pairing across all packages; merge overlapping sessions). Breaks = gaps between merged sessions, including [04:30 -> first session start] and [last session end -> min(now,20:45)].
- Unavailable when: now <= 04:35 (window too small), or event data empty. Also unavailable if the longest break < 5 minutes? No — display whatever it is; only the two conditions above skip it.

## Pattern H — fresh start (NOT a rotation step)
- Modifies pattern A only: on Mondays, A's line1 becomes `New week. Clean slate.`; on the 1st of a month, A's line1 becomes `New month. Clean slate.` (month takes precedence if both). Line2 stays today's total. Other patterns unaffected.

## Implementation notes
- UsageRepository: add unlockCountToday(), longestBreakMillisToday(). Reuse/extract the event-session reconstruction from pattern B where sensible instead of duplicating logic.
- strings.xml: add line1 strings for F and G, and the two fresh-start line1 variants.
- MainActivity unchanged.

## Version / deliverables
- versionCode 4, versionName "1.3"
- Do NOT run gradle/builds (blocked in your session). Edit code only; report changed files, how F and G compute their numbers, edge cases handled, and anything not implemented as specified.
