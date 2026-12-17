# Phase 1 search comparison

Measured on the same Windows machine on 17 December 2026 with Java 21.
Phase 0 is commit `79fcafb`. Each phase used its own compiled application classes and the
same comparison harnesses. These are individual runs on synthetic data. Timing varies with
machine load and query distribution. Lower times are better.

## JavaFX overlay

`OverlayComparison` changes the search field on the FX thread, waits for selection and
runs CSS and layout. It warms up for 40 queries and measures 160 more over 120,000 entries
with the index provider. The callback time measures how long the text change occupies the
UI thread. The second measure includes waiting for worker results and a subsequent FX task.
The scene is offscreen. This excludes physical display refresh, global hotkey handling,
third-party services and user typing time.

| Measurement | Phase 0 median | Phase 1 median | Phase 0 p95 | Phase 1 p95 |
|---|---:|---:|---:|---:|
| Field change | 17.05 ms | 0.65 ms | 26.16 ms | 0.96 ms |
| Field to selection and layout | 18.48 ms | 9.42 ms | 28.74 ms | 15.70 ms |

## Local search

`SearchComparison` calls the synchronous engine with the index provider in separate JVMs
with a 3 GiB heap limit. Queries rotate in a fixed order. Each query warms up for 20
iterations or the sample count, whichever is smaller. CPU is mean search-thread CPU time.
Heap is used Java heap after warmup and a GC request, not total process memory. Index build
and disk I/O are excluded. A 10-sample p95 is the maximum observed time, so use it only
as a rough indicator. The million-entry dataset exercises the engine directly and does
not change the default 120,000-file indexing limit.

The standard corpus repeats report filenames with 240 apps. The mixed corpus varies
folders, filenames and extensions with a fixed seed, 40 app usage records and one file
usage record. Sparse queries use the same mixed corpus. Result counts include warmups.
Equal counts do not establish equal relevance. The regression suite separately checks
expected matches, unpruned scores, pins, typos and session choices.

### Standard, 120,000 entries, 120 samples/query

- Phase 0 — heap 55.5 MiB, CPU 11.49 ms/query, results 31360
- Phase 1 — heap 57.1 MiB, CPU 0.30 ms/query, results 31360

| Query | Phase 0 median (ms) | Phase 1 median (ms) | Phase 0 p95 (ms) | Phase 1 p95 (ms) |
|---|---:|---:|---:|---:|
| `c` | 8.36 | 0.24 | 10.09 | 0.33 |
| `chr` | 10.44 | 0.12 | 12.41 | 0.31 |
| `chrome` | 10.07 | 0.14 | 11.72 | 0.31 |
| `report` | 13.23 | 0.52 | 15.79 | 1.54 |
| `quarterly report` | 9.90 | 0.08 | 11.22 | 0.14 |
| `vsc` | 10.32 | 0.13 | 11.69 | 0.33 |
| `ext:pdf` | 17.03 | 0.22 | 19.85 | 0.39 |
| `in:documents report` | 23.10 | 0.52 | 26.88 | 1.53 |
| `apps chrome` | 5.02 | 0.20 | 5.60 | 0.41 |

### Standard, 1,000,000 entries, 20 samples/query

- Phase 0 — heap 464.3 MiB, CPU 82.12 ms/query, results 8960
- Phase 1 — heap 477.1 MiB, CPU 0.61 ms/query, results 8960

| Query | Phase 0 median (ms) | Phase 1 median (ms) | Phase 0 p95 (ms) | Phase 1 p95 (ms) |
|---|---:|---:|---:|---:|
| `c` | 63.80 | 0.42 | 70.18 | 0.73 |
| `chr` | 80.80 | 0.31 | 85.09 | 0.72 |
| `chrome` | 74.62 | 0.32 | 81.84 | 0.67 |
| `report` | 93.81 | 1.01 | 100.93 | 1.41 |
| `quarterly report` | 75.02 | 0.25 | 80.29 | 0.61 |
| `vsc` | 79.89 | 0.37 | 83.31 | 0.74 |
| `ext:pdf` | 104.14 | 0.40 | 116.28 | 0.89 |
| `in:documents report` | 155.16 | 1.01 | 167.11 | 1.35 |
| `apps chrome` | 37.25 | 0.45 | 41.74 | 0.67 |

### Mixed with usage history, 120,000 entries, 40 samples/query

- Phase 0 — heap 58.6 MiB, CPU 17.27 ms/query, results 18720
- Phase 1 — heap 59.8 MiB, CPU 1.17 ms/query, results 18720

| Query | Phase 0 median (ms) | Phase 1 median (ms) | Phase 0 p95 (ms) | Phase 1 p95 (ms) |
|---|---:|---:|---:|---:|
| `c` | 17.51 | 0.72 | 20.98 | 0.82 |
| `chr` | 21.18 | 1.10 | 24.00 | 1.78 |
| `chrome` | 20.17 | 1.58 | 23.36 | 2.34 |
| `report` | 21.20 | 1.21 | 23.90 | 1.74 |
| `quarterly report` | 21.54 | 1.83 | 25.05 | 3.78 |
| `vsc` | 17.40 | 0.30 | 20.42 | 0.44 |
| `ext:pdf` | 15.39 | 0.76 | 18.93 | 0.88 |
| `in:documents report` | 22.35 | 2.02 | 28.93 | 2.74 |
| `apps chrome` | 6.97 | 0.32 | 8.79 | 0.48 |

### Mixed with usage history, 1,000,000 entries, 10 samples/query

- Phase 0 — heap 479.8 MiB, CPU 117.53 ms/query, results 6240
- Phase 1 — heap 492.1 MiB, CPU 1.04 ms/query, results 6240

| Query | Phase 0 median (ms) | Phase 1 median (ms) | Phase 0 p95 (ms) | Phase 1 p95 (ms) |
|---|---:|---:|---:|---:|
| `c` | 123.03 | 0.82 | 147.64 | 1.10 |
| `chr` | 147.52 | 1.04 | 171.45 | 1.22 |
| `chrome` | 132.47 | 1.13 | 151.49 | 1.26 |
| `report` | 138.93 | 1.16 | 149.61 | 1.76 |
| `quarterly report` | 126.12 | 1.54 | 139.33 | 1.68 |
| `vsc` | 134.86 | 0.38 | 144.70 | 0.49 |
| `ext:pdf` | 108.42 | 0.55 | 119.26 | 0.75 |
| `in:documents report` | 143.69 | 1.72 | 156.76 | 2.07 |
| `apps chrome` | 51.55 | 0.40 | 65.89 | 0.51 |

### Sparse matches, 120,000 entries, 40 samples/query

- Phase 0 — heap 58.3 MiB, CPU 7.32 ms/query, results 4860
- Phase 1 — heap 59.7 MiB, CPU 3.03 ms/query, results 4860

| Query | Phase 0 median (ms) | Phase 1 median (ms) | Phase 0 p95 (ms) | Phase 1 p95 (ms) |
|---|---:|---:|---:|---:|
| `99999` | 6.45 | 0.73 | 8.96 | 0.88 |
| `report-999999` | 8.10 | 0.64 | 11.59 | 0.73 |
| `in:workspace74 invoice` | 6.91 | 7.15 | 9.50 | 8.55 |
| `ext:zip 812` | 5.70 | 4.64 | 9.68 | 5.60 |

### Sparse matches, 1,000,000 entries, 10 samples/query

- Phase 0 — heap 479.6 MiB, CPU 112.50 ms/query, results 2420
- Phase 1 — heap 492.0 MiB, CPU 12.50 ms/query, results 2420

| Query | Phase 0 median (ms) | Phase 1 median (ms) | Phase 0 p95 (ms) | Phase 1 p95 (ms) |
|---|---:|---:|---:|---:|
| `99999` | 118.82 | 7.07 | 128.30 | 8.03 |
| `report-999999` | 137.83 | 6.81 | 154.58 | 7.05 |
| `in:workspace74 invoice` | 117.77 | 10.76 | 155.23 | 11.63 |
| `ext:zip 812` | 105.07 | 33.59 | 115.70 | 36.28 |

## Reproducing the comparison

From a Phase 1 checkout, run `mvn -o package -DskipTests` with dependencies already cached.
Keep a copy of the compiled Phase 0 classes outside the Maven output before switching
versions. Use the same Phase 1 scripts for both runs and point `$classes` at each
version's compiled classes in turn. Use separate empty temporary folders for the UI test.

```powershell
$classes = "target/classes"
javac -cp "$classes;target/lib/*" -d target/compare scripts/SearchComparison.java scripts/OverlayComparison.java
$cp = "target/compare;$classes;target/lib/*"
java -Xmx3g -cp $cp OverlayComparison target/compare
java -Xmx3g -cp $cp SearchComparison 120000 120
java -Xmx3g -cp $cp SearchComparison 1000000 20
java -Xmx3g -Dhistory=true -Dmixed=true -cp $cp SearchComparison 120000 40
java -Xmx3g -Dhistory=true -Dmixed=true -cp $cp SearchComparison 1000000 10
java -Xmx3g -Dhistory=true -Dmixed=true -Dstress=true -cp $cp SearchComparison 120000 40
java -Xmx3g -Dhistory=true -Dmixed=true -Dstress=true -cp $cp SearchComparison 1000000 10
```
