# Private QA 1307 revision 2 (not a release)

Version 8.4.12 build#1307; versionCode 79. Source base a2c3357f5a9103c3cd2d61ed8c4eb12c2526cff4. This branch reserves the same unbuilt QA version as revision 1, includes the later owner/enrollment, legacy backup and download protection patches, and leaves the original 1307 branch and signed 1306 untouched. Never distribute both revisions under the same version code. Revision 1 must remain unbuilt if revision 2 is selected.

## Executed local regression evidence — December 2, 2026

Re-executed nine existing Kotlin/JVM harnesses (129 checks total) against locally available compiled copies, and three Python/Node suites (26 tests total). 155 checks/tests passed; no failures. Fourteen Kotlin source blob hashes and six Python/JavaScript source/test blob hashes matched the source base. Harnesses overlap in scope and may use Android dependency stubs; these are not 155 distinct Android JUnit tests and not proof of app compilation. The 35 mandatory named methods in the Android report gate were checked against current Kotlin test declarations; no JUnit execution was performed.

## Acceptance gates

- Guardian 241, security 60, maintenance preview mocks 8, report validator 8; at least 344 distinct Android JUnit cases, all 35 mandatory methods, no failures/errors/skips. Counts are expected, and backend/security suites may overlap. Disposable PostgreSQL, dependency, locale, branding and artifact checks, both Clerk source-set compilations, release lint and permanent signer verification remain mandatory.
- Preserve package online.voidbot.music, permanent certificate, version code 79, version name 8.4.12 build#1307. Production Guardian and stable update flags remain disabled. No public publishing.
- Device QA: in-place upgrade, existing library/download retention, startup timing, offline playback, same-owner re-login, recovery, Discord presence/artwork/buttons, backup consent, download notifications, locked service actions and owner dashboard. Do not clear the app's data to test the upgrade.

## Incomplete scope — explicit release blockers

This is a single-owner private regression candidate, NOT the completed multi-account release. Room, DataStore, SecretVault, Media3, artwork, queue, other shared files/preferences, provider globals and background work are not collectively routed to an authenticated immutable account scope. The secondary enrollment UI and account switching remain disabled. An isolated authentication/bootstrap boundary, coordinated shutdown/restart, server-verified account selection, complete storage routing and two-account device acceptance are required before enabling them. Do not consume activation codes for a partially integrated secondary flow.

No Android SDK/Gradle or Codemagic build control was available in this session. No live cleanup apply, production deployment, paid build or signed APK generation was performed. The maintenance scheduler's first live preview is still scheduled for December 3, 2026 at 08:30 IST. Privacy/erasure and distribution/license clearance remain pending. This revision must be explicitly selected for single-owner QA, or repinned after full account switching integration. Do not run both candidates.
