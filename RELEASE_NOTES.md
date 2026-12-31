# HomeCloud Android v0.2.14 · Build 38

## Guided setup

1. Open the NAS setup link or enter the temporary setup code.
2. Name the server and create the HomeCloud administrator login.
3. Select **Set up storage**. On an existing server, open **Storage Settings → Open setup guide**. Browse mounted NAS folders, name each one and check permissions and free space. Save to continue.
4. In **Devices**, select the folders for this phone. Grant subfolder access if needed. Generate the pairing QR and scan it from HomeCloud on the same network.
5. Check each folder on the phone. Create your first rule and try a small backup and restore before enabling automatic transfers. Existing phones can refresh destinations without pairing again.

The phone asks for permission information on refresh and in diagnostics. This check writes no files. Older servers show unknown permissions and still allow browsing. Use Docker v0.2.14 for permission details. The separate transfer test writes test files.

## Install or update

Download **HomeCloud-Android-0.2.14.apk** and its **.sha256** file from this release. Compare the SHA-256 checksum before opening the APK. The existing HomeCloud signer is retained. Install build 38 over earlier versions without uninstalling it to preserve your pairing and rules.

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
