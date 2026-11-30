# Lumen — Quick Install

## Option 1: MSI Installer (Recommended for Windows)

Download the latest `.msi` from [Releases](https://github.com/yourusername/lumen/releases).

1. Double-click `lumen-<version>.msi`
2. Click **Install** (no admin required — installs to `%LOCALAPPDATA%\Programs\Lumen`)
3. Press **`ALT+SPACE`** to open Lumen

**Uninstall**: Settings → Apps → Lumen → Uninstall

---

## Option 2: Portable JAR (No Install)

1. Download `lumen-<version>.jar` from [Releases](https://github.com/yourusername/lumen/releases)
2. Ensure **Java 21+** is installed: `java -version`
3. Run: `java -jar lumen-<version>.jar`

### Create a shortcut (optional)
```bat
:: Create shortcut on Desktop
echo @java -jar "%~dp0lumen-0.1.0.jar" > "%USERPROFILE%\Desktop\Lumen.bat"
```

---

## Option 3: Scoop (Package Manager)

```powershell
scoop bucket add extras
scoop install lumen
```

---

## Option 4: Winget (Package Manager)

```powershell
winget install Lumen
```

---

## Requirements

| Component | Version | Check |
|-----------|---------|-------|
| Java Runtime | 21+ | `java -version` |
| Windows | 10/11 | — |

**Java not installed?**
- **Oracle JDK**: https://www.oracle.com/java/technologies/downloads/
- **Eclipse Temurin (recommended)**: https://adoptium.net/
- **Via winget**: `winget install EclipseAdoptium.Temurin.21.JDK`

---

## First Run

1. Press **`ALT+SPACE`** — overlay appears
2. Type to search: apps, files, commands, calculations, clipboard
3. **`↑↓`** navigate, **`Enter`** open, **`Esc`** close
4. **`Ctrl+K`** on any result for actions (pin, run as admin, show in folder, etc.)

---

## Configuration

Settings stored in `%LOCALAPPDATA%\Lumen\config.json`:

```json
{
  "hotkey": "ALT+SPACE",
  "roots": ["C:\\Users\\You\\Desktop", "C:\\Users\\You\\Documents"],
  "excludedDirs": ["node_modules", ".git", "target"],
  "maxResults": 40,
  "maxIndexedFiles": 120000,
  "webSearchUrl": "https://www.google.com/search?q=%s",
  "persistClipboardHistory": true,
  "maxClipboardHistory": 50,
  "customCommands": {
    "my-script": "cmd /c C:\\Scripts\\my-script.bat"
  }
}
```

Open Settings: Right-click tray icon → **Settings**, or type `settings` in Lumen.

---

## Troubleshooting

| Issue | Fix |
|-------|-----|
| `ALT+SPACE` doesn't work | Another app owns it. Try `CTRL+ALT+SPACE` or change in Settings |
| No results | Check Settings → Search roots. Reindex: Tray → Reindex |
| Java not found | Install Java 21+ (see above) |
| MSI blocked by SmartScreen | Click "More info" → "Run anyway" |
| Clipboard history empty | Enable in Settings → Clipboard → Persist clipboard history |

---

## Auto-Start

Enable in Settings → General → **Start with Windows** (adds shortcut to `%APPDATA%\Microsoft\Windows\Start Menu\Programs\Startup`)

---

## Updating

- **MSI**: Download new version, run installer (preserves settings)
- **Portable JAR**: Replace the `.jar` file
- **Scoop/Winget**: `scoop update lumen` / `winget upgrade Lumen`

---

## Support

- Issues: https://github.com/yourusername/lumen/issues
- Logs: `%LOCALAPPDATA%\Lumen\lumen.log`