# HomeCloud Android v0.2.20 · Build 44

## Dashboard and notifications

Home shows the latest successful rule check and verification across current rules. These dates can belong to different rules. Review rules for individual results. A successful check can find nothing to copy. Last upload uses the most recent upload still in Activity. Pending media changes indicate work to check, not a file count. Android controls exact scheduling.

The storage bar is for the whole volume. Folders can share a volume. Docker v0.2.20 adds visible recycle bin counts and logical sizes for managed folders. Older servers omit those totals.

In Settings, enable optional low storage, overdue and background verification alerts. Allow notifications in Android. Storage is checked on folder refresh (10% free or less). Overdue reminders use recorded checks (7 days for automatic rules, 30 days for verification) on refresh or when automatic checks finish. Each reminder category is limited to once a day while the problem continues. No extra polling is scheduled.

Automatic completion alerts show the count and size of uploaded files. Unchanged checks stay silent. Quiet hours use local phone time, can cross midnight and skip optional alerts. Equal times disable the quiet period. Android can still display ongoing work. Review Activity and individual rules for details.

## Install or update

Download **HomeCloud-Android-0.2.20.apk** and its **.sha256** file from this release. Compare the SHA-256 checksum before opening the APK. The existing HomeCloud signer is retained. Install build 44 over earlier versions without uninstalling it to preserve your pairing and rules.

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
