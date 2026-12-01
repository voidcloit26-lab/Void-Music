# Build 1306 evidence and post-build finalization

## Verified uploaded artifacts (2026-12-01)

- Source: 3b91e8528de1458f602ef117223abe50a27aa97b.
- Build: 8.4.11 build 1306, version code 78, online.voidbot.music.
- Builder: a7892496208632968cddb106d65efb3acac07a8c.
- APK SHA-256: 7ad9e4fc8261639602a273185b6cf656363d886599c055deb10177b2927550fd.
- Permanent signer SHA-256: 775089dff319005af0bd78aa0e6ffe9bad1b264d55e8eec4f961d2bf94d43f84 (CI apksigner report).
- Both uploaded archives passed ZIP integrity checks. Packaged APK checksum matches the CI report.
- 56 Android XML reports: 313 tests, zero failures/errors/skips.
- Guardian 236, security 60, artifact 7, release preflight 4, locale 4: successful reports. Total 624.
- Compatibility gate: 100 resource files passed. 272 locale files inspected; no approved normalization changes. Branding audit: 0 errors, 6 notices (64 localized files with legacy strings/identifiers).
- Release compile and lint succeeded; dependency audit reported zero vulnerabilities at build time.

## Post-build review

A separate compiled-resource scan found 138 text-value matches across 40 legacy-name resource keys using a case-insensitive token matcher. This is not an exhaustive screen/UI audit. Retain real file format identifiers (e.g. mochyymodule), Mochy storage folders, upstream attribution, and backup names. Do not misrepresent the disabled upstream module store as MARS. Review old integration descriptions against actual code and keep features disabled where required. The independent source pass updates stale module-store and Discord descriptions and the Portuguese local-file plural labels. Additional source changes are NOT present in build 1306.

## Release boundary

Device installation and live authenticated owner/account history checks are deferred. Daily maintenance preview is not an automatic deletion service. Do not enable destructive maintenance until authenticated history, permission checks, supported scheduler identity, preview results and operator approval are verified. GPL corresponding-source delivery and native SDK redistribution permission must be confirmed before distribution. No paid service, production release, or new build is authorized by this evidence record. Keep the stable update and payment gates disabled.
