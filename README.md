# Lumen · Universal search for Windows

Press **Alt+Space** to find apps, files, folders and open windows. Type a few letters, choose a result with the arrow keys and press **Enter**. You can also calculate expressions and convert units without leaving the search bar.

**[Download Lumen 0.4.0-beta.3 for Windows 11 x64 (ZIP)](https://github.com/praneethkpk/Lumen/releases/download/v0.4.0-beta.3/lumen-0.4.0-beta.3-windows-x64.zip)** · [Windows installer (MSI)](https://github.com/praneethkpk/Lumen/releases/download/v0.4.0-beta.3/lumen-0.4.0-beta.3-windows-x64.msi) · [Install help and checksums](INSTALL.md)

This public beta is **unsigned**. Windows may show an unknown publisher or SmartScreen warning. If Windows blocks the app, leave protection enabled and wait for a signed release.

## Start in three steps

1. Download the ZIP above and select **Extract All** in File Explorer.
2. Open the extracted **Lumen** folder and double-click **Lumen.exe**. Java is included.
3. Press **Alt+Space**, type `notepad` and press **Enter**.

Prefer a Start menu shortcut and an uninstaller? Download the **MSI** instead, run setup and open **Lumen Desktop** from Start. Choose one installation method. Quit older versions from the tray before upgrading.

![Lumen showing apps, folders and files for the query note](docs/lumen-search.png)

## Try a search

| Type | What to expect |
| --- | --- |
| `pdfs from last week` | Search by modification date |
| `videos larger than 500mb` | Find large videos in indexed folders |
| `large pdfs in downloads` | Combine type, size and folder filters |
| `note` | Find Notepad and matching filenames |
| `report ext:pdf` | Narrow results to PDF files named like “report” |
| `18 * 24` | Calculate 432 |
| `10 km to mi` | Convert kilometers to miles |

Try typing `pdfs` and pressing **Ctrl+Right** to complete a suggested search. [Date and size filters](docs/GUIDE.md#search-local-files-by-date-and-size) run locally. After upgrading, let the index refresh before searching by file size or date.

## Keyboard shortcuts

If **Alt+Space** is already in use, check the tray icon for the active shortcut. Press **Ctrl+K** for actions, **Ctrl+Tab** for a preview or **Ctrl+,** for settings. See the [full guide](docs/GUIDE.md) for document search, filters and privacy controls.

**Updates are manual in this beta.** Check [GitHub Releases](https://github.com/praneethkpk/Lumen/releases) for new versions or use **Settings → Advanced → Check for updates**.

[What changed in this beta](CHANGELOG.md)

## Privacy and feedback

Local search uses an index on your PC. Opening a web search sends the query to the selected search engine. Clipboard recording and AI are off by default. If you enable AI, a prefixed prompt can be sent after a typing pause, before you press Enter.

Use **Settings → Advanced → Report a bug** or [report a problem](https://github.com/praneethkpk/Lumen/issues/new?template=beta.yml) with the app version, Windows build and steps to reproduce. Please remove personal filenames, clipboard contents and secrets from screenshots and reports.

## Run the development build

Use Windows 11 x64, JDK 21, Maven 3.9+ and PowerShell 7.

```powershell
git clone https://github.com/praneethkpk/Lumen.git
cd Lumen
mvn test
mvn javafx:run
```

To create a local ZIP and MSI, run `./scripts/build-installer.ps1 -Zip -Installer` from the repository root. Local builds are unsigned.

[Architecture](docs/ARCHITECTURE.md) · [MIT license](LICENSE)
