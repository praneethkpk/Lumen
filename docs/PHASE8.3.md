# Phase 8.3 · Windows beta 2

## Search

The previous numeric filter counted occurrences of each digit. It admitted many files where digits appeared in the wrong order. The new filter records presence and ordered digit pairs within the same 40 bits per row. A title may match across gaps. A path must contain the token contiguously. Hash collisions pass candidates on to the scorer, which still determines the final result. The cache size and score rules are unchanged.

## Measurements

| Measurement | 8.2 | 8.3 |
| --- | ---: | ---: |
| Distinct numeric searches, 120k entries, ms CPU/query | 2.58 | 1.26 |
| Repeated searches, 1M entries, ms CPU/query | 0.075 | 0.085 |
| Warm selection and layout p50, ms | 1.785 | 1.695 |
| Warm selection and layout p95, ms | 2.73 | 2.72 |
| First local layout after idle, ms | 4.725 | 5.475 |
| Idle private memory, MiB | 139.15 | 139.25 |
| Idle summed working sets, MiB | 66.9 | 66.4 |

Distinct numeric query CPU fell 51.2% (2.52 and 2.64 vs 1.30 and 1.22 ms). This is a targeted improvement on the same 64 interleaved queries that regressed in Phase 8.2. Repeated queries cost 0.01 ms more on average in the million-entry test. A longer 4,000-sample repeat check with 120k entries measured 0.080 vs 0.075 ms CPU/query. The small differences varied across runs. The first local layout after idle was 0.75 ms slower on average. These are paired measurements, not guarantees for other machines.

Run from the repo root with both packaged app directories available. The baseline is Phase 8.2 commit 6a2d595. The script runs baseline, candidate, candidate, baseline. Each row is the mean of two run summaries per version on one machine. Layout times end before pixels reach the display. CPU is current-thread time per query. Idle memory sums Java and its Windows catalog worker after 15 seconds, excluding the tray and optional providers.

```powershell
./scripts/ComparePhase8.ps1 -Baseline .cache/phase82-release/dist/Lumen -Candidate .cache/phase83/dist/Lumen
```

One earlier attempt stopped after the baseline printed its first idle results and exited unsuccessfully. That incomplete run was excluded. The harness now reports the failing image and exit code.

## Correctness and installation

- Maven with benchmarks enabled passed 117 tests including 1,000 randomized checks for fuzzy digit sequences and path fragments.
- [RankingComparison](../scripts/RankingComparison.java) ran against both packaged runtimes on the same 20,000 generated files. Across 500 queries the output matched byte for byte, including all 34,275 hit paths, scores and positions.
- ZIP fresh install, upgrade from beta 1, settings retention and rejection of bad hashes and incomplete images passed.
- Windows Installer installed beta 1, upgraded to beta 2 and uninstalled with exit 0. Downgrade returned 1603 with the expected message. Test products used unique IDs without production shortcuts.
- Packaged JavaFX checks passed at 100% and 150%. Windows Search returned results for 40/40 queries. All 74 catalog icons loaded. Clipboard, workspace, PDF, DOCX and deletion checks passed.
- Both live release channels found no newer build. Staging and verification used the real MSI and an ephemeral Ed25519 key. Wrong keys and modified installers failed verification.
- The published v0.1.0 ZIP matched the GitHub digest. Its extracted runtime passed prefix, PDF filter, calculation and conversion checks. The scripted install ran in an isolated folder without shortcuts, autostart or launching the interactive app.

## Release status

The public download remains v0.1.0. Local beta 2 artifacts are unsigned. Follow the [signing and release checklist](PHASE8.2.md#public-release-checklist) with tag `v0.2.0-beta.2` for this candidate. Production signing, the signed GitHub draft workflow and clean-machine end-to-end interactive installation and updates require separate validation before publication.
