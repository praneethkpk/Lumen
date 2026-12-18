# Lumen

**Everything. One keystroke away.**

Lumen is a fast, native universal search and productivity launcher for Windows 11.

Press `Alt + Space`, type what you're looking for, and hit `Enter`.

Launch applications, find files and folders, calculate expressions, convert units, and search
the web — all from one lightweight, keyboard-driven interface.

Built with **Java 21, JavaFX and JNA**, Lumen runs as a native desktop application without an
embedded browser engine or a separate backend service.

![version](https://img.shields.io/badge/version-0.1.0-blue)
![platform](https://img.shields.io/badge/platform-Windows%2011-0078D4)
![java](https://img.shields.io/badge/Java-21-orange)

## Why Lumen?

- **Instant access** — summon the overlay from anywhere with a global keyboard shortcut.
- **Unified search** — applications, files, folders and open windows in one ranked list.
- **Actions without a mouse** — `Ctrl+K` opens a keyboard-first sheet for any result.
- **Built-in tools** — calculate expressions and convert units without opening anything else.
- **Intelligent ranking** — frequently and recently used results float to the top.
- **Local-first** — the index and usage history never leave your computer.
- **Extensible architecture** — independent providers make new capabilities additive.

Lumen is inspired by macOS Spotlight, with a focus on native Windows integration, performance
and privacy.

**Your desktop. Everything within reach.**

## Search and appearance

Press Ctrl+1 through Ctrl+6 for All, Apps, Files, Folders, Windows and Commands.
Switching categories keeps your text. Ctrl+Tab previews the selection and Ctrl+K
opens actions, including pinning local items for quick access.

Open Settings with Ctrl+, and choose Appearance for Dark, Light, System or High contrast.
In compact mode, type to search or press Down to browse pinned and recent items.
Press Ctrl+P for preview, F5 to rebuild the index, or ? in an empty bar for shortcuts.
See the [settings guide and Phase 5 memory and speed comparison](docs/PHASE5.md).

## Commands and privacy

- Use `cmd settings` to open Windows Settings and `term cmd` for Command Prompt.
  The command list also accepts `run` and `sys`. Disruptive, elevated and custom commands
  ask for confirmation. Manage installed apps opens Windows Settings without deleting shortcuts.
- Press Ctrl+Tab to toggle a preview. Text previews read at most 2 KiB and show up to 500 characters.
- AI is off by default. Enable it in Settings → Search. A literal first word of
  `ai`, `ask`, `chat` or `llm` followed by a space sends the prompt after a typing pause.
  You do not need to press Enter. Auto mode can fall back from installed CLIs to the HTTP endpoint.
  Select a specific backend to prevent fallback.
- Clipboard history is off by default. Under **Settings → Clipboard**, enable recording,
  then optionally enable bitmap images and encrypted persistence. Search with `clip`,
  `clip invoice` or `clip image`. Use **Ctrl+K** to pin or unpin an entry and **Enter**
  to replace the Windows clipboard and paste into the previous window.
  Pause capture from the tray before copying secrets. Apps can omit privacy markers.
  See [Phase 8](docs/PHASE8.md) for storage limits and performance measurements.
  Switching recording off does not delete existing files. Clear Lumen clipboard history removes
  encrypted and legacy plaintext history from the Lumen data directory without clearing Windows' clipboard.
- Upgrading from settings without a privacy version resets these opt-ins once. Save your
  preferences to retain them.

## Quick start

Requires JDK 21 (the build uses `maven.compiler.release=21`) and Maven 3.9+.

Development:

```powershell
git clone <this-repo> lumen
cd lumen
mvn javafx:run
```

Just want the app? One line in PowerShell downloads the latest release zip,
installs it to `%LOCALAPPDATA%\Programs\Lumen` (no admin, no Java needed — the
runtime is bundled), adds shortcuts, and launches it:

```powershell
powershell -ExecutionPolicy Bypass -Command "irm https://raw.githubusercontent.com/praneethkpk/Lumen/claude/compassionate-bardeen-9ccd74/install.ps1 | iex"
```

Daily use (from source) — build the app image, install it under `%LOCALAPPDATA%\Programs\Lumen`, add an
autostart shortcut, and launch it:

```powershell
scripts\build-installer.ps1
scripts\install.ps1
```

`scripts\install.ps1 -NoAutostart -NoLaunch` installs without touching startup or launching.
`scripts\run.ps1` runs from source.

Lumen starts in the tray and stays out of the way. Press **Alt+Space** from anywhere to summon
it; the overlay also opens once on a fresh install so you know it works.

> If another app owns **Alt+Space**, Lumen falls back through **Ctrl+Alt+Space**,
> **Ctrl+Shift+Space** and **Alt+`**; the first two free combinations are registered. The
> active combination is shown in the tray tooltip, in the first-run balloon and in the
> startup log.

## Keys

| Key | Action |
| --- | --- |
| `Alt+Space` | Show / hide the overlay |
| `Enter` | Open the selected result |
| `Ctrl+Enter` | Show the selected item in Explorer |
| `Ctrl+K` or `→` | Open the action sheet for the selected result |
| `↑` `↓` / `Tab` | Move the selection |
| `Esc` | Clear the query, then close |

The action sheet carries everything else: open as administrator, show in folder, copy the
path or name, switch to a running window, or copy a calculation. Inside it, `↑` `↓` choose,
`Enter` runs and `Esc` backs out without closing the launcher.

The overlay hides as soon as Windows gives the foreground to another window — clicking away,
`Alt+Tab`, or a UAC prompt all release it. It never sits on top of an application you are
trying to use. Set `"hideOnFocusLoss": false` in the config to keep it open until `Esc` or the
hotkey instead.

## Features

### Discovery

- **Applications** — every `.lnk`, `.url`, `.exe` and `.appref-ms` in the user and machine
  Start Menus.
- **Files and folders** — everything under the configured roots, skipping hidden items,
  `node_modules`, `.git`, `target`, `AppData`, and similar noise. The index updates live
  as files are created, changed or deleted.
- **Running windows** — windows you already have open are searchable by title; `Enter`
  switches to that window instead of launching a second copy.
- **Store apps** — UWP/Store apps (Settings, Calculator, Photos, …) are enumerated and
  launched through the shell's AppsFolder.
- **Reuse open apps** — Enter checks for an existing window by executable path for
  desktop executables and resolved Start Menu shortcuts without arguments.
- **Personal aliases** — define app names or commands with argument lists and working
  folders in `%LOCALAPPDATA%\Lumen\aliases.json`. See the [Phase 4 guide](docs/PHASE4.md).
- **Pin to top** — pin a result from the action sheet so it stays at the top of the list.
- **Real shell icons** — Explorer's own icon for every app, file and folder, with a kind
  badge as the fallback.
- **Ranking** — name matches outrank path matches; frequency and recency boost results you
  already use; ties break deterministically.

### Built-in tools

- **Calculations** — `12 * (3 + 4)`, `sqrt(144)`, `2^10`, `pi * 2`. `Enter` copies the result.
- **Unit conversions** — `10 km to miles`, `1 kg in lb`, `100 c to f`, `1 mb to kb`,
  `90 min to hours`.

### Integrations

- **Web search** — anything else offers "Search the web for …" as the last row.
- **Search beyond configured folders** — Lumen prefers the Everything SDK for names,
  then tries Windows Search for indexed names and content. Local results appear independently.
  Disable this under Settings → Search and close settings to restrict file results to configured roots.
  See [Phase 3 setup, coverage and measurements](docs/PHASE3.md).

## Query syntax

Filters and aliases can be mixed with normal words. Filters are parsed before scoring, so they
never compete with the text match.

| Query | What it does |
| --- | --- |
| `report ext:pdf` | files whose name matches `report` and end in `.pdf` |
| `report type:pdf` | same thing; `type:` is an alias for `ext:` |
| `kind:folder projects` | only folders |
| `kind:file,app budget` | only files and apps |
| `kind:window report` | only open windows |
| `in:downloads setup` | only paths containing `downloads` |
| `invoice -draft` | exclude anything containing `draft` |
| `apps chrome` | app results only |
| `files report` | files and folders only |
| `folders projects` | folders only |
| `win report` / `windows chrome` | open windows only |
| `web cats` / `g cats` | go straight to a web search |
| `calc 2+2` / `= 2+2` | go straight to the calculator |

A leading alias routes the query to one source and is stripped before matching. Without an
alias every source runs and the best result wins.

## Search inside documents

Phase 8.1 hides stale excerpts when the file size or modification time changes.
Run **Apply & scan** to index the revised text immediately on AC power.
See the [Phase 8.1 Windows test report](docs/PHASE8.1.md).

Open **Settings → Index**, add the folders you want scanned, review extensions and exclusions,
then choose **Apply & scan**. Content indexing starts off. Once enabled, matching documents
join filename results in the background. Try `content "invoice number"` to search only
document text and press **Ctrl+P** to preview a match.

Lumen stores extracted text locally without encryption. **Stop** keeps the database.
**Delete index** removes indexed content and stops scanning. Your original files stay in place.
See [Phase 7](docs/PHASE7.md) for format limits, battery behavior and performance.

## Phase 6 shortcuts

| Try | What happens |
|---|---|
| `x = 5`, then `x * 2` | Press Enter to save a session variable. Use `calc history` for recent calculations. |
| `15% of 240`, `today + 45 days`, `3pm EST in IST`, `0xff in decimal` | Calculate percentages, dates, times or number bases. |
| `100 usd to eur` | See the ECB rate date. Offline results use cached or bundled rates. |
| `g`, `yt`, `gh`, `so`, `wiki` followed by text | Search your default engine, YouTube, GitHub, Stack Overflow or Wikipedia. |
| `tools`, `json {"a":1}`, `regex [0-9]+ :: a42`, `uuid`, `color` | Discover developer tools, format JSON, match text, generate IDs or pick a color. |
| `cmd volume`, `cmd tile` | Find system and window commands. Night light opens Windows Settings. |
| `snip name` | Paste a template into the previously focused app. |

Create snippets in Settings → Commands. Templates support `{date}`, `{clipboard}` and
`{selection}`. Pasting replaces clipboard contents. Templates are stored as plain text
in your configuration, so keep secrets out of them.

Press **Ctrl+K** on a file or folder for actions including creation, ZIP compression,
opening a terminal and moving items to the Recycle Bin with confirmation.
See [Phase 6 measurements and limitations](docs/PHASE6.md) for the idle memory option.

## Configuration

Settings live in `%LOCALAPPDATA%\Lumen\config.json` (created on first run):

```json
{
  "hotkey": "ALT+SPACE",
  "roots": ["C:\\Users\\you\\Desktop", "C:\\Users\\you\\Documents"],
  "maxDepth": 8,
  "maxIndexedFiles": 120000,
  "maxResults": 40,
  "showOnStartup": false,
  "hideOnFocusLoss": true,
  "webSearchUrl": "https://www.google.com/search?q=%s"
}
```

Backslashes in Windows paths must be doubled in JSON, as above. Restart the app after editing.
Hotkey syntax is `MOD+MOD+KEY`, e.g. `CTRL+ALT+S`, `WIN+SPACE`, `ALT+F2`.

`index.json` (search snapshot) and `usage.json` (ranking history) sit next to the config.
Deleting `index.json` is safe — it is rebuilt on the next start.

Upgrading from the pre-rename build? Settings, usage and the index are copied from
`%LOCALAPPDATA%\SpotlightWin` once, on first run.

## Architecture

```mermaid
flowchart LR
    Hotkey["Global hotkey<br/>Alt+Space"] --> Overlay["JavaFX search overlay"]
    Overlay --> Coordinator["Search coordinator"]
    Coordinator --> Engine["Search engine<br/>parse · rank · merge"]
    Engine --> Providers["Provider registry"]
    Providers --> Apps["Application provider"]
    Providers --> Files["File provider"]
    Providers --> Windows["Running windows<br/>EnumWindows"]
    Providers --> Calc["Calculator provider"]
    Providers --> Units["Unit conversion provider"]
    Providers --> Web["Web search provider"]
    Files --> Indexer["Indexer<br/>Start Menu + folder walk"]
    Apps --> Indexer
    Indexer --> Store["IndexStore<br/>atomic snapshot"]
    Store --> Engine
    Overlay --> Usage["UsageStore<br/>frequency · recency"]
    Overlay --> Icons["ShellIcons<br/>SHGetFileInfo · cached"]
```

Search runs off the JavaFX thread. Local results can appear while Windows and Everything
are still searching. New input cancels the previous request. The overlay keeps a manually
selected result highlighted when late matches arrive and that result is still in the list.

Lumen remembers up to 256 query choices during the current session. The typed text stays
in memory. Aggregate usage and pins still persist. Application searches tolerate common
typos such as `chorme` and `notpad`. See the [Phase 1 measurements](docs/PHASE1.md).

## Install as a real app

```powershell
scripts\build-installer.ps1
scripts\install.ps1
```

The first command produces a self-contained app image in `dist\Lumen\` with a jlink-trimmed runtime
and an AppCDS archive (~105 MB installed, no Java required on the target machine). The second copies it to
`%LOCALAPPDATA%\Programs\Lumen` and, unless `-NoAutostart` is passed, adds a `Lumen.lnk`
shortcut to the Startup folder so it launches at login. It then starts the app.

Uninstall:

1. Right-click the tray icon and choose **Quit**.
2. Delete `%LOCALAPPDATA%\Programs\Lumen`.
3. Delete `Lumen.lnk` from `shell:startup`.
4. Optionally delete `%LOCALAPPDATA%\Lumen` to remove settings, index and history.

For end users, `scripts\build-installer.ps1 -Zip` also produces
`dist\lumen-<version>-windows-x64.zip` (the GitHub Releases asset that the root
`install.ps1` downloads), and `-Installer` builds a single-file `.exe` installer
from the app image (requires [WiX Toolset](https://wixtoolset.org/):
`winget install WiXToolset.WiX`). A signed installer and auto-update are on the
roadmap.

## Performance

Measured on the development machine (Windows 11, warm file cache) with the built-in benchmark.
Treat these as orders of magnitude for this design, not universal guarantees:

| Step | Time |
| --- | --- |
| Load index snapshot at startup (3.4k items) | 62–118 ms |
| Full reindex (warm cache, background) | 0.6–1.7 s |
| Keystroke → ranked results (3.4k items) | 0.48 ms p50 / 1.47 ms p95 |
| Keystroke → ranked results (120k items, typical query) | 2–7 ms p50 |
| Keystroke → ranked results (120k items, filter or broad match) | 7–11 ms p50, up to 18 ms p95 |
| Hotkey → window visible (warm) | 45–88 ms |
| Cold start → hotkey live (jlink + CDS) | 0.99–1.07 s |
| Working set | ~343 MB (launcher + JVM) |
| Installed size | ~105 MB |

Run the benchmark yourself:

```powershell
mvn -q -Dtest=SearchBenchmarkTest -Dbench=true test
```

## Project layout

```
src/main/java/dev/lumen/
  LumenApp.java            wiring: config, index, providers, tray, hotkey
  ui/Overlay.java          the borderless search window
  ui/ResultCell.java       one result row
  core/Indexer.java        Start Menu + folder walker (virtual thread)
  core/IndexStore.java     in-memory index + JSON snapshot
  core/SearchEngine.java   query parse, alias routing, provider merge
  core/SearchQuery.java    tokens, ext:/kind:/in:/- filters, aliases
  core/SearchText.java     normalization, acronym, compact matching
  core/FuzzyMatcher.java   tiered scoring
  core/UsageStore.java     frequency/recency boost
  providers/               one class per result source
  platform/                Win32: hotkey, ShellExecute, tray, shell icons, open windows
  calc/                    expression parser + unit tables
```

## Verifying a change

```powershell
scripts\verify.ps1            # tests + source-size guard
scripts\verify.ps1 -Package   # also builds the app image
scripts\verify.ps1 -Bench     # run the opt-in latency benchmark
```

The script fails loudly and prints `VERIFY PASSED` only when everything is green.

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the design rationale,
[docs/ROADMAP.md](docs/ROADMAP.md) for the improvement plan, and
[docs/REFERENCE-PATTERNS.md](docs/REFERENCE-PATTERNS.md) for which patterns were borrowed from
[quick-search](https://github.com/teja2495/quick-search) and why.

## Roadmap

Shipped:

- [x] App launch + file search
- [x] Global hotkey overlay with a four-key fallback chain
- [x] Hotkey supervision: native power/session/display events and re-registration after loss
- [x] Native foreground tracking so the overlay never blocks Alt+Tab or clicks
- [x] Calculator + unit conversion
- [x] Web search fallback
- [x] Real shell icons for apps, files and folders
- [x] Running-window switching by title
- [x] Provider-based extensibility
- [x] Crash containment, a per-launch self-test, single instance with port fallback, tray
      restart, file logging

Planned, in priority order — see [docs/ROADMAP.md](docs/ROADMAP.md) for targets, acceptance
criteria and effort estimates:

- [ ] Ranking evaluation dataset instead of tuning by intuition (P1)
- [x] Everything SDK and Windows Search integration (P1)
- [x] jlink runtime + AppCDS: smaller install, faster cold start (P1)
- [x] UWP/Store apps, actions menu, launch feedback and personal aliases (P1)
- [x] Settings UI with live hotkey capture, onboarding, provider controls and portable preferences (P1)
- [ ] Complete the Lumen visual identity in JavaFX (P1)
- [x] Opt-in clipboard history and confirmed system commands
- [ ] Document content search (P2)
- [ ] Signed MSI, auto-update, CI (P2)

## License

MIT
