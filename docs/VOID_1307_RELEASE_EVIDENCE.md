# VOID Music — verified 1307 release evidence and remaining gates

Date: 2026-12-02. Single account per installation; no public release approval. Do not repin, modify or rebuild the passing private candidate for documentation-only changes.

## Verified evidence

Source revision `2c1b4fd29d04920c529b5224ccc82d975d3c5813`, builder `839bb6be5a033e71b4e2be7824352b3aaff62dcf`. Both candidate branches match these commits. Both uploaded ZIP archives passed CRC checks. Embedded APK and extracted APK SHA-256 match the uploaded build report: `a695b778673b34c59c00b42b3a78637070b9d0c84b75ac86cbdf777749a063b8`. Package online.voidbot.music, version code 79, version 8.4.12 build#1307; build reports verify v2 signature and the expected permanent certificate. This is private QA evidence, not device acceptance.

Executed reports: 345 Android tests across 67 JUnit suites, zero failures/errors/skips; 36 mandatory methods present. 241 Guardian, 60 security, 8 maintenance, 8 report validator, 7 artifact, 4 release preflight, 4 locale tests: 677 reported executions (suite overlap possible). Default/Clerk-disabled compilation, protected compilation and tests, release lint, assembly, disposable PostgreSQL migration and artifact hygiene succeeded. Nine audited backend dependencies, zero reported known vulnerabilities and no skipped dependencies. These are point-in-time results.

## Branding disposition

The actual branding report has zero errors and six notices. Five English notices are intentional:
- backup_strings.xml:77 — historic WebDAV directory name, not the current app identity.
- mochy_strings.xml:494 — credit to original developers; retain.
- storage_strings.xml:59,75,85 — historic download/export directory names; retain to avoid losing compatibility and misleading users about actual paths.

The locale report inspected 272 files and found zero pending edits under its reviewed allowlist. The broad legacy-word scan flagged 50 translated files, not 50 confirmed user-visible errors. It includes identifiers, resource names and comments. Do not mass-replace names, storage paths, notices, aliases or format placeholders. Complete a text-node review if further visible branding issues are reported. No translation completeness claim.

## Staging readiness

The two configured public account/business /healthz endpoints returned HTTP 503 during a read-only fetch. The source confirms these are actual health routes. This is not a diagnosis of the cause; cold start, deployment state or configuration remain possibilities. No Render workspace was selected and none was assumed. Verify the authorized workspace, exact service identifiers, deployment state, health/readiness and appropriate test-account history before enabling updates or maintenance. Do not deploy, rotate credentials or change production based on a health response alone.

Neon scheduled preview is enabled for December 3, 03:00 UTC / 08:30 IST. Prior direct read-only preview and restricted-role permission checks passed. Scheduled execution has not yet been observed. No automatic deletion, archival apply, schema changes or production maintenance authorized by this document.

## Secure update readiness

The tested private binary deliberately has VOID_STABLE_UPDATE_ENABLED=false and VOID_V2_PRODUCTION_ENABLED=false. Review of the pinned Gradle configuration confirms that stable builds require a permanent signer, Guardian V2 and canonical version metadata. Production also requires distinct canonical HTTPS origins, production Clerk configuration, independent validated lease/release keys and stable update enforcement. The release preparation helper verifies APK metadata and takes a sequence, minimum and expiry; the release policy rejects sequence rollback or reuse. Tested security and release preflight reports do not establish a live production update service. Never publish the 1307 staging binary as a production update. Verify authenticated release checks, actual signature and hash, stale/expired policy rejection, safe download, rollback behavior and same-package upgrade on disposable staging devices. No release registry or minimum version changed.

## Distribution and privacy

Public source: https://github.com/voidcloit26-lab/Void-Music/tree/2c1b4fd29d04920c529b5224ccc82d975d3c5813 . GPL-3.0 license and original attribution retained. The private build depends on a separately obtained and pinned Discord native SDK. Public GPL corresponding source and build/installation instructions need to cover the actual distributed variant, and redistribution of the combined application must be permitted; a public source link alone is not enough.

References for review:
- https://www.gnu.org/licenses/gpl-3.0.en.html (especially sections 1, 5 and 6)
- https://support-dev.discord.com/hc/en-us/articles/30225844245271-Discord-Social-SDK-Terms
- https://discord.com/developers/docs/social-sdk/index.html

Confirm that the SDK license and the exact intended non-game music-player use/distribution are permitted. Do not redistribute SDK files or represent private test access as a public license. If permission/compatibility cannot be established, an SDK-free release is an alternative, but would change Discord presence behavior and requires a separately approved candidate. Review external music provider terms and content rights; do not assume universal rights from public API access.

The privacy inventory is a technical draft, not a final public policy. Before distribution verify actual retention, deletion and access-request processes, operator/contact details, connected services, cloud metadata scope and Android permissions (especially microphone, all-files access, overlays and package installation). Keep optional permissions feature-scoped, and provide accurate explanations. Do not promise automatic deletion while apply is disabled, or guarantee immediate offline revocation. No payment activation.

## Public build instructions — initial, SDK-free reproduction only

Check out the pinned public revision; use Android Studio or the checked-in Gradle wrapper with JDK 21. The verified private build used Android platform 37.0, build-tools 36.0.0/37.0.0, NDK 27.0.12077973 and CMake 3.22.1. Configure the local SDK path. With private SDK/Clerk/Guardian/stable/production variables disabled or unset as appropriate, run the verified default compile task:

```sh
VOID_CLERK_QA_ENABLED=false VOID_GUARDIAN_V2_ENFORCED=false VOID_NATIVE_RPC_AUTHORIZED_PRIVATE_TEST=false VOID_STABLE_UPDATE_ENABLED=false VOID_V2_PRODUCTION_ENABLED=false ./gradlew --no-daemon --console=plain --no-configuration-cache --max-workers=1 :app:compileArm64GmsFastKotlin
```

This is the default compilation route, not an independently reproduced full corresponding-source build or an official signed protected APK. Keep all private signing materials and credentials outside source distribution. Exact full-variant build instructions and lawful SDK access still need review.

## Final blockers

Physical-device installation, playback, performance, Discord presence, account lifecycle and cloud acceptance remain pending. The maintainer may defer installation until release preparation, but the binary cannot be certified for real-device use without testing. Preserve the current passing APK. Do not initiate additional Codemagic runs just for this documentation. Repair staging readiness before release and review scheduled preview and explicit maintenance apply approval separately.

## Render staging troubleshooting — December 2, 2026, follow-up

The maintainer explicitly authorized inspection and safe troubleshooting of the two Guardian staging services in My Workspace, excluding unrelated services. Both services are on the free plan in Singapore and are not administratively suspended. Latest deployments remain live: Account API `f96ea6ccb181994b94f2371f39e4c57561a95544` (deployment `dep-dc7ah768bjmc73fjbcp0`), Business API `5332f3feeceb57ecbf7609ee75a01d7376917e59` (deployment `dep-dc7ah7h5efls73fpalj0`). These are the previously deployed backend revisions, not the Android candidate commit.

The historical logs show orderly termination after approximately 15 minutes of inactivity and successful startup on subsequent requests. Both current instances booted workers at about 15:44 UTC. After startup, read-only public health checks returned ready for staging-v2 and unified-business-staging (payments disabled). Render application logs independently corroborate GET /healthz HTTP 200 at 15:50:49 UTC (21:20:49 IST) for both services. No error-level log entries were observed in the inspected 15:40 UTC onward application-log window (10 account entries and 9 business entries, no additional pages). Earlier 503 responses are consistent with free-service cold starts; this is not an availability guarantee. No deployment, restart command, environment change, plan upgrade, or external keep-alive was necessary or performed.

Separate restricted-role read-only database transactions verified the exact staging database and both runtime/business login identities. Each role can SELECT the claim_history_v6 view but cannot SELECT the claim_archive_v6 base table. Actual aggregate SELECTs under each role returned the same claim-history count (0) and membership count (1); no account identifiers or individual records retrieved. This verifies database-level history read access, not authenticated API history/profile behavior or live archive-aware feature configuration. Those remain unverified; native scheduled preview is still pending. No automatic apply, code deletion, production change, unrelated-service modification, APK change or additional build.

## Archive-aware backend preflight — December 2, 2026

Compared all 55 top-level non-test Python modules in guardian/ by Git blob hash between the tested 1307 source and each live staging backend commit. For each service 54 match exactly; the sole difference is guardian/release_policy.py (newer policy validation bounds, explicit types and canonical field-set validation in 1307). The archive reader, activation code handling, both stage factories and archive grant validator are identical. This is a bounded source comparison, not evidence of identical runtime environment/dependencies or every repository file. Stable updates remain disabled in the tested APK; do not promote a backend solely to eliminate this source difference without a targeted deployment plan.

Reproduced the actual claim_archive_v6.verify_stage preflight using each restricted staging login in read-only transactions. All seven required claim-history columns resolved with LIMIT 0. For each role, all five base-table privileges (SELECT, INSERT, UPDATE, DELETE, TRUNCATE) denied; view SELECT allowed and four write privileges denied; both maintenance functions' EXECUTE denied. All 24 permission checks across the two roles passed. No personal records read or modified. Archive feature requires collective support in ActivationCodes. The same source verifies the archive schema before constructing either application and performs code collision checks against historical digests when archive awareness is enabled. The configured public health response does not expose whether the optional archive flag is actually enabled; no safe environment-variable readback tool is available here. Do not assume a source match establishes feature activation.

### Ordered maintenance activation gate (not executed)

1. Verify the first scheduled read-only Neon preview invocation, including exact project/branch/role, aggregate results, absence of failures and duplicate schedule configuration. Preserve the existing read-only job.
2. Confirm the two live staging services have collective support enabled and set archive-aware mode only as a separately reviewed, reversible staging configuration change. Confirm startup/health; preserve previously working configuration. Avoid blindly replacing environment variables or redeploying the Android app.
3. With a disposable staging account, compare authenticated account-profile and owner-history responses before and after a controlled archive fixture, including membership type, renewal totals, history and replay denial. Do not expose MFA, session or recovery codes. The database permission checks above do not substitute for this API-level check.
4. For any future automated apply implementation, use a new restricted maintenance identity with a fixed, bounded operation; never reuse the current preview, runtime or business role. Derive a unique durable run key from the approved schedule and scheduled occurrence, reject stale occurrences, and insert it under the existing writer advisory lock in the same transaction as bounded maintenance. Compare account/membership and claim-history invariants before commit; roll back the entire transaction on mismatch. Verify duplicate delivery, concurrent writes, transaction failure/retry, old occurrence and batch-cap behavior on disposable PostgreSQL. No production or staging apply migration executed in this pass.
5. Obtain explicit approval of the exact staging deletion/apply target and recovery checkpoint before enabling any scheduled mutation. Keep used recovery codes outside this cleanup job; existing recovery rotation and account state are separate. Do not schedule account, membership, library, or audit deletion.

No APK change, build credit, deployment, environment mutation or database mutation in this follow-up. Authenticated history and physical-device acceptance still require a real session/device; scheduled execution cannot be certified before it occurs.

## Restricted preview execution and isolation recheck — December 2, 2026 (16:06 UTC onward)

Resumed from 68831a4 on the finalization branch; comparison was identical before this documentation-only change. The approved private APK/source/builder pins remain untouched. Re-read the two authorized Render staging deployments in My Workspace: both latest deployments are still marked live at the previously documented revisions and not administratively suspended. The log window beginning 15:50 UTC contains the two health HTTP 200 requests at 15:50:49 and worker exits at 16:05:49 consistent with inactivity. Live deployment status is not continuous endpoint availability; no fresh endpoint response was asserted in this pass. No service changes.

Connected to Neon project flat-bonus-98518766, branch br-crimson-resonance-biipjrjf, database void_guardian_v2_stage; PostgreSQL 17.12. Catalog inspection shows 19 base relations plus the claim-history view in guardian_v2_stage. Under guardian_v2_stage_preview, all 20 relations deny SELECT and all four checked mutation privileges (INSERT, UPDATE, DELETE, TRUNCATE). Preview has USAGE but not CREATE in guardian_maintenance_preview, neither in guardian_v2_stage. The sole permitted maintenance-related function is guardian_maintenance_preview.counts(); both underlying maintenance functions deny EXECUTE. All nine role/function privilege expectations across preview, runtime and business were met: only preview may invoke the aggregate wrapper.

Inspected the actual SECURITY DEFINER wrapper: search_path is pg_catalog, exact database/owner/session-user and read-only transaction are required before both underlying functions are called with apply_changes=false and batch_limit=1000. Executed SET TRANSACTION READ ONLY, verified database, restricted session identity and transaction_read_only=on, then called the wrapper. Aggregate result: mode=preview, unused_single=1, unused_collective=0, consumed_single=0, consumed_collective=0. No identifiers, digests or individual rows retrieved. A separate negative test using the same preview role in a read-write transaction correctly rejected the call with SQLSTATE P0001 (preview identity or transaction mismatch); the guard runs before either maintenance call. No deletion, archive, data mutation, configuration change or APK build.

This is a successful manual rehearsal, not the native scheduled invocation. The connected automation read action returned HTTP 404; did not create a second schedule or assume the December 3 job ran. Confirm the scheduled run independently at/after December 3 03:00 UTC (08:30 IST), with restricted identity, read-only mode, aggregate output and single occurrence. Counts may change naturally and must not be required to equal the manual result.

### Authenticated release acceptance protocol (not executed)

- Use an explicitly disposable staging account and authorized owner session on the existing signed 1307 build; no production users or personal codes. Capture only sanitized statuses and aggregate/non-identifying evidence. Verify the archive-aware and collective feature configuration on both services before controlled fixture testing; deployment source equivalence is insufficient.
- Baseline: record account profile, membership state/expiry, renewal and claim history, library visibility and owner history; verify normal login and recent-factor challenge behavior. Keep current private binary and update settings unchanged.
- Exercise controlled single and collective redemption, cancellation and replay denial. Compare history and membership state before and after an approved isolated archive fixture, checking original/renewal expiry, ordering, no duplicated claims and no library loss. Verify expired/used code behavior and recovery-code rotation separately. Do not alter actual staging retention timestamps to manufacture eligibility.
- If any mismatch, denial outside expected access-control behavior, or uncertain feature configuration appears, stop the activation sequence; preserve evidence and restore only the explicitly approved configuration/fixture checkpoint. Do not enable scheduled mutation as a workaround.
- Before automatic apply, independently verify a bounded, idempotent maintenance implementation with duplicate/concurrent/stale delivery and rollback tests in disposable PostgreSQL. The current preview role must stay read-only. Explicit approval of the exact apply target and recovery checkpoint remains required. No implementation or execution of automated apply claimed here.

No Codemagic run started, production update activated, or Render environment modified. Authenticated API/device acceptance and distribution clearance remain open.
