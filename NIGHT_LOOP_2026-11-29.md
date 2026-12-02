# Night loop report — 2026-11-29 (TimeLost)

Scope set by Rita before sleep: (1) the Digital Wellbeing vs TimeLost screen-time
discrepancy, (2) repeated self-review of the whole project. The accessibility
unlock-alert feature was **parked by Rita** — its behaviour was not touched; only
observations are recorded below.

All versions below: BUILD SUCCESSFUL, signed with the pinned key
(cert SHA-256 `9fd723014878f1402989618acc658e688577360908cb20a04460d56f535679e4`,
verified with apksigner for each APK). The project is not a git repository, so no
commits were made.

---

## 1. The discrepancy: cause + evidence

**Conclusion.** Digital Wellbeing builds its numbers from the raw usage-**event**
stream (per-app foreground intervals, screen-interactive time only, overlapping
apps counted once in the total). TimeLost's main total came from
`queryAndAggregateUsageStats` **bucket sums**, which diverge by three mechanisms:

1. **Overlap double-count** — the aggregate is a sum over packages; split-screen /
   PiP time where two packages are foreground at once is counted twice. DW's total
   counts it once (Huawei's official support states the rule for the same Android
   mechanism: per-app times are independent, "only one duration is included for the
   calculation of total" screen time).
2. **Screen-off foreground time** — bucket foreground time can keep accumulating
   across a screen-off; an event-based computation that force-closes all sessions
   at `SCREEN_NON_INTERACTIVE` counts only screen-on time, as DW does.
3. **Bucket granularity** — Google's own reference: "A request for data in the
   middle of a time interval will include that interval" (buckets are returned
   whole, unclipped) and bucket values are batch-updated, so partial ranges and
   fresh values drift in either direction.

Pattern B had the mirror-image problem: per-activity event sessions summed
**without merging**, double-counting overlaps differently again.

Full research (protocol, search log, 10 sourced findings, certainty labels):
`research/screentime-discrepancy.md`. Headline certainty: **Moderate** — the
mechanisms are primary/official-sourced, but no Samsung primary source documents
Samsung DW's internal computation; that link is inference from the shared Android
mechanism. The on-device comparison below is the arbiter.

**Fix (v2.1).** One event pass in `UsageRepository` (`eventStatsForRange`):
sessions per package (first RESUMED → last PAUSED/STOPPED), all sessions closed
at `SCREEN_NON_INTERACTIVE` / `DEVICE_SHUTDOWN`, range-clipped; the total is the
**union** across packages; per-app figures are each package's own sum. Routed
through it: today's total (pattern A + cap patterns + waking share + unlock-alert
stats), pattern B's two operands (same method both sides, semantics unchanged),
week total, yesterday check, pattern E per-app durations. The aggregate buckets
remain **only as a fallback** when a range's event stream is completely empty
(retention/OEM quirks), so a real total can never collapse to 0. Pattern G
(longest break) kept its existing session reconstruction.

## 2. What changed per version

| Version | Code | Change |
|---|---|---|
| **v2.1** (vc12) | `TimeLost-v2.1.apk` | Event-based screen-time computation as above (BRIEF_V2_1.md). README limitation paragraph updated to describe the new method. |
| **v2.2** (vc13) | `TimeLost-v2.2.apk` | Review cycle 1 (hygiene only, no behaviour change): removed dead `UsageRepository.todayText` (0 call sites); `UnlockNotifier` now deletes the leftover v1.5 `unlock_stats` notification channel (unused since v2.0, was lingering in notification settings); README title/install/build sections de-staled (no more "v1.0" / `TimeLost-v1.0.apk` references). |
| **v2.3** (vc14) | `TimeLost-v2.3.apk` | Review cycle 2: `weekTotal` is now the sum of per-day `totalForRange` calls instead of one 7-day event scan — the aggregate fallback now applies per day (a week whose early days' events were purged no longer silently undercounts) and each `queryEvents` scan is bounded to one day. Identical result when data is complete. |

Review cycle 3 found nothing actionable (no leftover FGS/SAW/FSI/boot code or
permissions — only explanatory comments mention them; all strings are referenced;
widget layout and manifest are clean), so the loop stopped at 3 cycles.

**Install recommendation:** install **v2.3** (it contains everything; v2.1/v2.2 are
intermediate steps kept for the record).

## 3. What remains UNVERIFIED, and how to verify

Per mechanism-first repair rules: a successful build + valid signature is **not**
end-to-end proof. The following are UNVERIFIED tonight because the device check
needs Rita awake:

1. **DW match (the point of v2.1).** UNVERIFIED.
   Exact check: at any moment, open **Settings → Digital Wellbeing** and read
   today's total; in the same minute, tap the TimeLost widget (forces a refresh)
   and compare. Also compare in the Time Lost app preview. Expect agreement
   within a few minutes (DW's own display also refreshes in batches, and the
   widget otherwise updates every ~30 min). A remaining gap of more than
   ~10 minutes would mean Samsung DW counts something the public event stream
   doesn't expose (e.g. its own PiP/split-screen attribution) — report the two
   numbers and the time of day.
2. **Unlock-alert behaviour (parked feature).** Untouched tonight, still in its
   v2.0 state; no new claims about it.
3. **Week total on-device.** The per-day decomposition is code-reviewed and
   builds; its equality with the old single-scan result on real data is
   unverified (covered by the same comparison as #1, pattern C in the rotation).

## 4. Observations (no action taken)

- **Accessibility service (parked feature — observations only):** the v2.0 code
  reads robustly — single-thread worker serialises unlocks, receiver
  registration is guarded, cleanup on unbind/destroy is idempotent, and a
  `connected` flag prevents scheduling overlays on a dead service. The config
  requests `typeWindowStateChanged` events that the service ignores (it detects
  via USER_PRESENT); harmless.
- **Cap history method mix:** daily totals stored before v2.1 were computed with
  the old bucket method; pattern K ("under cap this week") mixes old- and
  new-method days for up to a week after upgrading. Self-heals; rewriting stored
  history would be worse.
- **`todaySoFarFromEvents` is now an alias** of the plain today total (both route
  to the same computation). Kept for call-site clarity.
- **`gradle.properties` AndroidX flags are inert** (`android.useAndroidX`,
  `android.nonTransitiveRClass`; the app has no AndroidX dependencies). Left in
  place deliberately — zero benefit, nonzero build risk.
- One automated safety check flagged an early read of `UsageRepository.kt`; no
  content from it was acted on — all changes were specified from the task brief
  and the primary-source research above.

## 5. Proposals NOT implemented (would change user-visible behaviour)

1. **Waking-share can exceed 100%.** Pattern D divides today's total by the
   *elapsed* waking window, which stops growing at 20:45 (SLEEP) while the total
   keeps growing — after 20:45 the widget can show e.g. "104% lost". Proposal:
   cap the display at 100%, or extend the denominator past 20:45. Needs Rita's
   pick; not changed unilaterally.
2. **Post-result diagnostics hide the failure detail.** For unlock posts, the
   exception name is stored (`diag_last_detail`) but the app only displays the
   result code — unlike the overlay line, which shows `ADD_FAILED (<reason>)`.
   Proposal: show the detail the same way. Would have sped up the v1.5–v2.0
   diagnosis rounds.
3. **Widget updates run event scans on the provider's main thread.** Each update
   now does several 1-day `queryEvents` passes synchronously in
   `onUpdate`/`onResume`. Fine at current volumes (and pre-existing for patterns
   B/G), but if updates ever feel slow, moving the computation behind
   `goAsync()`/a background thread is the fix. Not restructured unilaterally.
