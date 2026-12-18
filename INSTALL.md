# Lumen Desktop for Windows 11 x64

Lumen bundles Java. You do not need a separate runtime, a login or administrator access.

## Current release · v0.1.0

1. [Download the Windows x64 ZIP](https://github.com/praneethkpk/Lumen/releases/download/v0.1.0/lumen-0.1.0-windows-x64.zip). Choose the Windows asset, not GitHub’s source archive.
2. In File Explorer, right-click the ZIP and choose **Extract All**. Pick a folder you want to keep.
3. Open the extracted **Lumen** folder and double-click **Lumen.exe**. Keep the app and runtime folders beside it. Press **Alt+Space** and try typing `notepad`.
4. For easier access, right-click **Lumen.exe** and select **Pin to Start**. If the shortcut is busy, check the tray icon for the active shortcut.

The existing ZIP is unsigned. Respect Windows security warnings. If your device requires signed apps, wait for a signed release. To check download integrity in PowerShell from the download folder, run

```powershell
Get-FileHash .\lumen-0.1.0-windows-x64.zip -Algorithm SHA256
```

The expected SHA-256 is `4e65dcdd62206a5560eb1a75ced9ea3d94f06d364829e259240e9065a84dc533`.
For this ZIP, update manually by quitting from the tray and extracting a new release into a fresh folder. To uninstall, quit and remove the extracted folder.

### Optional scripted install

If you already cloned this repository, review [install.ps1](install.ps1) and run this command from the project folder in PowerShell 7. It checks GitHub’s asset digest, installs v0.1.0 under your Windows account and creates shortcuts. Leave out `-NoAutostart` only if you want Lumen to start at login.

```powershell
.\install.ps1 -Version 0.1.0 -NoAutostart
```

## Beta installation · when a signed MSI is available

Version **0.2.0-beta.2** is a development candidate. The instructions below apply to the beta. Check [GitHub Releases](https://github.com/praneethkpk/Lumen/releases) for availability.

1. Download the Windows x64 MSI and matching `.sha256` file from the same release.
2. For public releases, check the installer’s Digital Signatures tab and compare the hash
   using `Get-FileHash .\lumen-0.2.0-beta.2-windows-x64.msi`. Use the filename for your tag.
   The local test package is unsigned. Do not bypass Windows security warnings.
3. Quit older Lumen processes via the tray. Run the installer, review the license and
   select Install. Open **Lumen Desktop** from Start. Press **Alt+Space**.
4. Set launch at login in Settings. Clipboard recording and content indexing are optional.

The MSI manages `%LOCALAPPDATA%\LumenDesktop`. Settings and history stay under
`%LOCALAPPDATA%\Lumen`. If switching from the old script installation, first turn off
its launch-at-login option and quit it. After confirming the new one works, remove only
the old program folder `%LOCALAPPDATA%\Programs\Lumen` and obsolete Lumen shortcuts.
Keep your data folder. Do not run both installations at once.

## ZIP option

Verify the ZIP using its matching checksum. Extract the entire archive to a new folder and
open `Lumen\Lumen.exe`. The ZIP uses the same per-user data folder and does not register
an uninstaller. To update, quit and extract the replacement into a fresh folder.

## Updates

In **Settings → Advanced**, choose Stable or Stable and beta, then Check for updates.
Beta builds include both channels by default. Checking on startup is optional and limited
to once per day after a successful check. GitHub receives the request and app version.
No search text, indexed files or clipboard data is sent by the updater.

In signed MSI builds, confirm the download to verify the release, quit and start
Windows Installer. Open Lumen Desktop from Start after setup. If setup does not open,
relaunch your current version and use the official releases page. ZIP and unsigned
test builds use manual installation. Upgrades preserve user data.

## Remove

Quit Lumen from the tray. For an MSI install, open **Settings → Apps → Installed apps**,
select **Lumen Desktop** and uninstall. For the ZIP, turn off launch at login before
quitting and delete the extracted program folder. To erase settings, local indexes and
saved history too, explicitly delete `%LOCALAPPDATA%\Lumen` after uninstalling.

## Report a problem

Use **Settings → Advanced → Copy diagnostics**. Review the copied text and include it
with steps to reproduce in a [GitHub issue](https://github.com/praneethkpk/Lumen/issues).
This copies version, index count and heap information. It does not upload anything.
Avoid posting your settings, logs, private filenames or clipboard history.
