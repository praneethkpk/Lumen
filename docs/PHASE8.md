# Phase 8 · Clipboard history

Recording, bitmap capture and persistence are separate opt-ins. Lumen registers a
message-only window for Windows clipboard updates when recording is enabled. The tray
pause applies until resumed or Lumen exits. Previously recorded items remain searchable
while paused. Ordinary searches do not include clipboard history.

## Privacy and storage

Lumen checks the formats under one Windows clipboard lock before reading text or images.
It skips copies carrying `ExcludeClipboardContentFromMonitorProcessing` or
`Clipboard Viewer Ignore`. When `CanIncludeInClipboardHistory` is present, Lumen requires
a readable DWORD of 1. Applications can omit these markers. Pause capture before
copying sensitive material from an application you do not trust to mark it.

The history defaults to 50 entries, configurable from 10 to 500. A 24 MiB payload
limit applies even when more slots are available. Pinning boosts rank and protects
against ordinary eviction. A 30-day cutoff applies to pins too. Expired records are
pruned on load, capture, search or settings changes. Disabled histories can remain
on disk until re-enabled or cleared.

Text is capped at 10,000 UTF-16 code units. Images must be uncompressed 24- or 32-bit
Windows DIBs up to 8 MiB. Results display a thumbnail. Paste uses the original DIB.
Entering a clipboard result restores and checks the previously focused window before
sending Ctrl+V. Pasting changes the system clipboard.

Persistence uses `%LOCALAPPDATA%\Lumen\clipboard.db`. Each SQLite payload, including its
timestamp and pin state, is protected with Windows DPAPI for the current account.
Random row IDs, row counts and approximate sizes remain visible. Search runs in memory.
Enabling persistence does not retroactively save session-only entries. A background
writer combines bursts of changes and finishes pending work on normal shutdown.
An abrupt process termination may lose the newest changes. Clear history deletes the
database, sidecars and legacy history files without emptying the Windows clipboard.

## Performance changes

The packaged runtime uses software rendering, a smaller young generation and tighter
heap free-space targets. Software rendering can shift work to the CPU on high-DPI
displays. The filename provider caches up to 32 queries for 30 seconds, invalidating
on index replacement, usage changes, pins and result-limit changes. Time-dependent
recent queries bypass the cache. Clipboard, document and remote results are never
stored in this cache.

## Verification

All 110 tests passed. The packaged runtime passed UI, document search, fresh install,
invalid upgrade rejection and settings retention checks. The clipboard smoke test
registered a native listener with capture disabled and injected 100 text fixtures into
the provider with persistence enabled. Capture to searchable result took 25.94 ms on
the first entry, 0.50 ms median and 1.76 ms p95. The initial synchronous implementation
took 466.30 ms for the first entry. The revised measurement includes scheduling the
encrypted write. Shutdown and reload verified the newest entry reached disk.

The privacy tests simulated Windows formats and checked that blocked entries never
triggered a payload read. Image validation, thumbnail generation, encrypted restore,
pinning, eviction, session-only copies and clear during pending saves were tested.
No user clipboard contents were read or replaced. Actual Windows notification latency,
password-manager behavior, cross-app paste and visible high-DPI rendering remain
manual checks.

## Phase 7 comparison

Run `scripts/ComparePhase8.ps1 -Phase7 <image-folder> -Phase8 <image-folder>` from
the repo root. The script reads the tuning flags from each image. It alternates 7, 8,
8, 7 and uses the same JDK for CPU counters. Repeated queries run 400 samples each on
one million items. The separate 120,000-item test rotates 64 distinct numbered report
queries, exceeding the 32-entry cache. CPU time covers the search thread only.

The packaged JavaFX tests use 120,000 synthetic items. Warm runs include 40 warmups
and 160 measurements. After 24 warmups the idle test hides the overlay for 15 seconds.
It counts the Java process and Windows Search worker. It excludes the native tray,
active document extraction and optional clipboard history. Everything was unavailable.
Timing ends at offscreen selection and layout, excluding hotkey and screen display.

| Mean of two runs | Phase 7 | Phase 8 |
|---|---:|---:|
| Idle private, MiB | 222.15 | 139.05 |
| Summed idle working sets, MiB | 62.80 | 65.05 |
| First layout after idle, ms | 11.10 | 7.79 |
| Warm layout p50, ms | 3.265 | 3.165 |
| Warm layout p95, ms | 5.29 | 4.58 |
| Repeated query CPU, ms/query | 0.225 | 0.135 |
| Distinct query CPU, ms/query | 4.84 | 4.72 |
| Million-item heap, MiB | 414.9 | 420.5 |

Phase 8 private samples were 138.4 and 139.7 MiB, both below 150 decimal MB.
The memory target applies to this workload. Retained clipboard images and larger
indexes can increase memory. The million-item heap grew by 5.6 MiB. Aggregate
result counts matched in every run. Repeated CPU matched the 0.135 ms/query Phase 6
historical result. The smaller distinct-query difference may be noise. Wake samples
were 14.42 and 7.78 ms in Phase 7 and 7.21 and 8.37 ms in Phase 8. These samples
are insufficient to establish a worst case.
