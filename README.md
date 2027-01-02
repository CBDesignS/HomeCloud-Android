# HomeCloud Android

HomeCloud Android is the companion app for [HomeCloud Docker](https://github.com/CBDesignS/HomeCloud-Docker). Back up photos, videos and other files from your Android device to ordinary folders on your own server.

**HomeCloud v0.2.24 · Public Beta · Android 8 or later · Build 46**

## v0.2.24 compatibility and reliability

1. Update [HomeCloud Docker to v0.2.24](https://github.com/CBDesignS/HomeCloud-Docker/releases/tag/v0.2.24) first.
2. Download **HomeCloud-Android-0.2.24.apk** and its SHA-256 checksum from the [Android release](https://github.com/CBDesignS/HomeCloud-Android/releases/tag/v0.2.24). Verify the checksum before installing over your existing app. Keep the app data.
3. Refresh the NAS folders. Confirm that your pairing and rules are present. No new permissions are required. If you already installed the signed build 46 test APK, you can keep it.

With Docker v0.2.24, a bin date is a reminder to review an item. Nothing expires automatically. Files held without a date show **Manual removal only**. Restore recycled folders in the web dashboard. On older servers check the expiry warning before recycling anything. Upgrading the phone alone cannot disable server cleanup.

The media index reader checks response limits as data arrives and honours cancellation between blocks. No new scheduled task, permission or background scan was added.

## Duplicate detection and storage optimisation

On Home, tap **Find duplicate files**, choose one or more NAS folders and tap **Scan selected folders**. Use Docker v0.2.21 or later. Each scan covers permitted subfolders, up to 25,000 listed files in total. Separately configured roots must be selected individually. Keep this screen open. Stop takes effect after the current NAS request.

- **Exact** groups nonempty files by size and SHA-256 across all file types. The NAS hashes only size matches and can reuse recent unchanged hashes. Tap a file for details. The suggested copy favours a comparison-only folder, a name without the HomeCloud conflict suffix and then an earlier modification date. Check the folder and backup purpose before choosing.
- **Review** shows photos and videos with matching filenames but different contents, including names with a HomeCloud conflict suffix. Compare thumbnails, paths, dates and available metadata side by side. Location comparison is optional. Matching names do not establish that two pictures are visually identical. Review offers no recycle action.
- Select up to 25 exact copies manually. Leave at least one per group. **Review selection** shows each file and its retained copy. **Move to bin** requires file management permission for the selected file. The NAS reads both files again for each move. If a pair changes or a request fails, check the bin for completed moves before rescanning.
- Savings are estimates in logical bytes. The bin still occupies space until permanent removal. Recycling can prevent a backed-up file from uploading again until restored or allowed again. Keep independent backups even if their contents match.

## Dashboard and notifications

Home shows the latest successful rule check and verification across current rules. These dates can belong to different rules. Review rules for individual results. A successful check can find nothing to copy. Last upload uses the most recent upload still in Activity. Pending media changes indicate work to check, not a file count. Android controls exact scheduling.

The storage bar is for the whole volume. Folders can share a volume. Docker v0.2.20 adds visible recycle bin counts and logical sizes for managed folders. Older servers omit those totals.

In Settings, enable optional low storage, overdue and background verification alerts. Allow notifications in Android. Storage is checked on folder refresh (10% free or less). Overdue reminders use recorded checks (7 days for automatic rules, 30 days for verification) on refresh or when automatic checks finish. Each reminder category is limited to once a day while the problem continues. No extra polling is scheduled.

Automatic completion alerts show the count and size of uploaded files. Unchanged checks stay silent. Quiet hours use local phone time, can cross midnight and skip optional alerts. Equal times disable the quiet period. Android can still display ongoing work. Review Activity and individual rules for details.

## Backup intelligence and performance

Open **Backup rules → Verify files** for the rule you want to check.

- **Incremental verification** lists the phone files again and asks the NAS about each file. Both sides can reuse SHA-256 hashes for up to 24 hours. The first run can take as long as a full check. On a repeat run, look for the phone and NAS reuse counts. A missing or inaccessible file still needs attention.
- **Full verification** reads both copies again, even with a warm cache. Use this for an independent integrity check, after an unexpected change or before relying on the last copy. Changes that preserve all compared metadata can escape an incremental check. Backups, repairs and restore comparisons still use fresh checksums.
- **Queue background check** schedules one incremental verification. Charging is required by default and can be switched off. Wi-Fi, a reachable paired NAS and a battery above Android’s low threshold are required. Android controls start time and may defer or interrupt work. This job does not upload or repair anything.
- **Pause background check** cancels queued work and keeps recent hashes. Resume rechecks folder listings and uses eligible hashes again. The foreground pause button still pauses between batches while the app stays open. For an interrupted foreground run, choose incremental verification to reuse completed work.
- Each rule shows its last completed full or incremental result, matched bytes and issues. These totals cover eligible phone files, not total NAS disk usage. Review missing files and the recycle bin before repairing. Once there is a recorded check, the app flags verification older than 30 days and automatic rules without a successful backup check for seven days.
- Longer uploads show estimated time remaining for the current file. Transfer summaries include average throughput when a transfer lasts at least one second. Speeds include checking and waiting time.

Exact-copy searches can reuse recent NAS hashes. Changing a file or restarting the server can make the next comparison slower. Older Docker versions ignore the incremental request and still calculate fresh NAS hashes.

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

## Recycle bin management and storage recovery

**Older servers** — Docker v0.2.23 and earlier can permanently remove overdue Android items automatically. Review and restore important items before downgrading a server.

- On Android, open a NAS folder and its **Recycle bin**. The Files tab shows the accessible count and total file sizes. The NAS dashboard shows totals by destination. These are logical file sizes. Actual free space depends on the filesystem, snapshots and other storage activity.
- Select up to 25 files on one page and choose **Restore selected**. Confirm the paths. A name conflict leaves that entry in the bin while other files can restore. Selection stays on the current page.
- **Empty bin** requires the separate permanent deletion grant. Review the destination, count and size, then type **EMPTY**. This affects all accessible pages and permitted subfolders of that destination. Refresh if the contents changed. A large operation may stop after a batch. Check what remains before trying again. Phone copies stay intact.
- **History** shows permitted activity recorded since v0.2.17. The NAS retains the latest 2,000 bin events across destinations. Earlier activity is not reconstructed.
- **Exclusions** shows permanently removed items that automatic backups skip. **Allow backup again** clears the matching path and content exclusion across devices. It does not restore a file or reset a rule’s checkpoint. Use full verification and a deliberate repair if the original is still on the phone. Items still in the bin must be restored from Files.

Update Docker and Android together for the full set of controls. Existing grants remain in place. Start with disposable Mobile Files data.

## Safe NAS file management

1. Update both HomeCloud apps to v0.2.16. In the NAS dashboard, open **Devices**, expand a phone and grant **Move to bin and restore** only for the NAS folder you want. Save permissions. Permanent deletion is a separate permission and requires bin access. Both default to off.
2. On Android, refresh folders and storage. Open a NAS folder, choose **Select**, pick one disposable file and tap **Move NAS file to bin**. You can also use the preview. Check the path before confirming. The phone copy is unchanged. Deleting a phone file never removes the NAS copy.
3. Open **Recycle bin** for that destination. **Restore** puts the file back in its original NAS folder. If another file has taken its place, resolve the conflict on the NAS first. HomeCloud never overwrites it.
4. With permanent deletion enabled, choose **Delete forever** and type **DELETE**. This cannot be undone in HomeCloud.

Permissions apply to all files in the authorised area, including other devices’ files. Subfolder grants and separately mapped folders still apply. Start with Mobile Files. The NAS activity log records the device and file operation.

**Review dates and storage.** In Docker v0.2.24, choose 1–365 days for new Android removals. The default is 30 days. The bin occupies storage until items are restored or permanently removed.

**Backup protection.** HomeCloud records a checksum and path. Matching verified backups skip that file, even after permanent deletion. Different content at the same path can still back up. While the file is in the bin, use Restore. After permanent deletion, a deliberate full verification and repair can put the phone original back. Older clients may stop a batch containing a protected file until upgraded.

## Device and storage management

On Home, tap **Refresh folders and storage** to see available drive space and uploads from this pairing for each authorised NAS folder. The warning appears at 10% free or less. Folders on the same drive share that space. Docker v0.2.15 provides these details. Older servers still support normal backups without the new figures.

If the NAS administrator pauses access, keep your pairing. Ask them to select **Devices → Resume access**, then refresh Home. A paused device cannot make new transfers.

Upload totals start with the first new upload recorded by Docker v0.2.15. They count successfully published files per pairing and destination, including files later moved or deleted. Older files cannot be attributed reliably to a phone. Skipped files add nothing to the totals.

## Guided setup

1. Open the NAS setup link or enter the temporary setup code.
2. Name the server and create the HomeCloud administrator login.
3. Select **Set up storage**. On an existing server, open **Storage Settings → Open setup guide**. Browse mounted NAS folders, name each one and check permissions and free space. Save to continue.
4. In **Devices**, select the folders for this phone. Grant subfolder access if needed. Generate the pairing QR and scan it from HomeCloud on the same network.
5. Check each folder on the phone. Create your first rule and try a small backup and restore before enabling automatic transfers. Existing phones can refresh destinations without pairing again.

The phone asks for permission information on refresh and in diagnostics. This check writes no files. Older servers show unknown permissions and still allow browsing. Use Docker v0.2.14 for permission details. The separate transfer test writes test files.

[What changed and known limits](RELEASE_NOTES.md) · [Report a security concern](SECURITY.md) · [Third-party notices](app/src/main/assets/THIRD_PARTY_NOTICES.txt)

Keep an independent copy of important files. Start with a disposable folder and check a restored file before enabling automatic backups.

[Install the signed APK](https://github.com/CBDesignS/HomeCloud-Android/releases/latest) · [Setup](#get-started) · [Privacy](PRIVACY.md) · [Release checks](RELEASE_READINESS.md)

<img src="docs/demo.png" width="300" alt="HomeCloud demo dashboard with backup folders, pending files and recent activity">

### Try it without risking personal files

1. Choose **Explore demo** to see the dashboard with fictional data. Exit demo to connect.
2. Set up the [Docker server](https://github.com/CBDesignS/HomeCloud-Docker) on your LAN. Create a **Mobile Files** test destination. Scan a device invitation restricted to that folder and check the address.
3. For photos or videos on Android 10 or newer, tap **Backup rules → Allow original media** and grant access. [Read about location privacy](#preserve-original-media) before enabling unattended backups.
4. In **Backup rules**, select a disposable phone folder and a few sample files. Run the rule, verify the files and download one to check the restored copy. Keep an independent backup before adding personal folders.

### Troubleshooting

| Symptom | Next step |
| --- | --- |
| QR refused or expired | Generate a fresh invitation under Devices. The first-run administrator QR is for the server web page. |
| Cannot connect | Check the LAN address, Wi-Fi and port. If the certificate changed, verify it at the server before pairing again. |
| Nothing uploaded or skipped | Check Activity and the rule checkpoint. A later run with no eligible changes can report zero for both counts. Use verification to inspect older files. |
| Video verification takes a long time | Full verification reads entire files. Start with a quick check, then run full verification while charging. |
| Update details unavailable | Private releases require an authorised GitHub session in the browser. The built-in check sends no account token. |

## Preserve original media

**Why permission matters.** Android can hide embedded GPS coordinates when an app reads photos and videos. Even when a file looks identical, that change affects its checksum. HomeCloud automatically requests the original for each backup, full check and repair. Only you can grant the Android permission. If you already granted it and HomeCloud shows access is allowed, no further setup is needed.

**Upgrading from v0.2.1?** If the phone reports that Android cannot provide an original, keep your existing rule. Go to **Settings → Allow original media** and review the Android permission prompt. Choose full access for the requested media types if you want automatic backups of future photos or videos. Retry the affected rule. Older Android versions may call this storage permission.

The app requests media location access to preserve GPS tags. Android can also require Photos and videos access to open the original even if the folder picker already granted access. Full access covers the requested media types throughout the library. HomeCloud uses only the folders in your rules. With limited access, unselected or future files can be unavailable. The app will stop an affected batch instead of sending an altered copy. People with access to the NAS can see embedded locations. HomeCloud does not track live location.

HomeCloud converts the selected folder's local photo and video document URIs to MediaStore URIs and requires the original bytes. Videos on Android 12 and newer also request the original format. If permission is missing, the provider cannot supply an indexed original or the size changes, the affected batch stops without advancing its checkpoint. Use a local indexed media folder and retry. Quick checks compare names and sizes only. Android 8 and 9 use the selected document stream.

After upgrading, run **Verify files → Full verification** to review earlier copies. The upgrade does not rescan old files or remove earlier conflict copies. Review results before approving repairs. A GPS-filtered copy and its unfiltered original have different checksums.

Read the [release readiness review](RELEASE_READINESS.md) and [privacy notice](PRIVACY.md). The app also includes an offline summary in **Settings → Privacy**.

### Choose a NAS folder for a rule

In **Backup rules**, add or edit a rule. Tap **Browse** beside **NAS folder**, choose a shared location, then tap a folder name to open it. Use **Up one level** or **All destinations** to go back. **New folder** creates a directory immediately, even if you later cancel the rule. Tap **Use this folder** and save the rule. A new destination or folder starts a fresh scan using the rule’s date and file filters. Existing NAS copies stay where they are.

For screenshots, choose Pictures/Screenshots on the phone, browse into Mobile Files on the NAS, create Screenshots and select it. A file named Screen 01.png will go to Mobile Files/Screenshots/Screen 01.png. Leave **Include subfolders** off unless you also want folders inside the phone’s Screenshots folder.

The list comes from your paired NAS. Samba shares must be mounted into HomeCloud Docker and configured as destinations by the administrator. Enable **Allow subfolders** for this phone and destination under **Devices** on Docker v0.2.11 to browse and create directories. Android uses HomeCloud HTTPS without storing SMB credentials. Older servers still support selecting the destination root.

### Include subfolders

1. On HomeCloud Docker v0.2.11 or later, open **Devices**, edit the phone and tick **Allow subfolders** for the intended destination. Save the changes. This also allows browsing and downloading visible files in those subfolders.
2. On Android, open **Backup rules**, edit the rule and switch on **Include subfolders**. Changing this switch starts a fresh scan subject to the rule’s date and file filters. Existing rules stay flat until you change them.
3. Run the rule. If the source is Music, the file Music/Artist/Album/01.mp3 appears as Artist/Album/01.mp3 under the selected NAS folder. The selected NAS folder counts towards the depth and path limits. Other albums can have their own 01.mp3. Verify files and repairs use the same paths.

Browse into an album and select files there. Choose the parent location on the phone, such as Music, to recreate Artist/Album beneath it. Downloads uses Downloads/HomeCloud as its root. Review the displayed destination before saving. Restore one open folder’s files at a time. Empty directories are not copied. Paths can include up to 16 folder levels and 1,024 UTF-8 bytes of folder names including separators. Each component is limited to 255 UTF-8 bytes. Keep separately configured destinations outside the selected source hierarchy.

**Before your first backup**, choose a separate destination for each source. Matching names with different contents are kept separately. Subfolders are off by default. Restore a sample and check the contents before deleting originals.

## Verify an existing backup

Open **Backup rules → Verify files** on a rule. The check starts with files currently on the phone matching the rule's folder, filter and start date. It ignores the normal last-backup cutoff and includes new eligible files. It does not audit NAS-only files, deleted phone originals or files outside the rule.

- **Quick check** compares exact names and sizes in batches of up to 500, without reading file contents. Equal sizes do not prove integrity. A separate conflict copy can appear missing or different.
- **Recent check** lists the phone folder and compares SHA-256 for only the newest 500 eligible files by modification time. It reports the number covered and the eligible total. Daily backups remain incremental.
- **Full verification** compares SHA-256 digests calculated on each device and recognises HomeCloud conflict copies. Checks send names, sizes and digests over HTTPS. File contents stay on their respective devices. Batches contain up to 100 files or 64 MiB, with larger individual files checked alone.
- **Review repairs** appears after a recent or full check finds missing or differing content. The summary shows counts and up to 20 examples. Confirming uploads all repairable files in that report. The phone rechecks each source digest. Differing NAS copies are preserved, blocked names need manual review and the regular backup checkpoint stays unchanged. Rerun a full check afterwards.

For large libraries, start with Quick check. Full verification reads both copies and can take minutes or hours. Plug in, keep HomeCloud open and stay on Wi-Fi. The estimate uses completed batches and can vary as file sizes change. Pause takes effect between batches. Resume works within the open session. Stopping or closing the app requires a fresh check. Activity records the completed summary.

## Recover an interrupted transfer

HomeCloud retries temporary network errors and HTTP 408, 500, 502, 503 and 504 up to twice per operation, after approximately one and three seconds. Certificate, permission and storage problems need attention. For a failed automatic run, Android can queue up to two further attempts, subject to Wi-Fi, battery and scheduling conditions.

- **Backups** recheck the same filenames after interruption. If an upload reached the NAS but its reply was lost, the existing file can appear as skipped. A lost batch confirmation is checked against the device's saved rule history. Incomplete files restart from the beginning.
- **Manual recovery** uses **Home → Review interrupted backup** to review the original rules again. If a rule changed or was removed, use **Backup rules** to select the current rule. The review never starts a manual upload on its own.
- **Downloads and restores** retry the failed range in memory before writing it. Closing the app or stopping the transfer ends that session. Use **Review & resume** on Home to recover unfinished files. Completed copies remain in place.

## Diagnostics

Open **Settings → Diagnostics** to check Wi-Fi, power, phone storage, notifications, the next eligible scheduled run, folder access, the NAS certificate, device authentication, destinations and rule checkpoints. **Copy private report** copies a summary to the clipboard. It excludes credentials, addresses, names of folders and files, and raw logs. Review it before sharing.

**Test transfer** is optional and leaves three small text files. Choose a test destination such as Mobile Files, then tap **Test transfer**. The phone verifies a missing synthetic file, repairs it, checks quick and full comparisons and creates two same-name variants, checks that retries reuse each copy and compares the bytes of all three downloads. The test uses its own checkpoint and can update the NAS dashboard's last backup time. It never adds a normal backup rule.

## Get started

On the same Wi-Fi as your NAS, choose **Scan QR Code**, allow camera access and scan the device invitation from **Devices**. Confirm the server address before pairing. This build accepts private IPv4 addresses and HTTPS only.

Before adding a photo or video rule on Android 10 or newer, open **Backup rules → Allow original media**. If Android revokes access, grant it again and retry the affected backup. [See how HomeCloud handles GPS tags](#preserve-original-media).

### Activity and transfer details

Tap an **Activity** entry to view the original summary. New backups and repairs include results by rule and destination. Search by part of the original filename or choose **Uploaded**, **Identical**, **Conflicts** or **Unconfirmed**. A conflict can be either a new upload or an existing identical copy under a separate name. An unconfirmed item is the file being processed when an attempt stopped. It may already exist on the NAS. Check **Verify files** before taking further action. Files never reached by the run have no result.

For photos and videos the phone file modification time and size appear above the selectable filename. This time can differ from the capture time. History is local and opens without a NAS connection. Entries from earlier versions have summaries only.

The rule filter uses the saved backup rule identity. Changing a rule's scope starts a new history. Tap the period to switch between 7 and 30 days. Totals count confirmed uploads and their file sizes in the retained records only, excluding retries and network overhead. Activity keeps the latest 40 entries for all rules combined. Clearing entries also removes their file details and reduces these totals. The backup checkpoints on the server stay intact.

### Browse files

Tap a destination on Home to see the count and combined size of files directly inside it. Tap a folder to open it. Back returns to its parent. Tap a name in the path above the listing to jump to an ancestor. Search and totals default to the open folder. Browse in **Grid** or **List**, pull down to refresh or **Load more** after 100 files. **Previous** and **Next** move between loaded photos and videos in the current order. Other files show details. File management is disabled until explicitly granted on the NAS.

**Folder info** shows the current path, file count, combined file sizes and subfolder count before filters. These sizes describe file contents. The volume bar describes the entire filesystem.

- Open **Search & sort → Include subfolders** to search within the current location and its authorised children. This reads names and metadata without downloading originals. The combined totals appear under **Folder info**. Select a result to preview it, or tap **Open folder** in the preview to select multiple files from that one folder. Separately mapped destinations such as Camera Roll must be opened independently.
- Choose **Media timeline** for photos and videos grouped by modification month, day or year in the phone’s time zone, newest first. You can combine the timeline with a filename search and subfolders. Modification dates may differ from capture dates.
- Tap **Details** on a preview for the path, byte size and last modification. Supported photos can show resolution, date taken, camera, lens and exposure settings. Video details depend on the Android decoder. A missing tag is omitted.
- Recursive listings and photo details need Docker v0.2.12. For very large trees, open a smaller folder if the listing exceeds 25,000 files, 5,000 folders or the phone’s metadata limit. Ordinary browsing remains paginated.

Open **Search & sort** to match part of a filename, filter by type or order by date, name or size. Applying a search, filter or alternative order reads directory metadata across all pages. The browser reuses these entries until you refresh or close the folder. Thumbnails load as you browse. **Reset** restores the newest-first view. **Possible copies** groups HomeCloud conflict names with their originals and highlights similar numbered names of equal size. This is a review aid. Files can have different contents or metadata. Nothing is automatically deleted.

With HomeCloud Docker v0.2.6 or later, the bar shows the share of the destination volume unavailable to the app. Free space is for that whole volume. Multiple folders can share the same space. Older servers still support browsing without the capacity bar.

Home lists the destinations returned by the server. Use **Refresh folders and storage** after changing permissions. The app encrypts the saved connection with an Android Keystore key. **Forget server** clears the local credential, rules and their folder grants. Revoke the device on the NAS separately. Demo mode uses fictional data.

### Selective restore and multiple downloads

Open one file and tap **Save or restore**. For several files, tap **Select** in a destination and choose individual files or **Select all**. With a search or filter applied, **Select all matching** includes matching entries beyond the first page. Large folders can take a while to list. Tap **Review files** to remove items from this transfer and see the selected size.

- **Save in Downloads/HomeCloud** works on Android 10 or later. Android can hide downloads created by other apps and number additional copies.
- **Restore to phone folder** opens the system folder picker and suggests a matching backup folder where possible. Choose a writable local folder that supports renaming. Restoring into a backup folder may cause another backup check.

HomeCloud checks accessible same-name files and its own numbered alternatives in the selected destination. Different sizes indicate a conflict. For equal sizes it compares SHA-256 with the NAS, so checking large existing videos may take time. Empty files can be compared by length. Identical copies are skipped. If contents differ or a match cannot be confirmed, leave **Keep both** unticked to skip, or tick it to save under the suggested new name. HomeCloud never overwrites an existing copy. This check does not search unrelated filenames or other folders.

As each file arrives, HomeCloud hashes the version-checked NAS stream. It closes and reads back the temporary phone copy to check its length and SHA-256 before publishing. This adds a local read without a second download. A failed check leaves the file unfinished for retry. The summary separates verified saves, identical skips, conflicts skipped and failures.

Check the destination, skipped names and space required before confirming. HomeCloud checks free space for Downloads and folders on primary phone storage. Other document providers may not report available space. The estimate excludes skipped files and cannot guarantee a provider will accept a write.

Keep HomeCloud open. Progress shows bytes saved, percentage and estimated speed and time left when available. **Stop** keeps completed files. Choose **Retry unfinished** in the summary to review only failed or unstarted files.

After an interruption or reboot, reconnect to your NAS and choose **Home > Review & resume**. HomeCloud remembers one transfer at a time. Completed files stay off the list. Missing files are unavailable. Changed files and files that may already have been saved start unticked. Check those before selecting them. Choose the phone destination again so HomeCloud can recheck names and available space where supported. Each unfinished file starts from the beginning.

Use **Discard list** to clear the remaining work without deleting any copies. Activity records the original NAS names and per-file results. NAS originals stay unchanged.

Open **Backup rules → Add backup rule** to select a folder with Android’s picker. The app persists read access for saved rules and releases it when the last rule using a folder is deleted. Choose **Save & run this rule** in the editor or **Run this rule** on a saved rule to review that rule alone. Cancelling the review keeps the saved settings.

Choose **Home → Backup Now** to review all rules, including those with automatic backup off. The scan follows the folder settings for each rule. It uses modification time, so older files copied into a folder after a successful backup can fall outside the next scan. Subfolders require explicit opt-in. Hidden files and folders are excluded. Keep HomeCloud open after tapping **Start backup**. Counts before transfer include possible duplicates. Check **Activity** for results.

**Stop backup** leaves completed uploads on the NAS. Run again to retry from confirmed checkpoints. Changing the folder, filter, destination or starting time gives that rule a fresh history. Avoid changing files during a transfer.

## Test without a NAS

Place the two development checkouts side by side as `HomeCloud-Android` and `HomeCloud-Docker`. From the Android directory, use Python 3.12 with the Android build tools described below.

```sh
python -m pip install -r ../HomeCloud-Docker/requirements-test.txt
python test_loopback.py
```

The temporary HTTPS fixture uses generated files and a disposable device. It simulates unavailable service responses, lost upload and completion replies, and an interrupted multi-range download. It verifies bytes, cancellation, duplicate handling, certificate rejection and the 500-file batch boundary. Without this fixture the regular Gradle unit tests skip the loopback case.

## Build the app

Open the project in Android Studio with Android SDK 35, Build Tools 35.0.0, Gradle 8.14.9 and JDK 17 or 21. Run the app module or run `gradle :app:assembleDebug` from the project root. The locally signed debug package appears at `app/build/outputs/apk/debug/app-debug.apk`. Install on Android 8.0 or later.

### Checking for updates

Open **Settings → App updates**. Check manually or turn on a daily check when HomeCloud opens. Checks are off by default and use the public GitHub API with no account token or NAS details. While the repository is private, choose **Open latest release on GitHub** and sign in with an account that has access. Compare the release tag with the installed version shown in Settings.

Once releases are public, the app checks the latest stable version for an uploaded HomeCloud APK and shows a dashboard notice for newer releases. Download the APK from the release page and confirm installation in Android. HomeCloud never installs updates silently.

### Signed builds and updates

Install the signed release APK for normal use. Version 0.1.0 used a debug certificate with the release package name. If installed, uninstall that preview once before installing 0.1.1. This clears local demo settings. Later debug builds use `com.cbdesigns.homecloud.debug` so they can coexist with the signed app.

Keep the release package ID `com.cbdesigns.homecloud` and the same signing key. Before each distribution, update `version.properties`. Increase the integer `versionCode` for every new APK version and set the user-visible `versionName` to major.minor.patch. Rebuilding the same source does not increment the version. Settings displays both values.

On the signing PC, set `ANDROID_HOME` to the SDK directory and run `./release.ps1` from PowerShell. The script builds the release, checks the package and version, signs locally and checks the certificate fingerprint before publishing the APK under `app/build/outputs/apk/release/`. A Gradle release build on its own is unsigned.

The script expects the HomeCloud alias in `HomeCloud-Android.jks` and a Windows user-protected `password.dpapi` under `%LOCALAPPDATA%\CBDesignS\HomeCloud-Signing`. The fingerprint used to verify releases is public. Keep the private key, recovery material and passwords outside Git. Back up the keystore offline and keep its password separately in a password manager. A Windows-protected password file alone cannot restore access on another PC.

### GitHub Actions and signed releases

Download the APK from [GitHub Releases](https://github.com/CBDesignS/HomeCloud-Android/releases/latest). If the repository is still private, sign in with an authorised account. The accompanying .sha256 file contains its checksum.

Pushes to main or development and manual runs test and build an unsigned APK for validation. To publish, first promote the tested commit to main, then create a fresh version tag such as `v0.2.2` matching version.properties. The signing prerequisite checks that the pushed tag and main still resolve to that commit. The [workflow](https://github.com/CBDesignS/HomeCloud-Android/actions/workflows/android.yml) checks the package, version and alignment. A separate job verifies the build checksum, signs with the permanent key, checks the certificate fingerprint and publishes the signed APK and checksum. Release tags must be unique.

The android-release environment allows version tags matching `v*`. Its encrypted secrets are HOMECLOUD_KEYSTORE_BASE64 and HOMECLOUD_KEYSTORE_PASSWORD. Restrict who can push tags and review workflow changes before tagging. Keep the offline recovery copy. Local signing remains available for recovery.

### Demo checks

- Open the unpaired dashboard. Switch tabs and return with Android Back.
- Enter demo mode. Open Backup rules and try both automatic backup switches.
- Start a simulated backup and switch to Activity during the transfer. Check that the result appears after three files.
- Try System, Light and Dark in Settings, then reopen the app and check the preference.
- Exit demo mode and confirm that no sample folders appear in the unpaired view.

## How backup works

HomeCloud is a **one-way backup** from phone to server. It does not mirror deletions or automatically restore files.

| What happens | Expected result |
| --- | --- |
| You take a new photo | The next eligible backup sends it to the chosen destination. |
| A file with the same name already exists there | Verify size and SHA-256. Skip identical content and preserve differing content in a separate HomeCloud copy. |
| You delete a backed-up photo from your phone | The server copy stays. HomeCloud leaves the phone copy deleted. |
| You delete or move a backed-up photo on the server | The next incremental backup leaves it alone. |
| A transfer fails | Keep the previous successful backup time and retry outstanding files. |
| Nothing has changed | No files are uploaded. |

Uploads preserve the bytes supplied by Android and the source modification time. Names are preserved unless there is a conflict. Older app versions could receive location-filtered files. Android 10 and newer now require explicit original access for photos and videos. See [Android’s shared media guidance](https://developer.android.com/training/data-storage/shared/media).

A previous NAS copy may retain GPS metadata that is absent from the version Android supplies. The two can look identical but have different SHA-256 checksums. Full verification alone creates no copies. An upload or confirmed repair preserves both versions. Repeating the operation with unchanged bytes reuses the conflict copy. Check the metadata before removing either version. Removing a conflict copy can cause it to be recreated on the next repair or eligible upload.

### Integrity and name conflicts

Manual and automatic backups hash each eligible phone file before transmission. This adds a local read and may increase battery use. The NAS compares same-name files by length and SHA-256. Identical files are skipped. Different content is saved as a separate copy, for example `photo (HomeCloud 0123456789abcdef).jpg`. The short suffix is for naming only. A retry compares the full digest before reusing that copy. A different file occupying the alternate name stops confirmation. Inspect the files, move the unrelated copy to a safe location and retry.

The conflict count overlaps the uploaded and identical counts. No eligible files means the rule found nothing new. The scan still uses modification timestamps. Older files and edits retaining their previous timestamps are not audited retroactively. Choose **Verify files** to check older eligible files. Restore retains its existing skip-by-name policy.

## First connection

1. In the Docker dashboard, open **Storage Settings** and configure the destinations you want to make available.
2. Open **Devices**, add a phone and give it a recognisable name. All destinations are selected by default. Untick any the phone should not use.
3. Open the Android app, choose **Scan QR Code** and scan the device pairing QR shown on the dashboard. Each phone gets its own single-use code, valid for five minutes.
4. The app reads the HTTPS address and port, checks the server certificate against the fingerprint in the QR and exchanges the code for a device credential. If the fingerprint differs, the app stops before sending the code.
5. The app stores the credential securely on the phone and retrieves only permitted destination names and IDs. The phone never needs the dashboard administrator password.

Several phones can use the same destinations. Each has independent permissions and backup progress. Removing a device on the server revokes its access. Pairing QR codes, credentials and personal media must stay out of Git.

## Set up a backup rule

A rule connects **one phone folder and a file selection** to **one server destination**. Docker manages physical paths and permissions. Android chooses what to send.

Choose a rule name, browse to a phone folder, select file types and pick a destination from the server list. Choose whether automatic backup is enabled for that rule.

| Example rule | Phone folder | Include | Server destination |
| --- | --- | --- | --- |
| Camera roll | DCIM/Camera | Photos and videos | Camera Roll |
| Screenshots | Pictures/Screenshots | Photos | Screenshots |
| Downloads | Download | All accessible files | Mobile Files |
| Music | Music | Audio | Music |

To separate camera photos and videos, create two rules for the same source with different filters and destinations. Android folder access depends on the permissions granted by the user.

### First backup

- **All existing files** checks every eligible file and uploads missing names. Use this when the server already contains part of the collection.
- **New files from today** starts with today's files.
- **From a selected date** includes eligible files from that date onwards.

### Later backups

Each rule on each phone has its own last successful backup time. The app records a cutoff before scanning and selects new media since the previous successful cutoff. Files taken during a run remain eligible for the next one. The server saves progress only when the batch is confirmed.

A new rule or newly paired device starts its own history. Choosing all existing files again can resend older files that were deliberately removed from the server.

## App layout

Choose a light, dark or system theme in Settings.

| Screen | What you'll find |
| --- | --- |
| **Home** | View server connection, last successful backup, scheduling status and destinations. Choose **Backup Now** to review eligible files. |
| **Backup rules** | View, add and edit rules. See which phone folders feed each destination and enable automatic backup per rule. |
| **Activity** | Shows the newest five local entries. **Show all** expands up to 40. **Clear older** keeps five and **Clear all** removes the local log after confirmation. Neither changes backups, rules or the last successful backup time. |
| **Settings** | Run diagnostics, adjust scheduling and notifications, choose a theme and view app information. |

Home, Backup rules and Activity form the main navigation. Open Settings from the sliders at the top of any main tab.

## Automatic backup and battery use

While the app process is alive, Android signals new Wi-Fi connections. If the process is no longer running, a Wi-Fi-constrained WorkManager job checks for a changed network handle at roughly 15-minute intervals. An unchanged connection skips that scan. With a 15-minute schedule, the timer itself covers this fallback, so there is no second periodic watcher. Longer schedules keep the watcher. A scheduled run within two minutes of a successful automatic check on the same Wi-Fi connection can be skipped while the process is alive. A different network or a user-requested retry bypasses this delay.

Automatic rules share one device history and destination lookup per run. Rules are still checked and transferred separately. The listing still reads folder metadata, but it skips names and MIME types for entries already covered by the checkpoint. Changes to older files can require full verification.

The dashboard shows when the next scheduled check becomes eligible. Android can defer execution. A Wi-Fi arrival may trigger an earlier check. The result includes elapsed time and file bytes sent, including retransmissions. Manual timing starts after approval. An up-to-date result describes the current rule selection and timestamps, not a full verification of the NAS.

Turn on **Automatic backup** for the rules you want in **Backup rules**. Open **Settings → Enable automatic backups** and review the selected rules. The global setting starts off. Once enabled, selected rules upload without another review, including existing eligible files. Manual and automatic work share the same rule history. Turning off automatic backups leaves manual backups available.

#### Schedule and charging for each rule

Edit a rule, turn on **Automatic backup** and open **Schedule & power**. Existing rules keep **Use Settings**. The phone’s global automatic backup switch, Wi-Fi requirement, paired NAS, minimum battery and global charging restriction still apply. Timing and charging changes keep the existing backup checkpoint.

- Choose 15 minutes, 30 minutes, hourly, every four hours or once per window. Pick the start days and local start and end times. With Monday selected, 22:00–06:00 continues into Tuesday morning. Identical times cover a full day from the chosen start. Leave at least 15 minutes for a shorter window.
- A custom schedule starts at the next planned slot. Each window allows new automatic checks from its start until just before its end. Android can delay checks. A missed window waits for another allowed window. A transfer already in progress can finish.
- To allow extra checks within a custom window, enable **Also allow Wi-Fi and media triggers** and the corresponding options in Settings. Otherwise a custom rule uses its schedule. The default rules keep their existing triggers.
- **Only while charging** on a rule waits for charging before starting the rule. Alternatively, delay only files at or above 100, 250, 500 or 1,024 MiB. Smaller files can upload first. The checkpoint stays before the oldest deferred timestamp. Later scans may recheck those smaller files and skip identical copies. Charging checks require Wi-Fi and an open window.
- Home shows upcoming checks and power waits. **Run this rule** and **Save & run this rule** are manual and can transfer large files on battery outside a scheduled window.

For example, keep Camera Roll on **Use Settings** for Wi-Fi and media triggers, defer files of 250 MiB or more until charging, and run Music once overnight. No NAS update is required.

**Back up on photo and video changes** is off by default. Enable automatic backups, **When Wi-Fi connects** and at least one automatic rule filtered to **Photos**, **Videos** or **Photos and videos**. Then turn on the switch in Settings. Android groups gallery changes, including edits and deletions, so a check may start after a delay. Only those three rule types run on this trigger. Audio and All accessible files keep their normal schedule.

If away from home, a pending change can be picked up when Wi-Fi reconnects or by a scheduled check. Short automatic checks use regular background work. Above 64 files or 128 MiB per run, HomeCloud requests a foreground transfer. If Android denies the foreground service, the regular worker can continue with an eight-minute budget shared across the run. If time runs out, confirmed batches are saved. Open HomeCloud and run the rule manually to finish. The paired NAS, power limits and normal modification-time checkpoints still apply. An edit that preserves an old timestamp may need full verification. Deleting a local file never deletes a NAS copy.

The dashboard shows Wi-Fi and power waits, pending media changes and the last successful automatic check. A pending change is a signal from Android, not a count of files. Android can group events or signal a deletion. “Up to date at last check” reports an earlier result. It does not verify the current contents of every file.

Diagnostics includes automatic checks started, the last trigger, elapsed time and bytes sent. These counters help compare runs and do not measure battery drain directly.

The default schedule checks on Wi-Fi connection and hourly, with a 20% minimum battery level and charging optional. Joining any Wi-Fi can trigger a check. Only the paired HTTPS certificate is accepted. Automatic requests use the active Wi-Fi network directly, without reading its name or falling back to mobile data. A VPN acting as the default network can prevent automatic backups.

Android can delay WorkManager jobs. Select a different interval or an approximate daily time in Settings. Turn off **When Wi-Fi connects** for scheduled checks only. The app restores scheduling after reboot. After force-stopping it, reopen it to resume background operation. Grant notification permission for transfer progress and optional completion or failure notices. A quiet check with no new files updates the status without a success notification. Check Home for the last check and Activity for transfers.

### Testing automatic backup requests

With the Docker checkout alongside Android and its test dependencies installed, run `python test_automatic.py` in the Android directory. It uses a disposable local HTTPS server, two synthetic rules and temporary Mobile Files storage. No live NAS or phone is contacted.

## Development plan

Build a native Android app with Kotlin and Jetpack Compose. Use the `development` branch for work in progress and test each stage on a physical phone.

| Milestone | Status |
| --- | --- |
| 0.1.2–0.1.5 | Dashboard, signing, pairing, destination permissions, rules and manual uploads implemented |
| 0.1.6–0.1.8 | Browsing, automatic backups, downloads and restores implemented |
| 0.1.9 | Bounded retries, manual recovery, diagnostics and transfer tests implemented |
| 0.1.10 | Manual and optional daily update checks, GitHub release link and adaptive themed icon implemented |
| 0.1.11 | Fixed screen headers, refreshed dashboard and navigation, clearer backup cards, file selection and settings |
| 0.1.12 | Privacy summary, device migration exclusions, pairing guidance, accessibility labels and release checks |
| 0.1.13 | SHA-256 verification, keep-both conflict copies and expanded transfer diagnostics |
| 0.1.14 | Per-rule quick and full verification, session pause, time estimates and confirmed repairs |
| 0.1.15 | Original media access for backups, verification and repairs. Renamed the central tab to Backup rules. |
| 0.1.16 | Private beta preparation, installation guide, update fixtures and release tag checks |
| 0.1.17 | Stricter QR invitation checks, a 256 KiB limit on GitHub update responses and clearer original media setup |
| 0.2.0 | Public beta preparation, updated build dependencies, security reporting and packaged third-party notices |
| 0.2.1 | Reduce duplicate checks, share NAS lookups and show transfer statistics and the next scheduled window |
| 0.2.2 | Optional Wi-Fi server discovery and photo/video change backups |
| 0.2.4 | Clearer labels for running a rule and verifying files |
| 0.2.5 | Dashboard status, automatic check diagnostics, Wi-Fi recovery and large transfer fallback |
| 0.2.6 | Storage visibility, search, filtering, media navigation and Activity controls |
| 0.2.7 | Searchable transfer details, per-rule Activity filters and totals for retained backup records |
| 0.2.8 | Selective restore, multi-page selection, storage checks, progress, retry and per-file download history |
| 0.2.9 | Recover unfinished restores after an app restart. Review remaining files, recheck destination space and flag changed originals before retrying. |
| 0.2.10 | Verify restored copies before publication, skip identical files and offer Keep both for conflicts |
| 0.2.11 | NAS folder selection and creation, opt-in subfolders, per-device permissions, folder navigation and relative paths for backup, verification and restore |
| 0.2.12 | Read-only folder breadcrumbs, folder totals, recursive search, media timeline, details and thumbnail caching |
| 0.2.13 | Individual backup schedules, overnight windows, charging preferences and deferred large files |
| 0.2.14 | Guided NAS setup, per-folder permissions and first backup rule guidance |
| 0.2.15 | Device access controls, activity indicators, storage warnings and upload totals |
| 0.2.16 | Optional NAS recycle bin, recovery, retention and backup protection |
| 0.2.17 | Bin totals, hourly cleanup, bulk restore, history, exclusions and confirmed emptying |
| 0.2.18 | Gallery controls, favourites, slideshow, optional coordinates, exact copies and batch recycling |
| 0.2.19 | Incremental and background verification, hash reuse, rule health and transfer estimates |
| 0.2.20 | Dashboard health, storage meters, reminders and quiet hours |
| 0.2.21 | Cross-folder duplicate detection, media comparison and guarded recycling |
| 0.2.24 | Server-aware bin dates and bounded media listing reads |

Remote access is a future feature.

### Find a server on Wi-Fi

On an unpaired phone tap **Find HomeCloud server** for a 20-second, foreground-only DNS-SD search. The server needs the [optional Linux discovery overlay](https://github.com/CBDesignS/HomeCloud-Docker#optional-lan-discovery-on-linux). Only private IPv4 endpoints are shown. During setup, check the address and the server certificate against the NAS logs before entering the setup code in a browser. For an existing server, create a device invitation in **Devices**. Select **Scan device QR** beside the server. A different address in the QR is rejected.

Results are unverified hints. The QR and certificate verification are still required. Check your LAN and router settings or use **Scan QR Code** directly if the service is missing. Older Docker releases and paired phones can continue using the existing connection.

### Server integration

Follow the [HomeCloud Docker development README](https://github.com/CBDesignS/HomeCloud-Docker/blob/development/README.md) for the API contract. Use stable destination IDs so changing a display name does not break a rule. If a destination is removed or permission is withdrawn, pause that rule and ask the user to choose again.

Use the paired device credential for authenticated requests under `/api/v1`. Read checkpoints from `/device`, check names with `/files/check`, upload missing files through `/files/upload` and confirm with `/backup/complete`. Process one batch per phone at a time, with up to 500 filenames per batch. Never advance past unconfirmed files, including files sharing a timestamp across batches.

## Licence

[MIT](LICENSE)
