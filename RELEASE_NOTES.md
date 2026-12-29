# HomeCloud v0.2.2 — Public Beta

Back up selected folders from Android 8 or later to your own [HomeCloud Docker server](https://github.com/CBDesignS/HomeCloud-Docker) over a trusted LAN. Pair by QR, choose destinations and back up manually or on Wi-Fi. Browse files, restore originals and verify saved copies. Matching names with different contents are kept separately.

**Back up on photo and video changes** is off by default. Enable automatic backups, **When Wi-Fi connects** and at least one automatic rule filtered to **Photos**, **Videos** or **Photos and videos**. Then turn on the switch in Settings. Android groups gallery changes, including edits and deletions, so a check may start after a delay. Only those three rule types run on this trigger. Audio and All accessible files keep their normal schedule.

If away from home, a pending change can be picked up when Wi-Fi reconnects or by a scheduled check. Short automatic checks use regular background work. Above 64 files or 128 MiB per run, HomeCloud requests a foreground transfer. If Android blocks it, open HomeCloud and run the rule manually. The paired NAS, power limits and normal modification-time checkpoints still apply. An edit that preserves an old timestamp may need full verification. Deleting a local file never deletes a NAS copy.

## Install or update

Download **HomeCloud-Android-0.2.2.apk** and its **.sha256** file from this release. Compare the SHA-256 checksum before opening the APK. The existing HomeCloud signer is retained. Install build 24 over v0.2.1 without uninstalling it to preserve your pairing and rules.

For a new installation, scan a device invitation from **Devices**. On Android 10 or later, open **Backup rules → Allow original media**. Android may hide GPS tags until permission is granted. People with access to NAS copies can see embedded locations. If original access is unavailable, the affected media backup pauses. Test a small folder and a restore first.

## Changes since v0.2.1

Tap **Find HomeCloud server** on an unpaired phone to discover servers during setup or an active invitation. Enable the optional discovery overlay on HomeCloud Docker v0.2.2 first. Check the displayed address and scan the trusted device QR. Direct QR pairing remains available, and existing connections need no changes.

**Camera backup fix.** Android can deny access to an original even after granting folder and location permissions. Open **Settings → Allow original media** after updating. Full access covers the requested media types across your library. HomeCloud backs up only rule folders. Limited selection can exclude future photos. Retry the affected rule without deleting or recreating it.

## Beta limits

- One-way backup. Subfolders need separate rules. Keep an independent copy of irreplaceable files.
- Android can delay background jobs. Original media access depends on the provider and permissions.
- Full verification reads file contents and can take a long time for videos. A quick check compares names and sizes only.
- Use a private IPv4 address on a trusted LAN. Internet-facing deployments are outside this release.
- Update checks are optional. Android asks you to confirm installation.

Report ordinary problems with the app version, Android version and a redacted description. Use the [private reporting policy](https://github.com/CBDesignS/HomeCloud-Android/blob/main/SECURITY.md) for sensitive issues.
