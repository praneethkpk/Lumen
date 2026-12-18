# Phase 3 — searching beyond configured roots

The default `diskSearch: true` adds a local background source. Change it in
Settings → Search and restart Lumen to apply. This can expose names outside
your configured folders and matches from indexed document contents.

1. Lumen checks for the running Everything client, its loaded database and the
   x64 SDK DLL. Obtain Everything and Everything64.dll from
   [voidtools](https://www.voidtools.com/support/everything/sdk/). Make the
   DLL available to JNA, for example through the JVM option
   `-Djna.library.path=C:\Trusted\EverythingSDK`. Neither component is bundled.
   The separate voidtools license terms supplied with each download apply.
2. If unavailable at startup, Lumen tries Windows Search through a single
   noninteractive Windows PowerShell 5.1 process and an OLE DB connection.
   Queries travel locally over pipes. The worker uses a fixed program with
   escaped SQL literals. Windows indexing options and installed content filters
   determine coverage. A content hit may have no visible match in its title.
3. If neither opens, configured roots still work. Restart after enabling a
   service or changing SDK availability. No administrator access, raw volume
   reader, new system service or scheduled task is required.

Use All, Files or Folders with at least two characters of search text. Pure
filters and recent searches remain local. Lumen applies exclusions and filters
to a bounded candidate list, skips UNC paths and gives local roots priority on
equal matches. This does not guarantee exhaustive coverage. The 40 ms deadline
limits waiting for the disk batch. Native work can finish later and late rows
are discarded. The disk worker accepts only one waiting job.

## Phase 2 comparison

Phase 2 was b779d7a. The same Windows machine ran the scripts described in
[Phase 2](PHASE2.md) with separate class directories and a 3 GiB heap limit.
The JavaFX rows are medians of three paired runs. The local search rows show
both runs, with launch order reversed for the second. These tests isolate the
local index and exclude external processes and physical screen presentation.

| Measurement | Phase 2 | Phase 3 |
|---|---:|---:|
| Offscreen selection and layout p50 | 3.54 ms | 3.40 ms |
| Offscreen selection and layout p95 | 4.80 ms | 4.82 ms |
| Field callback p50 | 0.62 ms | 0.58 ms |
| CPU/query, 120k entries | 0.36 / 0.33 ms | 0.33 / 0.33 ms |
| CPU/query, 1M entries | 0.52 / 0.52 ms | 0.69 / 0.61 ms |
| Java heap, 1M entries | 477.0 / 476.8 MiB | 476.9 / 476.9 MiB |

Both runs produced matching aggregate counts. The million-entry CPU increase
repeated in reverse order. Its cause is unresolved. Each run had only 20 samples
per query at that size. Heap figures exclude the additional PowerShell process.

## Packaged Windows integration

With Everything absent, the Windows catalog returned matches on 40/40 warm
queries for `report` (8.70 ms median, 10.27 ms p95). In the packaged Phase 3
runtime, SearchCoordinator ran the same term against 120,000 synthetic entries
with 20 warmups and 80 measurements per mode.

| Phase 3 mode | First batch p50 / p95 | Complete p50 / p95 |
|---|---:|---:|
| Local only | 1.59 / 2.56 ms | 1.59 / 2.56 ms |
| Local + Windows Search | 0.91 / 2.36 ms | 12.10 / 15.15 ms |

The second mode ran after the first, so warmup could account for the earlier
first batch. The useful observation is that local matches arrived before the
catalog finished. Results depend on the local catalog and workload.

To repeat with a populated Windows index containing matches for `report`, run
after Maven packaging from the checkout root.

```powershell
javac -cp 'target/classes;target/lib/*' -d target/compare scripts/CatalogSmoke.java
java -cp 'target/compare;target/classes;target/lib/*' dev.lumen.providers.CatalogSmoke
```

The test prints timings and counts only. Live Everything indexing within one
second of file creation remains unverified. The optional elevated USN helper
is deferred as specified by the roadmap.
