# Screen-time discrepancy: Samsung Digital Wellbeing vs TimeLost — research

## Stage 0 protocol (written 2026-11-29, before searching)

- **Question (decision frame):** Which computation available to a third-party app via
  UsageStatsManager best matches Samsung Digital Wellbeing's "screen time" total for
  today: (A) `queryAndAggregateUsageStats` bucket sums (TimeLost's current pattern A),
  (B) raw UsageEvents RESUMED/PAUSED session sums without cross-package merge
  (TimeLost's current pattern B), or (C) event-based union of foreground intervals
  intersected with screen-interactive periods?
- **Comparator:** incumbent A; do-nothing = keep A and accept the divergence.
- **Outcome:** expected absolute difference vs DW's displayed daily total on the same
  device at the same moment; secondary: internal consistency between TimeLost patterns.
- **Include:** Android developer documentation (primary), AOSP source/issue tracker,
  Samsung official/support material on Digital Wellbeing, reputable technical analyses
  that name their method. **Exclude:** unsourced forum guesses, SEO content farms.
- **Sources to search:** developer.android.com reference + guides, issuetracker.google.com,
  samsung.com support / Samsung developers, targeted web search for DW methodology.
- **Stopping rule:** source list exhausted, or two consecutive searches add no new
  mechanism. Time-boxed to this night session.
- **What would change my mind:** primary documentation that DW itself reads the same
  aggregate buckets (then A is correct and divergence must come from elsewhere, e.g.
  package inclusion), or that event data is too incomplete on Samsung devices.
- **Prior expectation:** DW is event-based (it shows per-app timelines), so C should
  match best; A deviates via bucket caching/granularity and inclusion differences;
  B deviates via unmerged overlaps (split-screen/PiP/transition overlap).

## Search log (PRISMA-S-lite)

All searches run 2026-11-29 (night session), web search + direct page reads.

| # | Source | Query / page | Hits used |
|---|--------|--------------|-----------|
| 1 | Web search | `queryAndAggregateUsageStats inaccurate totalTimeInForeground differs Digital Wellbeing` | Cap-go plugin docs (bucket semantics), Huawei support |
| 2 | Web search | `how does Digital Wellbeing calculate screen time UsageStats events screen on` | HAWX technical analysis, dev.to AOSP-storage analysis, DW forensic analyses (thebinaryhick, androidforensics.org) |
| 3 | Web search | `UsageStatsManager queryEvents ACTIVITY_RESUMED compute screen time merge overlapping sessions` | ScreenTimeFork open-source implementation, Cap-go docs |
| 4 | developer.android.com (primary) | `UsageStatsManager` API reference, read in full | Class doc: interval inclusion rule; method docs |
| 5 | developer.android.com (primary) | `UsageStats` API reference, read in full | `getTotalTimeInForeground` / `getTotalTimeVisible` definitions |
| 6 | Web search | `Samsung Digital Wellbeing screen time different from other apps usage stats community` | Samsung Community incl. Samsung Customer Support reply |
| 7 | Web search (negative case) | `"queryAndAggregateUsageStats" wrong OR overcount OR "more than" screen time issue tracker` | KinderGuard issue #16 (daily-bucket undercount), API reference |

Benchmark check (doctrine Stage 1): the search set retrieved all three must-find items —
(1) the official API reference's interval rule, (2) an OEM-official definition of screen
time (Huawei support; Samsung support via community), (3) a concrete negative case for
bucket aggregation (KinderGuard issue #16). PASS.

PRESS self-check: queries translate the Stage-0 question (mechanism of A vs B vs C);
both vocabularies used (API names + "screen time"/"Digital Wellbeing" vernacular);
no limits/filters applied that could silently drop evidence. One gap found in audit
(Stage 4): no Samsung primary document describes Samsung DW's internal computation —
Samsung-side claims therefore rest on a Samsung Support statement about what DW counts
plus inference from the shared Android mechanism. Certainty capped at Moderate for the
Samsung-specific claim; the on-device comparison (below) is the arbiter.

## Findings

Descriptive — what the sources say:

| # | Claim | Source | Type |
|---|-------|--------|------|
| F1 | Usage data is aggregated into day/week/month/year buckets. "A request for data in the middle of a time interval will include that interval" — buckets intersecting the requested range are returned whole, not clipped to the range. | developer.android.com, `UsageStatsManager` reference (primary) | Verified fact |
| F2 | `queryAndAggregateUsageStats` "queries for all stats in the given range (using the best interval for that range), merges the resulting data, and keys it by package name" — i.e. it sums the pre-aggregated bucket values (`totalTimeInForeground`) as stored. | developer.android.com (primary) | Verified fact |
| F3 | `getTotalTimeInForeground` = "the total time this package spent in the foreground". A separate `getTotalTimeVisible` exists because "an app may be visible but not considered foreground" (multi-window). | developer.android.com, `UsageStats` reference (primary) | Verified fact |
| F4 | Digital Wellbeing is a front end over the same UsageStats data: it keeps its own copy of the **event stream** (Google DW's `app_usage` DB mirrors UsageEvents codes) and builds per-package foreground intervals from events; the dashboard total is foreground time while the screen is on/interactive. | Forensic analyses of DW's database (thebinaryhick.blog; androidforensics.org); HAWX technical analysis | Verified fact (Google DW); inference for Samsung DW |
| F5 | OEM-official definition of the same mechanism: "the system calculates only the length of time for which an app runs in the foreground"; in Multi-Window/Split screen "the screen time of each screen … is independently calculated, and **only one duration is included for the calculation of total** screen time" — i.e. per-app times are independent, but the headline total counts overlapping time once. | Huawei Consumer Support (official) | Verified fact (Huawei's Android skin); strong inference for the shared Android mechanism |
| F6 | Samsung Customer Support: Digital Wellbeing "counts the total screen on time" (of app usage), unlike Battery activity which also counts lock-screen/home-UI time. | Samsung Community, support reply | Verified statement; low technical depth |
| F7 | Event-stream traps documented by practitioners: screen-off (`SCREEN_NON_INTERACTIVE`) must close every open session; a dead battery sends no shutdown event; "Total screen time ≠ the sum of app times. Split screen puts two apps in front at once; use screen-on time for the total." | dev.to analysis citing AOSP storage rules | Reasonable inference / practitioner evidence |
| F8 | Retention (AOSP cleanup rules): raw events ≈ 10 days, daily summaries ≈ 10 days (per the same analysis). Event-based computation is therefore viable for today/yesterday/current week, not for long history. | dev.to citing AOSP | Reasonable inference |
| F9 | Negative case for buckets: `queryUsageStats(INTERVAL_DAILY)` can return multiple rows per package across internal buckets; naive consumers undercount. Bucket values are also batch-updated by the system service, not real-time. | KinderGuard issue #16; javathinking analysis | Verified fact (existence of the failure mode) |
| F10 | Split-screen / PiP attribution is fuzzy in every method: "split screen often counts only the focused pane", PiP "can be credited to the last full-screen app or dropped". No public-API method reproduces DW bit-for-bit here. | HAWX technical analysis | Reasonable inference |

Analytical — what I conclude from the above:

1. **Why TimeLost (aggregate) diverges from DW.** Three independent mechanisms, all
   pushing in the same direction (TimeLost ≥ DW typically):
   - **Overlap double-count.** The aggregate total is a *sum over packages* of
     foreground times. Whenever two packages are foreground simultaneously
     (split-screen, PiP over another app, transition overlaps), that time is counted
     twice. DW's headline total counts overlapping time once (F5, F7).
   - **Screen-off foreground time.** Bucket foreground time accumulates between
     RESUMED and PAUSED as recorded by the system service; sessions that span a
     screen-off (e.g. an activity left resumed over the lock screen, OEM-specific
     pause behaviour) can keep accumulating in buckets. An event-based computation
     that force-closes all sessions at `SCREEN_NON_INTERACTIVE` counts only
     screen-interactive time, which is what DW displays (F4, F7).
   - **Bucket granularity / no clipping / batch updates.** Intersecting buckets are
     returned whole (F1) and are updated in batches, so partial-range queries
     ("yesterday until this time", week-to-date) and fresh values can be off in
     either direction (F1, F9). For the plain "today 00:00 → now" range this is the
     smallest of the three effects, but it is not zero on Samsung builds whose
     internal bucket boundaries are not local midnights.
   Certainty: **Moderate** (mechanisms F1–F3, F5 are primary/official; the claim that
   Samsung DW specifically implements F4's event method is inference — biggest
   limitation: no Samsung primary source for its internal computation).
2. **Why pattern B (unmerged event sum) also diverges, differently.** It sums
   per-activity sessions without merging, so simultaneous activities (even within
   one package during transitions, and across packages in split-screen) double-count,
   and it does not close sessions at screen-off. It can therefore exceed even the
   aggregate figure. Its only virtue was internal consistency (same method both days).
3. **The closest public-API approximation of DW** is: one pass over `queryEvents`,
   sessions built per package (RESUMED→PAUSED/STOPPED), all sessions force-closed at
   `SCREEN_NON_INTERACTIVE` and at `DEVICE_SHUTDOWN`, range-clipped; the **total** is
   the duration of the *union* of all packages' sessions; **per-app** figures are each
   package's own session sum (F5: per-app independent, total counts overlap once).

## Decision

Adopt method C (event-based, union total, screen-interactive clipping) as the single
computation for:
- today's total (pattern A and everything fed by it: cap patterns I/J/K, waking share D,
  the unlock-alert stats),
- `totalForRange` generally (week total C-pattern, yesterday existence check),
- pattern B's two operands (so B's diff uses the same method as A — semantics unchanged:
  still a signed today-vs-yesterday-same-time difference),
- pattern E's per-package durations (per-package session sums from the same pass).

Keep the aggregate path only as a **fallback** for ranges where the event stream comes
back completely empty (retention-expired or OEM event quirks, F8/F9): an empty event
stream must not turn a real total into 0. Pattern G (longest break) keeps its existing
session reconstruction — it already merges across packages for gap-finding and its
semantics are not a "total".

Residual, accepted divergence vs DW (cannot be removed via public APIs): PiP and
split-screen attribution fuzziness (F10), and any Samsung-DW-specific inclusions that
no primary source documents. The DW match is therefore **UNVERIFIED** until Rita
compares DW's displayed total with the widget total at the same moment on the device.

Flow count: 7 searches/reads → 10 findings used. Limitations: English sources only;
Samsung DW internals undocumented (Moderate certainty cap); no grey/issue-tracker
search on issuetracker.google.com itself (web search covered its public mirrors).
Reflexivity: prior expectation was "C matches best" — the search actively looked for
the overturning case (DW reading the same buckets); none was found, and F4/F5 point
the other way, but the Samsung-specific link remains inference, stated as such.

