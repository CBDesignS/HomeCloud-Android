# HomeCloud v0.2.0 — Public Beta

Back up selected folders from Android 8 or later to your own [HomeCloud Docker server](https://github.com/CBDesignS/HomeCloud-Docker) over a trusted LAN. Pair by QR, choose destinations and back up manually or on Wi-Fi. Browse files, restore originals and verify saved copies. Matching names with different contents are kept separately.

## Install or update

Download **HomeCloud-Android-0.2.0.apk** and its **.sha256** file from this release. Compare the SHA-256 checksum before opening the APK. The existing HomeCloud signer is retained. Install build 20 over v0.1.17 without uninstalling it to preserve your pairing and rules.

For a new installation, scan a device invitation from **Devices**. On Android 10 or later, open **Backup rules → Allow original media**. Android may hide GPS tags until permission is granted. People with access to NAS copies can see embedded locations. If original access is unavailable, the affected media backup pauses. Test a small folder and a restore first.

## Changes since v0.1.17

Updated the Android build toolchain, included third-party notices in the APK and documented security reporting. No new server pairing or storage migration is required for existing v0.1.17 users.

## Beta limits

- One-way backup. Subfolders need separate rules. Keep an independent copy of irreplaceable files.
- Android can delay background jobs. Original media access depends on the provider and permissions.
- Full verification reads file contents and can take a long time for videos. A quick check compares names and sizes only.
- Use a private IPv4 address on a trusted LAN. Automatic discovery and internet-facing deployment are outside this release.
- Update checks are optional. Android asks you to confirm installation.

Report ordinary problems with the app version, Android version and a redacted description. Use the [private reporting policy](https://github.com/CBDesignS/HomeCloud-Android/blob/main/SECURITY.md) for sensitive issues.
