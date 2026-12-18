# Lumen · Universal search for Windows

Press **Alt+Space** to find apps, files, folders and open windows. Type a few letters, choose a result with the arrow keys and press **Enter**. You can also calculate expressions and convert units without leaving the search bar.

**[Download Lumen v0.1.0 for Windows 11 x64 (ZIP, 61 MiB)](https://github.com/praneethkpk/Lumen/releases/download/v0.1.0/lumen-0.1.0-windows-x64.zip)** · [Releases](https://github.com/praneethkpk/Lumen/releases) · [Installation help and checksum](INSTALL.md)

## Get started

1. Right-click the downloaded ZIP and choose **Extract All**.
2. Open the extracted **Lumen** folder and double-click **Lumen.exe**. Java is included.
3. Press **Alt+Space**, type `notepad` and press **Enter**.

Keep the extracted folder together. You can pin **Lumen.exe** to Start. If another app uses **Alt+Space**, check the Lumen tray icon for the active shortcut. The current ZIP is unsigned. If Windows blocks it, respect the warning and wait for a signed build.

## Try a search

| Type | What to expect |
| --- | --- |
| `note` | Find Notepad and matching filenames |
| `report ext:pdf` | Narrow results to PDF files named like “report” |
| `18 * 24` | Calculate 432 |
| `10 km to mi` | Convert kilometers to miles |

## Preview the next release

![Lumen development build showing Notepad, a folder and documents for the query note](docs/lumen-search.png)

The screenshot shows **0.2.0-beta.2** with sample data. The download above is **v0.1.0**. The newer interface, document content search, optional clipboard history, MSI installer and update controls are in development. Follow [Releases](https://github.com/praneethkpk/Lumen/releases) for availability.

In the development build, press **Ctrl+K** for actions, **Ctrl+Tab** for a preview or **Ctrl+,** for settings. See the [full guide](docs/GUIDE.md) for filters, shortcuts and privacy controls.

## Privacy and feedback

Local search uses an index on your PC. Opening a web search sends the query to the selected search engine. In the development build, clipboard recording and AI are off by default. If you enable AI, a prefixed prompt can be sent after a typing pause, before you press Enter.

[Report a problem](https://github.com/praneethkpk/Lumen/issues/new?template=beta.yml) with the app version, Windows build and steps to reproduce. Please remove personal filenames, clipboard contents and secrets from screenshots and reports.

## Run the development build

Use Windows 11 x64, JDK 21, Maven 3.9+ and PowerShell 7.

```powershell
git clone https://github.com/praneethkpk/Lumen.git
cd Lumen
mvn test
mvn javafx:run
```

To create a local ZIP and MSI, run `./scripts/build-installer.ps1 -Zip -Installer` from the repository root. Local builds are unsigned.

[Architecture](docs/ARCHITECTURE.md) · [Performance and testing](docs/PHASE8.3.md) · [Roadmap](docs/ROADMAP.md) · [MIT license](LICENSE)
