# Brief v1.4: user-set daily cap in app + 3 cap patterns

## Decision (Rita)
The daily cap is set by the user inside the app (MainActivity), not hardcoded. Add the 3 cap-dependent patterns from the research: cap remaining/over, question form, under-cap week proportion.

## Cap setting (MainActivity)
- SharedPreferences key `daily_cap_minutes` (Int). Unset = -1/absent.
- UI section in MainActivity: shows current cap (`Cap: 5h 00m` or `Cap: not set`), controls to set hours (0-16) and minutes (0-59, 5-min steps acceptable), Save button, Clear button (removes cap). Keep the existing dark/simple style of the activity; no new permissions.
- After Save/Clear, trigger a widget update (same mechanism as the existing Refresh button).
- Compact cap format helper: minutes==0 -> `5h`; else `5h 30m`; <1h -> `45m`. Reuse for pattern texts.

## Daily totals storage (needed for pattern K)
- On every widget content computation and every MainActivity refresh, store today's total: prefs key `total_<yyyy-MM-dd>` = max(existing, today's total millis) (totals only grow intraday; max is the best end-of-day approximation). Prune keys older than 14 days when writing.

## New patterns (same visual style; skipped entirely when cap unset)
- I cap remaining: if today <= cap: line1 `Cap remaining`, line2 = (cap - today) in base duration format + ` left` -> e.g. `1h 05m left` (if line2 gets long, suffix in line1 is NOT allowed; keep suffix in line2, sizing formula already shrinks by width only via fixed coefficients — accept possible tightness, note it). If today > cap: line1 `Over your cap`, line2 = `+` + (today - cap) formatted, e.g. `+42m`.
- J question: line1 `Will today stay under <capCompact>?` e.g. `Will today stay under 5h?`, line2 = today's total base format.
- K under-cap week: line1 `Under cap this week`, line2 `<n> of <d> days`. Week = Monday..today. For past days use stored totals (day counts as under if stored total <= cap); days with NO stored total are excluded from both n and d. Today counts in d, and in n if current total <= cap. If d == 0 -> unavailable (cannot happen once cap set since today always counts; still guard).

## Rotation (18 steps, A stays 50%)
`A, B, A, C, A, D, A, E, A, F, A, G, A, I, A, J, A, K`
Same skip/advance mechanics; skip cap patterns when cap unset (advance past them as unavailable). Existing v1.3 widgets keep their stored step index; it maps into the new cycle positionally — acceptable, no migration needed.

## Version / deliverables
- versionCode 5, versionName "1.4"
- README: add how to set the cap and that K's history accumulates from v1.4 onward.
- Do NOT run gradle/builds (blocked in your session). Edit code only; report changed files, cap UI implementation, storage details, and anything not implemented as specified.
