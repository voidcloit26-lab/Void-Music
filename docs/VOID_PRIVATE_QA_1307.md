# Private post-1306 QA candidate (not a release)

Version 8.4.12 build#1307, versionCode 79. Based on source checkpoint 86ed538f904c1c3c59c418552f4071b36a53c97a. This separate candidate branch changes only the non-stable candidate version and this handoff. The development branch and signed 1306 remain unchanged. Stable updates, production Guardian, secondary account switching and automatic maintenance deletion remain disabled.

## Required execution

- Pinned source and disposable PostgreSQL: 241 Guardian tests, 60 security tests, release-preparation checks, migrations and dependency audit.
- Scheduler preview mock suite: 8 tests. Android report validator: 8 fixture tests; require at least 344 distinct Android unit tests including 35 specifically named methods. Require successful Gradle execution and release lint before assembling a private candidate.
- Preserve official signing identity and verify package online.voidbot.music, versionCode 79, versionName 8.4.12 build#1307, APK hash and artifact hygiene. No production publishing or stable release policy activation.
- Physical device acceptance still required: in-place upgrade without loss, owner sign-in/recovery, cold/warm startup measurements, offline downloads, queue restoration, Discord artwork/buttons, owner dashboard, revocation, sign-out/re-login and cloud sync. Do not clear app data merely to test upgrade.

## Blocking scope

The app is still single-owner. The account-specific database, settings/vault, Media3 index, authentication enrollment and process-lifecycle plans are not fully connected; never claim secondary accounts are isolated until their complete runtime integration and two-account device tests pass. Privacy/source licensing and provider/SDK redistribution rights require separate clearance. The maintenance trigger is preview-only and its first scheduled live execution is December 3, 2026 at 08:30 IST.

Preparing a candidate does not authorize a new paid build or distribution. Re-pin a later final source revision if integration changes; do not run redundant builds.
