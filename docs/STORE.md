# Publishing Lumen through Microsoft Store

Lumen targets Windows 11 desktop x64. The MSIX contains the Java runtime and uses the same source as the desktop edition. The build uses a separate Store version and never changes the source image. The GitHub installer and Store package cannot service each other.

## Partner Center

1. Register the developer account at [Microsoft Store developer registration](https://storedeveloper.microsoft.com/) and complete verification. Reserve an **MSIX** product name. Confirm the display name is available before finalizing artwork or metadata.
2. Open **Product management → Product identity**. Copy the exact package identity name, publisher distinguished name (including CN=), and publisher display name. These three values and the reserved app name are public metadata. Never share passwords, tokens, private keys or verification codes.
3. Review the [listing and reviewer notes](STORE-LISTING.md) and [privacy policy](STORE-PRIVACY.md). Publish the approved policy at a stable public URL accessible without sign-in. Provide your support contact, markets, pricing, age ratings and availability in Partner Center. Declare the full-trust capability and describe optional AI features accurately.
4. Use the [search](store/dark.png), [filter](store/light.png) and [action menu](store/actions.png) screenshots. These are actual JavaFX renders with synthetic examples.
5. Submit the identity-matched package for a limited audience first. Check certification results and a Store-delivered update on Windows 11 before broad availability. Microsoft signs the Store distribution. Test certificates must never ship.

## Build from a clean Windows checkout

Install JDK 21, Maven, PowerShell 7 and the Windows SDK including MakeAppx. Run in the repository root. The app-image build replaces dist/Lumen and cleans target. Supply exact Partner Center metadata. Choose a monotonically increasing four-part version ending in zero for each submission.

~~~powershell
mvn test "-Dbench=true"
./scripts/build-installer.ps1
./scripts/build-store.ps1 -Version 1.0.1.0 -Identity '<package name>' -Publisher 'CN=<publisher ID>' -PublisherName '<publisher display name>' -DisplayName '<reserved app name>'
~~~

Upload only the resulting production MSIX from **dist/store**. Do not upload a package named **Lumen.DesktopSmoke**. The test switch uses a deliberately separate identity. The Store build uses the packaged Java launcher with the Store flag, an opt-in Windows startup task and a link to Microsoft Store updates.

## Installation and upgrade checks

The Windows Store package workflow builds two versions and signs them with a temporary certificate trusted only on the disposable runner. It verifies package identity, persisted settings, downgrade protection and removal. The version pair tests deployment of the same app payload with a version increment. It does not simulate the Microsoft Store service or replace certification.

For the release candidate, also check Start activation, tray exit, global shortcut, index refresh, preview, startup permissions, high DPI and upgrade with the app running. Run the [Windows App Certification Kit](https://learn.microsoft.com/en-us/windows/uwp/debug-test-perf/windows-app-certification-kit) on a test PC. Follow the [MSIX readiness checklist](https://learn.microsoft.com/en-us/windows/apps/publish/store-readiness-checklist).

## Moving from a desktop installation

Quit the ZIP or MSI version and disable its startup shortcut before launching the Store edition. Export preferences first if you want an additional backup. The Store edition copies an accessible desktop config.json once when no Store configuration exists. The old configuration stays in place. The Store edition keeps its data under the package family's LocalState directory. History, index, aliases files and pins from a separate desktop install are not transferred. The Store edition builds its own index.

Keep the same package identity and publisher for upgrades. Do not reset or uninstall to upgrade. Either can remove Store data. If the original configuration is unavailable, use **Import preferences** and review the hotkey, optional providers and folders. Only run one edition at a time to avoid hotkey conflicts.
