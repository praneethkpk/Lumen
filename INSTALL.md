# Installing Lumen

Lumen is a self-contained Windows app: the Java runtime is bundled, so there is
**nothing else to install** (no JDK, no Maven) and **no admin rights required**.
It installs per-user under `%LOCALAPPDATA%\Programs\Lumen`. Settings, index and
history live separately in `%LOCALAPPDATA%\Lumen`, so updates never wipe them.

## Option 1: One-line installer (recommended)

In PowerShell:

```powershell
powershell -ExecutionPolicy Bypass -Command "irm https://raw.githubusercontent.com/praneethkpk/Lumen/claude/compassionate-bardeen-9ccd74/install.ps1 | iex"
```

Or download `install.bat` from the repo and double-click it.

This downloads the latest release, installs it, creates Desktop / Start Menu /
autostart shortcuts, and launches Lumen. Press **Alt+Space** to open it.

## Option 2: Manual zip (no scripts)

1. Download `lumen-0.1.0-windows-x64.zip` from
   [Releases](https://github.com/praneethkpk/Lumen/releases).
2. Extract it anywhere (e.g. `%LOCALAPPDATA%\Programs\Lumen`).
3. Run `Lumen\Lumen.exe`.

## Option 3: Build from source (developers)

Requires JDK 21+ and Maven:

```powershell
git clone https://github.com/praneethkpk/Lumen.git
cd Lumen
scripts\build-installer.ps1 -Zip   # app image + release zip in dist\
scripts\install.ps1                # install to %LOCALAPPDATA%\Programs\Lumen and launch
```

- `scripts\build-installer.ps1 -Installer` additionally builds a single-file
  `.exe` installer (requires [WiX Toolset](https://wixtoolset.org/):
  `winget install WiXToolset.WiX`).

## First run

1. Press **Alt+Space** — the overlay appears (Lumen also opens once on a fresh
   install so you can see it works).
2. Type an app, file or calculation. Try `cmd settings`, `term cmd`, or `clip` after enabling clipboard history.
3. **↑↓** navigate, **Enter** open, **Esc** close.
4. **Ctrl+K** on a result for actions (pin, run as admin, show in folder, ...).

If another app owns Alt+Space, Lumen automatically falls back to
**Ctrl+Alt+Space**, then **Ctrl+Shift+Space**, then **Alt+`**. The active
combination shows in the tray tooltip and in `%LOCALAPPDATA%\Lumen\lumen.log`.

## Verify a local build

Run these checks from the repository root after building the ZIP with `scripts\build-installer.ps1 -Zip`.
The installation test uses a temporary profile and does not change shortcuts or start the app.
The JavaFX smoke test constructs the overlay and settings without registering a global shortcut.

```powershell
mvn test "-Dbench=true"
.\scripts\test-install.ps1 -ZipPath .\dist\lumen-0.1.0-windows-x64.zip
javac -encoding UTF-8 -cp "dist/Lumen/app/*" -d target scripts/PackageSmoke.java
.\dist\Lumen\runtime\bin\java.exe -cp "target;dist/Lumen/app/*" PackageSmoke target
```

## Uninstall

1. Quit Lumen (tray icon → Quit), or stop it with
   `Get-Process Lumen | Stop-Process -Force`.
2. Delete `%LOCALAPPDATA%\Programs\Lumen`.
3. Delete the shortcuts: `Lumen.lnk` on the Desktop, in Start Menu → Lumen,
   and in `shell:startup`.
4. Optional: delete `%LOCALAPPDATA%\Lumen` to remove settings, index, history.

## Updating

Re-run the one-line installer (Option 1) — it stops the running copy, replaces
the app files, and keeps all settings and history. Or extract a newer release
zip over the old folder.

## Troubleshooting

| Symptom | Fix |
|---|---|
| Alt+Space does nothing | Another app owns it; Lumen falls back automatically. Check the tray tooltip for the active keys, or `lumen.log`. |
| No file results | Check Settings → Search roots; reindex from tray → Reindex. |
| SmartScreen warning | The zip is unsigned: click **More info → Run anyway**. |
| Installer says a folder is in use | Quit Lumen from the tray first, then re-run. A stale legacy folder can be deleted manually. |
| Log location | `%LOCALAPPDATA%\Lumen\lumen.log` |
