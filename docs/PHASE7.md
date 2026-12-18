# Phase 7 · Document search

Content search is opt-in. Under Settings → Index, add absolute folder paths, specify
comma-separated extensions, then choose Apply & scan. In Never index, enter one folder
name, absolute folder path or glob such as `*.private.txt` per line. AppData, node_modules,
.git and several other system and credential folders are skipped automatically.

The worker checks for changed files at startup and five minutes after each scan.
It compares modification time and size, saves each completed document and removes
stale records after a complete scan. Changing the folder, extension or exclusion list
clears the prior index before scanning. Rebuild forces a fresh scan. Stop retains
the data. Delete index stops scanning and removes the SQLite database and sidecars.
The database at `%LOCALAPPDATA%\Lumen\content.db` contains unencrypted excerpts.

## Search and extraction

Try `content "invoice number"` for a phrase or `content invoice ext:pdf` for a file type.
Unquoted terms use AND. SQLite FTS5 ranks matches using BM25. A filename match
adds a bonus. Hits for the same path share one row and retain their preview snippet.
Use Ctrl+P to open the preview. Content lookup runs independently of local filename search.

A separate JVM with a 256 MiB heap limit handles extraction and exits after scanning.
It reads UTF-8 text, Markdown, code and JSON, and uses Tika detection with PDFBox
and POI for PDFs and Office documents. Each excerpt is limited to 200 KiB.
PDF and Office inputs above 32 MiB are skipped. Scanned images require OCR,
which is deferred. Corrupt, locked or unsupported files may have no searchable text.

The default worker duty cycle is 20% with an input budget of 2,048 KiB/s.
These are pacing targets averaged over document processing and subsequent sleeps.
Individual reads, parsing, directory traversal and database writes can exceed them.
Power is checked between documents. An in-progress parse can finish after unplugging.
While paused, reconnect AC and use Apply & scan to resume immediately or wait for the next scan.

## Verification

All 103 Maven tests passed. The packaged ContentSmoke check generated 500 text files,
a PDF and a DOCX, found the same phrase in both documents, changed exclusions and
deleted the index. It measured 100 repeated full-text lookups at 4.58 ms median and
7.02 ms p95. Windows reported battery power and the production worker paused.
The synthetic test worker supplied an AC signal to exercise the parsing path.
Windows Search returned results in 40/40 probes. Everything was unavailable.
The packaged UI and temporary-profile install checks passed, including invalid-image
rejection, upgrade and settings retention.

## Phase 6 comparison

Run `scripts/ComparePhase7.ps1 -Phase6 <image-folder> -Phase7 <image-folder>`
from the repository root. The order was 6, 7, 7, 6. Values below average two runs.

| Measurement | Phase 6 | Phase 7 |
|---|---:|---:|
| Private memory after idle, MiB | 270.25 | 222.35 |
| Summed working sets after idle, MiB | 73.05 | 61.80 |
| First local selection and layout after idle, ms | 10.06 | 7.68 |
| Warm selection and layout p50, ms | 3.74 | 3.34 |
| Warm selection and layout p95, ms | 5.23 | 4.74 |
| Million-item search CPU, ms/query | 0.17 | 0.21 |

The runtime uses Serial GC, a four-processor JVM setting and first-tier compilation.
The packaged Java runtimes ran offscreen with 120,000 synthetic entries. Warm runs
had 40 warmups and 160 samples. Idle runs included the Windows Search catalog worker
and 24 warmups before hiding for 15 seconds. Native tray, display and hotkey latency
and active document crawling are outside this measurement. Wake samples were 10.60
and 9.52 ms for Phase 6 and 6.88 and 8.48 ms for Phase 7. Wake latency improved,
but there is still a gap to warm searches. Two samples cannot establish tail latency.

Both CPU tests used the same JDK because the Phase 6 packaged runtime lacks
java.management. The first used 80 samples per query. A longer repeat with 400
samples per query confirmed higher CPU usage at 0.135 vs 0.200 ms/query, with
94,080 aggregate results in every run. The comparison uses filename search only.
Installed image size grew from 106 to 148 MB with document parsing libraries.
