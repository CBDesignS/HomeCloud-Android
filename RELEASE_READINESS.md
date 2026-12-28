# HomeCloud v0.2.0 release checklist

**Prepared privately.** Build 20 targets a standard GitHub release titled **HomeCloud v0.2.0 — Public Beta**. The Android checker excludes GitHub prereleases. Creating the version tag triggers signing and publication, so wait for explicit launch approval.

## Preparation

- The paired Pixel 10 running v0.1.17 showed an HTTPS connection and both rules after the NAS upgrade. A clean debug installation and a new pairing were exercised separately.
- Kotlin and Compose build plugins move to 2.4.21 following [the build cache advisory](https://github.com/advisories/GHSA-r937-wjx7-w2jp). The wrapper pins Gradle 8.14.9. The APK includes [runtime licences](app/src/main/assets/THIRD_PARTY_NOTICES.txt).
- The companion Docker build upgrades pip to 26.3.1. [The Pillow advisory](https://github.com/advisories/GHSA-rr9w-vmjp-9cg9) concerns ImageMath operations absent from this source. Track upstream fixes. Package checks do not cover every transitive build tool or operating system package.
- [Security reporting](SECURITY.md) and [release notes](RELEASE_NOTES.md) are prepared. Refresh the notes with the tag and APK filename before every new release.

## Existing evidence from v0.1.17 and earlier

| Area | Evidence |
| --- | --- |
| Android | Release assembly and lint passed locally with 0 errors and 25 warnings. Eighteen standalone cases passed. The additional transfer test passed separately with the local HTTPS service. |
| Device | A clean Pixel 10 debug installation decoded a QR image, paired over HTTPS and saw only Mobile Files. The stored credential and checkpoint survived an app restart. The physical camera was outside this automated check. |
| Docker | All 25 isolated tests passed locally and on ARM64, including recovery of configuration and Mobile Files. In the live isolated container the Pixel uploaded one 4,194,321-byte sample. Every byte matched. The second pass skipped the file without a conflict. |
| Integrity | Same-name files with different contents are preserved separately. The v0.1.15 Pixel reader and NAS fixture checks matched the originals for a GPS-tagged JPEG and MP4. Full verification reads file contents and can be slow for large videos. |
| Updates | Synthetic GitHub responses cover an older, current and newer install, private or unavailable releases, wrong assets, drafts and prereleases. No anonymous live discovery was claimed. |
| Source and logs | During the v0.1.16 review, checked 23 Android and 22 Docker revisions and 30 workflow logs for selected key, token and personal identifier patterns. No matching private keys or access tokens surfaced. The test credentials and private IPv4 examples are fixtures. An older Docker README includes a LAN address. Seven earlier releases had only expected APK and checksum asset names. This scan cannot exclude every secret or inspect all binary contents. |

## Release controls

Both projects use the MIT licence. The Android workflow builds without signing credentials. A separate check requires a new, non-forced version tag matching the current main commit. The signing job verifies the unsigned digest and permanent signer fingerprint. Workflow checks cannot prevent someone with write access from changing the workflow itself. Never commit the signing key, recovery ZIP, local credentials or production screenshots.

## Launch gates

1. Review the historic private address in Docker history, earlier release assets, workflow logs and visibility consequences. Do not publish sensitive diagnostics. Review outstanding advisories for the exact container base image. Check the offline signing backup.
2. Obtain explicit permission to publish. Promote both reviewed development commits to main. Check write access and the release environment. Ensure the workflow and version properties match the intended release.
3. When visibility permits, enable private vulnerability reporting, dependency alerts and protection for main, workflow edits and version tags. Verify the reporting links. Restrict version tag creation to authorised maintainers and prevent replacement or deletion. Do this before tagging.
4. Publish Docker from its reviewed v0.2.0 source and release notes. Tag Android v0.2.0 once, verify the APK signer and checksum, then check discovery on an older phone and no downgrade prompt on build 20.
5. Track physical camera pairing on a clean installation, Android 8 coverage, background battery use and Wi-Fi transitions during beta. The previous automated QR check used an image rather than the camera.

The prior assessment was a maintainer review. No independent security certification is claimed.
