# HomeCloud v0.2.1 — Public Beta

Back up selected folders from Android 8 or later to your own [HomeCloud Docker server](https://github.com/CBDesignS/HomeCloud-Docker) over a trusted LAN. Pair by QR, choose destinations and back up manually or on Wi-Fi. Browse files, restore originals and verify saved copies. Matching names with different contents are kept separately.

## Install or update

Download **HomeCloud-Android-0.2.1.apk** and its **.sha256** file from this release. Compare the SHA-256 checksum before opening the APK. The existing HomeCloud signer is retained. Install build 21 over v0.2.0 without uninstalling it to preserve your pairing and rules.

For a new installation, scan a device invitation from **Devices**. On Android 10 or later, open **Backup rules → Allow original media**. Android may hide GPS tags until permission is granted. People with access to NAS copies can see embedded locations. If original access is unavailable, the affected media backup pauses. Test a small folder and a restore first.

## Changes since v0.2.0

- Nearby Wi-Fi and scheduled checks can share a successful result. The 15-minute schedule no longer needs a separate periodic Wi-Fi watcher.
- Automatic backups fetch the paired device history and destinations once per run. The folder scan skips unnecessary metadata processing for older entries.
- See the next scheduled window, battery or charging delays, transferred bytes and duration. An empty manual run reports that no new files were found without requesting transfer approval.
- Your existing server, pairing and backup rules are supported. No Docker upgrade or additional Android permission is required.

## Beta limits

- One-way backup. Subfolders need separate rules. Keep an independent copy of irreplaceable files.
- Android can delay background jobs. Original media access depends on the provider and permissions.
- Full verification reads file contents and can take a long time for videos. A quick check compares names and sizes only.
- Use a private IPv4 address on a trusted LAN. Automatic discovery and internet-facing deployment are outside this release.
- Update checks are optional. Android asks you to confirm installation.

Report ordinary problems with the app version, Android version and a redacted description. Use the [private reporting policy](https://github.com/CBDesignS/HomeCloud-Android/blob/main/SECURITY.md) for sensitive issues.
