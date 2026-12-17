# Phase 2 launcher

The overlay uses a solid surface and no longer captures the desktop on open.
Category shortcuts preserve the query. The Files button uses `files-only` so
the original `files` alias can still search both files and folders.
The action menu and preview share space so only one opens at a time.

## Performance on Windows, December 17, 2026

Compared with Phase 1 (`e39d997`) on the same machine. Each of three pairs
ran Phase 1 then Phase 2 in separate JVMs with a 3 GiB heap limit.
OverlayComparison used 120,000 synthetic entries, the index provider alone,
40 warmups and 160 samples per run. Values are medians of each run's percentiles.

| Offscreen JavaFX timing | Phase 1 | Phase 2 |
|---|---:|---:|
| Field callback p50 | 0.59 ms | 0.64 ms |
| Field callback p95 | 0.89 ms | 0.93 ms |
| Field change through selection and layout p50 | 7.04 ms | 3.39 ms |
| Field change through selection and layout p95 | 12.72 ms | 4.94 ms |

The synchronous callback took slightly longer. Overall median latency fell
52%. This excludes physical presentation, opening the window, native icons,
network requests and interaction with other providers.

SearchComparison ran nine queries per corpus. Each cell shows Phase 1 → Phase 2.

| Index size | Samples/query | CPU/query | Heap | chrome p95 | report p95 | ext:pdf p95 |
|---|---:|---:|---:|---:|---:|---:|
| 120,000 | 120 | 0.23 → 0.23 ms | 57.0 → 57.1 MiB | 0.24 → 0.26 ms | 1.46 → 1.42 ms | 0.29 → 0.26 ms |
| 1,000,000 | 20 | 0.61 → 0.35 ms | 476.7 → 476.9 MiB | 0.75 → 0.60 ms | 1.30 → 1.14 ms | 0.81 → 0.83 ms |

Both versions returned the same aggregate result counts. Search timings are
single runs, sensitive to system load, especially with 20 samples. They do
not establish a general improvement in the search algorithm.

## Reproduction

From each checkout with JDK 21 and Maven on Windows, run these PowerShell commands.
Use a fresh target directory for each version. UiSmoke is specific to Phase 2.

```powershell
mvn test "-Dbench=true"
mvn package "-DskipTests"
$cp = 'target/classes;target/lib/*'
javac -encoding UTF-8 -cp $cp -d target/compare scripts/OverlayComparison.java scripts/SearchComparison.java
java -Xmx3g -cp "target/compare;$cp" OverlayComparison target/compare
java -Xmx3g -cp "target/compare;$cp" SearchComparison 120000 120
java -Xmx3g -cp "target/compare;$cp" SearchComparison 1000000 20
javac -encoding UTF-8 -cp $cp -d target/compare scripts/UiSmoke.java
java -cp "target/compare;$cp" dev.lumen.ui.UiSmoke
```

Inspect target/ui-check for the rendered settings pages, compact bar, search
results and actions. Mixed-DPI monitor placement, actual display latency and
Windows theme switching still need interactive checks.
