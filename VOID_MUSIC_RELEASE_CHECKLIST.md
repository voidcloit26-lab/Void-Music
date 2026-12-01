# VOID Music — release gate

This is the consolidated release checklist, not a statement of production readiness.

## Verified baseline
- [x] Separate development branch and package identity
- [x] Private signed V4 baseline 8.4.10 build 1305, version code 77; CI reports 621 tests passed; private-device QA remains pending
- [x] Permanent signing and R8 release configuration
- [x] New source branch retains prior installed app data and package identity by design

## Next signed staging candidate (8.4.11 build 1306, version code 78)
- [ ] Compile the pinned post-1305 revision with native SDK and Clerk enabled; verify the committed resources, the three additional readiness policy tests, and the dashboard integration
- [ ] Execute all backend, Android, release, security and artifact-audit gates; reject failures, missing suites or unexpected skips
- [ ] Verify APK signature, package, version, SHA-256, disabled debugging, and absence of private build material
- [ ] Install over the previous APK without clearing data
- [ ] Validate owner MFA, fresh token, activation, renewal, revocation, offline lease expiry and sign-out
- [ ] Verify read-only owner dashboard access within 30 minutes, sensitive mutations within five minutes, expired-MFA guidance and no automatic mutation replay
- [ ] Run V5/V6 cleanup and archival fixtures against disposable PostgreSQL; require preserved history, bounded batches, retention, replay rejection and restricted roles
- [ ] Confirm authenticated history reads from both archive-aware staging services; verify scheduled maintenance previews before any cleanup activation. Automatic deletion remains disabled.
- [ ] Confirm playlist, favourites, history, downloads, seek, queue, background playback, provider error handling and Discord presence on device
- [ ] Test a second account against an existing library; until all storage consumers are isolated, continue to deny cross-account library access
- [ ] Test modified/re-signed clients, unauthorized API access, replay, expired credentials and account-bound proofs against staging only
- [ ] Verify regional catalogs, provider terms, content rights and third-party SDK permissions; don't enable payment or public distribution while unresolved

## Production distribution
- [ ] Independently verify production signing/lease trust anchors and service configuration; never distribute staging credentials
- [ ] Confirm legal and licensing review, including GPL corresponding source, build instructions, attribution, notices and native SDK redistribution compatibility
- [ ] Confirm actual data retention and privacy practices before finalizing user notices
- [ ] Complete remote device attestation design and tests if required by the service threat model; local signer checks alone do not prove an unmodified client
- [ ] Complete safe account isolation and migration before enabling account switching
- [ ] Specify and independently review the payment provider/network, reconciliation, expiry and refund process; keep payment disabled until authorized and tested
- [ ] Obtain explicit production release approval after physical-device QA
- [ ] Package only the verified final APK, checksum, installation instructions and required license/source materials; exclude internal reports, mapping files, secrets, signing keys and unauthorized SDK files

The consolidated workflow expects 236 Guardian, 313 Android and 60 security tests, plus migration, lint, vulnerability and artifact checks. These counts are configured gates, not verified results. Use only the consolidated signed QA workflow when ready; do not spend credits on redundant report-only builds.

Do not label a staging APK as final or publish it to users merely because compilation succeeds. A failed or unexecuted gate is not a pass.
