# Phase 4 launcher guide

## Personal aliases

Save an object in %LOCALAPPDATA%\Lumen\aliases.json and restart Lumen.
Use absolute paths and keep Windows backslashes doubled in JSON.

~~~json
{
  "editor": "C:\\Windows\\System32\\notepad.exe",
  "open notes": {
    "path": "C:\\Windows\\System32\\notepad.exe",
    "args": ["meeting notes.txt"],
    "workingDirectory": "C:\\Users\\Public\\Documents"
  }
}
~~~

Use All or Apps for plain paths. Use All or Commands for structured commands.
Type a prefix or the full name. Built-in routing words such as `web` and `apps`
still take precedence at the start of a query. Structured commands prompt before
running and pass each argument separately. The working directory is optional.
Only add trusted programs. Malformed JSON disables aliases until corrected and
restarted. Invalid paths should be fixed in the file.

## App activation and icons

During index rebuilds, Shell.Application enumerates AppsFolder. Windows handles
packaged app activation through Explorer. Ctrl+K can copy the app ID and access
Installed apps. Windows Settings handles removal and confirmation. Store apps
do not offer desktop-only actions such as Run as administrator.

For desktop executables and resolved Start Menu shortcuts without arguments,
Enter looks for the foremost switchable window with the same executable path.
If focus fails or no match exists, Lumen attempts a normal launch. Shortcuts
with arguments keep their launch behavior. The shortcut map is populated on
rebuild. Run with arguments deliberately bypasses window reuse.

Shell icon extraction and PNG file checks run in the icon worker. Store apps
use a shell item ID list. The in-process cache uses the source path and can
show an old icon until eviction or restart. The filesystem PNG cache checks
modification time and size on a memory miss. Shell-only IDs lack that metadata.

## Phase 3 comparison on Windows, December 18, 2026

Baseline ee3bf1e. Same machine, separate class directories, Java 21, -Xmx3g.
SearchComparison ran nine interleaved queries in two pairs, reversing launch
order in the second pair. The 120k corpus used 120 samples per query. The
million-entry corpus used 80. Each pair returned equal aggregate result counts.
The reported CPU time covers the search thread in the local index benchmark.

| Metric | Phase 3 | Phase 4 |
|---|---:|---:|
| 120k CPU ms/query, both runs | 0.35 / 0.32 | 0.20 / 0.27 |
| 1M CPU ms/query, both runs | 0.41 / 0.52 | 0.26 / 0.26 |
| 1M Java heap, MiB | 476.7 / 476.9 | 477.0 / 476.8 |
| Overlay callback p50, ms | 0.60 | 0.59 |
| Selection and layout p50, ms | 3.42 | 3.30 |
| Selection and layout p95, ms | 5.02 | 4.64 |

SearchSnapshot now groups 64 blocks of 256 entries. A search can skip an entire
group when a required character is absent or a conservative score ceiling
cannot beat the cutoff. Groups containing apps and groups with boosted rows
retain their existing scoring safeguards. This reduced mean CPU/query by 44%
at 1M on this workload. It does not establish the historical cause of the
Phase 3 slowdown. The corpus repeats many names. Results on diverse drives
will vary. OverlayComparison uses medians of three paired runs of 160 samples
after 40 warmups, offscreen and with only local search enabled.

## Process memory

MemoryComparison warms an offscreen JavaFX overlay with the local index and
live Windows Search, requests GC, then samples the JVM and its descendants.
Values are MiB. The 120k measurements average two runs in opposite order.
The 1M stress case is a single pair. These are snapshots, not peaks.

| Entries | Phase 3 private | Phase 4 private | Phase 3 working sets | Phase 4 working sets |
|---|---:|---:|---:|---:|
| 120k | 472.7 | 470.3 | 330.8 | 328.7 |
| 1M | 1920.2 | 1889.0 | 1018.4 | 1073.2 |

At 120k, Phase 4 working sets comprised about 235 MiB for Java, 86 MiB for
PowerShell and 8 MiB for conhost. Private bytes measure committed process
memory. Summed working sets include resident shared pages that may be counted
twice. The existing Windows Search system service, full tray app, rebuild-time
PowerShell and live indexing are outside this test. The 1M working set rose
54.8 MiB in the paired sample, so the CPU improvement does not imply RAM savings.

## Reproduction and limits

Use the [Phase 2 benchmark commands](PHASE2.md) with 80 samples for the 1M
run. Compile the following after Maven packaging. MemoryComparison also runs
against Phase 3 binaries. ShellSmoke requires Phase 4 and installed Store apps.

~~~powershell
$cp = 'target/classes;target/lib/*'
javac -cp $cp -d target/compare scripts/MemoryComparison.java scripts/ShellSmoke.java
java -Xmx3g -cp "target/compare;$cp" MemoryComparison
java -Xmx3g -cp "target/compare;$cp" MemoryComparison 1000000
java -cp "target/compare;$cp" dev.lumen.platform.ShellSmoke
~~~

The Windows shell check discovered 74 packaged apps and resolved 74 icons.
Tests cover alias routing, argument boundaries, window matching, Store actions
and matches late in the index. Actual UAC prompts, foreground transfer, launching
personal apps and removing software were not exercised.
