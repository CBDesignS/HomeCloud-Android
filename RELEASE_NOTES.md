# HomeCloud Android v0.2.19 · Build 43

## Backup intelligence and performance

Open **Backup rules → Verify files** for the rule you want to check.

- **Incremental verification** lists the phone files again and asks the NAS about each file. Both sides can reuse SHA-256 hashes for up to 24 hours. The first run can take as long as a full check. On a repeat run, look for the phone and NAS reuse counts. A missing or inaccessible file still needs attention.
- **Full verification** reads both copies again, even with a warm cache. Use this for an independent integrity check, after an unexpected change or before relying on the last copy. Changes that preserve all compared metadata can escape an incremental check. Backups, repairs and restore comparisons still use fresh checksums.
- **Queue background check** schedules one incremental verification. Charging is required by default and can be switched off. Wi-Fi, a reachable paired NAS and a battery above Android’s low threshold are required. Android controls start time and may defer or interrupt work. This job does not upload or repair anything.
- **Pause background check** cancels queued work and keeps recent hashes. Resume rechecks folder listings and uses eligible hashes again. The foreground pause button still pauses between batches while the app stays open. For an interrupted foreground run, choose incremental verification to reuse completed work.
- Each rule shows its last completed full or incremental result, matched bytes and issues. These totals cover eligible phone files, not total NAS disk usage. Review missing files and the recycle bin before repairing. Once there is a recorded check, the app flags verification older than 30 days and automatic rules without a successful backup check for seven days.
- Longer uploads show estimated time remaining for the current file. Transfer summaries include average throughput when a transfer lasts at least one second. Speeds include checking and waiting time.

Exact-copy searches can reuse recent NAS hashes. Changing a file or restarting the server can make the next comparison slower. Older Docker versions ignore the incremental request and still calculate fresh NAS hashes.

## Install or update

Download **HomeCloud-Android-0.2.19.apk** and its **.sha256** file from this release. Compare the SHA-256 checksum before opening the APK. The existing HomeCloud signer is retained. Install build 43 over earlier versions without uninstalling it to preserve your pairing and rules.

For a new installation, scan a device invitation from **Devices**. On Android 10 or later, open **Settings → Allow original media**. Android may hide GPS tags until permission is granted. People with access to NAS copies can see embedded locations. If original access is unavailable, the affected media backup pauses. Test a small folder and a restore first.

## Discovery and camera permissions

Tap **Find HomeCloud server** on an unpaired phone to discover servers during setup or an active invitation. Enable the optional discovery overlay on HomeCloud Docker v0.2.2 or later first. Check the displayed address and scan the trusted device QR. Direct QR pairing remains available, and existing connections need no changes.

**Camera backup fix.** Android can deny access to an original even after granting folder and location permissions. Open **Settings → Allow original media** after updating. Full access covers the requested media types across your library. HomeCloud backs up only rule folders. Limited selection can exclude future photos. Retry the affected rule without deleting or recreating it.

## Beta limits

- One-way backup. Subfolders are optional. Keep an independent copy of irreplaceable files.
- Android can delay background jobs. Original media access depends on the provider and permissions.
- Full verification reads file contents and can take a long time for videos. A quick check compares names and sizes only.
- Use a private IPv4 address on a trusted LAN. Internet-facing deployments are outside this release.
- Update checks are optional. Android asks you to confirm installation.

Report ordinary problems with the app version, Android version and a redacted description. Use the [private reporting policy](https://github.com/CBDesignS/HomeCloud-Android/blob/main/SECURITY.md) for sensitive issues.
