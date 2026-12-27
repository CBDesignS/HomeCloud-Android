# HomeCloud 0.1.12 release review

**Decision — keep Android and Docker private.** Suitable for continued owner testing. Public distribution needs the decisions and field checks below. This review covered the Android and Docker development branches and the release pipeline. It was a functional and configuration review, with no independent security certification.

## Evidence

| Area | Result |
| --- | --- |
| Android | Build 14, package com.cbdesigns.homecloud. Release assembly and full lint passed. Eleven standalone cases passed. The additional integration case runs separately with a temporary server. |
| Integration | Disposable HTTPS fixture verified interrupted uploads, lost confirmations, range retries, bytes, duplicate skips and checkpoint boundaries across equal timestamps. |
| Docker | 17 Python tests passed. Compose configuration validated. [First-run container check](https://github.com/CBDesignS/HomeCloud-Docker/actions/runs/52175616982) built and started a clean Linux container and verified the HTTPS status response using its generated certificate. No production configuration or media was used. |
| Permissions | Reviewed packaged permissions. Camera and folder picker support pairing and file selection. No broad storage or location permission. New exclusions cover app data during device transfer and cloud backup. |
| Privacy | Added offline privacy guidance, clipboard sensitivity marking and a [privacy notice](PRIVACY.md). App updates use anonymous GitHub API requests. The private repository requires a signed-in browser for version comparison. |
| Release process | Build actions pinned to commit IDs. Full release lint now runs in CI. Tag builds check package, version, alignment, artifact checksum and permanent signing certificate. Signing environment restricted to v* tags. |
| Source hygiene | Before this release, 17 Android and 18 Docker revisions were checked for common token patterns, private-key headers, credential filenames and local identifiers. One historical Docker README contained a LAN address. No matching secret files or token patterns surfaced. Pattern checks have limited coverage. |

## Before opening either repository

1. **Protect releases.** Both repositories currently default to main, which contains introductory files only. Review and promote the development source, confirm a current README on the landing page and restrict write access. Verify controls over creation and changes of release tags and workflows. The environment tag filter alone does not control who can push a tag. Repository rulesets were unavailable on the current private plan. Keep signing material and the recovery archive out of Git.
2. **Resolve distribution terms.** Android contains an MIT licence. Docker has no licence file. The owner must choose the intended Docker terms. Inventory third-party licences and required notices, establish a private reporting contact and review the privacy notice against the planned distribution.
3. **Review dependencies and history.** GitHub dependency alerts could not be retrieved. Review direct and transitive Android and Python dependencies, base image and build tooling before launch. Recheck history, old release assets and workflow logs for personal data. Decide whether the old private address is acceptable to publish. Avoid rewriting shared history without an explicit decision.
4. **Confirm backup expectations.** Equal filenames are skipped even with different content. Subfolders are excluded. Use distinct destinations, test a same-name case with disposable files and verify restored bytes before trusting the backup. Document a recovery drill for the NAS configuration, certificate and storage.
5. **Exercise real devices.** Complete the matrix below. Track failures and repeat after fixes. Retain the previous signed APK and a tested upgrade path. Android can reject a downgrade, so issue fixes with a higher version code and preserve app data.

## Remaining test matrix

| Scenario | Pass condition |
| --- | --- |
| Clean install on Android 8 and a current phone | Camera refusal gives recovery guidance. A fresh invitation pairs only after confirmation. Revoked access fails clearly. |
| Accessibility | TalkBack announces navigation, file selection and close controls. Large text and rotation keep all actions reachable in both themes. |
| Background use over several days | Verify Wi-Fi return, reboot, battery limits, denied notifications and interrupted large transfers. No unexpected mobile-data upload or premature checkpoint. |
| Data recovery | Use disposable storage to check low space, an offline NAS, certificate replacement, partial restores and folder permission loss. Verify originals survive. |
| Server deployment | Repeat first-run setup and upgrade on an isolated ARM64 host, verify permissions and restore a configuration backup. The hosted smoke test covers Linux runner architecture only. |
| Public update discovery | Test with a public fixture or after an explicitly authorised visibility change. Verify an older installation discovers the signed update and a current installation offers no downgrade. |

## Lint and residual risk

Local release lint reported zero errors and 25 warnings. Twenty-one are Kotlin convenience suggestions. Three concern icon resources, including the API 26 fallback alongside a separate API 33 monochrome icon. The remaining warning covers the custom trust manager for self-signed NAS certificates. The implementation checks certificate validity and the invited fingerprint, verifies the expected host and disables redirects. Have the trust model independently reviewed before wider distribution. Never bypass a certificate error.

Repeat tests with the Gradle release tasks, the sibling Docker checkout and test_loopback.py. The optional fixture test is skipped in standalone Gradle runs. Use disposable files for live trials. Keep production credentials and example screenshots separate.
