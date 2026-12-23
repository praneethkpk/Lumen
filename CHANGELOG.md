# Lumen release notes

## 0.4.0-beta.3

- Check numeric filenames in groups of 64 and reduce repeated result row layout work.
- Queue ready local results before starting background search workers.

## 0.4.0-beta.2

### Search responsiveness

- Simple local searches now check the index cache and compute missing results on the same background thread.
- The results count and footer keep their layout while the next results arrive.
- Rapid edits invalidate stale selections, including late results from a previous search.

## 0.4.0-beta.1

### File sharing and update controls

- Drag a file or folder from the results into an app that accepts files. Lumen requests a copy and leaves the original in place.
- In Settings → Advanced, pause update checks without losing the previous daily check preference.
- Export a diagnostics ZIP with system information and selected settings. Review it before sharing. Lumen excludes raw logs, paths, queries and API keys.
- Repeat searches can reuse local results while Windows Search reconnects. Changes to the index, usage or result limit invalidate the cache.

## 0.3.0-beta.2

### Search improvements

- Local matching starts while Lumen updates the search window. Windows Search reconnects without an extra catalog query.
- Date filters skip unrelated files earlier. Try `screenshots yesterday`, `images past 7 days` or `pdfs last year`.
- Type `files Budget in dow` and press **Ctrl+Right** to complete the folder filter while keeping your search terms.

## 0.3.0-beta.1

- Search indexed files by type, folder, modification date and size using phrases such as `pdfs from last week`. Try **Ctrl+Right** to complete a suggested example.
- See active filters and hints for app initials and common typos. Lumen now recognizes more partial misspellings and groups duplicate shortcut paths.
- Favor files in the last opened folder when similar results tie.
- Share repeated index strings and pause Windows Search when hidden. The helper restarts on demand, so Windows catalog results may follow local matches.
- Fix multi-extension searches, preserve date arithmetic in calculator queries and improve file watcher shutdown.

This beta is unsigned. [Installation and upgrade instructions](INSTALL.md).

## 0.2.0-beta.3

- Windows Search reconnects after its helper exits. When the catalog is unavailable, local results remain usable. Lumen retries on a later search after a 30-second cooldown.
- The final setup screen shows the active shortcut and example searches for your choices.
- **Settings → Advanced → Report a bug** opens a blank GitHub report. Lumen does not attach diagnostic information automatically.
- **Copy diagnostics** includes the hotkey registration state and the most recent uncaught error type in this session. Review the copied text before sharing.
- For a newer manual update, **Check for updates** now links to that specific release. Switching channels clears the previous link.
- Fixed a Windows packaging failure on machines without a JavaFX build cache.

This beta is unsigned. [See installation, checksums and upgrade instructions](INSTALL.md).

## 0.2.0-beta.2

Introduced the per-user Windows installer, update checks, category shortcuts, document search and optional clipboard history. Improved matching for filenames containing numbers.
