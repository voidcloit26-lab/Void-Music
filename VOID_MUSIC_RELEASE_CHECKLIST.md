# VOID Music — release gate

This is the consolidated release checklist, not a statement of production readiness.

## Verified baseline
- [x] Separate development branch and package identity
- [x] Private signed V4 baseline 8.4.10 build 1305, version code 77; CI reports 621 tests passed; private-device QA remains pending
- [x] Permanent signing and R8 release configuration
- [x] New source branch retains prior installed app data and package identity by design

## Verified private staging candidate (8.4.11 build 1306, version code 78)

Build source `3b91e8528de1458f602ef117223abe50a27aa97b`; signed builder revision `a7892496208632968cddb106d65efb3acac07a8c`. Uploaded build reports were reviewed on 2026-12-01; packaged APK SHA-256 `7ad9e4fc8261639602a273185b6cf656363d886599c055deb10177b2927550fd`. This is not a production release.
- [x] Compile the pinned post-1305 revision with native SDK and Clerk enabled; verify the committed resources, the three additional readiness policy tests, and the dashboard integration
- [x] Build 1306 reports: 236 Guardian, 313 Android, 60 security, 7 artifact, 4 preflight and 4 locale tests passed (624 total); Android XML reports show zero failures, errors or skips; release lint and compilation succeeded; dependency audit reported zero known vulnerabilities
- [x] Build 1306 report verifies APK v2 signature, permanent signer, package, version, release configuration and artifact hygiene; the packaged APK checksum matches the report
- [ ] Install over the previous APK without clearing data
- [ ] Validate owner MFA, fresh token, activation, renewal, revocation, offline lease expiry and sign-out
- [ ] Verify read-only owner dashboard access within 30 minutes, sensitive mutations within five minutes, expired-MFA guidance and no automatic mutation replay
- [x] Build 1306: run V5/V6 cleanup and archival fixtures against disposable PostgreSQL; require preserved history, bounded batches, retention, replay rejection and restricted roles
- [ ] Confirm authenticated history reads from both archive-aware staging services; verify scheduled maintenance previews before any cleanup activation. Automatic deletion remains disabled.
- [ ] Confirm playlist, favourites, history, downloads, seek, queue, background playback, provider error handling and Discord presence on device
- [ ] Verify a different account cannot register on a claimed installation or open the existing owner's library; original-account recovery and re-login must remain available
- [ ] Test modified/re-signed clients, unauthorized API access, replay, expired credentials and account-bound proofs against staging only
- [ ] Verify regional catalogs, provider terms, content rights and third-party SDK permissions; don't enable payment or public distribution while unresolved

## Production distribution
- [ ] Independently verify production signing/lease trust anchors and service configuration; never distribute staging credentials
- [ ] Confirm legal and licensing review, including GPL corresponding source, build instructions, attribution, notices and native SDK redistribution compatibility
- [ ] Confirm actual data retention and privacy practices before finalizing user notices
- [ ] Complete remote device attestation design and tests if required by the service threat model; local signer checks alone do not prove an unmodified client
- [x] Release scope: one registered account per installation/device, with no account-switching feature. The maintainer explicitly excluded secondary local accounts on 2026-12-02.
- [ ] Specify and independently review the payment provider/network, reconciliation, expiry and refund process; keep payment disabled until authorized and tested
- [ ] Obtain explicit production release approval after physical-device QA
- [ ] Package only the verified final APK, checksum, installation instructions and required license/source materials; exclude internal reports, mapping files, secrets, signing keys and unauthorized SDK files

The consolidated workflow expects 236 Guardian, 313 Android and 60 security tests, plus migration, lint, vulnerability and artifact checks. These counts were satisfied by build 1306; subsequent source changes require a new consolidated QA run. Do not treat the verified APK as containing post-1306 changes. Use only the consolidated signed QA workflow when ready; do not spend credits on redundant report-only builds.

Do not label a staging APK as final or publish it to users merely because compilation succeeds. A failed or unexecuted gate is not a pass.

## Current scope — approved December 2, 2026

Single-account operation is the release requirement. Secondary enrollment and multi-account storage routing are excluded, not pending release prerequisites. Keep the original owner marker, device proof, recovery, signed lease and fail-closed authorization. The next private candidate must pass the post-1306 report gate (at least 345 Android tests, 36 mandatory methods), 241 Guardian, 60 security, 8 scheduler and 8 report-fixture tests plus the existing migration, lint, signing and artifact gates. These counts are requirements, not executed results. Private candidate is not public release clearance.

## Current pre-test release decision — December 2, 2026
- [x] Private 1307 candidate source 2c1b4fd29d04920c529b5224ccc82d975d3c5813 and builder 839bb6be5a033e71b4e2be7824352b3aaff62dcf frozen; 677 reported QA executions (possible overlap); APK independently rechecked in docs/VOID_1307_DEVICE_ACCEPTANCE.md.
- [x] Review-only maintenance implementation, isolated destructive fixtures/rollback/replay/retention and reader tests, separate scheduler candidate and guarded activation runbook prepared. See docs/VOID_MAINTENANCE_APPLY_REVIEW.md.
- [x] Pre-test draft disclosures, provider/SDK review and public packaging requirements prepared; not legal clearance.
- [ ] Actual physical device and authenticated acceptance, independent overlapping database sessions, scheduled preview, both runtime archive flags and explicit staging apply approval. Keep apply disabled until these gates pass.
- [ ] Verify all privacy request workflows and real retention, operator/contact, rights, notices and lawful SDK use. Keep payment and public distribution disabled.
- [ ] If public production distribution is requested, provision distinct production Guardian/account/business and Clerk configuration, release keys/registry and authorized distribution variant; stable and production flags are false in 1307. A production-configured candidate would require a separately approved consolidated build and fresh acceptance, not a relabel of 1307. Do not initiate that build before the current private testing and clearance decisions. If private-only remains the goal, production release is out of scope.
- [ ] Review later finalization source changes versus frozen APK; do not claim they were shipped. Consolidate necessary fixes only after acceptance results.
