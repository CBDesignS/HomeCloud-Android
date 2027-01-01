# HomeCloud privacy notice

This describes Android 0.2.13 and its companion NAS service. Your NAS administrator controls the storage, access and retention of the files you send.

## Data on your phone

For interrupted transfers, HomeCloud keeps a recovery list in private app storage excluded from Android backups. It includes pairing identifiers, destination information, file names, sizes, versions and completion status. Clearing Activity leaves this list intact. Finish the transfer, discard the list on Home or forget the server to clear it.

The camera reads a device invitation on the phone. The app stores the connection and device credential encrypted with an Android Keystore key. Folder permissions, rule settings, local schedules, identifiers of rules waiting for charging, timestamps and up to 40 activity entries are kept locally. Backup, repair, download and restore details can include the trigger, rule and destination names, original filenames, sizes, modification times and transfer outcomes. Detailed lists stay in private app storage and are removed with their Activity entries. Activity does not store copies of your media. Treat activity and notifications as private because they may identify folders or files. HomeCloud requests exclusion of its internal app data from Android cloud backup and device transfer. Pair a replacement phone separately.

Android's folder picker grants access to folders you select. Network status, scheduled work, wake locks, boot events, foreground services and optional notifications support background backups. You can turn off automatic backups and notification categories in Settings. Quiet hours and reminder times stay on this phone. Storage and verification alerts omit filenames. Android controls what appears on the lock screen. Copies you download or restore are ordinary files outside app storage.

## Data sent to your NAS

Recursive browsing requests the authorised directory listing from the NAS. Filename matching runs on the phone. Opening photo details requests selected metadata, including camera and capture information when available. The details endpoint omits GPS by default and always excludes device serial numbers. Show coordinates requests embedded photo coordinates from the NAS or extracts video location on the phone. Coordinates are displayed locally without opening an external map. Originals can still contain location information. The phone and server cache thumbnails in memory only.

Folder browsing sends the destination ID and relative folder path to the paired NAS. Creating a folder also sends its name and creates it immediately. Backup rules store the chosen NAS path on your phone. HomeCloud does not ask for Samba credentials. With **Include subfolders** enabled, file names include folder names relative to the selected source. These paths can appear in transfer history and recovery records. The NAS administrator grants access to subfolders separately for each phone and destination. That permission allows the phone to read existing files below that destination, including files from other phones.

When reviewing a restore, HomeCloud may send the selected NAS filename, destination ID, size and SHA-256 of a matching phone file to your paired NAS. This comparison does not upload the phone file. Verification of newly downloaded bytes happens locally.

Connecting contacts the paired NAS over HTTPS using the certificate fingerprint from the invitation. Protect the QR as a temporary credential. The NAS receives device and rule identifiers, contact times, backup checkpoints, filenames, sizes, modification times and uploaded originals including embedded metadata such as photo locations. The server also handles requests for listings, previews and downloads. Administrators and other authorised clients may have access to the same folders.

Backups can run without a prompt when enabled. Diagnostics can check the server. A transfer test leaves a small file in your selected destination. Copying a report uses the system clipboard. Review it before sharing and keep QR codes, credentials, server logs and private media out of issue reports.

## Media locations

Android may require storage or photo and video permissions in addition to folder permission. Full media access applies to the requested media types across your library. HomeCloud reads backup candidates from the selected rule folders. Limited access may exclude future files. Android may mask location tags before providing a file. On Android 10 and newer HomeCloud asks for media location permission to preserve these tags when reading original photos and videos from selected folders. People with access to the NAS copies can see the embedded locations. HomeCloud does not track live location. You can revoke this permission in Android Settings. If original access is unavailable, HomeCloud stops the affected batch instead of silently uploading filtered media.

## Local discovery

Find HomeCloud server uses Android DNS-SD on Wi-Fi for up to 20 seconds while the search is open. The app temporarily enables multicast reception. Other LAN devices can see the search. Results are held in memory. No credentials are sent to a discovered address based on discovery alone. An advertising server reveals its display name, address, port, protocol version and setup or pairing state to the LAN.

## Other services

Manual and optional daily update checks contact GitHub, which receives the network address and HTTP request information. HomeCloud sends no NAS credentials or media with the check. Automatic checks start off. Opening the release page uses your browser or GitHub app and any account signed in there. See [GitHub's privacy statement](https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement).

## Removing access

Remove a rule to release its folder permission when no other rule uses it. **Forget server** clears connection details, rules and activity on this phone. Revoke the device in the NAS dashboard as well. These actions leave uploaded originals and restored files in place. Manage those copies separately. To remove all local app preferences, clear app data in Android Settings.

## Optional media triggers

Android can signal gallery changes outside your chosen folders. The trigger stores a pending change number without recording gallery paths or URIs. Only automatic photo and video rules can upload in response. Scheduled checks remain independent.

## Optional NAS recycle bin

If the NAS administrator grants permission, file management sends the selected path and version or bin entry ID to the paired server. The server records operations with the device name and stores the file locally on the NAS until it is restored or permanently removed. After removal the server retains path, size, dates and a SHA-256 checksum to prevent automatic re-upload. Activity history may still contain the filename.

With v0.2.17, the NAS keeps the latest 2,000 bin events across destinations, including device name or scheduled cleanup, file path, size, operation and time. Phones with bin access can see events within their permitted folders. Allowing backup again removes the matching exclusion. Activity records remain subject to the history limits.

## Gallery preferences

The phone stores tile size and favourites in private app preferences. Favourites use a hash of the pairing, destination, relative path, size and modification time. Unstar an item to remove its saved marker. Forgetting the server does not clear these markers, but a new pairing uses a different identifier. Clearing app data also removes preferences, pairing and rules.

Exact copies requests SHA-256 checksums from the paired NAS for photos and videos of matching size. The phone groups the results in memory. No pictures, locations or checksums are sent to an external matching service.

## Verification cache

The phone stores recent SHA-256 checksums, check times and hashed file identifiers in a private local database. Identifiers incorporate the rule, original access state, Android version, URI, relative name, MIME type, size and modification time. Checks reopen the source before reusing a hash. Entries are eligible for reuse for 24 hours. Older entries and entries beyond the newest 25,000 are pruned at the next checksum verification. Forgetting the server clears this database.

The NAS holds recent checksums in worker memory. A queued check uses the paired connection and sends the same file metadata and hashes as a foreground verification. Activity and rule summaries may identify files needing attention. Verification does not advance backup checkpoints.

## Duplicate review

When you start a scan, the phone retrieves listings for the NAS folders you choose and requests SHA-256 hashes for size matches. The NAS may cache hashes in memory. Comparison results and selections stay in the open review screen. Opening media details can request thumbnails and metadata. Comparing locations requires a separate tap. Confirmed recycling uses the existing NAS recycle bin and history.
