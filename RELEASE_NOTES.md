# HomeCloud Android v0.2.18 · Build 42

## Gallery and media management

Open a NAS folder on the phone. Scroll the row of gallery controls sideways on smaller screens.

- **Tiles** cycles through small, medium and large thumbnails in grid view. The phone remembers the size. Thumbnails use a memory-only cache sized to the device.
- **Timeline** groups photos and videos by modification month, day or year in the phone’s time zone. Tap again to cycle the grouping. Choose **Search & sort → Include subfolders** for permitted child folders. Separately mapped folders keep their own permissions.
- Tap the **star** on a photo or video to add it to favourites on this phone. **Favourites** filters the current view. Renaming, moving or replacing a file can break the match.
- **Slideshow** advances through loaded photos every five seconds, skips videos and pauses when the app leaves the foreground. Load more photos first if needed.
- **Details** shows available camera, capture, exposure and resolution information. Tap **Show coordinates** to request embedded location information. Missing or filtered metadata cannot be reconstructed.
- **Exact copies** compares photos and videos within the current filters. Only same-size candidates are read on the NAS. Groups require matching SHA-256 checksums. No files are selected or removed automatically. Large videos can take time. Stopping the scan prevents further comparisons after the current request. The existing **Possible copies** filter uses filenames and sizes only.
- In a single folder, tap **Select**, choose 2–25 files and review their paths before moving them to the recycle bin. A failed request stops the batch. Refresh the bin to check the outcome. In recursive or exact-copy results, review individual files in preview. Your NAS administrator must grant bin access. No new permissions are enabled by upgrading.

Use Android and Docker v0.2.18 together for all features. The gallery does not upload media to outside services.

## Install or update

Download **HomeCloud-Android-0.2.18.apk** and its **.sha256** file from this release. Compare the SHA-256 checksum before opening the APK. The existing HomeCloud signer is retained. Install build 42 over earlier versions without uninstalling it to preserve your pairing and rules.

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
