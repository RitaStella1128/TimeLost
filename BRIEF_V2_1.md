# Brief v2.1: unify screen-time computation on the event-based method (match Digital Wellbeing)

## Why (researched — see research/screentime-discrepancy.md for sources)
Rita sees Samsung Digital Wellbeing (DW) and TimeLost totals diverge. Findings:
- DW builds its numbers from the UsageEvents stream: per-package foreground intervals, screen-interactive time only, and its headline total counts overlapping foreground time (split-screen/PiP) ONCE.
- TimeLost's main total uses queryAndAggregateUsageStats bucket sums: a per-package sum that double-counts overlaps, can include screen-off foreground time, and returns whole intersecting buckets unclipped.
- Pattern B sums per-activity event sessions unmerged: double-counts overlaps too, differently.

## Change (UsageRepository.kt only, plus version + one README paragraph)
Implement ONE event pass and route all totals through it:

1. New private core `eventStatsForRange(context, start, end): EventStats?` where
   `EventStats(val unionMillis: Long, val perPackageMillis: Map<String, Long>, val sawAnyEvent: Boolean)`.
   - Single `queryEvents(start, end)` iteration. Null without permission or on SecurityException.
   - Track open activities per package (package -> className -> openTimestamp). A package's foreground interval opens when its first activity resumes and closes when its last open activity pauses/stops.
   - ACTIVITY_RESUMED opens (if the same activity is somehow already open, keep the earlier timestamp). ACTIVITY_PAUSED / ACTIVITY_STOPPED close that activity; if it was the package's last open activity, emit the package interval [packageOpenStart, t].
   - An activity whose first event in range is PAUSED/STOPPED counts as open since `start` (mirror the existing sessionsFromEvents `seen` behaviour, per activity).
   - SCREEN_NON_INTERACTIVE closes ALL open package intervals at t. SCREEN_INTERACTIVE opens nothing by itself.
   - DEVICE_SHUTDOWN closes all open intervals at t.
   - Intervals still open at `end` close at `end`. Clamp every timestamp into [start, end]; drop zero/negative intervals. Skip events with null packageName.
   - unionMillis = total length of the merged (union) set of ALL packages' intervals. perPackageMillis = per-package sum of that package's own intervals (no cross-package merge).
   - sawAnyEvent = whether the event stream contained at least one event of any type.
2. Routing:
   - `totalForRange`: eventStats union; if eventStats != null && !sawAnyEvent, fall back to the existing aggregate sum (perPackageForRange values sum). If eventStats == null, return null.
   - `todaySoFarFromEvents` and `yesterdaySameTimeTotal`: return the eventStats union for their ranges (same fallback rule as totalForRange). Pattern B semantics unchanged (signed diff of the two).
   - `topAppToday`: per-package durations from eventStats.perPackageMillis for today; if !sawAnyEvent, fall back to the existing aggregate perPackageForRange map. Same exclusion set and label logic.
   - `weekTotal`, `yesterdayTotal`, `todayForegroundMillis`: unchanged signatures (they flow through totalForRange).
   - `longestBreakMillisToday` / `sessionsFromEvents` / `foregroundFromEvents`: keep sessionsFromEvents for pattern G. foregroundFromEvents may become unused — if nothing calls it after this change, remove it; if pattern B previously used it, repoint B as above. Do not change pattern G's behaviour.
   - Keep perPackageForRange (aggregate) — it is now the fallback path.
3. No changes to: format/formatSigned, pattern order/semantics, strings, layouts, widget visuals, CapStore, MainActivity, the accessibility service, UnlockNotifier/UnlockOverlay behaviour. UnlockNotifier consumes todayForegroundMillis/unlockCountToday — signatures unchanged, no edits needed there unless compilation requires it.

## Version / docs
- app/build.gradle.kts: versionCode 12, versionName "2.1".
- README: in "Update frequency (limitation)", replace the sentence "The total is the sum of foreground time for all apps from local midnight to now, read from UsageStatsManager. Android collects these stats in daily buckets, so the figure can differ slightly from Samsung's Digital Wellbeing." with a description of the new method: totals are rebuilt from the raw usage-event stream the same way Digital Wellbeing builds them (per-app foreground sessions, screen-off ends all sessions, simultaneous apps counted once in the total), with the aggregate buckets kept only as a fallback when the event stream is empty; figures can still differ slightly from Digital Wellbeing (picture-in-picture / split-screen attribution).

## Constraints
- Edit code only; do NOT run gradle or any build.
- Report: changed files, how each routing point was implemented, anything not implemented as specified.
