# HomeCloud v0.2.7 — Public Beta

## Changes since v0.2.6

- Tap a new backup or repair in Activity to inspect confirmed uploads, identical files and separate conflict copies. Search by original filename even when the NAS is offline.
- See which rule ran and what started the transfer. Where available, interrupted attempts identify the file that was being processed as unconfirmed.
- Photos and videos show modification time and size first. The full filename is selectable.
- Filter Activity by rule. The 7-day and 30-day totals cover retained records only. Clearing entries removes their details. Existing summaries stay readable but cannot be expanded into historical filenames.

## Install or update

Download **HomeCloud-Android-0.2.7.apk** and its **.sha256** file from this release. Compare the SHA-256 checksum before opening the APK. The existing HomeCloud signer is retained. Install build 31 over earlier versions without uninstalling it to preserve your pairing and rules.

For a new installation, scan a device invitation from **Devices**. On Android 10 or later, open **Settings → Allow original media**. Android may hide GPS tags until permission is granted. People with access to NAS copies can see embedded locations. If original access is unavailable, the affected media backup pauses. Test a small folder and a restore first.

## Discovery and camera permissions

Tap **Find HomeCloud server** on an unpaired phone to discover servers during setup or an active invitation. Enable the optional discovery overlay on HomeCloud Docker v0.2.2 or later first. Check the displayed address and scan the trusted device QR. Direct QR pairing remains available, and existing connections need no changes.

**Camera backup fix.** Android can deny access to an original even after granting folder and location permissions. Open **Settings → Allow original media** after updating. Full access covers the requested media types across your library. HomeCloud backs up only rule folders. Limited selection can exclude future photos. Retry the affected rule without deleting or recreating it.

## Beta limits

- One-way backup. Subfolders need separate rules. Keep an independent copy of irreplaceable files.
- Android can delay background jobs. Original media access depends on the provider and permissions.
- Full verification reads file contents and can take a long time for videos. A quick check compares names and sizes only.
- Use a private IPv4 address on a trusted LAN. Internet-facing deployments are outside this release.
- Update checks are optional. Android asks you to confirm installation.

Report ordinary problems with the app version, Android version and a redacted description. Use the [private reporting policy](https://github.com/CBDesignS/HomeCloud-Android/blob/main/SECURITY.md) for sensitive issues.
