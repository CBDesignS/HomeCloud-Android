# HomeCloud Android v0.2.21 · Build 45

## Duplicate detection and storage optimisation

On Home, tap **Find duplicate files**, choose one or more NAS folders and tap **Scan selected folders**. Use Docker v0.2.21 or later. Each scan covers permitted subfolders, up to 25,000 listed files in total. Separately configured roots must be selected individually. Keep this screen open. Stop takes effect after the current NAS request.

- **Exact** groups nonempty files by size and SHA-256 across all file types. The NAS hashes only size matches and can reuse recent unchanged hashes. Tap a file for details. The suggested copy favours a comparison-only folder, a name without the HomeCloud conflict suffix and then an earlier modification date. Check the folder and backup purpose before choosing.
- **Review** shows photos and videos with matching filenames but different contents, including names with a HomeCloud conflict suffix. Compare thumbnails, paths, dates and available metadata side by side. Location comparison is optional. Matching names do not establish that two pictures are visually identical. Review offers no recycle action.
- Select up to 25 exact copies manually. Leave at least one per group. **Review selection** shows each file and its retained copy. **Move to bin** requires file management permission for the selected file. The NAS reads both files again for each move. If a pair changes or a request fails, check the bin for completed moves before rescanning.
- Savings are estimates in logical bytes. The bin still occupies space until expiry or permanent removal. Recycling can prevent a backed-up file from uploading again until restored or allowed again. Keep independent backups even if their contents match.

## Install or update

Download **HomeCloud-Android-0.2.21.apk** and its **.sha256** file from this release. Compare the SHA-256 checksum before opening the APK. The existing HomeCloud signer is retained. Install build 45 over earlier versions without uninstalling it to preserve your pairing and rules.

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
