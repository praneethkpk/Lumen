# Phase 5 — settings, memory and latency

## Using the launcher

The first run walks through the global shortcut, search locations and keyboard
controls. Apps only skips configured folders and the disk provider. An existing
installation with a first-run marker goes directly to its usual startup behavior.

Press **Ctrl+,** for settings or **?** in an empty search box for the shortcut guide.
**Ctrl+P** and **Ctrl+Tab** toggle preview. **F5** requests a background rebuild.
Drag the magnifier to move the overlay. Drop near the top to center it. Positions
are keyed by monitor origin and clamped to its work area. Width and top-offset
controls clear custom positions.

| Page | Controls |
|---|---|
| General | Record and apply a shortcut, login shortcut in packaged builds, keep open, English or Spanish search bar |
| Appearance | Theme, high contrast, compact mode, width, top offset, opacity, row height, reduced motion, maximum results |
| Search | Folder picker, depth, excluded names, Everything or Windows Search, optional AI |
| Clipboard | Opt-in capture, persistence, retention and clearing |
| Commands | Add or edit an application alias or a command with a working folder and one literal argument per line |
| Providers | Source switches, default web engine, custom web shortcuts |
| Index | Item count, snapshot size and save time, rebuild status, disk provider health, rebuild and data folder buttons |
| Advanced | Error-only logging, open log, export, import and reset portable preferences |

For example, save `!wiki https://en.wikipedia.org/wiki/Special:Search?search=%s`
under Providers. Type `!wiki solar eclipse` and press Enter to open the encoded
query in the default browser. Shortcuts use HTTPS templates.

Close settings to apply folder, disk and alias changes. Changes to roots, depth
or exclusions restart the watcher after the scan. Scans are serialized, with
pending changes coalesced. Settings are created on demand. Portable preferences
exclude API keys, custom commands, aliases, history, login state and AI/clipboard
permissions. They include personal folder paths and web templates, so only share
with trusted recipients and review imported files.

## Comparison with Phase 4 (8a31690)

Measured December 18, 2026 on one Windows machine. Both versions used Java 21.
Phase 5 uses a 16 MiB initial heap and 10–25% free-heap targets. This lets the JVM
release unused committed memory after collections. It does not cap index size.
The installer compiles scripts/CatalogWorker.cs with the Windows .NET Framework
x64 compiler when available. The worker reuses a local OLE DB connection.
Builds without the helper retain the Windows PowerShell fallback.

### Memory

MemoryComparison ran a warmed offscreen JavaFX overlay with a synthetic index
and Windows Search, requested GC, then sampled Java and all descendants. Both
versions had a 3 GiB benchmark heap ceiling. Values are MiB. The 120k packaged
results average two runs per version in opposite orders. The million-item
stress result is one development-runtime pair with the same worker options.

| Index size | Counter | Phase 4 | Phase 5 |
|---|---|---:|---:|
| 120k | Private bytes | 470.8 | 287.8 |
| 120k | Summed working sets | 329.5 | 254.7 |
| 1M | Private bytes | 1829.6 | 830.1 |
| 1M | Summed working sets | 1063.6 | 789.9 |

At 120k the packaged Phase 5 working sets ranged from 233.3 to 276.1 MiB.
The worker used about 31 MiB, down from 86 MiB for PowerShell plus 8 MiB for
its console host. An earlier development-runtime pair averaged 236.3 MiB for
Phase 5 and 329.2 MiB for Phase 4. Private bytes are committed private memory.
Working sets measure resident pages and may double count shared pages. These
are snapshots, excluding tray startup, active rebuilds and the pre-existing
Windows Search system service. They are not peak RAM measurements.

### Search

The local index benchmark interleaved nine synthetic queries with 120 samples
per query at 120k and 80 at 1M. Two pairs reversed launch order. Aggregate
result counts matched. The offscreen layout benchmark reports medians of three
paired runs, 40 warmups and 160 samples each. These measurements were taken
after the ranking optimization, before final empty-state and watcher fixes.

| Metric | Phase 4 | Phase 5 |
|---|---:|---:|
| Local CPU ms/query, 120k | 0.37 | 0.21 |
| Local CPU ms/query, 1M | 0.38 | 0.28 |
| Selection and layout p50 (ms) | 3.65 | 3.25 |
| Selection and layout p95 (ms) | 5.21 | 4.70 |

The ranking pass now reuses normalized titles, paths and synonym lookups.
Fuzzy prefix matching scans whitespace boundaries directly and allocates
substrings only for possible edit-distance matches.

CatalogSmoke ran against the final packaged runtimes using the local Windows
catalog and the same term, report. Results below are means of two run medians.
The first batch is independent of the disk batch. Each version returned
catalog hits on all 80 measured direct queries.

| Packaged timing (ms) | Phase 4 | Phase 5 |
|---|---:|---:|
| Catalog query | 11.33 | 9.63 |
| First batch with disk enabled | 1.01 | 0.76 |
| Combined completion | 12.14 | 11.12 |

Combined completion p95 varied from 16.92 to 18.85 ms on Phase 4 and from
12.01 to 19.75 ms on Phase 5. Individual runs can be slower. These samples
cannot establish a speed guarantee for every workload or physical display.

### Reproduction and verification

Use the [Phase 4 comparison commands](PHASE4.md) and [catalog check](PHASE3.md).
After Maven packaging, build the helper for a development checkout with
the command below. The installer script already does this for the app image.

```powershell
& "$env:windir\Microsoft.NET\Framework64\v4.0.30319\csc.exe" /nologo /optimize+ /platform:x64 /target:winexe /out:target\lib\CatalogWorker.exe scripts\CatalogWorker.cs
$options = @('-Xms16m','-XX:MinHeapFreeRatio=10','-XX:MaxHeapFreeRatio=25')
java @options -Xmx3g -cp 'target/compare;target/classes;target/lib/*' MemoryComparison
```

The suite passed 94 tests. UI smoke checks exercised all settings pages,
three onboarding screens, synthetic IME events, keyboard shortcuts, density
and high contrast. Package checks covered installed-app icons, runtime,
catalog, new install, invalid image rejection, upgrade and settings retention.
Native CJK input, Narrator announcements, physical mixed-DPI monitor changes
and changing actual login behavior still need interactive verification.
