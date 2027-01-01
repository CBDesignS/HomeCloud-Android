# HomeCloud Android v0.2.17 · Build 41

## Recycle bin management and storage recovery

**Existing installations:** after the Docker upgrade, expired items can be permanently removed without anyone opening the bin. Review and restore anything you need before updating. Existing expiry dates stay in effect. The service checks hourly while running and removes up to 50 eligible files each time. A failed check leaves the file for a later attempt. The first scheduled pass is one hour after startup. Older clients may still trigger cleanup when opening the bin.

- On Android, open a NAS folder and its **Recycle bin**. The Files tab shows the accessible count and total file sizes. The NAS dashboard shows totals by destination. These are logical file sizes. Actual free space depends on the filesystem, snapshots and other storage activity.
- Select up to 25 files on one page and choose **Restore selected**. Confirm the paths. A name conflict leaves that entry in the bin while other files can restore. Selection stays on the current page.
- **Empty bin** requires the separate permanent deletion grant. Review the destination, count and size, then type **EMPTY**. This affects all accessible pages and permitted subfolders of that destination. Refresh if the contents changed. A large operation may stop after a batch. Check what remains before trying again. Phone copies stay intact.
- **History** shows permitted activity recorded since v0.2.17. The NAS retains the latest 2,000 bin events across destinations. Earlier activity is not reconstructed.
- **Exclusions** shows permanently removed items that automatic backups skip. **Allow backup again** clears the matching path and content exclusion across devices. It does not restore a file or reset a rule’s checkpoint. Use full verification and a deliberate repair if the original is still on the phone. Items still in the bin must be restored from Files.

Update Docker and Android together for the full set of controls. Existing grants remain in place. Start with disposable Mobile Files data.

## Install or update

Download **HomeCloud-Android-0.2.17.apk** and its **.sha256** file from this release. Compare the SHA-256 checksum before opening the APK. The existing HomeCloud signer is retained. Install build 41 over earlier versions without uninstalling it to preserve your pairing and rules.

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
