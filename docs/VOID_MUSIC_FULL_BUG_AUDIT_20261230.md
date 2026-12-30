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
