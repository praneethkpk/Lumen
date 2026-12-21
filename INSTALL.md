# Install Lumen on Windows 11 x64

Lumen 0.4.0-beta.2 includes Java. You only need one of the downloads below. If you already use Lumen, quit it from the tray before upgrading.

**Unsigned beta.** Windows may display a SmartScreen warning or identify the publisher as unknown. Keep Windows protections enabled. If your PC blocks the download or requires a trusted signature, wait for a signed release.

## ZIP · no setup required

1. [Download the Windows ZIP](https://github.com/praneethkpk/Lumen/releases/download/v0.4.0-beta.2/lumen-0.4.0-beta.2-windows-x64.zip). Avoid the GitHub source code archives.
2. Right-click the ZIP, choose **Extract All** and select a folder you want to keep.
3. Open the extracted **Lumen** folder and run **Lumen.exe**. Keep the app and runtime folders alongside it.
4. Press **Alt+Space** and try `notepad`. If the shortcut is busy, check the tray icon for the active combination. You can pin **Lumen.exe** to Start.

## MSI · Start menu and uninstaller

[Download the Windows installer](https://github.com/praneethkpk/Lumen/releases/download/v0.4.0-beta.2/lumen-0.4.0-beta.2-windows-x64.msi). Open it, review the license and select **Install**. Launch **Lumen Desktop** from Start. The installer uses `%LOCALAPPDATA%\LumenDesktop` for your Windows account.

## Verify your download

From PowerShell in the download folder, run the command for your file. Compare the entire SHA-256 with the linked checksum. A matching hash checks file integrity and does not authenticate the publisher.

- [ZIP checksum](https://github.com/praneethkpk/Lumen/releases/download/v0.4.0-beta.2/lumen-0.4.0-beta.2-windows-x64.zip.sha256) · `Get-FileHash .\lumen-0.4.0-beta.2-windows-x64.zip`
- [MSI checksum](https://github.com/praneethkpk/Lumen/releases/download/v0.4.0-beta.2/lumen-0.4.0-beta.2-windows-x64.msi.sha256) · `Get-FileHash .\lumen-0.4.0-beta.2-windows-x64.msi`

## Upgrade or remove

Use **Settings → Advanced → Check for updates** or visit [Releases](https://github.com/praneethkpk/Lumen/releases). This beta requires manual downloads. Quit Lumen before replacing or removing it.

- **ZIP** — Extract each new release to a fresh folder. Update pinned shortcuts. To uninstall, turn off launch at login, quit and delete the extracted folder.
- **MSI** — Run the newer MSI to upgrade. To uninstall, use **Settings → Apps → Installed apps → Lumen Desktop**.
- **Switching from ZIP to MSI** — Disable launch at login in the older app first. After installation, remove old shortcuts and re-enable login launch if desired.

Settings, indexes and history are stored separately in `%LOCALAPPDATA%\Lumen`. Keep this folder to preserve your data. Delete it only if you intend to erase your data after uninstalling.

## Need help?

Use **Settings → Advanced → Report a bug** or [report a problem](https://github.com/praneethkpk/Lumen/issues/new?template=beta.yml) with your Windows version, installation method and steps to reproduce. Review any text from **Settings → Advanced → Copy diagnostics** before posting. Keep private filenames, clipboard contents and credentials out of public reports.
