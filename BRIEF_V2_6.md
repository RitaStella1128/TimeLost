# Brief v2.6: fix phantom long sessions (Settings credited 4h 31m) — single-foreground session model

## Diagnosis (proven by v2.5 breakdown on device, 2026-12-01)
Today's breakdown: Settings (com.android.settings) = 4h 31m of the 4h 50m union total, while Digital Wellbeing's total is 19m and its per-app values match TimeLost's other apps closely. Cause: eventStatsForRange tracks open activities per package (package -> className -> start) and closes a package only when ALL its activities have paused/stopped. One leaked activity (a RESUMED whose matching PAUSED never arrives under the same className — happens with Samsung Settings' many sub-activities) keeps the package "open" until the next screen-off, so it absorbs nearly every screen-on period.

## Fix: rewrite the session tracking inside eventStatsForRange as a single-foreground model
- State: `currentPkg: String?`, `currentSince: Long`.
- ACTIVITY_RESUMED for pkg P at t:
  - If currentPkg == P: ignore (keep currentSince).
  - Else: if currentPkg != null, emit(currentPkg, currentSince, t). Set currentPkg = P, currentSince = t.
- ACTIVITY_PAUSED or ACTIVITY_STOPPED for pkg P at t:
  - If currentPkg == P: emit(P, currentSince, t); currentPkg = null.
  - Else: ignore — EXCEPT the range-start edge case: if currentPkg == null AND no interval has been emitted yet AND this is the first activity event seen for P in the range, emit(P, start, t) (it was already foreground when the range began).
- SCREEN_NON_INTERACTIVE / DEVICE_SHUTDOWN at t: if currentPkg != null, emit and clear.
- After the loop: if currentPkg != null, emit(currentPkg, currentSince, end).
- Keep: timestamp clamping into [start, end], sawAnyEvent, per-package interval lists -> mergedLength per package, union = mergedLength of all intervals, EventStats shape, and the aggregate fallback in callers. Remove the now-unused openActivities/packageOpenStart/seen/firstCloseAll machinery from this function.
- Do NOT touch sessionsFromEvents (pattern G keeps its existing reconstruction in this version).

## Unchanged
Patterns' semantics and visuals, breakdown view (it will now show the corrected numbers), cap, accessibility feature.

## Version / deliverables
- versionCode 17, versionName "2.6"
- README: note the single-foreground model and why (leaked-activity robustness), in the computation section.
- Do NOT run gradle/builds. Edit code only; report changed files and anything not implemented as specified.
