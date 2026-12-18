# Phase 8.2 | Windows public beta candidate

Version 0.2.0-beta.1 introduces a per-user MSI, release channels and user-approved updates. See [installation and migration](../INSTALL.md). The local artifacts are unsigned and for internal testing only.

## Windows checks

- Maven passed 115 tests with benchmarks enabled, zero skipped.
- ZIP installation and replacement of the 8.1 image preserved settings. The installer rejected a bad hash and an incomplete image without damaging the existing installation.
- Windows Installer exercised an isolated product with the 8.1 and beta payloads, test MSI versions 0.2.1 and 0.2.2 and a unique upgrade code. Install, upgrade and removal returned 0. Downgrade returned 1603 with the expected newer-version message. The test checked the installed launcher configuration. It excludes production shortcuts and login cleanup.
- The packaged runtime passed UI checks at 100% and 150% scale, clipboard and workspace checks, and PDF, DOCX, phrase, exclusion and deletion tests. Windows Search returned results for 40/40 queries (8.20 ms median, 10.74 ms p95). The shell returned icons for 74/74 apps. Everything was unavailable.
- The release signer and verifier used a temporary Ed25519 key with the actual candidate MSI. Staging succeeded and both a different key and a modified payload failed verification. Live stable and beta checks found no newer release. A signed production upgrade through the Windows prompt remains untested.

## Performance

Compared Phase 8.1 (6dda3ba) and the final local candidate on one Windows machine with `scripts/ComparePhase8.ps1` in A/B/B/A order. Values are means of two run summaries. The offscreen JavaFX measurement ends at selection and layout, before display. CPU measures the search thread, not total processor utilization.

| Measure | 8.1 | 8.2 |
| --- | ---: | ---: |
| Warm layout p50, ms | 2.885 | 3.035 |
| Warm layout p95, ms | 4.515 | 4.515 |
| Repeated queries, 1M entries, ms CPU/query | 0.120 | 0.130 |
| Distinct queries, 120k entries, ms CPU/query | 4.275 | 4.820 |

Both builds produced 94,080 and 30,720 results respectively in each run. Distinct-query CPU rose 12.7% (4.11 and 4.44 vs 4.72 and 4.92 ms). Investigate this and repeat on a second machine before wider rollout. The search engine itself did not change. Two runs cannot establish the cause.

The first baseline switched to local folders (115.9 MiB private without the catalog worker). Exclude that pair from idle comparisons. The first beta used 139.8 MiB private with the worker. The table below shows the second pair and a separate repeat with the worker after 15 seconds idle, including both Java and catalog processes. The harness omits tray integration and optional providers.

| Measure | 8.1 | 8.2 |
| --- | ---: | ---: |
| Private MiB | 139.3 | 138.3 |
| Summed working sets MiB | 67.1 | 66.6 |
| First local layout after idle, ms | 7.87 | 9.11 |
| Repeat private MiB | 138.1 | 139.3 |
| Repeat summed working sets MiB | 63.8 | 66.0 |
| Repeat first local layout after idle, ms | 11.74 | 8.28 |

## Public release checklist

1. Review the release commit and protect the GitHub `release` environment with required approval and restricted tag access. Only run the signing job from reviewed code.
2. Configure environment secrets `LUMEN_SIGNING_PFX` (base64 Windows code signing PFX), `LUMEN_SIGNING_PASSWORD` and `LUMEN_UPDATE_PRIVATE_KEY` (base64 PKCS#8 DER Ed25519). Set environment variable `LUMEN_UPDATE_PUBLIC_KEY` to the matching base64 SubjectPublicKeyInfo DER. Keep an offline backup and never commit private keys. Retain the update key across releases so older clients can verify upgrades.
3. Match the Maven and resource versions. The numeric MSI version encodes the patch multiplied by 100 plus the beta number, or 99 for stable. Tag the reviewed commit `v0.2.0-beta.1` when authorized. A manual workflow run only produces unsigned test artifacts.
4. Inspect the draft prerelease and verify both checksums, the signed update manifest and Windows signatures. Never replace a published version with different binaries.
5. On a clean Windows 11 x64 standard account, test the signed MSI, Start menu, hotkey, login toggle and uninstall. Use two sequential signed builds in a controlled release channel to verify the update prompt, cancellation, exit, installation and relaunch with preferences intact. Check that stable users are never offered the beta. Record these results before wider rollout.
6. Add migration instructions and known issues to the draft, then publish as a prerelease after approval. If a build fails, withdraw the release and issue a higher fixed version. Downgrades are blocked.
