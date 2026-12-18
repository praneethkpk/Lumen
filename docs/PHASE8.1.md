# Phase 8.1 · Windows validation

Compared with Phase 8 commit `268dc50`. The app remains on the development branch.

## Reproduced defects

The workspace test reads project Java sources and creates a temporary Unicode folder
with 100 short text files and one longer Markdown note mentioning the same token.
Phase 8 applied the extension filter after a cutoff of 64 ranked rows. It missed the
Markdown file and displayed an outdated excerpt after an edit. Phase 8.1 streams
ranked candidates until it has enough valid matches. It checks file size and
modification time before showing snippets. Both cases passed, including rescan and
deletion. Changes preserving both size and timestamp still require a rebuild.

Clipboard pin updates now preserve row order. On restore, Lumen sorts entries by copy
time and continues past unreadable encrypted rows. If recovery is incomplete, existing
data stays on disk and new copies remain in memory. Settings shows a warning.
Clear history only when ready to discard the saved entries.

Old clipboard notifications cannot commit a captured payload after a clear, pause or
listener replacement invalidates it. Brief Windows clipboard lock contention during
paste now gets bounded retries.

## Windows checks

* Maven completed 113 tests, including hotkey registration, DPAPI, pin ordering,
  damaged history recovery, the native message pump and document filtering.
* Windows Search returned nonempty results for 40/40 probes with median 8.72 ms and
  p95 14.36 ms. All 74 AppsFolder entries returned icons. Everything was unavailable.
* The packaged JavaFX suite covered settings, commands, preview and shortcuts.
  The default and 150% offscreen layout checks passed. Clipboard settings and the
  compact overlay were visually inspected. Physical mixed-DPI displays were not tested.
* The generated PDF, DOCX and 500 text files passed phrase, exclusion and deletion
  checks using the fixture worker with simulated AC power. Repeated content searches
  measured 8.57 ms median and 12.90 ms p95.
* The packaged clipboard provider accepted 100 synthetic entries. The first became
  searchable in 20.51 ms, median 0.54 ms and p95 1.58 ms. These exclude notification
  latency and asynchronous disk completion. Shutdown and reload verified persistence.
* Fresh install, invalid image rejection, upgrade and retained settings passed in a
  temporary profile. The existing installation was left alone.

Windows denied creation of an isolated window station with error 5. The isolated
clipboard experiment stopped before clipboard access. A posted update reached the
real Windows message-only listener with capture disabled. Privacy flags and clipboard
payloads were simulated. Live password-manager behavior, actual Ctrl+V focus transfer
and pasting an original bitmap into another app remain unverified.

## Paired performance checks

Run `scripts/ComparePhase8.ps1 -Baseline <Phase8-image> -Candidate <Phase81-image>`.
Order was 8, 8.1, 8.1, 8. Each cell gives the two samples followed by their mean.

| Metric | Phase 8 | Phase 8.1 |
|---|---:|---:|
| Private MiB | 138.4 / 138.7 → 138.55 | 139.3 / 139.5 → 139.40 |
| Working sets MiB | 63.6 / 63.1 → 63.35 | 66.4 / 66.5 → 66.45 |
| First layout after idle, ms | 9.50 / 6.23 → 7.865 | 9.45 / 7.63 → 8.54 |
| Warm layout p50, ms | 3.34 / 3.48 → 3.41 | 3.51 / 3.10 → 3.305 |
| Warm layout p95, ms | 4.95 / 5.19 → 5.07 | 5.09 / 5.25 → 5.17 |
| Repeated search CPU, ms/query | 0.15 / 0.14 → 0.145 | 0.13 / 0.13 → 0.130 |
| Distinct search CPU, ms/query | 4.76 / 4.15 → 4.455 | 4.88 / 5.09 → 4.985 |

The offscreen 120,000-item workload includes the Windows Search worker in the idle
counters and excludes the native tray and optional histories. Wake-up follows a
15-second hidden interval. Layout excludes actual screen display. First-query
samples overlap and are too few to establish a reliable difference.

Both builds returned 94,080 aggregate results on the million-item repeated workload
and 30,720 on the 64-query rotation over 120,000 items. The million-item heap
measured 420.5 MiB throughout. The local search classes in the two JARs were
byte-identical. The CPU measurements exclude document search and clipboard work.

The distinct-query CPU result changed direction when repeated with 12 samples per
query instead of six, in order 8.1, 8, 8, 8.1. Phase 8 measured 3.78 and 4.19
ms/query (mean 3.985), Phase 8.1 measured 3.97 and 3.72 (mean 3.845).
All runs returned 61,440 results. These measurements do not establish a consistent
change in CPU cost.
