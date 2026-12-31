# HomeCloud Android v0.2.15 · Build 39

## Device and storage management

On Home, tap **Refresh folders and storage** to see available drive space and uploads from this pairing for each authorised NAS folder. The warning appears at 10% free or less. Folders on the same drive share that space. Docker v0.2.15 provides these details. Older servers still support normal backups without the new figures.

If the NAS administrator pauses access, keep your pairing. Ask them to select **Devices → Resume access**, then refresh Home. A paused device cannot make new transfers.

Upload totals start with the first new upload recorded by Docker v0.2.15. They count successfully published files per pairing and destination, including files later moved or deleted. Older files cannot be attributed reliably to a phone. Skipped files add nothing to the totals.

## Install or update

Download **HomeCloud-Android-0.2.15.apk** and its **.sha256** file from this release. Compare the SHA-256 checksum before opening the APK. The existing HomeCloud signer is retained. Install build 39 over earlier versions without uninstalling it to preserve your pairing and rules.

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
