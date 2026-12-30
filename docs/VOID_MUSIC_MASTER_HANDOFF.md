# VOID Music — Master Project Handoff (A–Z)

> **Purpose:** This is the canonical handoff for any AI assistant, developer, reviewer, or future session continuing VOID Music. Read this entire document before proposing changes. It records the project context, audited architecture, known defects, prior work, evidence limits, phase order, safety constraints, and acceptance criteria.
>
> **Last consolidated:** 2026-12-30  
> **Repository:** `voidcloit26-lab/Void-Music`  
> **Audited integration branch:** `feat/void-two-device-sync-integration-20261205`  
> **Audited integration HEAD:** `8f07acdd642fcdbc7bc63008b815d52ce5d2478a`  
> **Documentation branch:** `docs/void-music-master-handoff-20261226`  
> **Current implementation status:** Audit and documentation only. The 2026-12-30 refresh rechecked the live GitHub refs and selected source files; it did not change app/backend code, database state, deployments, releases, or production settings.

---

## 0. Instructions to the next AI — read first

You are joining an existing Android music application project. Do not treat this as a greenfield project.

1. Read this document completely before asking questions or changing code.
2. Treat the integration branch and SHA above as the last specifically audited remote snapshot, not automatically as the current source of truth. Fetch the latest branch/PR state and compare it before work.
3. The project owner wants a complete A–Z recovery and completion process in the phases below. ChatGPT is the primary architect/coordinator; Mercury 3, Claude, Cursor and Antigravity are supporting review resources. **Hermes is not part of this project workflow.**
4. Perform a read-only audit and source reconciliation before implementation. The owner previously developed a local D-2 atomic profile-restore change that is not present on the remote branches inspected. Do not recreate it from memory or overwrite it.
5. Do not make production changes, deploy, run database migrations, merge PRs, publish releases, change secrets, rotate keys, or enable production gates without separate explicit authorization.
6. Do not ask for credentials, API keys, signing keys, passwords, cookies, session tokens, private keys, or raw production environment files. Use synthetic test accounts and redacted evidence.
7. Do not clear app data, uninstall, reset account ownership, revoke devices, or erase local/cloud data as a debugging shortcut.
8. Never claim a test passed unless it was actually run against the current commit and its output was inspected. Clearly label historical test evidence.
9. Distinguish:
   - **Source-confirmed:** the code path is present and its behavior is established by inspection.
   - **Test-confirmed:** a relevant automated test actually passed.
   - **Staging-confirmed:** behavior was observed against the intended staging deployment.
   - **Device-confirmed:** behavior was reproduced/verified on physical Android installations.
   - **Hypothesis/unverified:** plausible explanation without reproduction.
10. Preserve existing UX, animations, navigation, playback behavior, and working features unless a change is required and agreed.
11. Prefer free/open-source tools and zero-cost verification. Do not install tools, alter the user's machine, or incur costs without permission.
12. Keep VOID Music isolated from the later VOID Discord bot and Roblox projects.
13. Work in small, reviewable commits. Before each implementation phase, state scope, invariants, affected files, tests, rollback approach, and risks.
14. No placeholders, fake implementations, swallowed exceptions, or broad catch blocks that hide failures. Preserve coroutine cancellation and account-boundary checks.
15. If source or infrastructure facts have changed, update this handoff with dates, exact SHAs, and evidence rather than silently relying on stale notes.

**Definition of done:** all P1 issues addressed, P2 issues resolved or explicitly accepted with rationale, fresh automated test evidence, PostgreSQL integration evidence, aligned staging deployment, physical two-device acceptance, and a reviewed release candidate. A green CI badge alone is not completion.

---

## 1. Product and architecture overview

VOID Music is an Android music application with a Kotlin/Jetpack Compose client and a Python Guardian backend. The product includes music playback and library features, editable profile identity, account/device authorization, cloud profile/library synchronization, listening-history synchronization, and YouTube Music sign-in/import functionality.

### Main technology areas

- **Android client:** Kotlin, Jetpack Compose, Android DataStore, Room/music database, coroutines, WebView for YouTube Music sign-in.
- **Guardian backend:** Python service under `guardian/`, account/device protocol, profile API, history/library API, staging and production entry points.
- **Authentication:** Clerk session identity is distinct from YouTube/Google provider cookies.
- **Cloud database:** Neon PostgreSQL, with separate staging and production projects/schemas.
- **Hosting:** Render staging and production services.
- **CI:** GitHub Actions for Android QA and backend test suites.
- **Domain/CDN:** Cloudflare has been considered for future dashboard/bot-domain use; it is not a prerequisite for fixing the current Android sync defects.

### Main repository

`voidcloit26-lab/Void-Music`

Relevant known branches:
- `feat/void-two-device-sync-integration-20261205` — combined Android/backend integration branch inspected for this handoff.
- `feat/account-profile-sync-backend-20261205` — PR #9 base branch.
- `feat/account-profile-sync-android-20261205` — separate Android profile-sync branch inspected earlier.
- `feat/clerk-profile-display-name-20261205` — another profile-related branch inspected earlier.
- `main`, `test`, and historical QA/feature branches also exist.

PR #9:
- Pull request: https://github.com/voidcloit26-lab/Void-Music/pull/9
- Title/intent: combined two-device sync integration.
- Last recorded state: open draft, not merged.
- Base SHA: `690f4ec4d5768807ab04e84766fbeedc6493d399`
- Head SHA: `8f07acdd642fcdbc7bc63008b815d52ce5d2478a`
- GitHub reported mergeable at the time checked; this is not release approval.

---

## 2. User-reported incidents and product requirements

### 2.1 Two-device account/profile synchronization failure

The owner has used the same Gmail/Clerk account on a phone and a PC/second installation. The phone had established profile information, listening history, playlists and listening-time data. A code-based login/link flow on the second installation caused the phone to be logged out, while the second installation displayed an empty profile/library state.

Expected product behavior:
- Both installations can remain linked to the same account, subject to the approved device policy.
- Account-owned profile and cloud library data are visible on both devices.
- An empty local device must not overwrite populated cloud data.
- Local-only data must not leak into another account.
- Profile conflicts must be surfaced for explicit user choice.
- Listening history must sync only with explicit per-device consent and must not silently repopulate cloud-cleared history.

### 2.2 Google/YouTube login page opened unexpectedly after network reconnect

Owner-reported sequence:
1. Music was playing.
2. The internet connection was unavailable.
3. The connection was restored.
4. A Google account login page appeared inside VOID Music without the owner intentionally opening YouTube sign-in.
5. The owner completed the Google login again.
6. VOID Music then failed to verify ownership.

Important separation:
- YouTube/Google provider cookies and account details are not the same as Clerk authentication or Guardian device ownership.
- Do not infer that a successful Google login proves Guardian ownership.
- Do not infer that a Guardian failure means the YouTube cookie is invalid.
- The precise trigger for the unexpected login screen remains **unverified**.

Source observations:
- `YouTubeLoginScreen.kt` defines a Google ServiceLogin URL and loads it when the WebView composable is created.
- The normal route is Settings → Import & Sync → YouTube Sync → Sign in.
- No explicit network-reconnect listener or timer that navigates to YouTube login was found in the inspected source.
- `MainActivity.kt` uses `rememberNavController()`; restored navigation state after Activity recreation is one plausible explanation, not a confirmed cause.
- The login screen creates a WebView and loads the login URL on composition.
- Failure handling resets the local `saving` flag and shows a toast, but does not fully roll back the in-memory provider session and WebView state.
- Cookie cleanup using `removeAllCookies()` / `flush()` was previously found not to be awaited in the relevant cleanup flow.

Required reproduction matrix:
- Wi-Fi/mobile data disconnect and reconnect while playback is active.
- Activity recreation during the interruption.
- Process death and process restoration.
- Navigation backstack restoration with YouTube login route present.
- Clerk session temporary null/loading state.
- YouTube cookie expiry/invalid cookie.
- Failed ownership verification after successful provider login.
- Verify that no automatic route opens without an explicit user action or a clearly documented recovery flow.

Do not clear app storage, remove all cookies, revoke the device, or sign out of the other installation merely to test this.

---

## 3. Prior engineering work and known implementation history

The following work was previously reported or inspected in earlier project sessions. Revalidate it against the actual current source before relying on it.

### 3.1 Android two-device/profile work

Prior local work included:
- A profile cloud reader abstraction (`CloudProfileReader.kt`) to isolate HTTP/JSON handling.
- Typed profile sync outcomes and a profile sync entry point.
- Correct extraction of the authenticated Clerk subject through `ClerkQaBridge.currentSession().subject`; an earlier invalid/undefined `auth.subject` reference was corrected.
- Cancellation handling that rethrows `CancellationException`.
- Account mismatch checks before accepting cloud restore.
- An atomic compare-and-restore design in DataStore:
  - `ProfileSyncSnapshot` consolidated username, pending flag, base revision and account binding.
  - `pendingSyncSnapshot()` read the relevant state as one snapshot.
  - `applyCloudRestorationIfUnchanged()` performed a compare-and-write inside one serialized `dataStore.edit`.
  - A restore could be rejected if local state changed while the network read was in flight.
  - Account mismatch and local snapshot race were intended to be distinct outcomes.
- A previous test harness attempt had 17 stub tests but could not be executed as intended due to missing JDK 21/Android SDK in the user's environment.

**Critical reconciliation warning:** those D-2 atomic restore changes are not present in the remote integration branch snapshot inspected for this handoff. Searches and branch inspections found no `ProfileSyncSnapshot`, `pendingSyncSnapshot()` or `applyCloudRestorationIfUnchanged()` in the checked remote versions of `ProfileStore.kt`. A guessed path for `ProfileStoreConditionalRestoreTest.kt` was not found. Do not assume the local implementation was merged or is recoverable from remote HEAD. Obtain and compare the local source ZIP/backup before replacing or reconstructing it.

### 3.2 Backend and test work

Prior reports included:
- Backend suites with several batches of tests passing during earlier development.
- PR #9 CI at one point reported 569 passing backend tests and 14 skipped PostgreSQL integration tests.
- An earlier project summary reported 602 passed in another run. Treat that as historical until the exact run, SHA and job logs are rechecked.
- Android QA previously built a QA-only V2 APK and ran Kotlin unit tests.
- The combined CI run checked out a merge commit combining PR head and base; it was not a signed production release.
- PostgreSQL-dependent tests were skipped due to unavailable integration infrastructure in that run.

No result above is a fresh verification of the current branch. Re-run tests after source reconciliation.

### 3.3 Earlier backend/security corrections reported

Prior work reported or inspected:
- 403 ordering correction.
- Conflict metadata preservation concern was identified after an earlier save path still cleared the conflict name.
- Avoiding broad `runCatching` around operations where `Error` or cancellation must propagate.
- Atomic cloud restore design and account binding.
- Guardian challenge/execute behavior reviewed.
- A staging/production split and feature-gated production runtime.

Do not assume all historical fixes are present on current HEAD. Verify exact files and SHAs.

---

## 4. Current remote-source audit findings

The findings below were inspected against the integration branch at HEAD `8f07acdd642fcdbc7bc63008b815d52ce5d2478a`. They are source-level findings unless explicitly labeled otherwise.

Severity and confidence are separate. A P1 label indicates potential impact, not proof of a reproduced field incident.

### VGA-01 — Temporary Clerk session gap may revoke a valid Guardian lease

**Priority:** P1  
**Confidence:** Source-confirmed behavior; physical reproduction not recorded.

Relevant files:
- `app/src/main/kotlin/com/mochyy/mochymusic/guardian/GuardianGate.kt`
- `app/src/clerkQa/kotlin/com/mochyy/mochymusic/guardian/GuardianV2Runtime.kt`

Observed behavior:
- Guardian watcher periodically calls `isAllowed()`.
- When not allowed and V2 is enforced, it calls `GuardianV2Runtime.clearIfLocked()`.
- `clearIfLocked()` checks `allowed()`; if false, it revokes the runtime binding and clears the local lease cache.
- `allowed()` depends on current Clerk identity/session and Guardian lease state.
- A temporary Clerk null/loading/session mismatch can therefore be treated as a lock condition rather than a transient authentication state.
- The watcher does not have a demonstrated grace/debounce state for a short-lived Clerk session gap.

Required fix:
- Model authorization as typed states: authorized, temporarily unavailable/loading, authoritative revoked, account mismatch, invalid/expired lease.
- Preserve a valid lease during bounded transient Clerk/session unavailability.
- Only revoke on authoritative revocation or cryptographically invalid/expired lease according to policy.
- Add deterministic tests for temporary null session, changed session, account mismatch, revoked membership and expired lease.
- Ensure a stale observer cannot revoke a newly published binding.

### VGA-02 — Challenge failures and membership denials share HTTP 403

**Priority:** P1  
**Confidence:** Source-confirmed backend/client interaction.

Relevant files:
- `guardian/account_protocol_v2.py`
- `guardian/account_api_v2.py`
- `app/src/main/kotlin/com/mochyy/mochymusic/guardian/GuardianAccountClient.kt`
- `app/src/main/kotlin/com/mochyy/mochymusic/guardian/GuardianRefreshPolicy.kt`
- `app/src/clerkQa/kotlin/com/mochyy/mochymusic/guardian/GuardianV2Runtime.kt`

Observed behavior:
- Invalid, missing, expired, mismatched or consumed challenge can become `AccessDenied`.
- API handling maps `AccessDenied` and `MembershipDenied` to the same HTTP 403 `access_denied` response.
- Android non-200 handling was observed to throw a status-only failure and discard the structured response body.
- Refresh policy treats 403 as lease-invalidating.
- A transient challenge problem can consequently be indistinguishable from authoritative membership/device revocation and trigger lease clearing.

Required fix:
- Define stable machine-readable error codes, e.g. challenge expired/invalid/replayed, authentication temporarily unavailable, membership revoked, device revoked, lease expired, malformed request.
- Preserve HTTP semantics but do not collapse unrelated domain states.
- Parse and validate response bodies safely in the Android client.
- Retry or renew challenge for challenge-specific failures without revoking an otherwise valid lease.
- Revoke only on authoritative account/device/membership revocation or a genuinely invalid lease.
- Add backend contract tests and Android policy tests for every category.
- Do not weaken cryptographic challenge binding, nonce replay protection, device binding or membership checks.

### VGA-03 — Android API client discards error body

**Priority:** P2  
**Confidence:** Source-confirmed.

Observed behavior:
- Non-200 response handling discards response body and retains only status.
- This prevents the caller from distinguishing challenge expiry from membership/device denial.

Required fix:
- Parse bounded, schema-validated error JSON.
- Avoid logging tokens, personal data or raw credentials.
- Preserve a safe typed failure category and correlation/request ID where available.
- Keep unknown/malformed error responses fail-closed without treating every 403 as authoritative revocation.

### VGA-10 — Profile sync completion can mark a stale local edit as synced

**Priority:** P1  
**Confidence:** Source-confirmed race possibility; physical reproduction not recorded.

Relevant files:
- `app/src/clerkQa/kotlin/com/mochyy/mochymusic/guardian/GuardianV2Runtime.kt`
- `app/src/main/kotlin/com/mochyy/mochymusic/ui/screens/profile/ProfileStore.kt`
- `app/src/main/kotlin/com/mochyy/mochymusic/guardian/ProfileNameSyncPolicy.kt`

Observed path in the inspected integration branch:
- `syncProfileName()` reads remote profile/revision and local sync metadata.
- It decides to upload a captured local profile name.
- After the network write returns, it calls `ProfileStore.markCloudSynced(..., effectiveLocalName)`.
- It does not atomically verify that the local name/edit generation still matches the captured snapshot.
- A newer local edit can be made while the request is in flight; completion can then mark the older captured value as synced or clear pending state for the newer edit.

Required fix:
- Add monotonically increasing local edit generation/revision.
- Capture an immutable snapshot before network I/O.
- On completion, use a single serialized DataStore transaction to compare account, local name, pending flag, base revision and edit generation.
- Mark synced only if all captured values still match.
- If state changed, preserve the newer pending edit and correct base revision.
- Add deterministic concurrency tests with controllable fake network delays.

### VM-06 — Normal profile save clears conflict metadata

**Priority:** P2  
**Confidence:** Source-confirmed in the inspected remote profile store.

Observed behavior:
- Ordinary `ProfileStore.save()` clears the stored remote conflict name.
- A normal edit can therefore remove information needed for explicit conflict resolution.

Required fix:
- Preserve remote conflict name and revision through ordinary local saves.
- Clear conflict only after explicit **Use cloud name**, explicit **Keep my name**, successful conflict resolution or account transition with deliberate semantics.
- Test save while conflict exists, process restart while conflict exists, account switch, accept cloud and keep local.

### VGA-11 — History sync can erase consent on transient 403

**Priority:** P1  
**Confidence:** Source-confirmed state-machine behavior; real-world occurrence not reproduced.

Relevant files:
- `app/src/clerkQa/kotlin/com/mochyy/mochymusic/guardian/GuardianHistoryAutoSync.kt`
- `app/src/clerkQa/kotlin/com/mochyy/mochymusic/guardian/GuardianV2Runtime.kt`
- `app/src/clerkQa/kotlin/com/mochyy/mochymusic/guardian/GuardianExtendedLibraryCloud.kt`

Observed behavior:
- Retryable failures include IOException, 401, 429 and 5xx.
- Other failures, including 403, clear consent and mark review required.
- Because challenge errors can also be 403, a temporary challenge issue can erase a user's per-device history-sync consent.

Required fix:
- Preserve consent for temporary challenge/auth/network failures.
- Clear consent only on explicit user opt-out, authoritative account ownership change or a documented consent-invalidating condition.
- Distinguish cloud-history clear from authentication failure.
- Add worker state-machine tests for every failure category and verify persisted consent after process restart.

### VGA-05 — YouTube login failure does not fully roll back provider state

**Priority:** P2  
**Confidence:** Source-confirmed behavior in inspected code; incident relation unverified.

Relevant file:
- `app/src/main/kotlin/com/mochyy/mochymusic/ui/screens/settings/importsync/YouTubeLoginScreen.kt`

Observed behavior:
- WebView loads Google ServiceLogin.
- On the YouTube Music domain, it reads cookie/config values and sets in-memory `YouTube.cookie`, visitor data and data sync ID before calling account-info lookup.
- It then writes provider data into DataStore.
- If an exception occurs, it resets `saving` and displays an error, but the earlier in-memory provider values may remain.
- `finished` is set after DataStore write and before invoking the signed-in callback.
- WebView is destroyed on disposal; no full transaction-like rollback of provider state was found.

Required fix:
- Stage candidate provider credentials separately.
- Validate the candidate session and account identity before publishing it.
- Commit provider state atomically only after validation.
- On failure, restore previous in-memory state and preserve previous persisted credentials.
- Await cookie cleanup where required and handle cancellation/disposal safely.
- Do not mix provider sign-in state with Guardian ownership state.
- Test invalid cookie, accountInfo failure, DataStore failure, callback failure, Activity recreation and cancellation.

### VGA-06 — SecretVault has a sticky failure latch

**Priority:** P2  
**Confidence:** Source-confirmed.

Relevant file:
- `app/src/main/kotlin/com/mochyy/mochymusic/utils/SecretVault.kt`

Observed behavior:
- `broken` is set after key loading fails.
- Subsequent `dekOrNull()` / legacy key lookup calls return null while `broken` remains true.
- This prevents retry until process restart.
- The vault's fail-closed behavior protects against unsafe plaintext fallback in enforced builds; do not weaken that property.

Required fix:
- Replace the permanent boolean latch with a typed, concurrency-safe state and bounded retry/backoff policy where safe.
- Do not overwrite unreadable wrapped keys or silently create a new key that would orphan encrypted data.
- Preserve fail-closed behavior for protected builds.
- Add tests for transient Keystore failure, permanent key loss, corrupted wrapped key, concurrent callers and process restart.

### VGA-07 — Unexpected Google login route restoration

**Priority:** P2 investigation item; **cause unverified**.

Relevant files:
- `app/src/main/kotlin/com/mochyy/mochymusic/ui/screens/settings/importsync/YouTubeLoginScreen.kt`
- `app/src/main/kotlin/com/mochyy/mochymusic/MainActivity.kt`
- `app/src/main/kotlin/com/mochyy/mochymusic/ui/screens/NavigationBuilder.kt`
- `app/src/main/kotlin/com/mochyy/mochymusic/ui/screens/Screens.kt`

Investigation so far:
- No direct network reconnect → navigate to YouTube login trigger was identified in inspected source.
- The route loads Google login immediately when composed.
- Navigation restoration after Activity recreation is plausible but not proven.
- Owner reported the event while playback was active after internet reconnect, followed by ownership verification failure.

Required fix/investigation:
- Add safe navigation telemetry for route transitions (no secrets or personal account data).
- Establish whether login route can be restored unexpectedly.
- Ensure provider login is opened only after explicit user action or an intentional, documented flow.
- Test route restoration, process recreation, deep links, network loss/recovery and authorization failure.
- Record exact build variant, app version and sanitized error category during reproduction.

### VGA-08 — WebView cookie cleanup is not awaited

**Priority:** P2  
**Confidence:** Source-confirmed race possibility.

Required fix:
- Await callback completion of asynchronous cookie removal before dependent operations.
- Use an explicit lifecycle/state transition to avoid concurrent WebView teardown and cookie reads/writes.
- Confirm Guardian lease and Clerk state are not modified by provider-cookie cleanup.
- Test disposal, cancellation and repeated login/logout.

### VM-03 — Production Neon schema is missing required account tables

**Priority:** P1  
**Confidence:** Previously inspected infrastructure state; recheck live state before any action.

Previously observed:
- Staging schema `guardian_v2_stage` had `account_profile_v2` and `account_devices_v2`.
- Production schema `guardian_v2_prod` did not have those two tables.
- Production service feature gate was previously reported as `VOID_PROD_ENABLED=false`.
- Production Render auto-deploy was disabled.
- Do not run migrations or enable production without separate explicit approval.

Required fix:
- Reinspect staging and production schemas read-only.
- Review SQL migration files and least-privilege grants.
- Confirm production migration plan, backup/restore plan, schema ownership and compatibility.
- Apply only after explicit approval from the owner/database owner.
- Verify schema and API deployment compatibility before enabling any production feature.

### VM-04 — Physical two-device acceptance is incomplete

**Priority:** P1  
**Confidence:** Confirmed missing acceptance evidence.

Required:
- Two separate Android installations using the same dedicated synthetic/test account.
- Verify both remain linked under supported device policy.
- Verify profile name, favourites, playlist order and listening history.
- Verify per-device consent.
- Verify stale/empty local state cannot erase cloud state.
- Verify account switching does not leak previous account data.
- Verify cloud history clear is not undone by background sync.
- Capture sanitized evidence and exact app/backend commit SHAs.

### VM-07 — Profile picture is local-only

**Priority:** P2/product gap.

Prior audit found the profile picture was not part of the cloud profile sync model. Confirm product requirement before designing cloud image storage. If approved, define image size/type limits, object ownership, signed access, deletion semantics and migration/backward compatibility. Do not upload arbitrary local file paths.

### VM-08 — Synchronization acceptance policies are split

**Priority:** P2.

Profile-name sync, extended library sync and listening-history sync have different revision, consent, conflict and recovery behavior. The acceptance plan must test their interaction as one account lifecycle, while retaining separate explicit consent where required.

### Production origin guard gap

**Priority:** P1 release blocker.

Relevant files:
- `guardian/production_factory.py`
- `guardian/test_production_factory.py`

Observed:
- The production origin validation rejects older stage hosts:
  - `void-guardian-v2-stage.onrender.com`
  - `void-guardian-v2-business-stage.onrender.com`
- It did not reject the newer staging-sync hostname:
  - `void-guardian-v2-stage-sync.onrender.com`
- The test suite covered the old staging origin but not the new staging-sync origin.

Required fix:
- Centralize and reject all known non-production origins, including the current stage-sync hostname.
- Add regression tests for every known staging hostname and unexpected staging service alias.
- Ensure production configuration cannot accidentally point to staging.
- Revalidate before production activation.

### QA documentation stale infrastructure statement

Relevant file:
- `VOID_MUSIC_TWO_DEVICE_SYNC_QA.md`

The document contains a dated 2026-12-05 infrastructure note saying staging and production lacked `account_profile_v2`. Later infrastructure inspection found staging had the tables while production still lacked them. Update the note only after a fresh read-only schema check; retain dated evidence.

---

## 5. Guardian protocol and account isolation — existing invariants to preserve

The previous audit did not identify a confirmed backend account-isolation or device-binding bypass. Preserve these invariants while fixing error classification:

- Authenticated Clerk subject must match the server-verified session.
- Account identity must be derived from verified authentication, not a client-supplied email or account ID.
- Device identity must be cryptographically bound to the lease/challenge.
- Challenge nonce/replay protections must remain intact.
- Lease signature verification must remain strict.
- Lease expiry and trusted time-anchor checks must remain strict.
- A local restore must not mint a new lease or bypass online authorization.
- A different account must not inherit another account's local profile name or pending sync state.
- Empty local library state must not overwrite populated cloud state.
- No local audio bytes, local file paths, provider credentials, cookies or tokens may be included in cloud library/history payloads.
- Never weaken checks just to make a test pass.

Previously inspected Guardian behavior:
- Runtime binding tracks Clerk subject, session and account.
- Lease is signed using ECDSA P-256 and binds account/device/expiry.
- Lease lifetime was capped at 24 hours in the inspected flow.
- Local restore requires an existing valid same-install lease and current Clerk session; it does not issue a new lease.
- Backend challenge TTL was 60 seconds.
- Challenge expiry/consumption was mapped to AccessDenied/403, creating the classification defect described above.
- Server 503 was not in the client lease-invalidation set.
- Challenge busy was represented separately as 429 at challenge issue.

These are audit notes, not a substitute for re-reading current backend code.

---

## 6. Infrastructure snapshot — revalidate before acting

This section records the last known configuration from earlier inspection. IDs and deployment SHAs may have changed. Do not use this section as permission to deploy or mutate anything.

### Staging — Render

Previously observed:
- Service name: `void-guardian-v2-stage-sync`
- URL: `https://void-guardian-v2-stage-sync.onrender.com`
- Branch: `feat/void-two-device-sync-integration-20261205`
- Start command: `guardian.stage_readiness:create_app()`
- Auto-deploy: disabled.
- Deployed commit: `598a77a48849dc8dcac476f179ca527b4dbb4dcc`, older than the integration HEAD at the time inspected.
- Environment variable `VOID_V2_STAGE_READINESS_ONLY` existed; its value was not exposed in the audit.
- `guardian/stage_readiness.py` delegates to `stage_app.create_app()` when not in readiness-only mode.
- Health check logs showed a successful `GET /healthz`; this did not prove authenticated profile/history E2E behavior.
- Root 404 was expected.

Required:
- Read-only inspect the currently deployed commit, start command, environment mode and health.
- Confirm service commit is exactly the intended tested commit before staging acceptance.
- Confirm backend routes and schema are compatible.
- Do not enable auto-deploy or change environment variables without authorization.

### Production — Render

Previously observed:
- Account service: `void-guardian-v2-prod-account-wrii`
- Business service: `void-guardian-v2-prod-business-wrii`
- Branch: `feat/void-production-membership-20261203`
- Auto-deploy: disabled.
- Live commit: `2bb43b1fd6b6b222aabdaea3c412de4aa451d99a`
- Account start command used `guardian.production_entry:create_account_entry()`.
- Business start command used `guardian.production_entry:create_business_entry()`.
- `VOID_PROD_ENABLED=false` was previously reported.

Required:
- Keep production feature gate disabled.
- Verify current service commits and configuration read-only.
- Complete production schema, origin isolation and release gate audit.
- No deployment or activation until separate explicit authorization.

### Neon

Previously observed:
- Staging project: `flat-bonus-98518766`
- Staging branch: `br-crimson-resonance-biipjrjf`
- Staging database: `void_guardian_v2_stage`
- Staging schema: `guardian_v2_stage`
- Production project: `little-bonus-72704693`
- Production branch: `br-solitary-frog-bidcb112`
- Production database: `void_guardian_v2_prod`
- Production schema: `guardian_v2_prod`
- Staging had `account_profile_v2` and `account_devices_v2`.
- Production lacked those two tables in the prior inspection.

Do not copy database credentials or connection strings into this document, issues, logs or AI prompts.

---

## 7. CI and test evidence — historical only

Previously recorded GitHub Actions:
- Android QA run ID: `47670794178`; job ID: `146149180752`.
- Backend tests run ID: `47670794113`; job ID: `146149180435`.
- Both checked out a merge commit `940e2e8`, combining PR head `8f07acd` and base `690e4fc`.
- Android QA completed and built a QA-only V2 APK and ran Kotlin unit-test tasks.
- Backend summary reported 569 passing tests, 14 skipped, 0 failures.
- The 14 skipped tests required PostgreSQL integration infrastructure.
- The QA artifact was not a signed production release APK.
- These results are historical, not a fresh test run as of this handoff.

Other earlier local test reports:
- Python suites reported in separate batches (including 14, 14 and 22 test groups) passed at the time.
- Kotlin atomic restore test attempt was blocked by missing JDK 21/Android SDK in the local environment.
- Do not add these totals together or present them as a current aggregate without exact run evidence.

Fresh verification required:
- Python backend unit tests.
- PostgreSQL integration tests against isolated test database/schema.
- Android unit tests.
- Android QA build.
- Lint/static analysis.
- Any instrumented tests feasible on the supported environment.
- Full test matrix recorded with exact commit SHA, command, environment and result.
- No tests should hit production data.

---

## 8. Phased execution plan — mandatory order

The phases are ordered to resolve root causes before higher-level acceptance. Each phase must have an audit report, implementation diff, tests, review and exit criteria. Do not skip ahead because a single test is green.

### Phase 0 — Establish current source of truth and recover local work

**Goal:** Prevent loss of the previous D-2 implementation and ensure all agents work from the same source.

Tasks:
1. Fetch current branches, PR #9 status, PR changed files and exact commit SHAs.
2. Identify current authoritative integration branch and whether any newer branch supersedes it.
3. Obtain the owner's local integration ZIP and backup containing D-2 work.
4. Inspect archive safely; map source tree, Gradle files, backend package, tests and generated files.
5. Compare local workspace with remote HEAD using file hashes/diffs.
6. Identify local-only, remote-only, divergent and generated files.
7. Locate the real D-2 files and tests; do not assume guessed paths.
8. Reconcile D-2 with later remote fixes without dropping either.
9. Produce a source-of-truth manifest and a list of exact commits/files to retain.
10. Confirm there are no secrets or personal data in the archive before sharing excerpts with review AIs.

**Exit criteria:**
- One authoritative branch/commit selected.
- D-2 atomic restore code recovered or explicitly declared unavailable after exhaustive search.
- No unreviewed overwrite of local work.
- Build/test environment constraints documented.
- Read-only audit complete and implementation task list approved.

### Phase 1 — Guardian session, challenge and lease reliability

**Goal:** Stop transient authentication conditions from destroying valid device authorization.

Tasks:
1. Model Clerk state as explicit authorized/loading/unavailable/mismatched/revoked states.
2. Introduce typed backend challenge and authorization error codes.
3. Preserve structured error bodies in Android client.
4. Correct lease invalidation policy.
5. Add bounded challenge renewal/retry without revoking a valid lease.
6. Ensure authoritative membership/device revocation still fails closed.
7. Review watcher concurrency, generation/epoch and stale observer behavior.
8. Add deterministic unit/contract tests for null session, expired challenge, replay, 429, 403 domain errors, 5xx, expired lease and true revocation.
9. Verify no stale refresh can publish/revoke a newer binding.

**Exit criteria:**
- Transient Clerk/challenge failure preserves valid lease within defined policy.
- Authoritative revocation clears authorization.
- All error categories tested at backend and Android layers.
- No account/device binding invariant weakened.

### Phase 2 — Profile synchronization and atomic restore

**Goal:** Make profile restore and name sync safe under concurrent edits and account changes.

Tasks:
1. Recover and review D-2 atomic snapshot/conditional restore.
2. Implement a single immutable local sync snapshot.
3. Implement conditional cloud restore in one serialized DataStore transaction.
4. Distinguish account mismatch, stale snapshot, invalid cloud data and network failure.
5. Do not bind a pending edit to a new account except through an explicit, deliberate user save flow.
6. Do not reset/rebase pending base revision after a rejected restore.
7. Add edit generation/version to protect in-flight upload completion.
8. Mark sync complete only if account, edit generation, name, pending state and base revision still match captured snapshot.
9. Preserve conflict name/revision through ordinary saves.
10. Ensure **Use cloud name** fetches latest server value and applies it only if local snapshot still matches.
11. Ensure **Keep my name** performs a fresh remote read and compare-and-swap write.
12. Verify a local name from account A is not silently uploaded to account B.
13. Test DataStore serialization and process-restart behavior.

**Exit criteria:**
- Atomic restore tests pass.
- In-flight stale upload cannot clear newer pending edit.
- Conflicts survive ordinary saves and restart.
- Account mismatch cannot overwrite or seed another account.
- Profile sync works in both directions against staging.

### Phase 3 — Library and listening-history synchronization

**Goal:** Preserve user consent, cloud history and library integrity.

Tasks:
1. Audit extended-library backup/restore revision handling.
2. Audit local library owner binding and account-switch behavior.
3. Preserve per-device history consent on transient challenge/auth/network errors.
4. Clear consent only on explicit opt-out or documented authoritative invalidation.
5. Distinguish cloud-history clear from temporary auth failure.
6. Prevent stale local history from re-uploading after cloud clear.
7. Preserve bounded restore batches (previous policy: at most 250 events per pass and at most 100 distinct song metadata lookups).
8. Preserve deduplication and idempotency.
9. Preserve the 5,000-event union cap behavior: reject overflow; never silently truncate.
10. Keep local-only/private tracks and audio bytes/paths/provider tokens out of cloud payloads.
11. Ensure every device has independent explicit history-sync consent.
12. Add worker state-machine tests covering success, retries, 401, challenge-specific 403, authoritative revocation, 429, 5xx, cloud clear, account switch and process restart.

**Exit criteria:**
- Consent is durable and account-bound.
- Cloud clear cannot be undone by background sync.
- History merges idempotently in both directions.
- No silent data truncation or local-data leakage.
- All worker state transitions tested.

### Phase 4 — YouTube/Google provider login and SecretVault

**Goal:** Fix provider login reliability without confusing provider auth with Guardian ownership.

Tasks:
1. Reproduce unexpected login route after network recovery.
2. Inspect navigation state restoration and Activity/process lifecycle.
3. Ensure YouTube login route is reached only through an intentional flow.
4. Stage candidate cookies and visitor/data-sync metadata without publishing them prematurely.
5. Validate account/session before committing provider state.
6. Roll back in-memory and persisted candidate state on failure.
7. Await WebView cookie removal before dependent operations.
8. Make WebView disposal/cancellation race-safe.
9. Refactor SecretVault sticky failure latch to safe typed state/retry policy.
10. Preserve fail-closed encryption behavior and never create a replacement key that silently orphans old encrypted data.
11. Add tests for cookie expiry, accountInfo failure, DataStore failure, callback failure, cancellation, transient Keystore failure and permanent key loss.

**Exit criteria:**
- No unexplained automatic login route.
- Failed provider login does not partially replace a previously valid session.
- Guardian ownership state is independent.
- Credential storage remains fail-closed and recoverable where safe.

### Phase 5 — Backend deployment and database readiness

**Goal:** Ensure staging is aligned and production is isolated, without activating production prematurely.

Tasks:
1. Inspect current Render staging service commit and startup mode.
2. Inspect current staging Neon schema, roles and grants read-only.
3. Confirm account profile/device tables and all migration dependencies.
4. Verify staging backend commit is the exact commit intended for QA.
5. Inspect production schema and role grants read-only.
6. Add regression coverage rejecting all staging hosts from production origin configuration, including `void-guardian-v2-stage-sync.onrender.com`.
7. Review production factory validation and environment separation.
8. Update stale QA infrastructure documentation with fresh dated evidence.
9. Prepare migration scripts, backup/rollback and verification plan for review only.
10. Keep production feature gate disabled and auto-deploy disabled.

**Exit criteria:**
- Staging service and schema are aligned with tested commit.
- Staging authenticated endpoints verified.
- Production origin guard tests pass.
- Production migration/activation plan reviewed but not executed without explicit approval.

### Phase 6 — Fresh CI, QA and physical two-device acceptance

**Goal:** Establish current evidence for the complete product flow.

Tasks:
1. Run fresh backend test suite.
2. Run PostgreSQL integration suite (no skipped integration tests).
3. Run Android unit tests and QA build.
4. Run lint/static analysis and inspect warnings.
5. Run backend contract tests against staging.
6. Install the same QA artifact on two Android devices/installations.
7. Use a dedicated synthetic test account and non-sensitive test data.
8. Execute every scenario in `VOID_MUSIC_TWO_DEVICE_SYNC_QA.md`.
9. Verify account remains linked on both installations.
10. Verify profile, favourites, playlist order and listening history.
11. Verify offline edit conflict handling.
12. Verify consent independence and cloud-history clear semantics.
13. Verify account switching and local-data boundaries.
14. Reproduce provider login recovery cases.
15. Record sanitized logs/screenshots and exact app/backend/database migration SHAs.

**Exit criteria:**
- All P1 tests pass.
- PostgreSQL integration tests run, not skipped.
- Two-device acceptance matrix passes.
- No unresolved data-loss, cross-account leakage or authorization defect.
- Any remaining P2 item has explicit owner acceptance and mitigation.

### Phase 7 — Release candidate preparation (not production activation)

**Goal:** Prepare a safe candidate and evidence pack.

Tasks:
1. Freeze the tested source SHA.
2. Review all diffs and dependency changes.
3. Verify release signing and artifact provenance without exposing keys.
4. Confirm production migration and deploy plans are approved separately.
5. Confirm production gate remains disabled until explicit authorization.
6. Generate release notes and known-issues list.
7. Produce a reproducible QA/release evidence bundle.
8. Obtain final review from primary architect and supporting reviewers.

**Exit criteria:**
- Candidate artifact is traceable to reviewed source.
- No P1 defects remain.
- Release evidence and rollback plan are complete.
- Production activation remains a separate owner decision.

---

## 9. Two-device manual QA matrix

The existing checklist is `VOID_MUSIC_TWO_DEVICE_SYNC_QA.md`. It is a manual QA checklist, not a release procedure. Revalidate its infrastructure preconditions before use.

Use only a dedicated synthetic test account and non-sensitive test data.

### Test scenarios

1. **Seed device A:** sign in, set a distinct profile name, add favourites, create playlist with known order, create eligible history events, review history backup and enable history sync on A.
2. **Link device B:** install identical QA artifact, sign in to same account, complete supported device-link flow, verify A remains linked, restore cloud profile/library.
3. **Verify B:** profile name, favourites, playlist name/order and history are correct.
4. **Per-device consent:** enable history sync separately on B; verify disabling on A does not disable B.
5. **Bidirectional history:** play eligible tracks on B; verify A receives them after normal refresh and vice versa.
6. **Offline profile conflict:** edit profile offline on A, save different name on B, reconnect A; verify conflict appears and both explicit choices work.
7. **Stale/empty snapshot:** verify B cannot overwrite populated cloud library with empty local state.
8. **Cloud clear:** clear cloud history through reviewed action; verify background sync does not repopulate it from stale local history.
9. **Reviewed re-enable:** perform a new reviewed backup and explicit opt-in after clear.
10. **Account switch:** verify account A's name/history/library are not seeded into account B.
11. **Private/local tracks:** verify local-only tracks, audio bytes, paths, cookies and provider credentials never appear in cloud payloads.
12. **Network interruption:** interrupt and restore network during playback and during sync; verify no unexpected login route or destructive authorization transition.
13. **Process lifecycle:** Activity recreation/process death during pending profile/history work; verify atomic state and consent.
14. **Authorization recovery:** temporary Clerk loading/null state, expired challenge, authoritative revocation and expired lease each produce the correct behavior.

Record:
- app version/build variant and APK SHA,
- app source commit SHA,
- backend service commit SHA,
- migration/schema revision,
- test account alias only (never email),
- device model and Android version,
- scenario result and sanitized evidence.

Never include tokens, private keys, passwords, cookies, raw personal listening data or production identifiers in evidence.

---

## 10. Technical invariants and implementation rules

### Account/profile
- Never trust a client-supplied account ID as proof of identity.
- Bind cloud profile data to the verified Clerk subject/account.
- Account mismatch must abort restore/write unless an explicit supported account-switch flow says otherwise.
- Local edits made during network requests must never be overwritten or marked synced by stale completions.
- Conflict metadata must survive normal saves.
- Cloud revision compare-and-swap must remain enforced.

### Library/history
- Never upload audio files, local paths, private/local-only track references, provider credentials, cookies or access tokens.
- History consent is explicit and per-device.
- A cloud-history clear is a durable semantic state, not a generic empty response.
- Restore and merge operations must be bounded, idempotent and non-destructive.
- Reject over-limit unions rather than silently truncating.

### Guardian/authentication
- Preserve cryptographic signature checks, challenge binding, nonce/replay prevention, device binding and expiry.
- Distinguish transient auth/challenge failure from authoritative revocation.
- Temporary auth state must not automatically erase valid local state.
- Keep provider login separate from Guardian ownership.

### Android/coroutines
- Rethrow `CancellationException`.
- Avoid broad `runCatching` where it hides fatal errors or cancellation.
- Avoid blocking main thread.
- Serialize DataStore compare-and-write operations.
- Avoid holding Guardian state locks while cancelling jobs that reacquire the same lock.
- Ensure callbacks and WebView lifecycle are guarded against disposal/races.

### Backend/database
- Enforce schema and role least privilege.
- Never log secrets or raw credentials.
- Keep staging and production origins, keys, databases and roles isolated.
- Do not enable production as a shortcut for testing.
- Use transaction-safe migrations and document rollback.

---

## 11. Known environment/tooling constraints

Previously reported on the owner's Windows machine:
- Windows 11 Pro.
- Ryzen 7 5825U.
- 15.2 GB RAM, with roughly 5.3 GB available at the time.
- AMD Radeon integrated graphics.
- C: drive available; no D: drive reported.
- JDK 21 and Android SDK were not available during an earlier test attempt.
- GitHub CLI was previously unauthenticated.
- GitHub web connector was available for remote read/audit.
- User has access to Mercury 3, Claude, Cursor and Antigravity as supporting resources; exact availability/limits may change.
- Claude API access was previously unavailable; use only the user's currently available access.
- Do not assume the local machine state is unchanged. Recheck toolchains before recommending installs.

Zero-cost-first setup recommendation:
- Use installed JDK/Android SDK if already available.
- Prefer Gradle wrapper and repository-pinned tool versions.
- Use GitHub Actions/available CI for reproducible Android builds when local SDK setup is unavailable.
- Use local or free PostgreSQL test infrastructure for integration tests.
- Do not incur Render/Neon paid usage or add external paid services without permission.

---

## 12. Supporting AI/reviewer workflow

Primary coordinator: ChatGPT.

Supporting resources:
- **Mercury 3:** independent repository/source audit, cross-check exact file paths, test inventory and branch comparisons.
- **Claude:** focused adversarial review of design diffs, concurrency, security and edge cases. Provide only necessary source files and sanitized context.
- **Cursor:** local repository navigation, implementation assistance and test execution under the approved phase.
- **Antigravity:** independent review and verification support.
- **Hermes:** explicitly not used for VOID Music.

Rules:
1. All assistants must read this handoff first.
2. They must report exact commit SHA and file paths.
3. They must separate confirmed findings from hypotheses.
4. They must not make independent changes to the same files/branch concurrently.
5. The primary coordinator owns phase order and integration decisions.
6. Reviewer suggestions are not implementation authorization.
7. Do not share secrets, production environment files, private signing material or personal data with any AI.
8. Keep a reviewer decision log: accepted/rejected, rationale, affected file and test.

---

## 13. Immediate next actions

The next AI should do these tasks in order:

1. Read this document and inspect the latest GitHub state.
2. Confirm PR #9 status, branches, commits and current integration source.
3. Request the current local integration ZIP and D-2 backup only if not already available in the working session; inspect it read-only.
4. Build a source comparison report: local-only changes, remote-only changes, divergent files, missing tests, and secrets/data hygiene.
5. Confirm the exact atomic restore implementation and its testability.
6. Produce the Phase 0 file-by-file reconciliation plan.
7. Do not begin Phase 1 or later code changes until Phase 0 is complete and the owner authorizes implementation.
8. Once authorized, execute Phases 1–7 sequentially and update this document after each phase with commit SHA, files changed, test commands/results, outstanding risks and reviewer sign-off.

**Do not ask the owner to repeat the history already recorded here.** Ask only for genuinely missing artifacts or a decision that blocks the next safe step.

---

## 14. Audit trail and document maintenance

For each update, append or revise:
- date,
- source branch and exact SHA,
- audit scope,
- confirmed findings,
- changed files,
- test commands and results,
- staging/device evidence,
- remaining risks,
- approvals and explicit non-actions.

Never overwrite historical evidence without preserving the old date and context. Mark stale infrastructure observations as superseded only after a new read-only verification.

### Last audit snapshot summary

At the time of the 2026-12-26 handoff:
- Integration branch audited at `8f07acdd642fcdbc7bc63008b815d52ce5d2478a`.
- PR #9 was last recorded open/draft, not merged.
- Remote integration source lacked the prior local D-2 atomic restore implementation.
- Profile sync stale-completion race was source-confirmed.
- Conflict metadata clearing on ordinary profile save was source-confirmed.
- Challenge and membership failures shared HTTP 403 semantics.
- History worker treated 403 as a non-retryable consent-clearing failure.
- Production origin guard did not reject the current stage-sync hostname.
- YouTube login route restoration cause remained unverified.
- SecretVault sticky failure latch was source-confirmed.
- Historical CI reported 569 backend passes and 14 PostgreSQL skips; not fresh.
- Physical two-device acceptance remained incomplete.
- No code, schema, deployment, merge, release or production gate was changed by this documentation task.

**End of handoff.**


---

## 15. Completeness audit addendum — cross-check against earlier project records

This addendum was added after a second completeness review against the earlier project notes, the PR #9 description and the repository's two-device QA checklist. It supplements Sections 1–14 and records details that were too specific to omit from a durable handoff.

### 15.1 Repository/workspace history and preservation boundaries

Previously identified repositories/workspaces:
- `void-music-private-build` — private internal Android build workspace.
- `void-music-private-releases` — private signed APK distribution repository.
- `voidcloit26-lab/Void-Music` — source repository audited in this handoff.
- An older public fork/repository was referred to by the owner as `4. Void-Music`. Do not delete or archive it until the owner has explicitly confirmed that both private repositories contain the required source, history and release artifacts. No deletion was authorized by the documentation work.

Previously reported local working directory:
`C:/Users/garth/JARVIS_WORKSPACE/PROJECTS/VOID_MUSIC/source/Void-Music-feat-void-two-device-sync-integration-20261205/`

Previously reported backup:
`C:/Users/garth/JARVIS_WORKSPACE/PROJECTS/VOID_MUSIC/source/Void-Music-feat-void-two-device-sync-integration-20261205.backup-d2-master/`

These are historical Windows paths, not verified current runtime paths. Use the owner's current ZIP or local checkout; do not assume the paths still exist.

### 15.2 Additional Android database and profile metadata notes

Previously reported local/source state:
- `MusicDatabaseVersion = 45`.
- Profile DataStore sync keys included:
  - `ProfileCloudRevisionKey`
  - `ProfileSyncAccountKey`
  - `ProfileSyncPendingKey`
  - `ProfileSyncBaseRevisionKey`
  - conflict metadata keys were also present in the profile sync implementation.
- The app had a local `USR#` profile/card identifier described as a random 11-digit value.
- These are historical observations. Re-read the current source and migrations before changing database versions, key names, migrations or identity semantics.
- Do not treat a random local card identifier as an authenticated account identity.

### 15.3 Exact prior D-2 and review checkpoints to reconcile

Earlier project work tracked these labels:
- **D-1:** a 403 handling/order correction was reported as fixed in the local working tree.
- **D-2:** atomic profile snapshot and conditional cloud restoration; this is the important local-only implementation that must be recovered and reconciled before profile implementation proceeds.
- **R-3:** ordinary profile save was reported in a local review as no longer clearing conflict metadata. This conflicts with the remote integration branch audit finding that `ProfileStore.save()` clears conflict metadata. Resolve by comparing exact local and remote blobs; do not mark R-3 complete until the authoritative source and a regression test prove it.
- **R-4:** a local review reported removal of a broad `runCatching` path that could swallow `Error`. Verify exact current source and ensure cancellation/fatal errors propagate.
- **VM-09:** typed sync outcomes/entry point were reported as added locally. Confirm the exact source files and outcome cases in the ZIP; the remote integration branch must not be assumed to contain them.
- A prior review also flagged a `SetupWizardScreen` preflight `runCatching` path for inspection. Check whether it catches cancellation or hides an important failure; change only if confirmed.
- `CloudProfileReader.kt` was added in the local work to isolate HTTP/JSON parsing. Confirm whether the ZIP contains it and reconcile it with the current API client.
- Prior local test attempt included 17 stub tests for conditional profile restoration; those tests were blocked by missing JDK 21/Android SDK and were not executable evidence of production DataStore behavior.

### 15.4 More precise Guardian watcher and challenge lifecycle notes

Guardian watcher observations from the source audit:
- The watcher checks the gate on a roughly 5-second loop.
- The first successful refresh interval was approximately 60 seconds; after success the refresh cadence was approximately 15 minutes.
- `GuardianGate.isAllowed()` combines the official client gate with `GuardianV2Runtime.allowed()`.
- `GuardianV2Runtime.current(binding)` requires Clerk initialization and exact user/session identity agreement.
- `allowed()` also checks the local library owner marker, active lease and current Clerk identity/session.
- A generic missing current session by itself does not necessarily delete the lease at the point it is read. The destructive path is the separate watcher decision: false `allowed()` → `clearIfLocked()` → `revokeLocked()` → clear `GuardianLeaseCache`.
- The watcher had no demonstrated transient-session grace/debounce in the audited path.
- The lease runtime uses a generation/epoch concept to prevent stale work from remaining authorized; preserve and test this during changes.

Challenge lifecycle observations:
- Challenge TTL was 60 seconds in the inspected backend protocol.
- The earlier audit separately checked challenge issue and challenge execute paths (VGA-02); challenge busy at issue could return 429.
- Invalid/missing/mismatched/consumed challenge errors were represented as access denied and became 403, while membership denial also became 403.
- Keep challenge issue, execute, replay/consumption, expiry and membership revocation as separate test cases. Do not conflate a successful challenge execute test with the entire lease lifecycle.

### 15.5 Additional history-sync invariants from the QA/source audit

- Automatic history consent is stored per device and is not a global account-wide toggle.
- The manual extended-library backup has a separate **Include my listening history** review/preview option; automatic history consent should only be enabled after the cloud backup has been reviewed.
- A second device must review the cloud history and separately opt in.
- Restore is bounded oldest-first in batches of at most 250 events.
- Distinct song metadata resolution is capped at 100 per restore pass.
- History union above 5,000 events must be rejected rather than truncated.
- History event identity/deduplication must be stable across repeated uploads.
- Restored events update Room event rows and derived per-song listening-time totals plus monthly/lifetime play counts.
- Cloud clear is distinct from an empty local list and from a transient network/auth failure.
- Existing QA artifact name: `void-guardian-v2-qa-apk-not-release`; the QA checklist recorded a three-day artifact retention window. Recheck current Actions retention before depending on an old artifact.
- The QA checklist requires the staging account API to include reviewed PR #2, PR #4 and PR #8 backend changes and reviewed/applied staging schema migrations. Do not assume PR numbers or their state are unchanged; inspect them before staging work.

### 15.6 PR #9 included work and historical verification — clarified

The fetched PR #9 description recorded this composition:
- PR #5: profile-name client integration — account-bound editable name, cloud bootstrap, revision-aware conflict handling and explicit local/cloud choices.
- PR #8: extended-history server safeguard — append-only merge for ordinary writes, tuple deduplication and rejection above 5,000 events rather than truncation.
- PR #7: Android history sync — per-device consent, bounded background upload/restore, local history observation and safe pause/review behavior.
- Restored history events update Room rows and derived listening totals/play counts.
- The combined QA checklist was included.

Historical verification recorded in the PR description (not fresh results):
- PR #5 prior integrated profile branch checks: 602 backend tests passed, 14 skipped; Android QA passed.
- PR #8 backend suite: 604 passed, 14 skipped.
- PR #7 Android QA-only build passed before the latest restore-copy correction; that correction's workflow was pending at the time described.
- PR #9 combined integration run was separately recorded in this handoff as 569 backend tests passed and 14 skipped, with Android QA workflow completed.
- These counts belong to different branches/runs and must not be added together. Re-fetch run IDs, commit SHAs and logs before citing them as current evidence.
- PR #9 description explicitly said no Neon migration had been applied and no Render deployment had occurred for that PR at the time of its creation. This is historical and should not replace a fresh infrastructure check.

### 15.7 Backend wiring and staging QA caveats

Previously inspected:
- `guardian/account_api_v2.py` was imported by both `guardian/stage_app.py` and `guardian/production_factory.py`.
- The staging entry path was `guardian.stage_readiness:create_app()`, which can operate in readiness-only mode depending on `VOID_V2_STAGE_READINESS_ONLY`.
- A successful `/healthz` response is only a process/health signal, not proof that authenticated V2 profile/history routes, Clerk verification, database grants and two-device flows work.
- The QA checklist's 2026-12-05 infrastructure gate said both stage and production lacked `account_profile_v2`. Later inspection found staging had the relevant profile/device tables while production still lacked them. The old checklist note is stale and must be superseded only by a dated fresh schema check.
- The live smoke workflow was previously found to target the older V1 host `https://void-guardian-staging.onrender.com`, not the V2 stage-sync host. Verify workflow target before treating a green smoke workflow as V2 staging evidence.

### 15.8 Product and release scope boundaries

- Preserve the VOID visual identity and existing playback/UI animations and interactions unless a scoped change is required and approved.
- The user expects the Android music app to remain the immediate priority. The later sequence is VOID Discord bot, then Roblox game; do not mix their requirements, credentials, branches or roadmaps into this repository.
- Cloudflare was discussed as a possible future domain/DNS layer for a dashboard/bot domain, not as a dependency for the current two-device sync fixes.
- Do not expand scope into a dashboard, bot domain or new paid service while the core account/profile/history reliability work remains incomplete.


### 15.10 Final precision pass — exact owner-reported details and wording corrections

The following owner-reported details were not stated precisely enough in the earlier incident summary and are recorded here explicitly:

- The phone account/profile was in use from **November 27, 2026** (owner-reported).
- The owner reported logging into the same account approximately **five times**. Treat this as context, not as a verified authentication-event count; do not infer that five independent devices or five simultaneous sessions existed.
- The identity was described by the owner as the **same Gmail/account** across the phone and PC/second installation. The implementation must still use the authenticated Clerk subject/account binding as the authoritative identity; Gmail text or a local profile/card ID is not proof of ownership.
- The missing second-device data specifically included the profile/name, listening hours/time totals, listening history and playlists/library state. The phone being logged out after the second installation's code-based login/link flow is owner-reported behavior; the exact server/client cause remains unproven.
- The network-reconnect incident occurred while a song was playing: internet connectivity was lost, then restored; a Google account login page appeared inside the app without the owner intentionally navigating to the login flow; after the owner completed Google login again, ownership verification failed. Keep this separate from the Clerk/Guardian account-sync incident until logs establish a causal link.
- The source review found that the YouTube sign-in screen can load Google's ServiceLogin page when that screen is composed. That fact does **not** establish why the route appeared unexpectedly after reconnect. Activity recreation/navigation restoration remains a hypothesis, not a confirmed root cause.
- Do not state that listening-time totals, history or playlists are currently cloud-backed or correctly synchronized merely because they are visible locally. Their persistence/ownership and cross-device behavior require explicit acceptance tests.

Additional audit precision:
- History deduplication is tuple-based in the previously reviewed server merge path; re-check the exact tuple fields in the current source before changing the schema or merge algorithm.
- The historical 5,000-event safeguard is a reject-on-overflow policy, not truncation. The per-pass limits previously observed were up to 250 events and up to 100 distinct metadata lookups; verify current constants and tests before relying on them.
- Historical test counts in this document are evidence from separate PRs/runs only. They are not a current green build, not proof that PostgreSQL integration tests ran, and not proof of physical two-device acceptance.
- The exact current branch head, PR state, CI runs, Render deploy SHAs, Neon schemas/grants and workflow targets must be refreshed before implementation or release decisions. The values elsewhere in this document are dated historical snapshots, not live state.

### 15.9 Second-review completeness result

The second review found that the first handoff already captured the main defect inventory and all seven phases, but needed the following details added for a truly portable handoff:
- private build/release repositories and the conditional old-fork retirement rule;
- historical local workspace and backup paths;
- DB version, DataStore keys and local card-ID caveat;
- D-1/D-2/R-3/R-4/VM-09 reconciliation labels and SetupWizard preflight review;
- more precise Guardian watcher cadence and the distinction between session-null read and watcher-triggered lease revocation;
- manual history backup review, per-device consent, derived counters and artifact retention;
- PR #5/#7/#8 composition and distinct historical test counts;
- backend entry-point wiring and V1 smoke-workflow target warning;
- UI preservation and project scope boundaries.

This addendum is documentation, not proof that any historical local-only change is present in the current remote branch.


---

## 16. Live repository and source refresh — 2026-12-30

This section supersedes older statements about the *current* GitHub ref/PR/CI state where they differ. Earlier infrastructure values and test counts remain historical unless this section explicitly revalidates them.

### 16.1 Repository identity, visibility and branch state

Read-only GitHub checks on 2026-12-30 established:

| Item | Verified state |
|---|---|
| Main source repository | `voidcloit26-lab/Void-Music` |
| Source repository visibility | **Public** (`private=false`) |
| Default branch | `main` |
| Default branch HEAD | `5edfcfb808de8311f105b30d29208f0351a72ccb` |
| Integration branch | `feat/void-two-device-sync-integration-20261205` |
| Integration branch HEAD | `8f07acdd642fcdbc7bc63008b815d52ce5d2478a` |
| Handoff documentation branch before this refresh | `docs/void-music-master-handoff-20261226` |
| Handoff branch HEAD before this refresh | `1140361ff27d56ff3e661298cd1a1f1f23b704cd` |
| PR #9 | Open, draft, not merged; base `feat/account-profile-sync-backend-20261205`; head `8f07acdd642fcdbc7bc63008b815d52ce5d2478a` |
| Private build repository | `voidcloit26-lab/void-music-private-build` — private |
| Private release repository | `voidcloit26-lab/void-music-private-releases` — private |

**Important privacy warning:** the source repository and this handoff file are public. Do not put passwords, API keys, Clerk tokens, user emails, private signing material, raw environment variables, customer records, or private incident attachments here. The private build/release repositories are separate repositories; their existence does not make this source repository private. Keep the public handoff to non-secret engineering facts. If a detail is operationally sensitive, store it only in an owner-approved private location and refer to it generically here. Do not change repository visibility or move files without explicit owner approval.

The default `main` branch and the integration branch are distinct. The two-device integration work is in PR #9 and is **not merged into main**. Do not treat the default branch as containing PR #9, and do not treat PR #9 as production-ready merely because GitHub reports it mergeable.

### 16.2 Current CI evidence for the integration SHA

GitHub Actions lookup for integration HEAD `8f07acdd642fcdbc7bc63008b815d52ce5d2478a` returned two completed successful runs, both created 2026-12-06:

- VOID Guardian Backend Tests — run [47670794113](https://github.com/voidcloit26-lab/Void-Music/actions/runs/47670794113), conclusion `success`.
- VOID Guardian V2 Android QA — run [47670794178](https://github.com/voidcloit26-lab/Void-Music/actions/runs/47670794178), conclusion `success`.

These are the latest matching runs returned for that exact SHA, but they are **24 days old as of this refresh**. They are historical CI evidence, not a fresh 2026-12-30 build, not physical-device acceptance, not PostgreSQL integration proof, and not a release sign-off. Re-run current CI after source reconciliation and before merge/release decisions.

### 16.3 Product surface and inherited-project constraints

The source README still contains upstream Mochy wording, while `VOID_MUSIC_BRANDING_STATUS.md` describes the VOID-facing identity. Treat these as separate concerns:

- The application is a VOID-branded fork of Mochy Music, not a clean-room rewrite.
- Keep all required upstream author/contributor credits, GPL-3.0 license notices and attribution. Do not bulk-rename legacy package names, database schemas, resource IDs, URI schemes, backup formats or pairing protocol identifiers; some are compatibility contracts.
- `AGENTS.md` is a mandatory repository instruction file. Its hard rules include preserving upstream credit, no paywalls, and explaining work plainly. `CLAUDE.md` and `GEMINI.md` delegate to it. Every coding agent must read these files before editing.
- The README describes the product as usable without login for search, playback, lyrics and downloads; sign-in is used for YouTube Music library sync, playlist import from Spotify/Apple Music/Tidal, and Discord status. The Android test guide also calls out queue/seek/transport, shuffle, background and lockscreen controls, Bluetooth, offline mode, album pages, playlists, downloads where permitted, lyrics, sound quality and notifications.
- Treat that list as a **test inventory**, not proof that every provider works or that every item is complete in the current build. Verify actual code paths, supported regions/providers, terms and device behavior.
- The branding status document says the upstream Discord-gated module store is a separate service outside our control and its endpoint is deliberately disabled. Do not replace its authentication with a community invite or build a paywall around it.
- The repository has root-level `app/`, `guardian/`, `providers/`, `modules/`, `assets/`, `scripts/`, `.github/`, `docs/`, `fastlane/` and build/configuration files. The inspected integration tree contained 3,562 entries. Start with targeted package maps and the relevant project docs; do not assume the entire repository is only the sync subsystem.

Useful project documents to read before UI/release work:
- `VOID_MUSIC_BRANDING_STATUS.md`
- `VOID_MUSIC_PRIVACY_INVENTORY.md`
- `VOID_MUSIC_RELEASE_CHECKLIST.md`
- `VOID_MUSIC_ANDROID_TESTING.md`
- `VOID_MUSIC_TWO_DEVICE_SYNC_QA.md`
- `VOID_MUSIC_BUILD_1306_EVIDENCE.md`
- `VOID_MUSIC_ATTRIBUTION.md`
- `AGENTS.md`, `CLAUDE.md`, `GEMINI.md`

Several of these contain December 1–5 snapshots. Revalidate before treating a checkbox or infrastructure statement as current.

### 16.4 Revalidated source findings on integration HEAD

The following files were fetched directly from `feat/void-two-device-sync-integration-20261205` on 2026-12-30. The file SHAs below identify the exact blobs inspected.

| Finding | Current source evidence | Status |
|---|---|---|
| VGA-01 watcher can clear/revoke after `isAllowed()==false` | `GuardianGate.kt` blob `06a8479743dcbd877882034ea46a823099448f8b`; calls `GuardianV2Runtime.clearIfLocked()`. Runtime blob `3b91ba8b6e08be8208e4ee5029faf9d2f6a33053`; `clearIfLocked()` rechecks `allowed()` and calls `revokeLocked()` when false. | Still present in inspected path; test transient Clerk/session gaps and stale observers. |
| VGA-02 challenge and membership failures share 403 | `account_api_v2.py` blob `26f174991079a4e2fcbcf7994f312db6c59315d3`; `(AccessDenied, MembershipDenied)` both map to `403 access_denied`. `account_protocol_v2.py` blob `90d00739fa002353e08d3f1a363a166fd6914d08`. | Still present. Challenge-busy has a distinct 429, but other challenge denial and membership denial remain collapsed. |
| VGA-03 Android client discards non-200 body | `GuardianAccountClient.kt` blob `f4debb511a72ea665e34a5ffb1e9aeedd94c4e5e`; non-200 response throws `RequestFailed(status)` before parsing the error body. | Still present. |
| VGA-10 stale profile edit can be marked synced | `GuardianV2Runtime.kt` blob `3b91ba8b6e08be8208e4ee5029faf9d2f6a33053`; upload completion calls `markCloudSynced(..., effectiveLocalName)` after network I/O without an edit-generation compare. The keep-local path has the same general completion pattern. | Still present. D-2 snapshot restore does not by itself solve this separate upload-completion race. |
| VM-06 ordinary profile save clears conflict | `ProfileStore.kt` blob `885b1651d690ffbae35b7dc9e7e9abd1640ab498`; `save()` removes `ProfileSyncConflictRemoteNameKey`. | Still present in this branch. This directly conflicts with the earlier local R-3 report; reconcile the ZIP/backup before marking fixed. |
| VGA-11 transient 403 clears history consent | `GuardianHistoryAutoSync.kt` blob `f66446de37c434b72415f6e1803ffa7433282f44`; retryable set is IOException, 401, 429 and 5xx. Other failures clear history consent and set `REVIEW_REQUIRED`. | Still present; 403 is not retryable here. |
| YouTube login loads Google sign-in when screen is composed | `YouTubeLoginScreen.kt` blob `2045f59a11b3e040378195523b9e041f43aa6bd9`; `LOGIN_URL` is Google ServiceLogin and WebView factory calls `loadUrl(LOGIN_URL)`. | Source confirms behavior of the sign-in screen, not why the route unexpectedly appeared after reconnect. |
| YouTube provider state is staged before account verification | Same `YouTubeLoginScreen.kt`; writes `YouTube.cookie`, visitor data and dataSyncId before `YouTube.accountInfo()`; failure catch resets `saving` and shows a toast but does not restore prior in-memory values. | Still needs transactional candidate-state/rollback review and tests. Do not assume accountInfo failure is harmless. |
| VGA-06 vault failure latch | `SecretVault.kt` blob `a1d5ec1ab29ddd379e0306fa0e35ba928cd0c961`; `dekOrNull()` and `legacyKeyOrNull()` set `broken=true` on failure and short-circuit future attempts; only test-key setup resets it in the inspected file. | Still present. Preserve fail-closed behavior and never overwrite unreadable existing wrapped key material. |
| Production origin guard gap | `guardian/production_factory.py` blob `f09b3e2b0e7d32c6119b199353afe396a353aac1`; explicit staging-host rejection list contains the older stage and business-stage hosts but not `void-guardian-v2-stage-sync.onrender.com`. | Still present. |
| Origin guard test gap | `guardian/test_production_factory.py` blob `df1f888c6104bbfe624b9acbb30517e076a2a065`; `test_staging_origin` checks the old `void-guardian-v2-stage.onrender.com` origin only. | Add a regression case for the newer stage-sync host before considering the guard complete. |

The current `GuardianRefreshPolicy.kt` blob `0702a62f69326be988165f0089e7d9860faf84c4` still defines `retryOnce(401 || 403)` and `invalidateLease(403 || 426)`. This must be reconciled with typed server error categories; a retry alone does not make every 403 safe to invalidate.

**Interpretation:** the core VGA/VM findings are not merely old notes. The inspected integration source still contains the relevant patterns. No code was changed in this refresh.

### 16.5 Stale or incomplete project documents

- `VOID_MUSIC_TWO_DEVICE_SYNC_QA.md` still states that both staging and production lacked `account_profile_v2` as of 2026-12-05. This is a dated gate statement, not current schema evidence.
- `Roadmap.md` still uses the upstream Mochy name and contains legacy roadmap entries. Do not treat it as the authoritative VOID Music sync/release roadmap.
- `README.md` still has upstream Mochy product copy. The branding status document is the more relevant description of the fork's intended identity, but user-facing copy still needs a separate consistency audit.
- Release checklist and privacy inventory contain historical build/schema evidence. Their checkboxes are not a current release approval or privacy/legal sign-off.
- No Neon schema/grant query, Render deployment query, live authenticated staging test, or physical two-device test was run during this documentation refresh. Their current state remains **unknown / must recheck**.

### 16.6 A–Z completion board — do not mark complete prematurely

| Area | What is known | Remaining completion proof |
|---|---|---|
| Repository/source baseline | Branches, PR #9 and source blobs checked on 2026-12-30. | Reconcile local ZIP/backup; confirm one canonical implementation branch and exact merged base. |
| App identity/attribution | VOID branding status and upstream credit rules documented. | Full English/localized string, launcher, About, package, icon, signing and attribution audit. |
| Playback and provider features | Product/test surface listed from README and Android test guide. | Fresh build plus device matrix for playback, search, queue, downloads, lyrics, offline, imports, Discord status and provider failure modes. |
| Clerk/Guardian authorization | VGA-01/02/03 source patterns still present. | Typed states/errors, transient-session tests, challenge/replay tests, membership/device revocation tests, lease expiry and account-switch tests. |
| Profile sync | Account-bound revision model exists; stale upload completion and conflict metadata issues remain in inspected branch. | Recover D-2; generation-aware atomic writes; explicit conflict resolution; two-device and concurrent-edit tests. |
| Library/history sync | Bounded append-only and per-device-consent design is documented. | Verify current tuple fields/constants, cloud-clear semantics, consent state machine, empty-snapshot safety and real PostgreSQL tests. |
| YouTube/Google provider auth | Sign-in WebView and pre-verification state mutation confirmed. | Explicit route restoration tests, candidate-state commit/rollback, cookie lifecycle and account verification behavior. |
| Secret storage | AES-GCM/domain separation and fail-closed existing-key protection present; sticky failure latch remains. | Safe retry design, keystore failure/recovery tests, migration tests and no-key-orphaning proof. |
| Backend/deployment | Entry points and origin guard inspected. | Fresh Render service/deploy checks, Neon tables/indexes/grants/migrations, staging route smoke tests and corrected V2 workflow target. |
| CI/QA | Last matching runs succeeded on 2026-12-06. | Fresh current-SHA CI, PostgreSQL integration run with zero unexplained skips, Android QA build and physical two-device evidence. |
| Privacy/security/licensing | Privacy inventory and GPL/attribution docs exist. | Review payload minimization, consent, retention, logging, third-party terms, attribution, release signing and privacy disclosures. |
| Release | Prior build 1306 evidence exists historically. | Rebuild from approved commit, verify permanent signer/package/version/checksum, install-over test, rollback and owner approval. |

### 16.7 Updated execution protocol for every AI agent

Every AI agent must follow this sequence:

1. Read this handoff from top to bottom.
2. Read `AGENTS.md`, `CLAUDE.md`, `GEMINI.md`, and the relevant project-specific docs.
3. Report repository visibility, default branch, working branch, HEAD SHA, PR state and whether the target contains the expected source changes.
4. Compare the current branch with the recorded integration SHA; do not assume the doc branch is the code branch.
5. Reproduce the source findings above against the exact checked-out SHA. If a finding has changed, show the exact path, line range, blob/commit SHA and test evidence.
6. Request/recover the owner's local D-2 ZIP/backup and compare it file-by-file with remote. Never recreate it from prose.
7. Produce a read-only audit report: confirmed defects, false positives, new defects, missing tests, infrastructure unknowns, risk ranking and proposed patch plan.
8. Wait for explicit implementation authorization. A reviewer recommendation, a green CI badge or a draft PR is not authorization.
9. Implement one phase at a time with tests and small commits. Do not combine unrelated UI redesign with account/security fixes.
10. Update this document after each completed phase with commit SHA, changed paths, test command/output, skipped tests, deployment evidence (if separately authorized), remaining risks and next phase.
11. Never store credentials or private user data in this public repository or this public handoff.
12. Do not claim “zero bugs.” State exactly what was tested, what passed, what failed, what was skipped and what remains unverified.

**Copy/paste bootstrap prompt for a new AI:**

> You are joining VOID Music as a supporting engineering agent. Read `docs/VOID_MUSIC_MASTER_HANDOFF.md` completely, then read `AGENTS.md`, `CLAUDE.md`, `GEMINI.md` and the relevant project docs. This is an existing Android music app fork; do not treat it as greenfield. First perform a read-only audit of the actual current repository state. Report default branch, target branch, exact HEAD SHA, PR status, changed files, current tests and whether each recorded finding is still present. Reconcile the owner's local D-2 ZIP/backup before changing profile-sync code. Do not invent missing source or test results. Do not edit code, merge PRs, deploy, run migrations, publish releases, alter secrets, or touch production until the owner explicitly authorizes the relevant action. Preserve upstream GPL-3.0 attribution and all `AGENTS.md` rules. Keep all work scoped to VOID Music. Return a prioritized A–Z gap report with exact file paths and tests, then wait for authorization.

### 16.8 What this refresh changed

- Updated the handoff's consolidation date to 2026-12-30.
- Added verified repository visibility/default-branch/integration-branch/PR state.
- Added the two successful but historical CI run references for the integration SHA.
- Added the public-repository privacy warning and confirmed the two separate private repositories.
- Added product-surface, inherited-license, attribution and mandatory AI-instruction context.
- Revalidated the listed high-priority source findings against exact file blobs and recorded their SHAs.
- Added an A–Z completion board and reusable AI bootstrap prompt.

No Android or backend source code, workflow, database, Render service, release artifact, signing configuration, production setting or user account was modified by this documentation refresh.


---

## 17. Owner expansion — inactivity logout, complete cloud sync, and post-stability product redesign (2026-12-30)

This section records the owner's additional requirements received on 2026-12-30. These are part of the project scope and must be carried forward by every AI agent. They do not replace the earlier source findings or authorize implementation.

### 17.1 Newly reported issue: account appears to log out after a long period without use

**Tracking ID:** AUTH-01  
**Priority:** P1 until investigated  
**Evidence class:** Owner-reported; exact cause and reproduction are not yet source- or device-confirmed.

Owner report: when the app/account has not been used or logged into for a long time, it automatically logs out. The precise inactivity duration, exact screen/message, whether Clerk itself expires the session, and whether the app merely loses its Guardian authorization/lease have not yet been established.

Do not prematurely label this a Clerk defect. Investigate these distinct states independently:

1. Clerk session expiry/revocation or SDK session restoration failure.
2. Access-token expiry where the refreshable Clerk session remains valid.
3. Guardian lease expiry or lease/account/session binding mismatch.
4. A transient Clerk loading/null state during process startup or network recovery.
5. Local app code clearing its authorization binding after a failed refresh.
6. Device clock/time-zone changes, app data restore, process death, OS background restrictions or SDK version changes.
7. Server-side membership/device revocation or account policy.
8. A user-initiated sign-out on another installation, if the configured session policy is single-session or otherwise restrictive.

The currently inspected GuardianAccountClient.kt explicitly obtains a current SDK session, refreshes the token between challenge and execute, and checks that subject and session ID remain unchanged. GuardianV2Runtime.kt binds its local Guardian lease to Clerk subject and session ID. These are important invariants, but they do not prove the cause of the owner's inactivity logout report. A changed Clerk session ID may invalidate a session-bound Guardian binding without proving that Clerk signed the user out.

Required investigation:
- Trace every sign-out call and every path that clears Clerk/Guardian/local account state.
- Document Clerk session lifetime, refresh behavior, SDK callbacks and the app's actual session restoration sequence from the current dependency version and configured policy. Never invent an inactivity timeout.
- Separate UI state (loading, signed in, temporarily offline, needs reauthentication, signed out, membership/device revoked) from Guardian lease state.
- Determine whether app restart, long background suspension, token expiry, network loss/recovery, process death or another device causes the transition.
- Capture only redacted timestamps, state transitions, HTTP status/error codes and correlation IDs. Never log or store tokens, cookies, raw provider credentials or full private account identifiers.
- If reauthentication is genuinely required, explain why and preserve unsynced local data. Do not silently discard account data, clear local history or invalidate another device as a side effect.
- Do not weaken server expiry, cryptographic lease validity, device binding, membership enforcement or revocation semantics merely to keep users signed in.

Required tests:
- Fresh login followed by short, medium and long idle periods.
- App foreground/background and process death/restart across those periods.
- Access-token expiry while the Clerk session remains refreshable.
- Actual Clerk session expiry/revocation.
- Network offline during token refresh, then network restoration.
- Guardian lease expiry with a still-valid Clerk session.
- Clerk session temporarily unavailable during SDK initialization.
- Account switch and session-ID change.
- One device reauthenticates while the other device is active.
- Device clock changes and OS background process termination.
- Verify that no valid account data is lost and no unrelated device is logged out unless the explicitly documented security policy requires it.

Acceptance: session restoration is reliable within the actual identity-provider policy; true expiry produces a clear, safe reauthentication flow; transient network/SDK/Guardian failures do not masquerade as account sign-out; local unsynced work remains intact; and two-device behavior matches the documented device policy.

### 17.2 Complete cloud-sync scope — make the account experience genuinely cross-device

The owner expects cloud sync to cover all supported account-owned data, not merely a profile name. Every data type must be classified as cloud-synced, local-only, provider-owned, explicit-consent, or unsupported. Do not promise sync until the data model, API, persistence, restore path and two-device tests prove it.

Audit and define at minimum:

- Account profile: display name and any supported profile fields.
- Profile artwork/avatar: determine whether it is local-only or cloud-backed; VM-07 remains open until the owner requirement and implementation are verified.
- Listening history: event records, timestamps, played duration, deduplication, clear-history semantics and per-device consent.
- Listening-time totals: lifetime/monthly/daily totals and play counts. Establish whether these are derived from history, stored aggregates, or both; prevent double counting and stale totals.
- Favourites/liked tracks.
- Playlists: IDs, names, ordered track IDs, ordering changes, edits, deletion and conflict resolution.
- Library state: albums/artists and any supported saved-library collections.
- User preferences: theme, repeat, shuffle and other settings only where the owner-approved policy says they should follow the account across devices.
- Device-specific preferences: output route, audio quality, downloads, local folders, notification settings and other settings that should remain per device.
- Provider connections: YouTube/Google cookies, Spotify/Apple Music/Tidal OAuth credentials and Discord linkage must not be copied as ordinary account data. Respect provider security and reauthorization requirements.
- Local media: never upload audio bytes, private file paths or local-only tracks unless a separate explicit product design and consent authorize it.
- Search history and other sensitive telemetry: do not sync by assumption; follow the privacy inventory and explicit owner-approved policy.

Required engineering behavior:
- The authenticated Clerk subject is the identity authority. Gmail text, display name, local random IDs or user-entered account labels are not proof of identity.
- Every cloud record and mutation is bound to the authenticated account and authorized device/session.
- A fresh/empty device must never overwrite a populated cloud snapshot with defaults or empty collections.
- Define revisioning, merge semantics, idempotency keys, conflict handling and deletion tombstones per data type.
- Concurrent edits from two devices must converge deterministically or surface an explicit conflict. Never silently lose the newest edit.
- Distinguish cloud-cleared data from an empty local database, a never-backed-up device, an offline response, an authorization failure and a server error.
- Cloud deletion must not be undone by a stale device silently re-uploading old data.
- Retry only safe/idempotent operations. Preserve pending changes across app restart, token refresh and temporary connectivity loss.
- Show the user meaningful sync status: last successful sync, pending work, offline state, conflict requiring action and recoverable retry. Do not show false success.
- Enforce payload and batch limits without silent truncation. Preserve the established history bounds (250-event upload/restore batches, at most 100 metadata lookups per pass, reject overflow beyond the 5,000-event history limit rather than truncating) unless a separately reviewed schema/version change replaces them.
- Keep per-device history consent explicit. A second device reviews cloud history and separately opts in.
- Keep local-only data and provider credentials out of cloud payloads.
- Maintain schema versioning, migration compatibility and rollback plans. Do not run migrations against staging or production without explicit authorization.

Required acceptance:
- Seed known data on Device A, link Device B, verify no sign-out of A, and compare every supported data type on both devices.
- Edit the same object concurrently on both devices and verify deterministic conflict handling.
- Test offline edits, reconnect, process death, token expiry and repeated retries.
- Delete/clear cloud data and prove stale local state does not silently repopulate it.
- Verify history event dedupe and exact listening-time totals/play counts after bidirectional sync.
- Test new account, existing account, empty second device, account switch, revoked device and expired session.
- Verify provider credentials are never copied as normal cloud profile data.
- Run real PostgreSQL integration tests against the intended staging schema and capture evidence. Skipped DB tests are not a pass.

### 17.3 Post-stability UI/UX and visual identity revamp

**Tracking ID:** UX-REVAMP-01  
**Priority:** P2 product milestone after authentication, sync and core playback are stable.  
**Timing:** Do not mix this broad redesign into the Guardian/account reliability patches. Establish a known-good functional baseline first.

The owner wants a proper VOID Music visual refresh, including the app's colours/theme, visual styling, logo/app icon and potentially the displayed app name, while retaining the product's existing motion language and working interactions. This is a deliberate product-design phase, not permission for an uncontrolled rewrite.

#### Brand and visual system
- Audit every visible identity surface: launcher icon and adaptive/round icons, splash screen, app name/label, in-app logo, About screen, onboarding, notifications, widgets, Android TV banner, shortcuts, share surfaces, update UI, store/release metadata and screenshots.
- Propose a coherent VOID Music design system before implementation: primary/secondary/accent colours, surface/background/elevation rules, semantic success/warning/error colours, typography, icon family, corner radii, spacing scale, component states and dark/light theme behavior.
- Refresh colours, surfaces, gradients, cards, buttons, tabs, navigation, dialogs, sheets, menus, sliders, chips, player surfaces and artwork framing consistently.
- Review dynamic album-art theming so it does not produce unreadable contrast or unstable colour changes. Provide a stable user-selected theme option.
- Review all user-facing strings and translated locales for consistent product naming and clear copy.
- The user has asked for a logo and app-name refresh. Prepare design options and get owner approval before replacing the current identity assets or changing the displayed name.
- Keep the name change scoped to user-visible branding unless a separately approved technical migration proves a package/application-ID change is necessary. Do not rename Kotlin packages, database names, Room entities, DataStore keys, URI schemes, backup formats, deep links, protocol fields, service identifiers or server schema identifiers merely for visual consistency; these may be compatibility contracts.
- Preserve all upstream Mochy Music, ViviMusic, Metrolist and third-party credits and GPL-3.0 license obligations. The existing repository's AGENTS.md requires upstream attribution to remain clear when the app is renamed or rebranded. A VOID logo/name must never imply that VOID authored upstream code. Keep the credit visible in the required About/source/license locations.
- Check trademark, artwork and font licenses before shipping new brand assets. Do not copy another music app's identity or use unlicensed assets.

#### Screen-by-screen UX audit
Inspect and record before redesigning:
- First launch, onboarding, permissions and guest/non-login experience.
- Home, recommendations, recently played and content shelves.
- Search, suggestions, results, filters and search-empty states.
- Artist, album, song and playlist detail screens.
- Queue, full player, mini-player, transport controls and seek interactions.
- Lyrics, synchronized lyrics and translation states.
- Library, favourites, downloads, local files and import flows.
- YouTube Music sign-in/import and all external provider flows.
- Account, profile, Guardian/device status, cloud-sync status and history consent.
- Settings, theme selection, playback/audio settings, notifications and app information.
- Dialogs, bottom sheets, menus, snackbars, toasts, error surfaces and permission prompts.
- Landscape, small screens, large screens, font scaling, edge-to-edge system bars and Android TV where supported.

For every screen, record visual defects, navigation inconsistencies, clipping/overflow, awkward spacing, inconsistent components, poor contrast, confusing labels, inaccessible touch targets, loading behavior, empty/error states, and performance/recomposition issues. Do not infer a screen is good from a screenshot of one device.

#### Motion, touch and feedback requirements
- Preserve existing working animations and interactions unless the approved design explicitly changes them.
- Create a consistent motion specification for navigation transitions, shared-element transitions, bottom sheets, dialogs, content appearance, list changes, player expansion/collapse, play/pause state, queue changes, artwork transitions, loading/skeleton states and success/error feedback.
- Animations should be smooth, interruptible, state-driven and stable under rapid repeated input. Avoid abrupt jumps, flicker, layout popping, overlapping transitions, delayed taps, animation loops that waste battery and excessive motion that harms readability.
- Add consistent touch feedback to interactive controls: pressed/selected/disabled states, subtle scale/colour/ripple or spring response where appropriate, seek/slider feedback, tab selection, cards, queue rows and player controls.
- Haptics may be used selectively for meaningful actions if the device supports them and the user/system settings permit them. Do not vibrate on every tap.
- Keep touch targets usable (Android accessibility guidance recommends at least 48 dp for interactive targets), with TalkBack labels, keyboard/switch accessibility where applicable and contrast that does not rely on colour alone.
- Respect Android system animation scale and reduced-motion preferences. When motion is reduced, preserve state feedback and usability without forcing decorative animation.
- Profile on realistic mid-range hardware. Do not make expensive blur, shader, image decode or infinite animation work run continuously when off-screen or while the app is backgrounded.
- Do not promise a literal "no fallback" architecture. The app still needs safe, accessible fallbacks for unsupported devices, reduced motion, missing artwork, offline operation and provider/server failure. The requirement is no jarring visual fallback, no silent downgrade and no fake success: fallback states must be deliberate, visually coherent, clearly communicated and tested. Motion should degrade gracefully without breaking the action.

#### UI/UX acceptance gates
- Approved before/after design references and a reusable component/token specification.
- All major screens reviewed at supported screen sizes and font scales.
- No broken navigation, clipped text, overlapping controls or inaccessible interactive elements.
- Touch feedback works on every interactive component and does not block rapid interaction.
- Motion remains correct under rapid taps, navigation interruption, process recreation and background/foreground transitions.
- Reduced-motion/system animation settings are respected.
- Contrast, TalkBack semantics, content descriptions and touch targets are tested.
- No regression to playback, audio focus, queue, media session, lockscreen, Bluetooth, downloads, lyrics, account sync or provider integrations.
- Branding audit passes and all upstream/third-party credits remain intact.
- Performance and battery checks show no unacceptable regressions.

### 17.4 Full product A–Z audit inventory — required before declaring the project complete

The earlier handoff concentrated on Guardian and two-device synchronization because those were the critical known defects. That is not the full definition of the product. The next read-only audit must also inventory these domains and record exact source paths, test coverage, confirmed defects and unknowns:

1. **Build and repository health:** Gradle wrapper, JDK/AGP/Kotlin compatibility, dependency versions, reproducible build, build variants, manifests, resource merge, lint, static analysis, CI caching and license notices.
2. **Application lifecycle:** cold/warm start, splash, process death, state restoration, configuration changes, foreground/background, task removal, reboot and force-stop behavior.
3. **Authentication and identity:** Clerk initialization, token/session refresh, long inactivity, sign-in/sign-out, account switch, device linking, account mismatch, expired/revoked sessions and Guardian authorization.
4. **Playback engine:** play/pause/seek, queue, repeat/shuffle, next/previous, buffering, audio focus, interruptions, noisy-route handling, headset/Bluetooth, media session, notification controls, lockscreen, foreground service and recovery after process/network interruption.
5. **Search and discovery:** query input, debounce, pagination, provider aggregation, rate limits, empty/error states, duplicate results, cancellation and stale-result handling.
6. **Providers and imports:** YouTube/Innertube, YouTube Music, Spotify, Apple Music, Tidal and any other provider actually present; verify availability, terms, auth, rate limits, parser failures, fallback selection and graceful unsupported states. Do not claim support from a dependency alone.
7. **Library and playlists:** favorites, album/artist collections, playlist CRUD, order, duplicates, import/export, local tracks, deletion and cross-device merge semantics.
8. **Downloads and offline:** storage permission model, download lifecycle, cancellation, retry, duplicate naming, corrupt/partial files, storage full, offline playback, local-only data and data cleanup.
9. **Lyrics and artwork:** provider precedence, timed/untimed lyrics, translation, metadata correctness, cache invalidation, missing artwork, malformed assets and image decode performance.
10. **History and statistics:** event recording, debounce, duplicate prevention, duration accounting, time-zone boundaries, totals, pause/consent and cloud restore.
11. **Cloud and backend:** API contracts, auth, device authorization, schema, migrations, indexes, grants, transactions, idempotency, retries, limits, observability, backups and recovery.
12. **Settings and personalization:** theme, dynamic colour, high refresh rate, language, playback options, notification controls, privacy settings and persistence.
13. **UI/UX and accessibility:** full inventory in §17.3, responsive layouts, TalkBack, touch targets, contrast, font scaling, reduced motion and haptics.
14. **Privacy and security:** data minimization, local storage, encryption, Keystore failure, token handling, logging, analytics, consent, retention, deletion, export, third-party SDKs and network security.
15. **Notifications and integrations:** media notification, update notification, Discord activity, deep links, intents, widgets, shortcuts and Android TV surfaces where supported.
16. **Compatibility and performance:** supported Android versions, OEM variations, memory pressure, battery, startup, scroll jank, dropped frames, network latency and lower-end device behavior.
17. **Licensing and product identity:** GPL-3.0 compliance, upstream credits, third-party provider terms, fonts/icons/artwork licenses, branding and user-facing copy.
18. **Release engineering:** QA versus release variants, version code/name, signing continuity, checksums, artifact provenance, install/upgrade/downgrade policy, rollback and release communication.

Every item must end in one of four states: **verified working**, **confirmed defect**, **known limitation/unsupported**, or **not yet verified**. "Not checked" must never be represented as "working."

### 17.5 Revised phase order — stability first, redesign afterwards

The previously defined Phases 0–7 remain mandatory. Extend them as follows:

- **Phase 0 — Source-of-truth and recovery:** unchanged. Reconcile branches, PRs, local ZIP/backup and current source before implementation.
- **Phase 1 — Authentication/Guardian reliability:** include AUTH-01 long-inactivity logout investigation alongside VGA-01/02/03 and session/lease state separation.
- **Phase 2 — Profile sync and atomic restore:** include edit-generation safety, conflicts, account identity and data preservation.
- **Phase 3 — Library/history/cloud sync:** expand to the complete approved cross-device data matrix in §17.2, not only profile name/history.
- **Phase 4 — YouTube/provider auth and SecretVault:** transactional credential staging, rollback, cookie lifecycle and explicit navigation.
- **Phase 5 — Backend/database/deployment readiness:** schema, grants, origin isolation, staging and operational observability. Production remains separately locked.
- **Phase 6 — Fresh CI and physical QA:** full two-device and regression matrix; no unexplained skipped integration tests.
- **Phase 7 — Stable functional baseline:** freeze and document the approved functional baseline, outstanding limitations and rollback point. This is not a production launch authorization.
- **Phase 8 — UI/UX, motion and branding redesign:** execute §17.3 only after the stability gate and owner-approved design direction. Include app-facing name/logo/icon updates while preserving package/data/protocol compatibility and mandatory attribution.
- **Phase 9 — Post-redesign full regression and release candidate:** repeat all critical functional, security, accessibility, motion, performance, provider, sync, upgrade and physical-device tests on the redesigned build. Rebuild and sign only under the separately approved release process.

No phase is automatically authorized by being listed. The owner must explicitly authorize implementation. Production changes, migrations, merges, signing/release publication and distribution still require separate approval.

### 17.6 New audit evidence recorded on 2026-12-30

The following files were fetched from the documentation branch, which contains the integration-source snapshot described in §16. These observations are source-level only:

| Area | Exact evidence | Interpretation |
|---|---|---|
| App label and icon surfaces | app/src/main/AndroidManifest.xml, blob c29b47cce6d6cbf4a9d3f56e12cc21802cd7885f; application label is @string/app_name, icon/roundIcon use mipmap resources, and many launcher aliases expose selectable icons. | A logo/icon refresh must update the correct default, round/adaptive and selectable aliases, not just one PNG. |
| App-facing strings | app/src/main/res/values/strings.xml, blob ad49babf99c455818d556d4a1e8c98c1823e8ad2; includes theme labels, logout label and VOID-facing Discord copy. | Full string/locale audit is needed before changing the visible name/copy. |
| Existing motion/theme foundation | MainActivity.kt, blob 50865613ca6b3d878efffa1a7d1826df8219ed47; imports Compose visibility/shared transitions, fade/slide transitions, spring animation, dynamic theme, selected theme colour and high-refresh-rate settings. | The app already has a motion and theme system. Revamp must audit and improve it rather than replacing it blindly. |
| Guardian token/session checks | GuardianAccountClient.kt, blob f4debb511a72ea665e34a5ffb1e9aeedd94c4e5e; fetches current SDK session, checks JWT/session identifiers and rechecks subject/session ID around the challenge/execute operation. | These checks are important but do not yet explain AUTH-01 inactivity logout. |
| Existing app identity rules | VOID_MUSIC_BRANDING_STATUS.md, blob 7d056d2587538d15be67e462335e04bd0c965745; identifies VOID Music and VOID as app-facing identity/maintainer while retaining upstream credit. AGENTS.md, blob 4838eaa4963086d2267b453ee61e05ad02610a97, requires clear Mochy attribution and GPL-3.0 obligations. | App-facing brand changes are allowed only with accurate, visible upstream attribution; do not erase source history or rename compatibility identifiers casually. |
| Privacy constraints | VOID_MUSIC_PRIVACY_INVENTORY.md, blob 45e497968005f7ddbf8f7891cb875462087d4958. | Sync scope and privacy promises must be checked against the inventory; provider credentials, local-only media and account deletion must not be assumed to sync or be fully erasable. |
| Release constraints | VOID_MUSIC_RELEASE_CHECKLIST.md, blob 51b1cb3aee822a2b58de48c5073c2e45e6c4adee. | Existing checklist has separate staging/security/production gates. A redesigned build must repeat release checks; compile success alone is not a release pass. |

**Important audit limit:** this update did not identify the exact trigger for AUTH-01, did not run the app, did not query live Clerk policy, did not inspect every source file, did not test every screen/provider, and did not query live Render/Neon state. The full A–Z audit inventory above is a required work item, not a claim that every part has already been audited.

### 17.7 Document-maintenance rules for all future agents

Whenever an agent discovers a defect or makes a change, update this handoff with:
- Tracking ID, severity, confidence and whether it is owner-reported, source-confirmed, test-confirmed, staging-confirmed or device-confirmed.
- Exact affected paths, line ranges where available, commit SHA and relevant blob SHA.
- Reproduction steps using synthetic accounts/data, expected behavior, actual behavior and logs with secrets redacted.
- Root cause only when proven; otherwise record hypotheses separately.
- Patch summary, tests actually run, full pass/fail/skip counts and CI run links.
- Database schema/migration state and deployment evidence only if those were actually inspected or explicitly changed.
- Remaining risks, rollback strategy and next owner-approved phase.
- For UI changes, before/after screenshots or recordings, device/display/font-scale matrix, accessibility checks, motion settings and performance evidence.
- For cloud sync, the data-type matrix, consent state, revision/merge semantics and two-device results.

Do not delete older findings simply because a new agent believes they are fixed. Mark them resolved only with exact commit and regression-test evidence. Keep an audit trail of superseded assumptions.

### 17.8 Updated bootstrap prompt for another AI

> You are joining VOID Music as a supporting engineering agent. First read docs/VOID_MUSIC_MASTER_HANDOFF.md completely, then read AGENTS.md, CLAUDE.md, GEMINI.md and the project docs named in the handoff. This is an existing Android music application fork, not a greenfield project. ChatGPT is the primary architect/coordinator; you are a reviewer or scoped implementer only when explicitly assigned. Hermes is not used.
>
> Begin read-only. Report the current default branch, target branch, exact HEAD SHA, open PRs, changed files, CI status and whether every finding in the handoff is still present. Reconcile the owner's local D-2 ZIP/backup before touching profile synchronization. Investigate AUTH-01 (automatic logout after long inactivity) without assuming Clerk expiry, Guardian lease expiry and local state clearing are the same event. Audit the entire account/cloud data matrix; never allow an empty device to overwrite populated cloud state.
>
> The project also requires a post-stability UI/UX revamp: colours/theme, visible app name, logo/icons, typography, component consistency, screen-by-screen usability, smooth state-driven transitions, responsive touch feedback and optional meaningful haptics. Preserve existing working animations and behavior. Do not begin this redesign before the stability gate and approved design direction. Keep package IDs, database keys/schemas, URI/deep-link contracts and protocol identifiers stable unless a separate compatibility migration is explicitly approved. Preserve all required Mochy/ViviMusic/Metrolist/third-party credits and GPL-3.0 notices.
>
> Do not silently fall back, fake success, swallow errors or destroy local data. Do retain deliberate graceful handling for offline, missing-artwork, unsupported-device and reduced-motion cases. Never claim literal zero bugs; report exact verification evidence. Do not edit code, merge PRs, deploy, run migrations, publish releases, change secrets or touch production without the owner's explicit authorization. Return a prioritized A–Z audit with confirmed defects, owner reports, hypotheses, unknowns, exact source paths, test gaps and a phased plan. Wait for authorization before implementation.


### 17.9 Official Android design and accessibility references

Use current platform guidance during Phase 8 rather than inventing motion or accessibility rules:

- Android animation overview: https://developer.android.com/develop/ui/views/animations/overview — motion should communicate state changes; use subtle transitions and physics-based motion where it improves continuity.
- Android accessibility foundations: https://developer.android.com/design/ui/mobile/guides/foundations/accessibility — readable contrast, scalable text, semantics, TalkBack descriptions, non-colour cues, and meaningful haptic feedback.
- Android app accessibility guidance: https://developer.android.com/guide/topics/ui/accessibility/apps — interactive touch targets should be at least 48 dp where practical, with equivalent accessible actions rather than gesture-only flows.
- Android core app quality: https://developer.android.com/docs/quality-guidelines/core-app-quality — use as a regression checklist for navigation, visual quality, adaptive layouts and state preservation.

These are design references, not proof that the current app meets the requirements. The implementation must be validated on the project's supported Android versions and real devices.


### 17.10 Checkpoint recorded 2026-12-30 — implementation authorization and latest remote evidence

The owner has now explicitly authorized beginning work to resolve the outstanding VOID Music errors, with a target checkpoint/handoff update on 2027-01-01. This authorizes scoped application-code work on a dedicated working branch after source reconciliation. It does **not** authorize merging, production deployment, live database migrations, production configuration changes, signing/releasing, or publishing an APK.

Latest remote evidence rechecked during this checkpoint:

- Repository: `voidcloit26-lab/Void-Music`.
- PR #9 remains open and draft, head branch `feat/void-two-device-sync-integration-20261205`, head SHA `8f07acdd642fcdbc7bc63008b815d52ce5d2478a`, base branch `feat/account-profile-sync-backend-20261205`, base SHA `690f4ec4d5768807ab04e84766fbeedc6493d399`.
- PR #9 changed-file inventory contains the QA-only Guardian client/runtime, profile name, extended-library/history sync, consent, restore and test files listed by the GitHub PR file API. Do not treat this branch as merged or released.
- PR #9 backend workflow run `47670794113` completed successfully. Its log reports 602 Python tests passed and 14 PostgreSQL tests skipped because local PostgreSQL was not provisioned. The skipped database tests remain an unresolved verification gap.
- PR #9 Android QA workflow run `47670794178` completed successfully; the QA-only Android build and Kotlin unit-test task succeeded and uploaded artifact `void-guardian-v2-qa-apk-not-release` (artifact ID `15996688242`). This is a QA artifact, not a release APK and not proof of physical two-device acceptance.
- CI warnings observed: x86-only native library warning; deprecated Kotlin `CoroutineScope.launch(NonCancellable)` use in `DiscordViewModel.kt:85`; deprecated `flush()` calls in tests; unnecessary non-null assertions in skin parser tests; GitHub Actions Node.js 20 deprecation warnings. These require triage by relevance and supported build targets; do not automatically classify every warning as a runtime defect.
- Nine PRs were still open at the checkpoint: #1 branding/update channel, #2 empty-device snapshot guard, #3 verified Clerk display name, #4 account-scoped profile sync, #5 profile editor integration, #6 append-only history writes, #7 opt-in automatic history sync, #8 extended-history append-only safeguard, #9 combined cross-device QA integration. Re-fetch status and dependencies before changing or closing any PR.
- The owner's local D-2 ZIP and backup have **not** been supplied/reconciled in this checkpoint. This is a blocking source-of-truth dependency for any work that may overwrite or conflict with the local profile restore changes. Do not recreate or discard D-2 from memory.
- The remote PR #9 workflow is historical (2026-12-06) and does not constitute a fresh run against any new fixes made after that SHA.

Immediate authorized sequence:
1. Obtain and compare the owner-held D-2 ZIP/backup with remote branches before changing profile restore implementation.
2. Establish a dedicated working branch from the verified integration base; do not edit the documentation branch as an application-code branch.
3. Re-run the full current source/PR/CI audit and classify each finding as owner-reported, source-confirmed, test-confirmed, staging-confirmed, device-confirmed, fixed or not verified.
4. Fix the highest-risk authentication/session/Guardian and data-loss issues first; then profile/cloud/history sync, provider authentication and playback defects.
5. Add regression tests for each confirmed defect and run fresh backend, Android unit/build, PostgreSQL integration and physical two-device checks where applicable.
6. On 2027-01-01, update this handoff with actual commits, files, test run links, pass/fail/skip counts, unresolved issues and the exact next action. Do not mark a defect fixed merely because code was edited or a build passed.


## 18. Full bug and failure audit — 2026-12-30

The separate first-pass code audit is maintained at [`docs/VOID_MUSIC_FULL_BUG_AUDIT_20261230.md`](./VOID_MUSIC_FULL_BUG_AUDIT_20261230.md). It records the repository/default-branch versus integration-branch distinction, exact integration and PR SHAs, confirmed source findings (AUTH-01, VGA-01/02/03/05/06/07/08/10/11, VM-06, production-origin guard), QA/environment gaps, CI evidence, unverified product areas and the next-account bootstrap. The audit is read-only evidence, not proof that every file/device/provider has been exhaustively tested. The next AI must refresh branch refs and PR/CI state, obtain and reconcile the owner's D-2 ZIP/backup, and verify every finding before implementation. The detailed report is the active bug inventory and should be updated alongside this master handoff.


## 19. Latest audit continuation checkpoint — 2026-12-30

The full bug audit was extended with a second source-review pass. The active report is now `docs/VOID_MUSIC_FULL_BUG_AUDIT_20261230.md`, latest documentation commit `6a6a040f9763d29fd2af23722805b305ddfc62b3`. Read that report together with this handoff; it is the current detailed defect and verification-gap register.

### 19.1 Repository state rechecked

- Repository: `voidcloit26-lab/Void-Music`; default branch `main`.
- `main` HEAD: `5edfcfb808de8311f105b30d29208f0351a72ccb`.
- PR #9 integration head: `feat/void-two-device-sync-integration-20261205` at `8f07acdd642fcdbc7bc63008b815d52ce5d2478a`.
- PR #9 base: `feat/account-profile-sync-backend-20261205` at `690f4ec4d5768807ab04e84766fbeedc6493d399`.
- PR #9 is 67 commits ahead and 0 behind its declared base, with 25 changed files.
- Comparing the integration head directly with `main` yields a diverged history (939 ahead, 128 behind). Do not treat this as a simple merge to main or rebase the feature chain blindly.
- All PRs #1–#9 remain open, draft and unmerged. PR #9 currently has no review submissions or inline review threads returned by GitHub.
- `main` and the integration branch report branch protection disabled. This is a repository-governance risk to review separately; do not change repository settings without approval.
- The integration tree has 3,562 entries and the recursive tree response was not truncated. This is not a claim that every entry was manually inspected.

### 19.2 Additional findings added to the active audit

- **CI-05:** the dedicated PostgreSQL workflow only runs `guardian.test_postgres_store`, triggers on pushes to `test` or manual dispatch, and does not run automatically for PR #9. `guardian/test_extended_postgres_v4.py` uses a different environment variable and is not included in that workflow. The 14 skipped PostgreSQL tests remain a real gap.
- **PROV-01:** Spotify Web Player fallback is used when the web-player query is absent, but a later playlist/track query failure propagates instead of falling back to the Web API. The owner's playlist 403 is reported; the specific root cause is not yet proven.
- **WEB-01 / WEB-02:** WebView cookie cleanup does not await `setCookie` completion callbacks; provider import HTTP 403 responses are reduced to generic messages without safe structured error-code parsing.
- **PLAY-01:** playback reconnect logic has pure policy tests but lacks direct MusicService/connectivity integration coverage and dedicated ProviderSwitch tests. The unexpected Google login after reconnect remains a separate unproven navigation/session-restoration issue.

These findings are recorded with evidence labels, source paths, test requirements and confidence limits in the active audit. Do not mark them fixed without regression and integration evidence.

### 19.3 Owner instruction — current scope takes precedence

The latest owner instruction is to **continue the A–Z audit and update the documentation**, and the owner will ask for the new-account handoff prompt when ready. Do not ask for that prompt request now and do not prematurely switch the workflow.

This latest instruction clarifies the current work mode: continue read-only source inspection and documentation updates. The earlier §17.10 checkpoint is retained as historical context, but it must not be interpreted as permission to begin application-code changes in this turn. Wait for the owner's explicit implementation-start instruction. The owner's D-2 ZIP and backup are still not supplied or reconciled; do not overwrite, reconstruct or discard their local profile-restore work.

No application code, database schema/data, Render deployment, Neon setting, production configuration, PR state, signing key or release artifact was changed in this continuation. Only the documentation branch was updated.

### 19.4 Remaining audit work before implementation handoff

1. Continue source inspection beyond the selected Guardian/provider/playback files: full library and playlist persistence, downloads/offline, search/discovery, lyrics/artwork, notifications/media session, lifecycle, permissions, UI/accessibility, build variants and release pipeline.
2. Trace all Clerk sign-out/session restoration and navigation entry points for the long-inactivity logout and unexpected Google login reports. Separate Clerk identity, Guardian lease, YouTube provider cookies and local app state.
3. Reconcile the owner's D-2 ZIP and backup with the exact remote integration/base branches before touching restore code.
4. Recheck live Render and Neon state read-only when the required connections/context are available; never infer current deployment state from December 5 documentation.
5. Recheck all stacked PR dependencies, changed-file diffs and latest CI before proposing a working branch.
6. Keep the 2027-01-01 checkpoint as a documentation checkpoint: record only evidence actually collected by that date, with exact SHAs, tests, skips, unresolved issues and next action.

The new-account bootstrap remains in §17.8. When the owner asks for it, refresh the prompt so it points to this latest audit and explicitly instructs the new account to begin with source reconciliation, not blind implementation.


## 20. Database migration and cancellation audit addendum — 2026-12-30

The detailed audit received another update. Latest report commit: `e24fe278f6082e9ec6d22e7e29d7ca3b2fc21f3b`. The report now includes DB-01, DB-02 and CANCEL-01 in addition to the prior Guardian, provider, CI, WebView and playback findings.

### New findings

- **DB-01 — Room migration test gap:** database schema version 45 is declared with `exportSchema = false`; the inspected test inventory did not contain a dedicated Room migration test covering every supported upgrade path and data preservation.
- **DB-02 — Destructive fallback risk:** non-protected database plans allow `fallbackToDestructiveMigration(dropAllTables = true)`. The visible migration registry does not provide an edge/path from every historical version to v45. Confirm the actual supported installed-version matrix before any release or migration change; do not assume a user's library can be safely upgraded.
- **CANCEL-01 — Cancellation semantics:** backup listing and retention cleanup, plus provider switching, use broad `runCatching` around suspend calls. These can convert coroutine cancellation into an ordinary failure. The main backup/restore paths already explicitly rethrow cancellation; preserve that pattern.

### Current engineering priority

1. Keep the existing P1 Guardian session and cloud data-loss findings at the top.
2. Close the PostgreSQL/extended-library CI gap and add Room migration fixtures before any staging acceptance.
3. Fix Spotify fallback/error classification with a reproducible synthetic-account test.
4. Add cancellation-safe cleanup and provider-switch tests.
5. Keep WebView cookie lifecycle and playback reconnect tests in the regression suite.

No application code was changed by this addendum. It is audit evidence and implementation guidance only. The D-2 ZIP/backup reconciliation and explicit implementation-start gate in §19.3 remain in force.


## 21. Actual cross-device sync contract — verified 2026-12-30

The source audit identified a critical distinction between cloud backup, automatic upload and restore. The active bug report now contains SYNC-01 through SYNC-04. The manual QA checklist was corrected in the documentation branch at `VOID_MUSIC_TWO_DEVICE_SYNC_QA.md`; do not use the old assumption that sign-in alone automatically restores every category.

### What currently syncs, and how

| Data category | Current source behavior | What a second device must do |
|---|---|---|
| Profile name | Account-bound profile read/write during verified session refresh and explicit save | Verify after account refresh; investigate if the cloud name is not applied |
| Favorites + independent editable playlists | Explicit first backup; automatic additive upload after consent; no automatic restore | Use **Restore my saved library** and confirm; only then consider enabling automatic backup |
| Provider-managed/imported/system playlists | Excluded from the base cloud snapshot | Not covered by current base sync |
| Albums/artists | Separate extended metadata backup; automatic additions upload; no automatic restore | Review and confirm extended restore |
| Listening history | Separate reviewed backup; per-device consent; automatic bounded append upload and restore | Review backup and enable history sync separately on each device |
| Playback preferences | Explicit preference flow captures/restores repeat and shuffle; theme is accepted by schema but not captured/applied by this flow | Do not assume theme sync |
| Downloads, audio bytes, local paths, provider credentials | Excluded | Must remain local |

### Critical implications for the reported empty second device

- Linking a second device should not revoke the first device when the supported **add device** flow is used. Recovery is a separate operation and can revoke other registrations.
- Sign-in/device linking alone does not restore base favorites and independent playlists. The second device must use the explicit **Restore my saved library** flow.
- Automatic base backup is additive upload-only; it is not a background two-way restore mechanism. It expects the local library to match the cloud baseline before enabling.
- Albums/artists also require a reviewed restore. History has its own manual backup and per-device opt-in.
- This explains an empty second device only if the restore flow was not completed or the missing data falls outside the supported snapshot. If the user already performed manual restore and still sees zero data, that is a separate failure requiring backend response, revision, snapshot and device evidence.

### Required implementation decision

The product requirement is real cross-device account sync. Decide whether the intended UX is:
1. preserve the current explicit/manual restore but make it unavoidable and clearly explained during second-device setup; or
2. add a safe post-link restore proposal with preview, per-category consent, local conflict detection, account/session fencing and atomic apply.

Do not silently restore over local data. Add tests for empty/partial local state, provider-managed playlist exclusions, first-device upload, second-device restore, duplicate restore, local conflicts, history opt-in independence, cloud clear and offline recovery.

The corrected QA checklist now explicitly separates sign-in/link, base library restore, extended restore and history consent. Run it only after rechecking current staging service SHAs and database migrations; the December 5 infrastructure note is historical, not live-state evidence.


## 22. Cross-lane sync consent failure — 2026-12-30

The latest audit added **VGA-12** and **QA-06**. Latest detailed report commit: `08e4261ccb07ee8db4bc11915ca7ca39461aa0af`.

A 403 response can clear persisted consent in all three automatic-sync lanes:

- Base favorites/playlist sync clears its consent for 401 and 403 because only I/O, 429 and 5xx are treated as retryable.
- Extended album/artist sync clears its consent for 403.
- Listening-history sync clears its consent for 403.
- The backend currently maps challenge/access denial and membership denial to the same 403 error code, so the Android workers cannot distinguish transient challenge failures from authoritative denial.

Treat this as a high-priority shared protocol/state-machine issue, not three unrelated UI bugs. The fix must introduce typed server errors and consistent retry/review/revoke policy while preserving fail-closed authorization. Add direct tests for every worker state transition.

The source/test inventory also lacks direct Room/DataStore integration tests for the actual cloud adapters and restore transactions. Add those before claiming two-device synchronization is verified. Pure policy tests are not sufficient evidence.

The active QA checklist now distinguishes:
- base favorites/independent-playlist manual restore,
- extended albums/artists reviewed restore,
- per-device history backup/consent/automatic restore,
- unsupported provider-managed playlist and local/download categories.

No application source was modified. Documentation-only changes remain on the docs branch; D-2 reconciliation and the explicit implementation-start gate remain unchanged.


## 23. Second-device link versus recovery — critical logout distinction

The active audit now includes **DEVICE-01**. Latest detailed report commit: `877f483455ed14e837f4a95a5a875d40eec54c78`.

The protocol has two intentionally different actions:

- `add_device` → calls `register_device()`, adds the new device and does not revoke the existing phone.
- `recover` → calls `recover_linked()`, revokes all other active device registrations and rotates the recovery secret.

The account UI presents separate **Link this device** and **Recover existing account** choices and warns that recovery revokes other devices. Backend tests cover the distinction.

This is a high-priority explanation candidate for the reported PC-login/phone-logout behavior. The exact action used in the historical PC flow is not yet known. During implementation/QA, trace the UI route and prove ordinary second-device setup always invokes `add_device`; never use recovery as a normal link flow. If the phone is revoked after a confirmed `add_device` request, treat it as a separate defect.

The two-device QA checklist was updated to require the add-device flow and explicitly prohibit recovery during ordinary second-device acceptance.


## 24. Reconnect → Clerk gate → cached lease deletion — high-priority source trace

The active audit now includes **AUTH-02**. Latest detailed report commit: `92ee920361652d2620f8fef739b9ee2a1f553797`.

The inspected source establishes this chain:

- `MainActivity` starts `GuardianGate.watch()` while active and redirects when authorization returns false.
- `GuardianV2Runtime.allowed()` treats a null/mismatched Clerk user/session or any caught cache error as `false`.
- `GuardianGate.watch()` calls `clearIfLocked()` on that false state.
- `clearIfLocked()` calls `revokeLocked()`, which clears the encrypted session-bound `GuardianLeaseCache`.
- The gate opens `ClerkQaActivity`; its auth screen displays sign-in when the Clerk user or active session is null.
- The returning-user restore path requires the exact cached account, subject, session and install timestamp. Once the gate has deleted the cache, that restore path cannot succeed; a fresh online lease authorization is required.

This is the strongest source-level match found so far for the owner's report that an account login screen appeared after reconnect and ownership verification then failed. The exact transient Clerk state on the physical device is not yet proven.

**Implementation requirement:** separate transient/unknown Clerk initialization and refresh states from authoritative sign-out/revocation. Playback must remain fail-closed when authorization is uncertain, but the encrypted lease cache must not be destroyed merely because a user/session flow is temporarily null or a cache read throws. Delete it only for explicit sign-out/account switch or verified authoritative revocation. Add deterministic reconnect, session-flow, token-refresh, process-death, Keystore/I/O and explicit-revocation tests.

Do not “fix” this by allowing playback during an unknown auth state, skipping signature checks, or extending an expired lease. The safe fix is state separation plus bounded recovery, not weaker authorization.


## 25. Distinguish Guardian login from YouTube provider login

The active audit now includes **NAV-01** and **QA-07**. Latest detailed report commit: `d94bc7e6b8f0108b89ee91da043bb6344fb5f28c`.

There are two different sign-in experiences:

- **Clerk/Guardian account auth:** MainActivity's Guardian gate can redirect to ClerkQaActivity when account authorization fails. This is the source path tied to AUTH-02 and the cached lease deletion risk.
- **YouTube Music provider auth:** AccountImportScreen opens the YouTube login route from an explicit sign-in/switch-account action. SetupWizard can auto-open its provider browser only while the wizard is already on ProviderSetup and the import session requires sign-in. No direct normal-playback connectivity callback navigating to that route was found in the inspected paths.

During QA, identify which screen actually appears. Keep the Clerk account session, Guardian device lease and YouTube provider cookies separate. Do not “repair” one by clearing or replacing another.

The test inventory also lacks direct GuardianGate/GuardianV2Runtime/GuardianLeaseCache state-machine tests. Add instrumentation coverage for transient Clerk state, cache preservation, explicit sign-out, session replacement, Keystore failure and authoritative revocation before claiming the reconnect bug is fixed.
