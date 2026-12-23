# Lumen for Microsoft Store | Privacy policy

Lumen is a Windows desktop search application maintained by [praneethkpk](https://github.com/praneethkpk). It works without a Lumen account. Lumen does not sell your data, display advertising or send usage analytics to the developer.

## On your device

Lumen processes search text and indexes local names, paths and file metadata. It may query Windows Search or an installed Everything index. Document content search reads supported files when enabled. Local settings, indexes, usage history, cached icons and diagnostic logs are kept in your Windows profile. Window search reads titles of open windows. Opening a result passes it to Windows or the selected program.

On first launch, if settings from a desktop copy of Lumen are accessible, Lumen copies the configuration into its Store app data. This can include selected folders, shortcuts, provider preferences, optional feature consents and API keys. It does not copy clipboard history or the old index. Later updates retain the Store copy of the settings.

Clipboard history is optional and off by default on a new profile. When enabled, clipboard contents may include sensitive information. If you enable persistence, saved clipboard history is encrypted using Windows data protection. You can disable clipboard recording and clear its history in Settings.

## Connections outside your device

- Opening a web search sends the query to the chosen search service through your browser.
- AI is optional and disabled by default on a new profile. When enabled, a prefixed prompt may be sent after a typing pause, before you press Enter. Your configured provider or command-line tool may transmit and retain prompts under its own policies. Keep sensitive material out of prompts. A configured API key may be stored in local settings.
- Currency conversion may retrieve the European Central Bank exchange rate feed. The request does not include the amount you entered.
- User-defined commands and third-party applications run under their own permissions and policies. Websites and services you contact may receive connection information such as your IP address.
- Microsoft Store handles package updates. This edition does not check GitHub for app updates.

## Your controls and retention

Review folders and optional features in Settings. Local data can remain until cleared, replaced or removed. Store updates preserve app data. Resetting or uninstalling the Store application can remove that data. A separate desktop installation and any exported files remain separate. Remove exports yourself when no longer needed.

Lumen does not automatically upload your diagnostic files. Inspect exports before sharing them. For questions, use the [project support page](https://github.com/praneethkpk/Lumen/issues). Reports there are public. Never post private logs, filenames, API keys or clipboard contents.
