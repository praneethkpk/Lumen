# Lumen Desktop for Windows 11 x64

Lumen bundles Java. You do not need a separate runtime, a login or administrator access.
The development branch prepares **0.2.0-beta.1**. Check the actual tag on
[GitHub Releases](https://github.com/praneethkpk/Lumen/releases) before downloading.

## Install

1. Download the Windows x64 MSI and matching `.sha256` file from the same release.
2. For public releases, check the installer’s Digital Signatures tab and compare the hash
   using `Get-FileHash .\lumen-0.2.0-beta.1-windows-x64.msi`. Use the filename for your tag.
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
