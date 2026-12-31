# HomeCloud Android v0.2.16 · Build 40

## Safe NAS file management

1. Update both HomeCloud apps to v0.2.16. In the NAS dashboard, open **Devices**, expand a phone and grant **Move to bin and restore** only for the NAS folder you want. Save permissions. Permanent deletion is a separate permission and requires bin access. Both default to off.
2. On Android, refresh folders and storage. Open a NAS folder, choose **Select**, pick one disposable file and tap **Move NAS file to bin**. You can also use the preview. Check the path before confirming. The phone copy is unchanged. Deleting a phone file never removes the NAS copy.
3. Open **Recycle bin** for that destination. **Restore** puts the file back in its original NAS folder. If another file has taken its place, resolve the conflict on the NAS first. HomeCloud never overwrites it.
4. With permanent deletion enabled, choose **Delete forever** and type **DELETE**. This cannot be undone in HomeCloud.

Permissions apply to all files in the authorised area, including other devices’ files. Subfolder grants and separately mapped folders still apply. Start with Mobile Files. The NAS activity log records the device and file operation.

**Retention and storage.** Storage Settings defaults to 30 days. Choose 1–365 days for new removals. Opening the bin triggers cleanup of up to ten expired entries per visit. Without a visit, expired files can remain on disk. The bin occupies drive space until cleanup or permanent deletion. Checking a large video can take time.

**Backup protection.** HomeCloud records a checksum and path. Matching verified backups skip that file, even after expiry or permanent deletion. Different content at the same path can still back up. While the file is in the bin, use Restore. After permanent deletion, a deliberate full verification and repair can put the phone original back. Older clients may stop a batch containing a protected file until upgraded.

## Install or update

Download **HomeCloud-Android-0.2.16.apk** and its **.sha256** file from this release. Compare the SHA-256 checksum before opening the APK. The existing HomeCloud signer is retained. Install build 40 over earlier versions without uninstalling it to preserve your pairing and rules.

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
