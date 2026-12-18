# Phase 6 performance report

Windows x64, 18 December 2026. Baseline f14c26a. See the [shortcut guide](../README.md#phase-6-shortcuts).

| Measurement | Phase 5 | Phase 6 |
|---|---:|---:|
| Idle summed working sets, MiB | 259.1 / 271.8 | 72.6 / 75.4 |
| Idle private bytes, MiB | 283.9 / 351.9 | 269.8 / 272.0 |
| First local selection and layout after idle, ms | 5.21 / 5.14 | 6.19 / 8.42 |
| Warm selection and layout p50, ms | 3.64 | 3.57 |
| Warm selection and layout p95, ms | 5.30 | 5.10 |
| 120k heap, MiB | 57.1 | 50.6 |
| 1M heap, MiB | 476.9 | 416.8 |
| CPU per local query at 120k, ms | 0.175 | 0.165 |
| CPU per local query at 1M, ms | 0.250 | 0.205 |

## Interpreting idle memory

The 150 MB target was met for resident pages in the harness only. Private committed memory
remained above target. Reusing normalized strings saves heap. Separately, after ten
hidden seconds Lumen requests collection and asks Windows to release resident pages
from the JVM. It then warms the local index and quick access layout. Pages can return
on demand, especially on wake. Disable **Release idle memory** in Advanced to avoid
this trade-off. Two wake samples per build cannot establish a worst case.

MemoryComparison ran in order 5, 6, 6, 5 with the packaged runtimes, 120k synthetic
entries, 24 warmups and a 15-second hidden interval. Counters include JavaFX and
the Windows Search catalog worker. They exclude the native launcher, tray, unrelated
Windows services and optional providers. An installed instance was left undisturbed.
First selection includes offscreen CSS and layout, excluding display and hotkey latency.

To repeat from the repo root after building each Windows image, set $app to its Lumen folder.

```powershell
javac -cp "$app/app/*" -d target/compare scripts/MemoryComparison.java
& "$app/runtime/bin/java.exe" -Xms16m -Xmx3g -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=25 "-Didle=true" -cp "target/compare;$app/app/*" MemoryComparison
```

OverlayComparison used four paired runs at 120k with 40 warmups and 160 samples
each. The table shows medians of run percentiles. SearchComparison used two runs
per size with 120 or 80 samples per query respectively. CPU and heap are run means.
Aggregate result counts matched. Small differences may be run noise.

## Verification

100 Maven tests passed. Packaged checks passed for JavaFX screens, commands,
settings, preview, fresh installation, invalid upgrade rejection and settings retention.
Windows Search returned results for 40/40 probes (p50 12.81 ms, p95 19.75 ms).
All 74 AppsFolder entries returned icons. Everything was unavailable.

The bundled snapshot comes from the [European Central Bank daily feed](https://www.ecb.europa.eu/stats/eurofxref/eurofxref-daily.xml)
dated 17 December 2026. Currency queries can refresh this feed in the background.
Check the displayed date before relying on offline rates.

Live cross-app snippet paste, multi-monitor moves, disruptive system commands,
radio changes and actual recycling remain manual checks. Night light opens its
Windows settings page. The 50 ms UI budget has not been verified across all commands.
