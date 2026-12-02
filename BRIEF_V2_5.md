# Brief v2.5: per-package breakdown view (diagnose the DW gap)

## Purpose
TimeLost's daily total is much larger than Digital Wellbeing's. Suspected cause: the union total includes launcher (One UI Home) and System UI time that DW excludes. Before changing the computation, make the per-package contributions visible so the gap can be attributed exactly.

## Additions
1. UsageRepository: `fun todayBreakdown(context): Breakdown?` where Breakdown contains:
   - `unionMillis: Long` (today's union total, same value as todayForegroundMillis)
   - `perPackage: List<Pair<String, Long>>` — ALL packages with >0 ms today, sorted descending, from the same event pass (eventStatsForRange perPackageMillis; if the event stream is empty, fall back to perPackageForRange like topAppToday does). NO exclusions (launcher, SystemUI, self included).
   - Null without permission.
   Reuse the existing appLabel() for labels.
2. MainActivity: a "Today's breakdown" section at the bottom:
   - A button `Show breakdown` that computes off the main thread (single background executor or kotlin Thread) and renders into a TextView below it.
   - Render format, one line per package, top 12: `<label> — <formatted duration>` and if the label differs from the package name's last segment, append nothing else; keep lines short. After the list, two summary lines: `Union total: <format>` and `Sum of apps: <format of per-package sum>`.
   - If permission missing: show `Usage permission not granted`.
   - The button can be tapped again to refresh.
3. No changes to any computation, patterns, widget, or the accessibility feature.

## Version / deliverables
- versionCode 16, versionName "2.5"
- README: one short paragraph on the breakdown section and its diagnostic purpose.
- Do NOT run gradle/builds. Edit code only; report changed files and anything not implemented as specified.
