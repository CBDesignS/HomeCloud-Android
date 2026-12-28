# HomeCloud v0.1.17 release review

**Keep both repositories private.** Android build 19 and the companion Docker service are candidates for broader testing. This maintainer review still needs independent security assessment.

## What was exercised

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

## Before changing visibility

- [ ] Establish a private security reporting contact. Verify write access, protection for main, release tags and workflow changes, and environment access. GitHub denied the private ruleset and dependency alert queries during this review.
- [ ] Review dependency advisories, licences and notices for transitive libraries, build tooling and the container base image. Review certificate pinning independently and check the remaining lint warnings. Decide whether the historic LAN address is acceptable. Inspect earlier binaries and any newer logs before publication.
- [ ] Repeat fresh camera pairing on Android 8 and a current device against a disposable LAN server. Check camera refusal, an expired invitation, revocation, folder permission loss and a changed certificate. Keep the existing paired installation intact.
- [ ] Measure background jobs across reboots, Wi-Fi transitions, low battery and large video batches. Test interrupted restores, lack of space and a recovery on isolated ARM64 hardware using the [server recovery drill](https://github.com/CBDesignS/HomeCloud-Docker#troubleshooting-and-recovery).
- [ ] Verify an older build discovers a real public release and the current version offers no downgrade. The checker uses GitHub's latest stable release. A GitHub prerelease will not be offered.
- [ ] Authorise visibility changes separately. Keep a tested offline signing recovery copy and use increasing build numbers for fixes.

## Repeat locally

Run `./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease` on Linux. In the Docker checkout, install requirements-test.txt in a disposable Python environment and run `python -m unittest discover`. With both repositories side by side, run `python test_loopback.py ./gradlew` from Android using an executable wrapper or the absolute path to Gradle. See the [setup guide](README.md) for a first backup and restore.
