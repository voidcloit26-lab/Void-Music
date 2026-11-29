# VOID Music — ordered release checklist

Status: [x] verified at the stated level; [ ] pending. IMPLEMENTED means source committed but not yet release-approved. This is the authoritative development checklist for the V4 candidate, not a production release declaration.

## 1. Preserve the baseline and finish old verification
- [x] Original report ZIP integrity and pinned V3 source b516e5611cc9df8927c97329ee5b334a8c615952 confirmed.
- [x] Disposable PostgreSQL: 187 passed, no skips.
- [x] Security audit: 60 passed; release preparation: 4 passed (overlap possible).
- [x] Backend audit: zero reported vulnerabilities at the tested dependency versions.
- [x] Default and protected Kotlin compile: BUILD SUCCESSFUL.
- [x] English branding audit: zero errors; translated resources require review.
- [ ] Protected Android unit-test gate: old ZIP lacks reports. Builder fix 9addc5e1b4afd6def0272c85b802d30f976a1ac0 committed; needs execution.
- [x] Preserve original V3 pin and previous APK; V4 work is separate.

## 2. Access and membership
- [ ] Login theme, Google sign-in, email sign-in, activation and automatic verified owner recognition (IMPLEMENTED; compile and physical tests).
- [ ] Single-use activation, bounded collective codes, unused/expired key policy, annual/lifetime access, renewal codes and reminders (IMPLEMENTED in candidate; staging migration and integrated owner/client tests).
- [ ] Persistent encrypted same-session lease, silent refresh, no duplicate status proof, cloud work off startup path (IMPLEMENTED; test process death, session mismatch, reboot, expiry, revocation, offline, required update).
- [ ] Recovery after reinstall and replacement device; backup code acknowledgment; old device revocation (IMPLEMENTED in candidate; actual device tests).
- [ ] Account switching and local data isolation. Current single-owner guard intentionally rejects another account; do not remove it before isolation is complete.

### Account isolation prerequisites (blocking)
Current architecture has an install-wide Hilt Room singleton, singleton Media3 caches/index, shared DataStore/PreferencesCache, shared provider credentials and install-wide AndroidKeyStore proof. Server accounts_v2.device is unique. Changing the database name alone is unsafe.
- [ ] Inventory all private persistence and exported surfaces: Room including WAL/SHM, Media3 index/downloads, playback queue, preferences, vault, artwork, playlist covers, lyrics/search history, provider sessions, local metadata, sync consent and Discord profile.
- [ ] Design an authenticated, immutable per-process account storage selection before any Hilt/cache/preferences use; preserve existing owner's legacy paths in place.
- [ ] Bind additional accounts to separate subject-scoped signing keys and verified server registration/recovery without weakening device limits or activation; preserve existing key identity for existing account.
- [ ] Quiesce playback, workers, native RPC and outstanding requests before account switch; restart into isolated namespace, with no shared mutable user settings or secret cache.
- [ ] Add two-account tests including interrupted switch, stale callbacks, downloaded music, sign-out, revoked membership, old schema migration, recovery and rollback. Never delete existing data to switch.

## 3. Library and privacy
- [ ] Existing favorites/playlists backup, preferences, automatic additive sync, manual review, export/clear (IMPLEMENTED; integrated tests).
- [ ] Extended album/artist/history backup, additive restore, separate opt-in history, clear-history-only and full extended clear (IMPLEMENTED; flag remains disabled until migration and tests).
- [x] Exact-source pure Kotlin extended merge/restore smoke checks: 14/14.
- [x] Signed extended protocol regression suite added; separate from old baseline counts.
- [ ] Run real SQLite extended-store and signed-protocol tests; run disposable PostgreSQL schema, grant and concurrent transaction tests.
- [ ] Android Room restore, unavailable provider, private collisions, idempotence, account switch, expired privacy screens. Listening events restored; aggregate play counters not restored by this implementation.
- [ ] Extended data export (IMPLEMENTED; integration pending) and automatic extended sync policy (IMPLEMENTED, integration pending); user consent mandatory.
- [ ] Offline downloads play with valid authorization and survive supported update. No cloud audio upload.

## 4. Discord and app experience
- [ ] Native Rich Presence lifecycle recovery, bounded client retry, heartbeat and persistent opt-in (IMPLEMENTED).
- [x] Exact-source retry logic smoke checks: 12/12.
- [ ] Compile native SDK C++ and test Discord-first/music-first, reboot, Discord restart, background, pause, network loss, artwork, progress and buttons viewed by another account.
- [ ] Profile link, cache, unlink, account isolation and supported OAuth configuration (IMPLEMENTED; tests and actual OAuth).
- [ ] Audio Lab/equalizer, animation, links, owner/contact/MARS/VOID Luxury, offline controls, translated branding. Retain legally required attribution.
- [ ] Measure cold and warm launch times, playback and authorization on actual device; no invented timings.

## 5. Production and update pipeline
- [ ] Render workspace selection and verified Guardian deployment configuration; no inferred authorization or production changes.
- [ ] Separate production Clerk settings and Guardian origins/keys, strict role and least privilege database validation.
- [ ] Apply additive V3/V4 migrations only to approved staging after successful disposable verification; recheck schema/grants, backup and rollback.
- [ ] Mandatory update, signed version policy, pinned permanent certificate, authenticated short-lived download, backup/recovery on update (IMPLEMENTED staging pieces; integrated production test).
- [ ] Confirm app and SDK/provider distribution rights, license/privacy notices, commercial payment/legal readiness separately from private testing.
- [ ] Report-only V4 verification pinned to exact final candidate; update expected backend count only after reviewing the test manifest. Include default and protected Android compile, actual Android unit XML, native C++ build (no APK), dependency/security/branding reports.
- [ ] Resolve failures, re-run relevant tests; require reports rather than green claims.
- [ ] Only then generate one permanent-signed release APK and check signer, package/version, SHA-256, archive contents, upgrade/install/recovery.
- [ ] Physical device acceptance before private distribution. No VOID Bot, MARS, or unrelated production changes.

## V4 storage/privacy hardening checkpoint

- [x] Read source for the default Room database, DataStore singleton, Media3 cache paths/index, local owner marker, device key and manifest entry points; confirmed shared storage boundaries. Exhaustive inventory remains pending.
- [x] Source guards committed: protected TV entry redirects to phone UI, legacy TV profile deletion blocked, old unscoped storage cleanup deferred. No existing data deleted.
- [x] Source guards committed: legacy custom car library screen disabled; standard media-service entitlement checks unchanged. Legacy third-party full archive upload/restore stopped before archive I/O. Existing third-party backups remain untouched.
- [x] Extended metadata export implementation: reviewed exact revision, current session, document picker, explicit history warning, no audio or credentials. Active/expired access retained.
- [x] Re-ran existing exact-source smoke JARs: restore/merge 14/14 and Discord retry 12/12; matching three Git blob hashes. Rechecked original ZIP CRC.
- [ ] Compile and test new Android guards/export, including expired account export, cancellation, account changes and file errors.
- [ ] Full multi-account namespace and key implementation remains incomplete. Legacy TV/custom-car features intentionally restricted in protected phone builds, and old storage leftovers may occupy disk until safely reviewed.
- [ ] Restore UI and third-party legacy backup UI review; no automatic legacy backup re-enabled without account isolation.
- [ ] Production/staging migrations and final release remain blocked on integrated reports and authorized configuration.

Latest source checkpoint before this checklist update: 8078b4831b08872f602d992402f8d0c2067a2b09.

## V4 interim integrated verification gate (2026-11-29)

- [x] Added two disposable PostgreSQL extended-library tests: concurrent revision-zero writers and reopen, cross-account rejection, recovery, expiry, history erasure, stale revision. No live migration or database access.
- [x] Counted 12 new backend test methods (6 extended SQLite, 4 signed protocol, 2 PostgreSQL). Expected regression total: 199 (187 baseline + 12). Execution pending.
- [x] Separate report-only builder branch qa/void-music-v4-report-20261129, commit ca58a6602d9ce99aed9906c9a6dda36e334e56b1, workflow VOID Music - account V4 preflight (no APK).
- [x] Re-read builder and verified six identical source pins to 02feb20ef05dbce2c9fc3a0b52ba0701e6f2fb67, required new Android test suites, exact native build task, ARM64 native library check and report-only output. Older V3 workflow and other builder workflows unchanged.
- [x] V4 interim report-only gate executed; uploaded archive verifies 199 backend tests, 60 security tests, 4 release tests, 279 Android unit tests, default/protected compile and ARM64 native compile. Final candidate requires separate verification.
- [ ] Review failures and finish remaining isolation and production prerequisites before repinning a final candidate.

## Playback authorization incident (reported on older installed APK)
- [x] Audited runtime refresh and MusicService teardown. A single 401/403 previously erased the lease, and the lock callback stopped only the primary player.
- [x] Committed one fresh signed lease retry on 401/403, fenced by the current session and generation. A confirmed denial or required update still locks; transient I/O/429/503 retains only the existing unexpired verified lease. No silent activation retries.
- [x] Committed independent access-change playback observer; terminal service lock stops primary/secondary/fading players, cancels queue work and media callbacks, removes foreground notification and clears presence. Already-connected media controller commands are checked.
- [ ] Compile and execute regression/device tests: recoverable token/proof expiry, persistent denial, explicit logout, offline signed lease expiry, crossfade, local download, bound media controllers, remote casting, and foreground/background playback. Root cause of the actual device incident requires logs; fixes are not in the installed APK yet.
- [ ] Verify casting and USB output stop with actual hardware; no claim of tested remote shutdown.

## Membership interruption and playback enforcement follow-up

- [x] Read-only lease retry once on 401/403, generation guarded. After retry, 401 and temporary service failures preserve only an existing valid same-session lease; confirmed 403 and 426 invalidate it. No new offline authorization or lifetime extension.
- [x] Stop primary, secondary and fading engines, cancel pending fades/queue work and reject existing controller commands when locked. Explicit remote receiver shutdown added for both GMS and FOSS; remote success depends on connectivity.
- [x] Independent local expiry watchdog checks even when network proof refresh is blocked; account request UI no longer clears access on unrelated recovery/cloud failures.
- [x] Exact committed GuardianRefreshPolicy blob 0702a62f69326be988165f0089e7d9860faf84c4 compiled with kotlinc; 1000/1000 pure HTTP status-policy assertions passed (not 1000 integration tests). Three Android unit-test methods added.
- [ ] Compile both Android variants and verify actual playback on device during token expiry, transient 401/403, 429, 503, network loss, sign-out, revoked/expired lease, required update, crossfade, existing media controller, and cast receiver. Actual device cause not proven.
- [ ] Measure watchdog overhead and startup latency; no performance numbers claimed.
- [ ] Multi-account isolation and production readiness still pending.

## Extended automatic backup checkpoint

- [x] Additive album and artist policy with exact account/revision/digest baseline, no automatic listening history, no automatic restore or deletion.
- [x] Reviewed existing backup required before enabling. Independent account-bound persisted consent, manual write/clear disables consent, stale or externally changed cloud revision requires new review.
- [x] Scheduler wired to successful membership refresh outside authorization path, cancels on access loss. No new foreground timer.
- [x] Compiled exact-source pure Kotlin policy and dependencies; 16/16 smoke assertions passed. Verified Git blob hashes: policy bbb825234b3f3338247e073a2c822e9e5d4c3f55, AccountProofV2 6e990778ff6681ad83fa78208fe18fc342cb4600, CloudSyncPolicy ea844836e420fa250eb0533f58da70119a6314d4, ExtendedLibraryV1 e111a19bcba7d653c31f63e70ced5b2caf40978b. Three persistent JUnit methods committed.
- [ ] Android integration and server testing of consent, cancellation, session replacement, cloud clear, conflict and lost acknowledgments. In-flight already accepted requests cannot be undone by disabling; review stale clear previews before retry.
- [ ] Full account switching, production authorization, mandatory update and final device acceptance remain open.

## Staging schema safety checkpoint

- [x] Read-only inspection of the existing Neon staging database: 15 existing tables; schema and accounts_v2 table owned by guardian_v2_stage_owner; both runtime and business roles have no superuser, role/database creation, RLS bypass, schema CREATE or database CREATE privileges.
- [x] V3 collective and V4 extended migration SQL now verifies exact database and migration role, owner-controlled schema and accounts table, and qualifies target relations/grants. Existing staging schema unchanged.
- [x] Added disposable SQL regression for permitted collective/extended writes, restricted grants, public access, denied account rewrites/deletes. Run exact migrations twice and negative target tests in separate local PostgreSQL database during preflight.
- [x] Re-executed prior isolated Kotlin smoke JARs: extended sync 16/16, restore 14/14, RPC retry 12/12; 42/42 assertions passed. These do not verify Android integration.
- [x] Full interim report-only preflight passed; actual staging migration remains pending explicit target authorization.
- [ ] Full multi-account storage isolation still requires namespace selection before singleton initialization, distinct key/device semantics, and tests; keep single-owner guard.

## Parallel mandatory-update hardening

- [x] Preserve running report-only build's original application pin ba1869b0cd92d31a38c3b7fda17931f26a82486e and builder af26da2a9a19fb6e413aff6178af158fd3a32963. User reports starting that build.
- [x] Separate branch fix/void-v4-update-session-20261129 extends the stable updater's session checks through APK streaming, archive verification and final Android installer launch. If the initiating Clerk session changes, the pending operation fails rather than launching an installer.
- [x] Check cancellation immediately after blocking APK reads and at successful verification completion. Existing APK signature, package, version, digest, sequence and length requirements unchanged.
- [x] Exact committed VerifiedApkBytes blob 20786c37110ec39e3cfa090326be6f576b536c47 compiled with kotlinc and passed 11/11 isolated assertions, including truncated/excess/altered bytes, invalid bounds and session loss during read/EOF. Three permanent JUnit tests added in VerifiedUpdateSessionTest.
- [ ] After reviewing running V4 reports, integrate this branch, add required suite to the final verification workflow and test the Android installer, session change and required update on real device. No production settings or migrations changed. Full multi-account isolation remains open.

## Parallel account-storage isolation groundwork

- [x] Added pure AccountStorageNamespace contract: existing owner keeps mochy.db, settings, existing device alias and storage paths; additional verified accounts get distinct database/settings/files/vault/key/lease namespaces. Noncanonical account IDs, invalid existing markers and unconfirmed legacy claims are rejected. Additional accounts may not reuse legacy external storage markers.
- [x] Exact committed blob a052b608319fc6b229cac34e8b0ff3d515854cd9 compiled with kotlinc; 32/32 isolated assertions passed. Four permanent JUnit tests committed.
- [x] Confirmed existing persistence consumers: AppModule Room + StandaloneDatabaseProvider, DataStore settingsFile + PreferencesCache/writeScope, SecretVault per-install DEK and legacy alias, StoragePlaces download/exoplayer markers and external roots, MusicService persistent queue/automix/manual queue/player-state, LocalArtwork filesDir and cacheDir, Coil disk cache, App provider login/settings observers and paired-phone service. These must all be isolated before switching.
- [ ] Implement startup selection before Hilt/Application and content-provider initialization; pending selection is not authentication. Verify account/session/device binding before any UI or provider access. Distinguish corrupt marker from absent marker.
- [ ] Implement all storage consumers and separate Media3 database/index, cache cleanup, provider/secret state, artwork and queue paths. Validate paths and preserve current owner's files. No live directory migration, no existing device-key rotation, no changes to production account uniqueness semantics.
- [ ] Implement safe process restart and fence old requests, playback, workers, native callbacks and auth refresh; verify second-account registration/recovery proof flow. Existing single-owner guard must remain until this entire path passes integration and device tests.
- [ ] Running V4 report-only build does not include these parallel changes. Review its artifacts before any integration/repin.

## Protected credential safety follow-up

- [x] Protected SecretVault writes now require successful authenticated encryption, rather than falling back to plaintext. Supplied enc2 ciphertext must decrypt in the requested domain before reuse.
- [x] Existing unreadable wrapped key files are not silently replaced. Unreadable sealed settings are retained on unrelated preference writes; they are not exposed to callers as plaintext.
- [x] Three persistent ProtectedCredentialVaultTest cases added for domain binding, corrupted ciphertext, encryption failure and preservation of unreadable settings.
- [ ] Compile and execute the new tests in the protected Android variant. Verify existing legacy credentials migrate, temporary AndroidKeyStore failures are handled by the UI, and explicit credential removal is possible after recovery. During an unreadable-vault failure, protected writes may fail rather than persist plaintext; this is intentional.
- [ ] Full per-account storage integration remains incomplete. Existing single-owner protection stays in force.
- [ ] The user's running V4 preflight remains pinned to ba1869b0cd92d31a38c3b7fda17931f26a82486e. Available older ZIP still reports b516e56 only; no V4 result is inferred.

## Verified V4 preflight — uploaded report (2026-11-29)

- [x] Archive: void-music-private-build_1_artifacts (3).zip; SHA-256 3c03e0c91b69e3ecf1effe0d0d5d02532d5b28632bde39148ef87208ee7249. All CRC checks passed; 63 entries; no APK.
- [x] Exact application source ba1869b0cd92d31a38c3b7fda17931f26a82486e confirmed in clerk-disabled-status.txt; immutable checkpoint branch qa/void-v4-verified-20261129.
- [x] 199/199 Guardian disposable PostgreSQL/SQLite/protocol tests, 60/60 security checks, 4/4 release preflight tests, 279/279 Android tests across 45 XML suites. 542 total executions (suites may overlap); no failures, errors or skips.
- [x] Default and protected Kotlin compilation passed (6m03s and 3m31s); expected three BuildConfig flags verified false/true respectively. Unit tests passed (1m51s); native ARM64 Discord bridge compiled (13s); runtime dependency resolution succeeded.
- [x] Actual staging migration SQL exercised twice in disposable local PostgreSQL; wrong-target and missing-owner-schema requests rejected as expected; restricted grants, permitted writes and denied mutations passed.
- [x] Backend dependency audit: nine dependencies, no reported vulnerabilities. Branding: zero errors, five notices, including 148 translated resource files containing legacy strings/identifiers. Locale review remains pending.
- [ ] Physical device behavior (unexpected logout, playback stop, offline downloads, RPC, recovery, update) and production runtime remain unverified; report does not prove these.
- [x] Preserved tested source and builder. Integrated parallel changes into a new candidate branch by branching from ebcdd3ef576414e37fd2139212012a6e8a2d8eab, 12 commits ahead and zero behind the tested source. No production merge/deploy.

## Production client configuration separation

- [x] Candidate Gradle source adds explicit VOID_V2_PRODUCTION_ENABLED mode; stable signing, enforced V2, production Clerk publishable key, independent HTTPS account/owner origins, matching APK origin, distinct canonical P-256 lease/release keys required. Reject staging origins, staging lease key and test Clerk key in production mode; existing staging defaults preserved.
- [x] Account entry, runtime lease, diagnostic lease and business client now read explicit BuildConfig origin/key values. Clerk bridge requires the configured key and correct test/live prefix.
- [ ] Build and negative-test new configuration; ensure no other staging-only call sites remain. No production values provided or activated; separate production backend/database/Clerk authorization and distribution readiness remain open. Production mode is not a deployment.
- [ ] Run new candidate preflight (including VerifiedUpdateSessionTest, AccountStorageNamespaceTest and ProtectedCredentialVaultTest) after remaining implementation is ready. Preserve exact passed V4 report and pin.
- [x] Additive staging migration applied after passing candidate report and exact-target checks; see verified candidate archive section below.


## Release candidate lease-cache performance follow-up

- [x] Gate runtime reuses a single synchronized GuardianLeaseCache instead of constructing the key/cache on each check.
- [x] Short-lived memo only after decrypting and validating signed lease; bound to exact account, Clerk session, current app installation, boot counter and signed expiry. Memo window strictly under five seconds; save, restore and clear invalidate it. QA lease behavior unchanged. Current owner and Clerk identity still checked independently. Out-of-band file/key changes may be detected on the next disk verification (within five seconds); explicit runtime revocation clears immediately.
- [x] Exact-source isolated Kotlin checks: 16 boundary assertions and 5,002 simulated time-point assertions, all passed. VerifiedLeaseWindow Git blob ed9016828bc292f17199c454131d949bc9d21753; LeaseClock blob 2452e412a7ac804a3a4eac8cb47483c7e6d85575. Four JUnit regression methods committed.
- [ ] Integrated Android compilation, test suite and physical startup/playback verification. No measured latency improvement claimed. Add VerifiedLeaseWindowTest to required report suite when next candidate is pinned.
- [ ] Render workspace subsequently confirmed; see live-stage investigation below. No Render change made. Production backend/Clerk credentials and target isolation remain unresolved.

## Discord disclosure cleanup

- [x] Corrected the base English Discord notice to describe optional native presence and official profile authorization, not legacy Gateway/token extraction.
- [x] Reviewed 55 locale strings.xml paths; one (Khmer) does not exist and its actual mochy_strings.xml has no matching notice. Removed one obsolete override from each of 37 locale files, with no other lines changed per Git comparison. These locales use the accurate base English notice until new translations are reviewed.
- [x] Branding audit now rejects reintroduced unreviewed localized discord_information overrides. GPL attribution and internal compatibility identifiers preserved.
- [ ] Execute complete resource/branding audit and Android compile. The prior 148-file legacy notice is not proof of remaining visible branding; full locale review still pending. No claim that all translations are migrated.
- [ ] Current source still requires actual integrated verification, production readiness and complete account isolation.

## Candidate stale-refresh regression
- [x] Queued membership refresh captures exact binding reference and generation under stateLock. Recheck after mutex acquisition and before publishing a signed response; an obsolete request cannot invalidate a newer binding. Denial handling additionally checks the initiating Clerk identity and generation.
- [x] Exact-source GuardianRefreshFence blob 17f672cbc78c514e5d7255319d00ad0b0497b386 compiled with kotlinc; 500/500 isolated identity/generation assertions passed. Two permanent JUnit methods added.
- [ ] Integrated Android testing of runtime concurrency and device logout behavior remains required. Root cause of previously reported logout not established.
- [ ] Render workspace subsequently confirmed; service inspection complete. No live migration or production deployment performed.
- [ ] Candidate report-only workflow expected 295 Android tests, 199 backend regressions, 60 security checks, 4 release tests. Preserve earlier passing 542 executions on ba1869b0cd92d31a38c3b7fda17931f26a82486e. Full multi-account integration remains unfinished; preserve current single-owner guard.

## Confirmed Render workspace and live-stage investigation (2026-11-29)
- [x] User explicitly confirmed My Workspace (tea-dbmvlkjm8hqs73bi16og) for VOID Music inspection/configuration only. Unrelated services untouched.
- [x] Render V2 account service srv-dc4i3vei0phs73aailr0 live at b012259493e7f27d5f6a47a34bebd0444b2ac5e6; V2 business service srv-dc4tvuh7lnhs739s75q0 live at 184864d8f70e0934316407d7f752a635a1cd5a3d. Both are free Singapore staging services with auto-deploy off. Neither live commit is the verified V4 source. Production services not identified.
- [x] Account logs show successful worker startup, challenge 200 and repeated challenge 403 on November 29 around 09:23 UTC. Exact denial reason is not logged. Public health response could not be retrieved in this session; business configuration/owner route availability not confirmed.
- [x] Read-only Neon staging inspection: expected schema owner, 15 tables, three V3/V4 tables still absent; one pending-proof row at inspection, zero unexpired. No row deletion or migration.
- [x] Confirmed protocol defect: pending challenge/capacity rejection was mapped to HTTP 403 indistinguishable from membership denial. Candidate now maps allocation contention to 429 with existing Retry-After 60, preserves true membership/device denial and single-use proof validation. Added two regression methods; not executed. This is a plausible contributor, not a proven explanation of the phone incident.
- [ ] Run candidate report with 201 backend regressions, 295 Android unit tests, 60 security checks, 4 release tests (560 executions expected). Do not deploy unverified changes. Stage promotion must preserve the actual readiness/owner entrypoint differences, verify exact backend source and apply reviewed staging migrations before enabling optional features. No live Render settings, service branch, deployment, secrets, or database data changed.

## Verified candidate archive and staging migration (2026-11-29)
- [x] Uploaded void-music-private-build_1_artifacts (4).zip, SHA-256 723ac0bb661f0711c2acdb5fad6c5f982260e319f1372c4d217a3d8dd43c758f; 68 entries, valid CRC, no APK. Exact source d789a1621ba7d3acd3ccbf20d01d5986f1e3956a; preserved on qa/void-v4-candidate-verified-20261129.
- [x] 295 Android tests across 50 XML suites, 199 backend, 60 security, 4 release tests: 558 executions passed, zero failures/errors/skips. Default/protected compile, native ARM64 compile, dependency audit and disposable migration gates passed. Branding 0 errors, 5 notices, 119 locale resource files with legacy strings/identifiers. Subsequent HTTP 429 fixes not included in this archive.
- [x] Applied exact verified V3/V4 additive migrations as guardian_v2_stage_owner to Neon project flat-bonus-98518766 branch br-crimson-resonance-biipjrjf database void_guardian_v2_stage. Single transaction (21 statements), guarded existing ownership and absence of new tables, bounded lock/statement timeouts, verified ownership and empty tables before commit. Independent readback: 18 tables (15 before), three additions owned by schema owner, 8 restricted table grants and 5 column update grants, zero new records. No existing account/library data changed. No unrelated database touched.
- [x] Prepared isolated staging-promotion branch qa/guardian-v4-stage-promotion-20261129 at 0377eb0c2f53d8516b01e8d60d1dbe92ad2c2e38, preserving deployed account readiness and business startup entrypoints. Added 4 existing business entrypoint tests and 3 new readiness tests. Exact Git comparison with verified source confirms only guardian/ and docs/ changes; Android unchanged.
- [x] Private builder branch qa/void-v4-signed-device-20261129 at 776603d780883324b0d5e45a0b6d9a35a8151eb1: new VOID Music - V4 backend + signed device QA APK workflow checks 208 backend, 60 security, 4 release tests, disposable migrations, release lint, permanent owner-pinned certificate, package/version/native ABI and one APK. Output VOID-Music-V4-Device-QA.apk only after checks. Static workflow readback verified; execution pending. No production mode, mandatory update enforcement or public distribution enabled.
- [ ] Run new workflow, inspect report and APK, then promote compatible staging backend and enable reviewed optional features. No Render service changes made. Production backend/configuration, full multi-account integration, remaining translated resource review and physical-device acceptance remain open. Do not uninstall existing app merely to test; verify installed signer and preserve recovery data first.

## Current handoff
Verified V4: ba1869b0cd92d31a38c3b7fda17931f26a82486e on qa/void-v4-verified-20261129; original V4 branch and builder remain unchanged. Candidate branch feat/void-v4-release-candidate-20261129 contains later update, vault, namespace and production-client configuration source. Latest implementation checkpoint 5e144082bc23690081b213a3060ac53c10375356. No live migration, production deployment, final APK or device acceptance yet. Full multi-account integration remains open; single-owner gate retained.
