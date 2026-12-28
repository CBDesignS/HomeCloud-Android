# HomeCloud privacy notice

This describes Android 0.1.17 and its companion NAS service. Your NAS administrator controls the storage, access and retention of the files you send.

## Data on your phone

The camera reads a device invitation on the phone. The app stores the connection and device credential encrypted with an Android Keystore key. Folder permissions, rule settings, timestamps and up to 40 activity entries are kept locally. Treat activity and notifications as private because they may identify folders or files. HomeCloud requests exclusion of its internal app data from Android cloud backup and device transfer. Pair a replacement phone separately.

Android's folder picker grants access to folders you select. Network status, scheduled work, wake locks, boot events, foreground services and optional notifications support background backups. You can turn off automatic backups and notification categories in Settings. Copies you download or restore are ordinary files outside app storage.

## Data sent to your NAS

Connecting contacts the paired NAS over HTTPS using the certificate fingerprint from the invitation. Protect the QR as a temporary credential. The NAS receives device and rule identifiers, contact times, backup checkpoints, filenames, sizes, modification times and uploaded originals including embedded metadata such as photo locations. The server also handles requests for listings, previews and downloads. Administrators and other authorised clients may have access to the same folders.

Backups can run without a prompt when enabled. Diagnostics can check the server. A transfer test leaves a small file in your selected destination. Copying a report uses the system clipboard. Review it before sharing and keep QR codes, credentials, server logs and private media out of issue reports.

## Media locations

Android may mask location tags before providing a file. On Android 10 and newer HomeCloud asks for media location permission to preserve these tags when reading original photos and videos from selected folders. People with access to the NAS copies can see the embedded locations. HomeCloud does not track live location. You can revoke this permission in Android Settings. If original access is unavailable, HomeCloud stops the affected batch instead of silently uploading filtered media.

## Other services

Manual and optional daily update checks contact GitHub, which receives the network address and HTTP request information. HomeCloud sends no NAS credentials or media with the check. Automatic checks start off. Opening the release page uses your browser or GitHub app and any account signed in there. See [GitHub's privacy statement](https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement).

## Removing access

Remove a rule to release its folder permission when no other rule uses it. **Forget server** clears connection details, rules and activity on this phone. Revoke the device in the NAS dashboard as well. These actions leave uploaded originals and restored files in place. Manage those copies separately. To remove all local app preferences, clear app data in Android Settings.
