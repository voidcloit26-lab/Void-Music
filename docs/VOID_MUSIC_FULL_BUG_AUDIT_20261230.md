# VOID Music — Full Bug, Failure and Risk Audit
**Audit date:** 2026-12-30  
**Mode:** Read-only source inspection; no application code, database, deployment, release, or production setting changed.  
**Purpose:** Establish a precise engineering backlog for the next ChatGPT account. This is a first-pass source audit, not a claim that every line of the 3,562-entry integration Git tree or every device behavior has been exhaustively verified.

## 1. Executive status

- Repository: `voidcloit26-lab/Void-Music`.
- Repository default branch: `main`, HEAD `5edfcfb808de8311f105b30d29208f0351a72ccb` (commit title: `stream info follows the steered device`).
- The VOID Music account-sync implementation under review is on PR #9 head branch `feat/void-two-device-sync-integration-20261205`, HEAD `8f07acdd642fcdbc7bc63008b815d52ce5d2478a`, based on `feat/account-profile-sync-backend-20261205` at `690f4ec4d5768807ab04e84766fbeedc6493d399`.
- Documentation branch: `docs/void-music-master-handoff-20261226`, latest audit baseline before this report `5fde0752c04790d09dc3e943d9215f1d205df0b2`.
- PR #9 is OPEN, DRAFT, NOT MERGED. It has 67 commits and 25 changed files. It explicitly describes a QA-only Clerk/V2 source set, not a production APK. Its PR body says no Neon migration was applied and no Render deployment was performed.
- PRs #1–#9 were all open and draft at the audit snapshot. Recheck current state before work.
- PR #9 historical checks: backend workflow succeeded with 602 Python tests passed and 14 PostgreSQL tests skipped; Android QA build and Kotlin unit-test task succeeded and produced `void-guardian-v2-qa-apk-not-release`. These are historical checks for the PR SHA, not fresh checks for later changes and not physical two-device acceptance.
- No push workflow runs or combined commit statuses were returned for PR #9 head SHA in this check; the two successful PR workflow runs are dated 2026-12-06.
- Owner's local D-2 ZIP/backup has not been supplied or reconciled. Profile-restore work reported in the earlier handoff may not be present in this remote branch.

**Branch warning:** Do not use `main` as the working baseline for the Guardian sync bug-fix work. Do not assume the docs branch is the application source branch. Start by reading this report and the master handoff, then check out/review the exact integration PR and its base. Confirm branch refs and SHAs again before editing.

## 2. Evidence labels

- **Source-confirmed:** directly visible in the cited source snapshot.
- **Owner-reported:** described by the owner, not independently reproduced.
- **Test-gap:** required test is absent or was skipped/not run in the evidence inspected.
- **Hypothesis:** plausible explanation requiring tracing or reproduction.
- **Environment-unverified:** requires current Render/Neon/Clerk or physical-device inspection.
- A source finding is not automatically a reproduced runtime failure. A defect is not resolved until a regression test and relevant integration/device evidence pass.

## 3. Prioritized source findings

### AUTH-01 — Owner reports automatic logout after long inactivity
**Priority:** P1 investigation  
**Evidence:** Owner-reported; root cause not proven.  
**Relevant paths:** `app/src/clerkQa/kotlin/com/mochyy/mochymusic/guardian/GuardianV2Runtime.kt`; `app/src/main/kotlin/com/mochyy/mochymusic/guardian/GuardianGate.kt`; `app/src/clerkQa/kotlin/com/mochyy/mochymusic/guardian/ClerkQaBridge.kt`; `app/src/clerkQa/kotlin/com/mochyy/mochymusic/guardian/ClerkQaActivity.kt`.
- Current Guardian binding is session-bound: `current(b)` requires Clerk initialized, matching `Clerk.userFlow.value?.id`, and matching `Clerk.session?.id` (GuardianV2Runtime near lines 44–46).
- `GuardianGate.watch()` checks `isAllowed()` before refresh and calls `GuardianV2Runtime.clearIfLocked()` when false (GuardianGate lines 35–62).
- `clearIfLocked()` revokes the local Guardian binding and lease cache if `allowed()` is false (GuardianV2Runtime lines 257–284).
- A temporary SDK initialization/session-flow gap may therefore be treated as a lock and clear the cached Guardian binding. This is a source-supported failure path; it does not prove Clerk itself signed the user out.
**Trace next:** every Clerk sign-out call; SDK session restoration; refresh-token behavior; app lifecycle; process death; network reconnect; lease expiry; session ID rotation; other-device sign-out policy. Distinguish Clerk signed-out from Guardian locked and transient auth-loading states.
**Required tests:** idle duration matrix, foreground/background, force-stop/restart, process death, token refresh, true session expiry, offline refresh, session loading gap, Guardian lease expiry, second-device reauth, clock change. Verify unsynced local data remains intact.

### VGA-01 — Transient Clerk state can revoke a valid local Guardian binding
**Priority:** P1  
**Evidence:** Source-confirmed failure path; physical reproduction pending.  
**Paths/locations:** `GuardianGate.kt` lines 35–62; `GuardianV2Runtime.kt` lines 44–52 and 257–284.
- The watcher treats a false `isAllowed()` result as lock-worthy before it knows whether the cause is true revocation, transient Clerk initialization, a temporary null session, or another local check.
- `clearIfLocked()` rechecks under `stateLock`, which prevents a stale observer from revoking a newly published binding, but it still clears when the current SDK state is temporarily unavailable.
**Fix direction:** introduce explicit auth/lease states and a bounded initialization/refresh grace path. Never extend a cryptographic lease after failure; do not destroy cached binding on transient unknown state. True expiry/revocation must still fail closed.

### VGA-02 — Challenge failures and membership denial are indistinguishable HTTP 403
**Priority:** P1  
**Evidence:** Source-confirmed.  
**Paths:** `guardian/account_protocol_v2.py` around challenge/execute validation (including invalid challenge raises); `guardian/account_api_v2.py` lines 93–99; `GuardianRefreshPolicy.kt`.
- Backend maps `AccessDenied` and `MembershipDenied` to the same `403 Forbidden` body `access_denied`.
- Invalid/expired/consumed proof challenge can raise `AccessDenied`; true membership/device denial can also become 403.
- Android `GuardianRefreshPolicy.invalidateLease(403)` treats 403 as authoritative invalidation after the bounded retry.
- Thus a transient/expired challenge can be confused with actual entitlement revocation.
**Fix direction:** stable typed error codes and distinct HTTP semantics for invalid/expired challenge, auth failure, device proof failure, membership denial, account mismatch and update-required. Preserve cryptographic proof rules. Add protocol contract tests.

### VGA-03 — Android client discards server error response body
**Priority:** P2  
**Evidence:** Source-confirmed.  
**Path:** `app/src/main/kotlin/com/mochyy/mochymusic/guardian/GuardianAccountClient.kt` lines 118–150.
- Non-200 responses throw `RequestFailed(status)` without reading/parsing the error stream.
- Callers only see status; typed backend reasons are lost, preventing safe retry/reauth/revocation decisions and useful diagnostics.
**Fix direction:** parse bounded, content-type-checked error JSON into a typed sealed error. Redact all credentials and sensitive identity fields. Preserve status-only behavior for malformed/untrusted error bodies.

### VGA-10 — Profile sync may overwrite a newer local edit after network I/O
**Priority:** P1 data-loss risk  
**Evidence:** Source-confirmed.  
**Path:** `app/src/clerkQa/kotlin/com/mochyy/mochymusic/guardian/GuardianV2Runtime.kt` lines 106–176; `ProfileStore.kt` lines 109–121.
- Sync reads a local name snapshot, performs network reads/writes, then calls `ProfileStore.markCloudSynced(..., effectiveLocalName)`.
- `markCloudSynced()` writes the captured name into `UsernameKey` and clears pending state without comparing the current local value/edit generation to the captured snapshot.
- If the user edits the profile while the request is in flight, completion can overwrite the newer local edit and mark it synced.
**Fix direction:** monotonic local edit generation or snapshot token; compare-and-write inside one DataStore transaction. If generation/name/account changed, keep pending and schedule another pass. Add deterministic concurrency tests against the real DataStore behavior, not only pure policy tests.

### VM-06 — Ordinary profile save clears conflict metadata
**Priority:** P2  
**Evidence:** Source-confirmed in inspected integration branch; reconcile against owner's local D-2 copy.  
**Path:** `app/src/main/kotlin/com/mochyy/mochymusic/ui/screens/profile/ProfileStore.kt` around lines 47–60.
- Ordinary save removes `ProfileSyncConflictRemoteNameKey` but does not remove or reconcile `ProfileSyncConflictRemoteRevisionKey`, leaving stale/inconsistent conflict metadata.
- A user edit can hide the cloud conflict name before the conflict has been explicitly resolved.
- `markCloudSynced()` also removes both conflict fields; that is acceptable only after the relevant snapshot/revision has actually been resolved.
**Fix direction:** retain conflict metadata through ordinary edits; clear it only on explicit Use Cloud / Keep Local resolution or a verified sync completion for the exact conflict revision. Reconcile R-3 local patch before implementation.

### VGA-11 — History sync clears per-device consent on HTTP 403
**Priority:** P1 data/consent integrity  
**Evidence:** Source-confirmed.  
**Path:** `app/src/clerkQa/kotlin/com/mochyy/mochymusic/guardian/GuardianHistoryAutoSync.kt` lines 138–175.
- Retryable classification includes IOException, 401, 429 and 5xx, but not 403.
- Any 403 clears the worker configuration and persisted per-device history consent, then sets REVIEW_REQUIRED.
- Because backend 403 also represents invalid/expired proof challenge, a transient challenge failure can cause a user to lose sync consent and require re-review.
**Fix direction:** after typed errors exist, clear consent only for an explicit policy/security event or explicit user action. Retry or pause on transient challenge/session/network failures. Add worker state-machine tests for each error class.

### VGA-05 — YouTube login commits candidate cookies before account verification
**Priority:** P2  
**Evidence:** Source-confirmed.  
**Path:** `app/src/main/kotlin/com/mochyy/mochymusic/ui/screens/settings/importsync/YouTubeLoginScreen.kt` lines 165–205.
- Candidate cookie, visitorData and dataSyncId are assigned to global YouTube state before account info is verified.
- `YouTube.accountInfo().getOrNull()` turns a failed account-info result into null rather than throwing; code can still persist cookies and empty account identity fields and report success.
- If later persistence fails, global in-memory candidate credentials are not rolled back.
**Fix direction:** stage candidate credentials separately; validate account identity successfully; persist atomically; then publish to global provider state. On failure restore prior in-memory state and do not report success. Test expired/invalid cookie, partial config, null account info, persistence exception, cancellation and repeated attempts.

### VGA-06 — SecretVault failure latch prevents in-process recovery
**Priority:** P2  
**Evidence:** Source-confirmed.  
**Path:** `app/src/main/kotlin/com/mochyy/mochymusic/utils/SecretVault.kt` lines 141–157 and 200–213.
- Keystore/load failure sets a process-wide `broken` latch.
- Later reads/writes short-circuit until process restart; `init()` does not reset it. This can make valid provider credentials appear unavailable after a transient keystore/provider issue.
- Protected builds correctly fail closed and avoid overwriting unreadable wrapped keys; preserve this protection.
**Fix direction:** classify recoverable vs permanent key failure and permit a bounded safe retry/reinitialization. Never create a replacement DEK over an unreadable existing wrapped key. Add Android Keystore lifecycle/recovery tests.

### VGA-06b — Legacy SecretVault fallback may persist plaintext in non-enforced builds
**Priority:** P1 security review  
**Evidence:** Source-confirmed code path; actual affected variants must be mapped from Gradle build configuration.
**Path:** `SecretVault.kt` lines 69–84 and 131–139.
- When V2 enforcement is off and DEK/legacy encryption is unavailable, `sealLegacyFallback()` returns the original plaintext.
- Confirm whether provider credentials are written through this API in debug, FOSS, GMS, QA, stage and release variants. Do not assume all variants are protected.
**Fix direction:** never silently persist plaintext credentials. Use explicit non-secret test storage only in test fixtures; production-like builds must fail closed with a user-visible recovery path. Verify migrations of existing legacy encrypted values.

### VGA-07 — Unexpected Google login route after reconnect remains unproven
**Priority:** P2 investigation  
**Evidence:** Owner-reported behavior; route trigger not confirmed.
**Path:** `YouTubeLoginScreen.kt` defines Google ServiceLogin URL and loads it when the screen is composed.
- The login page is only loaded by this screen; the inspected code does not prove that a network reconnect independently navigates there.
- Activity/process restoration or a retained navigation route is a hypothesis, not a confirmed root cause.
**Trace next:** navigation back stack, Activity recreation, process restore, Compose destination restoration, deep links, offline/online transitions and every entry to YouTubeLoginScreen. Add lifecycle/navigation tests. Do not conflate YouTube Google cookies with Clerk Guardian identity.

### VGA-08 — WebView cookie cleanup race
**Priority:** P2 investigation  
**Evidence:** Previously source-reported; revalidate exact current cleanup call sites and callbacks before patching.
- Async `CookieManager.removeAllCookies()` and `flush()` may not be awaited by cleanup flows. This can race with a subsequent login or provider session read.
**Trace next:** enumerate all cookie clear/write/flush call sites, callbacks, WebView destruction, account switch and sign-out flows. Await callback completion with cancellation-safe bounded timeout; test on device.

### INFRA-01 — Production origin validation does not reject the newer stage-sync origin
**Priority:** P1 deployment-isolation defect  
**Evidence:** Source-confirmed.  
**Paths:** `guardian/production_factory.py` lines 38–42; `guardian/test_production_factory.py` lines 51–52; `app/build.gradle.kts` stage origin around line 221.
- Production `_origin()` blocks the older `void-guardian-v2-stage.onrender.com` and business-stage origin but not `void-guardian-v2-stage-sync.onrender.com`.
- Existing test checks only the old stage account origin.
- A production origin misconfiguration could therefore point to the newer staging service without this guard rejecting it.
**Fix direction:** maintain a complete explicit non-production origin denylist/allowlist and test every known staging origin plus lookalike/port/path/userinfo cases. Do not change production configuration as part of the source fix.

### INFRA-02 — Staging/production schema and deployment state is not proven current
**Priority:** P1 environment gate  
**Evidence:** Environment-unverified; QA doc is stale.  
**Paths:** `VOID_MUSIC_TWO_DEVICE_SYNC_QA.md` lines 10–16; `guardian/deploy/README-account-profile-sync.md`.
- QA checklist says live staging/production did not contain `account_profile_v2` as of 2026-12-05.
- Deployment README says profile API alone does not complete Android sync and requires reviewed staging migration, grants, backend deploy and phone-to-PC/PC-to-phone tests.
- PR #9 says no migration or Render deployment occurred.
**Required:** read-only recheck live Render deployed SHAs and Neon schema/grants; do not infer current state from stale docs. No migrations/deployments without separate explicit owner approval.

### QA-01 — No physical two-device acceptance evidence
**Priority:** P1 test gap  
**Evidence:** PR #9 QA checklist exists, but no completed owner/device evidence supplied.
- The intended acceptance requires phone + second Android installation, same test account, no logout of Device A, cloud restore, bidirectional history, exact totals, conflicts, offline recovery and cloud clear behavior.
- A successful Android build does not prove this.
**Required:** execute the documented matrix using a dedicated synthetic QA account and record device/build/service SHAs. Do not use personal listening data or production.

### QA-02 — PostgreSQL integration suite is skipped in historical CI
**Priority:** P1 test gap  
**Evidence:** Historical PR #9 backend workflow: 602 passed, 14 skipped.
- The 14 PostgreSQL tests were skipped because the workflow environment did not provision local PostgreSQL.
- Unit tests against SQLite/fakes do not replace Postgres transaction, schema, grants, concurrency and migration verification.
**Required:** run real PostgreSQL integration tests against a disposable/staging-like database and capture exact pass/fail/skip counts. Do not claim the DB suite passed while skipped.

### QA-03 — Profile synchronization concurrency coverage is insufficient
**Priority:** P1 test gap  
**Evidence:** Test inventory/source review.
- `ProfileNameSyncPolicyTest` covers pure decisions, Unicode validation and revision conflicts.
- It does not prove the actual DataStore concurrent edit vs network completion race is safe.
**Required:** deterministic test with a controllable network barrier and concurrent DataStore edit; assert new edit remains pending and is not overwritten.

### QA-04 — History worker error/consent state machine lacks direct coverage
**Priority:** P1 test gap  
**Evidence:** Integration tree contains consent and policy tests, but no dedicated test for `GuardianHistoryAutoSync` worker's IOException/401/403/409/429/5xx/cancellation paths was found in the inspected test inventory.
**Required:** state-machine tests with persisted consent and retry/review outcomes.

## 4. Confirmed product-scope gaps / not-yet-verified domains

These are not automatically code defects. They are acceptance gaps and must be audited before project completion:

1. Full account data matrix: account profile, avatar, favourites, playlist CRUD/order/deletion, library albums/artists, history, listening-time totals/play counts, supported settings. Explicitly classify each as cloud, local-only, provider-owned, consent-gated or unsupported.
2. Owner's original missing phone profile name, listening hours, history and playlists on second device: owner-reported; verify each separately. Do not assume a profile-name endpoint means the whole account is synced.
3. Cloud clear vs empty local state vs never-backed-up vs offline vs unauthorized must remain distinct; no stale-device resurrection.
4. History bounds and idempotency: 250-event batches, 100 metadata lookups, 5,000-event maximum, tuple dedupe, no silent truncation; verify real Postgres behavior.
5. Provider auth/import: YouTube Music, Spotify, Apple Music, Tidal and any provider actually shipped. Owner previously reported Spotify playlist 403 and fallback issues; these need current source/provider/API reproduction rather than assumed root cause.
6. Playback engine: buffering, network reconnect, queue, seek, repeat/shuffle, audio focus, Bluetooth/headset, media session, lockscreen, foreground service and background recovery.
7. Download/offline/local media behavior and permission handling.
8. Lyrics/artwork, caching, malformed/missing artwork and performance.
9. Profile image cloud policy (historically VM-07 local-only) needs explicit product decision.
10. Search/discovery, pagination, cancellation, stale results and provider rate limits.
11. UI/UX and accessibility across screens, devices, font scales, TalkBack, touch targets, reduced motion, animations and haptics. Full redesign remains post-stability Phase 8.
12. Privacy/security: account deletion/export/retention, logs, credential storage, Keystore recovery, permissions and provider-token isolation.
13. Release engineering: package/application ID continuity, signing continuity, update channel, QA vs release artifact, provenance, rollback, licensing and upstream attribution.
14. Android version/OEM compatibility, build variants, native libraries/ABI packaging, startup, memory, battery and performance.

## 5. CI, repository and workflow observations

- Integration tree: 3,562 Git tree entries, non-truncated Git tree.
- Default branch: `main`; do not confuse with custom integration base/head.
- PR #9: open, draft, 67 commits, 25 changed files, head `8f07acdd642fcdbc7bc63008b815d52ce5d2478a`, base `690f4ec4d5768807ab04e84766fbeedc6493d399`.
- PRs #1–#9 were all open/draft at the check. Their scopes include branding/update channel, empty-device snapshot guard, Clerk display name, profile revision sync, profile editor, append-only history writes, opt-in automatic history sync, extended history safeguard and combined QA.
- Historical PR #9 backend CI: 602 passed, 14 PostgreSQL skipped.
- Historical PR #9 Android QA: success; QA-only build and Kotlin unit test task succeeded. Artifact was named `void-guardian-v2-qa-apk-not-release`.
- No fresh workflow run for the integration SHA was found in the push event query. PR event runs are dated 2026-12-06. Re-run tests on the current candidate branch after any patch.
- The integration PR body explicitly states no Neon migration, Render deployment or production data change.

## 6. Recommended execution order

### Phase A — Source-of-truth recovery
1. Obtain owner's latest source ZIP and D-2 backup ZIP.
2. Compare ZIP/backup against integration branch and base branch; produce file-level diff and identify uncommitted local-only work.
3. Confirm PR #1–#9 states, dependencies, merge bases, current branch SHAs and latest CI.
4. Do not overwrite D-2 or merge PRs during reconciliation.

### Phase B — Authentication and Guardian
1. Fix state distinction and grace behavior for transient Clerk startup/session gaps.
2. Separate challenge expiry/proof errors from membership/device revocation.
3. Return typed backend error codes and parse them safely on Android.
4. Investigate owner-reported long-inactivity logout and prove whether Clerk, Guardian or local navigation is responsible.
5. Add lifecycle, expiry, offline and second-device tests.

### Phase C — Profile and cloud data integrity
1. Implement DataStore edit-generation compare-and-write.
2. Preserve conflict metadata through ordinary saves.
3. Reconcile D-2 restore logic.
4. Verify empty-device snapshot protection and account binding.
5. Build a complete data-type sync matrix; add only owner-approved data types.
6. Add Postgres integration tests and deterministic two-device tests.

### Phase D — History worker and provider reliability
1. Correct 403 consent clearing after typed error classification.
2. Add worker state-machine tests.
3. Stage and validate YouTube credentials before commit; rollback on failure.
4. Audit SecretVault failure recovery and variant-specific plaintext fallback.
5. Trace cookie lifecycle and unexpected login route restoration.
6. Reproduce Spotify 403 and music fallback issues using safe test accounts and current API responses.

### Phase E — Backend and environment
1. Fix production origin guard and tests.
2. Read-only audit Render service deployed commits, start commands, env key names (never values), Neon schema/grants and stage/prod separation.
3. Apply migrations/deploy only with separate explicit approval.
4. Complete staging smoke and two-device matrix.

### Phase F — Full regression and handoff
1. Run Python unit suite, real PostgreSQL integration suite, Android unit tests, all required build variants, lint/static checks and native ABI packaging checks.
2. Run physical two-device and provider/playback regression tests.
3. Record exact SHA, test run links, pass/fail/skip counts and unresolved risks.
4. Update the master handoff and this audit report.
5. Only after functional stability proceed to the approved UI/UX, logo, app name, colour/theme, touch feedback and motion redesign phase.

## 7. Non-negotiable safety and scope controls

- This audit did not edit app/backend source, apply SQL, deploy Render, change Neon, touch production, merge PRs, publish artifacts or change signing/secrets.
- Do not ask for or paste credentials, Clerk tokens, cookies, signing keys, private keys or production environment files.
- Do not clear app data, uninstall, reset account state or revoke devices as a debugging shortcut.
- Do not weaken session/device binding, proof verification, membership, expiry or cryptographic lease rules to hide logout symptoms.
- Do not mark a finding fixed after code edit or compilation alone.
- Preserve GPL-3.0 and all upstream Mochy/ViviMusic/Metrolist/third-party credits.
- Hermes is not part of the VOID Music workflow. ChatGPT remains primary coordinator; the next ChatGPT account is to read the handoff/report and inspect current source before continuing.
- Production changes, migrations, merge, release signing/publication and distribution each require separate owner approval.

## 8. Next account bootstrap

1. Read `docs/VOID_MUSIC_MASTER_HANDOFF.md` completely.
2. Read this report completely.
3. Check current default branch, all relevant feature refs and PR #9 exact head/base SHAs; do not assume the report is still current.
4. Ask for/inspect the owner's D-2 ZIP and backup before touching restore code.
5. Start with Phase A, read-only reconciliation. Produce a refreshed issue table with status, evidence, exact source lines, tests and next action.
6. Wait for the owner to authorize implementation after the source-of-truth reconciliation is complete.


## 9. Second-pass repository and subsystem audit — 2026-12-30

This pass extended the source review into repository ancestry, CI wiring, Spotify import fallback, WebView session cleanup and playback recovery. It remains read-only. No application source, SQL, deployment, release or production configuration was changed.

### REPO-01 — Integration branch is not a direct descendant of the default branch

**Priority:** P1 integration/recovery gate  
**Evidence:** GitHub compare API and branch metadata, rechecked 2026-12-30.

- Default `main`: `5edfcfb808de8311f105b30d29208f0351a72ccb`.
- PR #9 integration head: `8f07acdd642fcdbc7bc63008b815d52ce5d2478a`.
- PR #9 base: `feat/account-profile-sync-backend-20261205` at `690f4ec4d5768807ab04e84766fbeedc6493d399`.
- The intended PR #9 base-to-head comparison is cleanly **67 commits ahead, 0 behind**, with 25 changed files.
- Comparing integration head directly to `main` returns **diverged: 939 commits ahead and 128 behind**. This is a different ancestry relationship and must not be mistaken for PR #9's own base relationship.
- The integration head is not a safe direct merge target for `main`. Any future consolidation requires a deliberate merge-base/file-diff review and the owner's approval; do not rebase, merge or force-update refs during the audit.
- Both `main` and the integration branch report branch protection disabled. PR #9 has no submitted reviews and no inline review threads in the current GitHub response.

**Next:** preserve the intended feature-branch chain, compare each stacked PR against its declared base, and decide separately how/when the feature chain is reconciled with the default branch. Add branch protection and review requirements only with owner approval.

### CI-05 — Extended-library PostgreSQL tests are not included in the dedicated PostgreSQL workflow

**Priority:** P1 database-integrity test gap  
**Evidence:** Source-confirmed workflow/test wiring.

- `.github/workflows/void-guardian-postgres.yml` triggers only on pushes to branch `test` or manual `workflow_dispatch`; it has no `pull_request` trigger for PR #9.
- That workflow sets `VOID_GUARDIAN_POSTGRES_TEST_URL` and runs only `python -m unittest guardian.test_postgres_store -v`.
- `guardian/test_extended_postgres_v4.py` is gated by a different variable, `VOID_GUARDIAN_V2_LOCAL_TEST_URL`, and exercises `ExtendedLibraryStore` through the disposable PostgreSQL identity adapter.
- The dedicated workflow therefore does not execute the extended-library PostgreSQL tests and is not automatically run for PR #9.
- The historical PR #9 backend workflow reports 602 passed and 14 PostgreSQL tests skipped. That result is not a PostgreSQL pass.

**Required:** provision an isolated disposable PostgreSQL service for pull requests; explicitly map the correct test URL; run both the access-store and extended-library PostgreSQL modules; include append-only union, duplicate replay, history clear, overflow, transaction rollback, CAS and concurrent writers. Never point CI fixtures at Neon, staging or production.

### PROV-01 — Spotify web-player fallback is not used after a successful connection if a later playlist query fails

**Priority:** P1 investigation / P2 source reliability gap  
**Evidence:** Source-confirmed fallback structure; owner-reported Spotify playlist 403; exact runtime cause not proven.  
**Paths:** `app/src/main/kotlin/com/mochyy/mochymusic/importer/account/SpotifyAccount.kt` (around lines 35–40 and 450–505); `AccountHttp.kt` (around lines 64–85).

- `SpotifyConnector.connect()` returns the `SpotifyWebPlayerLibrary` immediately when `SpotifyWebPlayer.connect(credentials)` succeeds.
- In `SpotifyWebPlayerLibrary.playlists()` and `tracks()`, the Web API fallback is selected when a matching web-player query is absent. If the query exists but `client.run(...)` later fails, that failure propagates; the fallback is not attempted.
- `AccountHttp.getJson()` converts HTTP 403 into a generic `AccountImportException` message and does not parse a bounded provider error body/code.
- This structure can explain why a web-player session that initially connects may still fail during playlist enumeration or track retrieval without switching to the Web API. It does **not** prove that this is the cause of the owner's specific 403; insufficient scope, private playlist access, provider policy or endpoint changes remain possible.

**Required:** reproduce with a synthetic account; record only redacted status/error codes; distinguish authentication, permission, private-resource, rate-limit and unsupported-endpoint failures. Add a deliberate fallback policy for errors where fallback is valid. Do not turn a true permission denial into a misleading successful empty playlist.

### WEB-01 — WebView sign-out does not await cookie-expiry callbacks

**Priority:** P2 investigation  
**Evidence:** Source-confirmed implementation; stale-session reproduction pending.  
**Path:** `app/src/main/kotlin/com/mochyy/mochymusic/ui/screens/settings/importsync/CaptureWebView.kt`, `clearWebSession()` around lines 513–528.

- The cleanup enumerates cookie names returned by `CookieManager.getCookie(origin)`, schedules expiry writes for host-only and parent-domain cookies at `Path=/`, deletes the origin's WebStorage and then calls `flush()`.
- The `setCookie` calls do not supply or await completion callbacks. The caller therefore has no explicit completion barrier before a subsequent sign-in/session read.
- Cookie names scoped to other paths/domains may not be represented by the origin-level cookie string; this needs device-level verification rather than an assumption that all provider cookies are cleared.

**Required:** trace every `clearWebSession()` caller and subsequent WebView creation; test path/domain-scoped cookies, callback ordering, WebStorage deletion and immediate account switching on supported Android/WebView versions. Implement cancellation-safe completion only after proving the current race and preserving unrelated provider sessions.

### PLAY-01 — Playback network recovery and provider switching lack integration-level regression evidence

**Priority:** P2 test gap  
**Evidence:** Source/test inventory; no runtime defect confirmed.  
**Paths:** `app/src/main/kotlin/com/mochyy/mochymusic/playback/MusicService.kt` (around lines 1851–1900); `NetworkRecoveryPolicy.kt`; `NetworkRecoveryPolicyTest.kt`; `ProviderSwitch.kt`.

- `MusicService.waitOnNetworkError()` uses a bounded exponential delay (3 seconds increasing to a 30-second cap), remembers the current media ID and retries only after connectivity is reported.
- `triggerRetry()` checks that the same requested track is still current, Guardian authorization remains valid and playback is still requested before preparing the player.
- Existing `NetworkRecoveryPolicyTest` tests the pure policy functions; it does not exercise the service's connectivity observer, retry job, player state, stream URL refresh, queue transitions or process/service lifecycle.
- No dedicated `ProviderSwitch` unit test was present in the inspected test tree. Provider-switch cancellation, song-change-during-resolution, timeout, failed-resolution resume and stale-route behavior need direct tests.
- The reported Google login route appearing after network reconnection remains a separate navigation/session-restoration investigation (VGA-07); no inspected playback code proves that reconnect itself opens the Google login screen.

**Required:** deterministic tests with fake connectivity and player/resolver hosts for offline→online, repeated disconnect, changed track, paused playback, expired authorization, URL refresh, retry exhaustion, cancellation, service recreation and local-media bypass. Add a navigation/process-restoration test for the reported unexpected Google login route.

### WEB-02 — Provider import error detail is too coarse for diagnosing HTTP 403

**Priority:** P2 diagnostics gap  
**Evidence:** Source-confirmed.  
**Path:** `app/src/main/kotlin/com/mochyy/mochymusic/importer/account/AccountHttp.kt` around lines 64–85.

The shared importer maps 403 to a generic “won't share this one” message and discards the provider response body. This is safe from leaking raw provider responses to the UI, but insufficient to distinguish missing scopes, private-resource access, endpoint deprecation and policy denials. Add a bounded, allowlisted error-code parser with redaction and tests; never log access tokens, cookies or raw response bodies.

### 9.1 Current PR and CI state recheck

- PRs #1–#9 are all still open, draft and unmerged.
- PR #9 remains 67 commits ahead of its declared base and 0 behind; it has 25 changed files.
- PR #9 has no review submissions or inline review threads returned by GitHub.
- PR #9 backend run `47670794113` and Android QA run `47670794178` remain historical 2026-12-06 successes. The backend run skipped 14 PostgreSQL tests; the Android artifact is QA-only and not a release APK.
- No push-event workflow run was returned for the integration head SHA.
- The recursive integration tree contains 3,562 entries and was not truncated. This count is Git tree entries, not a count of source files manually reviewed.

### 9.2 Audit coverage and explicit limits

The second pass directly inspected selected Guardian, profile, history worker, SecretVault, YouTube login, WebView cleanup, Spotify importer, playback recovery, CI workflow and PostgreSQL test files. It also enumerated the recursive tree and Android test inventory. It did **not** inspect every one of the 3,562 entries line by line, run the app, execute CI, query live Render/Neon/Clerk services, or reproduce provider and device behaviors. All untested product domains in §4 remain open until evidence is collected.

### 9.3 Latest owner instruction and implementation gate

The owner's latest instruction is to continue the audit and update the repository handoff documents; the owner will ask for the new-account handoff prompt later. Do not interrupt the audit by asking what to send now. This instruction does not authorize application-code changes, PR merges, production changes or database migrations. The D-2 ZIP and backup are still not supplied or reconciled. Preserve the earlier requirement to reconcile those local sources before touching profile-restore code, and wait for the owner's explicit implementation-start instruction before changing application source.


### DB-01 — Room schema/migration regression coverage is insufficient

**Priority:** P1 data-preservation test gap  
**Evidence:** Source/test inventory.

- `MusicDatabase.kt` declares schema version 45 and `exportSchema = false`; no Room schema snapshots are exported from this database declaration.
- The inspected migration registry contains the explicit edges `1→2`, `21→24`, `22→24`, `24→25`, and `35→36→37→38→39→40→41→42→43→44→45`.
- The inspected Android test tree contained `AccountDatabasePlanTest` and `AlbumOrderTest`, but no dedicated Room migration test covering the full upgrade chain and preservation of real table contents.
- The existence of pure database-plan tests does not prove Room can migrate a user's installed database.

**Required:** add synthetic on-disk Room fixtures for every supported historical starting version, migrate to v45, and assert row counts, foreign keys, indexes, playlist order, history, profile-related data and downloads metadata are preserved. Decide whether schema snapshots should be enabled. Do not test with user or production database files.

### DB-02 — Non-protected builds can use destructive fallback when no migration path exists

**Priority:** P1 upgrade/data-loss risk; affected upgrade paths need product-history verification  
**Evidence:** Source-confirmed fallback configuration; affected installed versions not yet established.  
**Paths:** `app/src/main/kotlin/com/mochyy/mochymusic/db/MusicDatabase.kt` around lines 118–175 and 201–220; `AccountDatabasePlan.kt`.

- `AccountDatabasePlan.existing(..., protected = false, ...)` sets `allowDestructiveMigration = true`.
- `InternalDatabase.open()` enables `fallbackToDestructiveMigration(dropAllTables = true)` when that plan allows it and V2 enforcement is off.
- The current migration registry has no explicit path from every integer schema version to v45 (for example, the visible edge list does not contain a path from 2 to 21 or from 25 to 35).
- Room may therefore take the destructive fallback for an installed database whose version is outside the supported migration graph. This is not proof that a currently supported user upgrade is affected; the supported historical-version matrix has not yet been reconciled.
- Protected V2 builds disable destructive fallback, which is the safer behavior for the protected data path.

**Required:** enumerate the database versions shipped in supported APKs, prove every supported upgrade has a non-destructive path, and test unsupported versions explicitly. Do not silently accept a destructive reset for a user-facing upgrade. If a destructive reset is intentionally permitted for a development-only variant, make the variant boundary and warning explicit.

### CANCEL-01 — Broad `runCatching` wrappers can swallow coroutine cancellation in backup/provider paths

**Priority:** P2 coroutine lifecycle and backup-retention integrity  
**Evidence:** Source-confirmed suspend-call wrapping; runtime impact not yet reproduced.  
**Paths:** `app/src/main/kotlin/com/mochyy/mochymusic/backup/CloudBackupManager.kt` around lines 68–74 and 207–213; `app/src/main/kotlin/com/mochyy/mochymusic/playback/ProviderSwitch.kt` around lines 75–84.

- `CloudBackupManager.backups()` wraps a suspend cloud list call in `runCatching`, so a `CancellationException` is converted into a failed `Result` instead of being rethrown.
- `trimOld()` wraps suspend cloud listing and each suspend delete in broad `runCatching` blocks. Cancellation during retention cleanup can be treated as an ordinary hiccup rather than terminating the cleanup coroutine.
- `ProviderSwitch.force()` similarly wraps the suspend provider resolver in `runCatching`; cancellation and non-recoverable `Throwable` subclasses are logged as ordinary provider failures. A later delay is cancellable, but the catch itself does not preserve cancellation semantics.
- In contrast, the main backup and restore operations explicitly catch and rethrow `CancellationException`; retain that behavior.

**Required:** explicitly rethrow `CancellationException` at suspend boundaries; catch only expected recoverable exceptions; never convert JVM `Error` into an ordinary provider failure. Add cancellation tests for backup listing, retention cleanup, provider resolution and job replacement. Verify cancellation cannot cause unintended backup deletion or stale playback state changes.


### SYNC-01 — Base favorites/playlists backup is upload-only after consent; second-device restore is explicit/manual

**Priority:** P1 product requirement gap / likely explanation for an empty fresh device when restore was not run  
**Evidence:** Source-confirmed; whether the owner already completed manual restore on the affected PC is unknown.  
**Paths:** `GuardianAutomaticSync.kt`; `CloudSyncCoordinator.kt`; `GuardianQaCloud.kt`; `GuardianAccountQaScreen.kt`.

- `GuardianAutomaticSync` performs an automatic background pass after consent; its interface exposes prepare/upload passes, not a restore operation.
- `CloudSyncCoordinator` explicitly documents “No automatic retry, restore, delete, or first upload.”
- `GuardianQaCloud` has separate, explicit `previewRestore()`, `restoreAccountLibrary()` and `confirmRestore()` operations.
- `GuardianAccountQaScreen` exposes a separate **Restore my saved library** action. Sign-in/device linking alone does not automatically restore favorites and independent playlists onto a new device.
- `prepareAutomatic()` also requires the existing local and remote metadata digests to match before enabling ongoing sync. A new empty device must restore first; otherwise it cannot safely enable the same automatic backup path.
- This can explain an empty second device if manual restore was never completed. It does not explain a failed manual restore or a phone session being revoked; those remain separate investigations.

**Required:** define the intended UX contract. If the product requirement is seamless two-way sync, implement a safe post-link restore proposal with explicit preview/consent and account/owner checks; do not silently overwrite local data. Add phone→PC and PC→phone tests for first link, empty local device, partially populated local device, repeated restore and conflict cases.

### SYNC-02 — Extended albums/artists restore is manual; history has a separate per-device opt-in

**Priority:** P1 product requirement/consent gap  
**Evidence:** Source-confirmed behavior.

- `GuardianExtendedAutoSync` is documented as an independent album/artist backup and explicitly states “no automatic restore” and “no history upload.”
- Extended album/artist restoration is a separate reviewed flow in `GuardianExtendedLibraryControls` / `GuardianExtendedLibraryCloud`.
- Listening history uses `GuardianHistoryAutoSync`, requires a previously reviewed manual history backup, and requires explicit per-device consent. Its background pass appends local events and restores missing cloud events in bounded batches.
- Therefore, enabling base favorites/playlist backup does not enable album/artist/history synchronization. Each category has separate controls, baseline and consent.

**Required:** present a clear per-category sync status and first-device/second-device onboarding explanation. Test that consent on Device A does not silently enable it on Device B, and that history clear/changed cloud state pauses automatic history sync until a new reviewed backup and consent.

### SYNC-03 — The base cloud library is a limited metadata snapshot, not the entire local music library

**Priority:** P1 scope/expectation gap  
**Evidence:** Source-confirmed.  
**Path:** `app/src/main/kotlin/com/mochyy/mochymusic/guardian/GuardianCloudSnapshot.kt` and `CloudMetadata.kt`.

The base snapshot contains eligible favorite song IDs and independent editable playlists (playlist ID, name and ordered track IDs), plus a small preferences map. The capture query selects playlists with `bookmarkedAt IS NOT NULL` and `isEditable = 1`; provider-managed playlists are excluded. Local/private/uploaded tracks and nonconforming IDs are excluded. The schema caps favorites at 1,000, playlists at 100 and tracks per playlist at 1,000. It does not upload audio bytes, downloads, local paths, provider tokens or a complete provider-managed library.

**Required:** inventory the user's actual missing playlists by type (independent editable vs provider-managed/imported vs liked/downloaded/system lists). Do not call a playlist “synced” unless its category is supported and it appears in the remote snapshot. If broader playlist sync is a requirement, design a separate supported mapping and preserve provider ownership semantics.

### SYNC-04 — Theme is accepted by the cloud metadata schema but is not part of the explicit playback-preference capture/restore flow

**Priority:** P2 settings-sync completeness gap  
**Evidence:** Source-confirmed.  
**Paths:** `CloudMetadata.kt`; `GuardianCloudSnapshot.kt`; `GuardianPlaybackPreferences.kt`; `GuardianQaCloud.kt`.

- `CloudMetadata` and `GuardianCloudSnapshot` accept a `theme` field.
- `GuardianPlaybackPreferences.Saved` captures only repeat mode and shuffle.
- The explicit preference backup/restore flow captures and writes repeat/shuffle while preserving any remote theme value; it does not capture or apply the local theme.
- The initial first-library backup path calls `GuardianCloudSnapshot.capture()` without a theme/repeat/shuffle map.

**Required:** decide whether theme is in scope. If yes, add an explicit theme preference adapter and tests for system/light/dark capture, compare, restore and local override. If no, remove or clearly mark the unsupported schema field and update user-facing wording. Do not imply all settings sync.



### VGA-12 — HTTP 403 (and base-sync 401) can erase persisted consent in every automatic sync lane

**Priority:** P1 cross-device sync reliability / consent preservation  
**Evidence:** Source-confirmed state transitions; physical reproduction pending.  
**Paths:** `GuardianAutomaticSync.kt`; `GuardianExtendedAutoSync.kt`; `GuardianHistoryAutoSync.kt`; `GuardianSyncConsent.kt`; `guardian/account_api_v2.py`.

- Base library sync (`GuardianAutomaticSync`) treats only `IOException`, HTTP 429 and 5xx as retryable. Other request failures, including 401 and 403, call its `onReview` callback; the runtime callback clears the persisted base-sync consent record.
- Extended album/artist sync (`GuardianExtendedAutoSync`) treats `IOException`, 401, 429 and 5xx as retryable, but 403 is non-retryable and clears persisted extended-sync consent.
- Listening-history sync (`GuardianHistoryAutoSync`) has the same 401/429/5xx retry list; 403 clears persisted history consent.
- The backend adapter currently maps both `AccessDenied` (including invalid/expired challenge cases) and `MembershipDenied` to the same HTTP 403 `access_denied` response. The client cannot distinguish a transient challenge/proof failure from an authoritative membership/device denial.
- Consequently, a challenge-related 403 can force the user to repeat consent in any of the three sync lanes. Base sync may also clear consent on 401. This is broader than VGA-11, which first identified the history lane.

**Required:** introduce typed protocol error codes and one shared retry/review/revoke policy across all sync lanes. Preserve consent on transient/unknown challenge failures; pause and surface a clear review state where authorization is uncertain; clear consent only for an explicit user opt-out or a verified policy/security event. Add deterministic worker-state tests for 400/401/403/409/426/429/5xx, cancellation, account switch and explicit disable. Do not weaken the Guardian fail-closed authorization checks.

### QA-06 — Cloud adapter and real Room/DataStore restore paths lack direct integration tests

**Priority:** P1 cross-device data integrity test gap  
**Evidence:** Recursive Android test inventory at integration SHA `8f07acdd642fcdbc7bc63008b815d52ce5d2478a`.

The inspected test inventory contains pure policy/normalizer tests such as `CloudRemoteDataTest`, `CloudLibraryChangeTest`, `AutomaticSyncPolicyTest`, `ExtendedHistorySyncPolicyTest` and `ExtendedLibraryRestorePlanTest`, plus `GuardianAutomaticSyncConsentTest`. It did not contain dedicated adapter/Room integration tests for `GuardianQaCloud`, `GuardianCloudSnapshot`, `GuardianExtendedLibraryRestore`, or direct state-machine tests for all three automatic-sync workers. Pure policy tests do not prove the actual DataStore, Room transaction, HTTP adapter, owner binding or cancellation behavior.

**Required:** add isolated fake-server and on-disk Room/DataStore tests for first backup, restore preview/apply, compare-and-swap, repeated restore, partial local state, owner/account mismatch, empty snapshot protection, cloud clear, consent persistence, bounded history restore and concurrent local edits. Never use live accounts or production data in fixtures.


### DEVICE-01 — Recovery intentionally revokes other devices; ordinary second-device enrollment must use add-device

**Priority:** P1 investigation of the reported phone logout  
**Evidence:** Source-confirmed protocol semantics and UI warning; the action used during the owner's earlier PC login is unknown.  
**Paths:** `guardian/account_protocol_v2.py`; `guardian/external_identity_store.py`; `GuardianAccountQaScreen.kt`; `guardian/test_account_protocol_v2.py`.

- The `add_device` action calls `register_device()`. Its implementation adds the verified device to the linked account and explicitly does not revoke any existing device.
- The `recover` action calls `recover_linked()`. Its transaction sets `revoked_at` on every currently active device except the new device, updates the primary device and rotates the recovery secret.
- The account screen exposes separate **Link this device** and **Recover existing account** paths and warns that recovery revokes online authorization on other devices.
- The backend test `test_verified_sign_in_links_second_device_without_recovery` verifies the first device remains authorized after add-device. The recovery test verifies the previous device becomes unauthorized.
- If the PC flow used **Recover existing account** or the `recover` protocol action, the phone being logged out is expected behavior, not an unexplained sync defect. If the PC flow used **Link this device** and the phone was still revoked, that is a separate P1 defect requiring request/action evidence.

**Required:** inspect the exact Android/PC onboarding route and the action name sent during second-device setup. Ordinary second-device setup must call `add_device`, never `recover`. Add UI automation or protocol integration coverage for both paths and verify the phone remains authorized after link. Recovery must remain an explicit, high-friction account-recovery action with a clear revocation warning.



### AUTH-02 — A transient/unknown Clerk session state can trigger a hard lock and delete the cached lease

**Priority:** P1; strongest source-level match for the reported unexpected login after reconnect  
**Evidence:** End-to-end source path confirmed; the exact transient Clerk state on the owner's device remains unobserved.  
**Paths:** `MainActivity.kt` around lines 485–500; `GuardianGate.kt`; `GuardianV2Runtime.kt` around lines 45–52 and 260–280; `GuardianLeaseCache.kt`; `ClerkQaBridge.kt`.

**Observed code path:**

1. `MainActivity.onCreate()` calls `GuardianGate.redirectIfLocked()` and starts `GuardianGate.watch()` while the activity is STARTED.
2. `GuardianV2Runtime.current(binding)` returns false unless Clerk is initialized and both current user ID and session ID exactly match the in-memory binding.
3. `GuardianV2Runtime.allowed()` converts any false check or exception into `false`; it does not represent “session restoring/unknown” separately from “authoritatively signed out/revoked.”
4. `GuardianGate.watch()` immediately calls `GuardianV2Runtime.clearIfLocked()` when `isAllowed()` is false.
5. `clearIfLocked()` calls `revokeLocked()`, which nulls the binding, revokes the work epoch and calls `GuardianLeaseCache.clear()` (deleting the encrypted, session-bound lease file). It then disables the sync workers.
6. The gate redirects to `ClerkQaActivity`. `ClerkQaAuthScreen` shows the sign-in UI whenever the Clerk user or active session is null.
7. The returning-user restore path calls `GuardianLeaseCache.restoreAccount(subject, session)`, which requires the exact cached account, subject, session and install timestamp. If the gate already deleted the cache, local restore cannot succeed; a fresh online authorization is required.

This sequence can produce the reported symptom: an unexpected account login screen after a transient session-state gap, followed by failure of the cached ownership-restore path. It is not yet proof that the network reconnect on the owner's device caused the Clerk state gap. The separate fresh-authorization path may still recover if the server and Keystore are healthy.

**Important inconsistency:** `GuardianGate.watch()` documents that temporary errors preserve the receipt, but a transient null/mismatched Clerk user/session or a cache-read failure is converted to `allowed = false` and can reach destructive `clearIfLocked()`. The current code does not distinguish an authoritative server revocation from a temporarily unavailable local identity/session state.

**Required:** introduce explicit states such as `INITIALIZING`, `SESSION_RESTORING`, `AUTHORIZED`, `UNAUTHORIZED`, `LEASE_EXPIRED` and `REVOKED`. Lock playback immediately when authorization is uncertain, but preserve the encrypted cache and binding metadata during a bounded initialization/refresh grace period. Delete the cache only after a verified authoritative revocation, explicit sign-out, account change or other defined security event. Keep all playback fail-closed. Add deterministic tests for network loss/reconnect, Clerk user/session flow null transitions, token refresh, session-ID rotation, process death, app foreground/background, cache I/O/Keystore failure and explicit revocation.



### NAV-01 — Two distinct Google sign-in routes must not be conflated

**Priority:** P2 investigation / diagnostic requirement  
**Evidence:** Source-confirmed navigation entry points; owner-reported screen identity is not yet known.

- The Guardian/Clerk account activity is opened by the enforced `GuardianGate` path when MainActivity determines the account is locked. Its Clerk auth UI appears when the Clerk user or active session is null. This is the path connected to AUTH-02.
- The YouTube Music provider login screen is a different destination. `AccountImportScreen` navigates to `YouTubeLoginRoute` from an explicit sign-in/switch-account action. During first-run setup, `SetupWizardScreen` can open the provider browser after a delay when the wizard is already on `ProviderSetup` and the import session is in `SigningIn` or `NeedsYouTubeSignIn`.
- No direct connectivity callback that navigates from the normal playback screen to `YouTubeLoginRoute` was found in the inspected MainActivity/navigation paths.

**Required:** classify the exact reported screen (Clerk account auth vs YouTube Music provider auth) using a screenshot or sanitized route/state logs during QA. Test activity recreation, setup-wizard restoration and offline→online transitions. Do not merge the two auth/session lifecycles or clear YouTube cookies when repairing Guardian account state.

### QA-07 — Guardian gate, session restoration and encrypted lease cache have no direct state-machine tests

**Priority:** P1 auth regression-test gap  
**Evidence:** Recursive Android test inventory at integration SHA `8f07acdd642fcdbc7bc63008b815d52ce5d2478a`.

The inspected test tree did not contain dedicated `GuardianGateTest`, `GuardianV2RuntimeTest` or `GuardianLeaseCacheTest` suites. Existing account/device-scope and lease-policy tests do not exercise the actual Android Keystore-backed cache, Clerk flow transitions, MainActivity redirect, or the destructive `clearIfLocked()` path.

**Required:** add a deterministic state-machine seam and Android instrumentation coverage for AUTH-02, including transient null user/session, token refresh, same-session restoration, changed session, app process recreation, corrupted/unreadable cache, Keystore failure, explicit sign-out, account switch and verified server revocation. Assert both access remains fail-closed and the cache is preserved or cleared only according to the defined state transition.
