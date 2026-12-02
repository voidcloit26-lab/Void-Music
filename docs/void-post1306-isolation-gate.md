# Post-1306 isolation release gate

Current protected Android builds deliberately allow only the verified owner of the installation's existing library. AccountStorageNamespace is a naming contract, not an active account switch. Do not change GuardianLocalLibraryOwner's OTHER or UNAVAILABLE denial until all isolation gates pass.

## Coordinated implementation gates

- Select a server-verified account before opening account-specific storage. Treat pending selection as untrusted; retain the existing owner's database, settings, device key, lease and media without moving or deleting them.
- App.kt currently initializes SecretVault, preferences and injected MusicDatabase during application startup. AppModule.kt owns singleton Room, Media3 database provider, player and download caches. MusicDatabase.kt has a separate database builder. Route every builder and singleton consistently; no alternate default path or destructive migration.
- Account scope must extend to DataStore.kt, SecretPreferences.kt, SecretVault.kt, StoragePlaces.kt, CloudAccountStore, cloud backup workers, GuardianLeaseCache, GuardianSyncConsent and native provider/session state. Secondary accounts must not inherit external storage destinations, access tokens, download files, cloud baselines or background jobs.
- Quiesce playback, download queues, background workers, cloud sync, provider/Discord state, caches and observers before switching. Restart or rebuild account-scoped dependencies only after an authenticated selection; stale asynchronous callbacks must be rejected. Keep sign-out and explicit opt-out independent of account data erasure.
- Verify two separately entitled accounts on the same Android installation: no shared playlists, favourites, history, downloads, settings, credentials, media index, or backup consent; switch back and confirm exact data retention. Repeat after process death, offline restart, expired lease, failed sign-in, sign-out during download/sync, corrupt marker, and migration failure.
- Keep account switching disabled until instrumented device tests and full Android compilation pass. No production migrations or cleanup apply from this gate.

## Current patch

Automatic sync now captures a generation ticket before queued startup and authorization work, rejects stale consent before preparing or publishing a baseline, and clears explicit opt-out consent under the same lock as baseline publication. A Clerk-enabled JVM regression covers stale enable/resume, disabling in-flight preparation, explicit re-enable, duplicate enable, and clearing consent. The coordinator was compiled and exercised with local Kotlin/JVM and minimal API-type stubs (six scenarios passed); Android runtime integration and the Gradle test source set still require the consolidated compilation. No claim of full account isolation or completed public privacy review.

## Subsequent source hardening

- Revalidate pending namespace selections against the persisted verified legacy owner and the entire derived layout, not account ID alone. A first claim must be persisted before opening data. Invalid IDs are also rejected by direct construction and copy. This is a pure contract, not active account switching.
- Recompute trusted monotonic release time after APK archive verification and at the installer boundary. Expired policy checks fail closed; revalidate the persisted release floor after hashing. System installation remains user-approved and the stable update flag remains disabled.
- Local Kotlin/JVM smoke harness: 11 scenarios passed for the exact namespace and clock source blobs; Android integration and committed JUnit tests are pending the consolidated compilation. No new APK or database mutation.

## Protected startup maintenance

- Optional artist cleanup, legacy crossmix preference adjustment, fetched-lyrics migration and artwork repair/compaction now wait for the existing verified owner and launch-intro boundary in protected builds. Recheck ownership before queued database work and during artwork iteration; no additional cleanup category or retention behavior was added. Unprotected scheduling remains unchanged.
- Local Kotlin/JVM smoke test compiled the exact GuardianStartupWork source with the installed coroutine library: six checks passed (locked startup, authenticated resume, already-authorized entry, sign-out during intro, changed owner and cancellation). The committed JUnit regression and Android integration still require full Gradle compilation. An already-started disk operation is not forcibly rolled back on sign-out; the installation remains single-owner. No claim of full multi-account isolation or measured startup improvement.

## Account device identity and lease plumbing

- Added an immutable AccountDeviceScope for a previously verified account/Clerk subject and persisted owner. The legacy alias and lease namespace stay byte-for-byte unchanged. A secondary account has distinct Keystore and cache namespaces; malformed or forged layouts and mismatched account/subject are rejected.
- DeviceEntitlement, GuardianAccountClient and GuardianLeaseCache accept an explicit scoped identity. Existing callers still use the legacy identity and current single-owner gate. No new enrollment route, account switch, key rotation or data migration has been enabled. Future registration must resolve the subject/account mapping through an authorized backend flow without weakening existing device limits; this API alone is not authorization.
- Exact-source Kotlin/JVM smoke: 9/9 scope checks passed; source and existing namespace Git blob hashes checked. Android Keystore, lease encryption, HTTP integration and JUnit execution require consolidated Android compilation and device QA. No deployment, database mutation or new APK.

## Owner-scoped backup consent

- Existing basic and extended consent filenames and canonical on-disk bytes are preserved. Read, write and explicit opt-out now require the installation's persisted owner to match the target account. A secondary account can clear its own remote metadata without disabling the existing owner's local automatic backup or deleting the owner's consent file. Both UI paths pass explicit account IDs; sign-out still pauses sync without deleting consent.
- Extended automatic sync rejects stale generation tickets before starting cloud preparation or restoring consent, and still rechecks them before installing a configuration. In-flight network operations cannot be rolled back by this guard. No secondary account switching or new storage migration is activated.
- Exact-source Kotlin/JVM smoke test compiled and executed 11/11 cases, including unchanged filenames, wrong-owner/missing-owner denial, path validation, record round trip, wrong account, invalid revision/digest and noncanonical input. The Android AtomicFile, owner marker, UI and synchronization integration are not covered by that smoke test; full compilation and device QA remain pending.

## Shared Room construction and account database plan

- Hilt and standalone Room construction now use one implementation with the same migrations, WAL and PRAGMA settings, preserving their previous executor counts and cache sizes. Protected builds retain the exact legacy mochy.db path; the builder also independently denies destructive fallback in protected builds.
- Verified secondary layouts produce distinct account database names with destructive migration disabled. This is a construction prerequisite; it is not a live account switch. No existing database was opened, moved or changed during this source pass. The singleton still uses the legacy protected path until account-scoped startup is complete.
- Local Kotlin/JVM: 9/9 construction-plan cases passed, with exact source hashes verified. Actual Room opening, migration, Hilt compilation and Android two-account device tests remain pending. No new build or deployment.

## Process-bound settings and vault foundation

- Protected PreferencesCache binds its reads, writes and observer to a single DataStore identity for the process. A second store is rejected rather than served the prior store's plaintext snapshot. Protected SecretVault binds its canonical directory once for the process. Unprotected behavior is unchanged; legacy settings filename, vault directory and wrapping alias prefix stay unchanged.
- AccountSettingsPlan validates the full layout and provides separate settings name, vault root and wrapping alias prefix for a future secondary account, explicitly disallowing legacy ciphertext in secondary plans. These secondary paths are not yet used to instantiate a DataStore or vault; no account switching or migration is enabled.
- Local Kotlin/JVM smoke compiled and executed 10/10 cases using exact source for both new helpers and AccountStorageNamespace, including concurrent binding. Android integration, actual credential encryption/decryption, process restart and secondary account QA remain pending. No production change or build.

## Protected media moves

- Protected download/cache moves require the current authorized owner and recheck it before copy publication and marker changes. Preflight rejects existing destinations, pre-existing staging directories, overlapping source/destination, symlink destinations and the reserved internal account namespace. No target deletion, overwrite fallback or automatic recursive staging deletion is allowed in the protected path. A rejected or incomplete move retains its original data and may require manual review of the copied/staged folder. Existing external storage selections and unprotected moves remain unchanged.
- Local Kotlin/JVM filesystem harness executed 9/9 scenarios on exact ProtectedMediaPaths source (Git blob ded68a5caaa01ed48116d4afc834a21c19ab4b62). Android StorageMover integration, Media3 index isolation, per-account download/cache roots and full device QA are not verified or activated. No database mutations or APK build.

## Consolidated playback and media source pass

- Published opaque authorization tickets under the existing Guardian runtime lock. Same-session refresh preserves the ticket; a different binding or revocation invalidates previously queued playback and media relocation work. Both Clerk variants compile against the new API in principle; full compilation is pending.
- Protected queue saves use per-file AtomicFile publication and check the current session before writing and committing. Reads can recover a legacy AtomicFile backup. Protected read failure no longer deletes the owner's queue files. These are per-file operations, not a transactional multi-file snapshot; Android execution and concurrent lifecycle QA are still required. Discord presence and delayed restored player state use the same playback fence.
- Media relocation captures the session before dispatch, checks during copying, and cannot resume downloads after revocation. No existing files migrated.
- AccountMediaPlan specifies distinct secondary download/cache/artwork/queue paths and a separate Media3 index name. Existing Media3 singleton still uses the legacy database; actual secondary provider construction, settings/vault routing, process restart, account enrollment, and full switching are NOT enabled.
- Executed local Kotlin/JVM smoke harness: 13/13 checks passed on AuthorizedWorkEpoch, AccountMediaPlan and AccountStorageNamespace. Source hashes verified before commit. No Android SDK is installed in the local runtime; no Android compile, instrumented device test or paid build was run. Do not infer that the application is release-ready.

## Session-fenced startup and automatic downloads

- Protected startup jobs and provider visitor-data requests now use opaque session tickets instead of account equality, rejecting work queued before sign-out/re-login even for the same account. Credential sealing is deferred until the protected owner is authorized. Phone link startup, premium callback publication and automatic download dispatch recheck authorization at their side-effect boundaries. A provider callback which began before this capture, already-running network/disk operations and Media3 manager internals are not fully fenced by this patch.
- Local Kotlin/JVM harness actually compiled GuardianStartupWork, GuardianWorkFence and AuthorizedWorkEpoch and executed 13/13 checks. Exact Git blob verification is required before publication. The new committed JUnit regression, Android integration and physical device testing have not run. This is still a single-owner protected build, not an active secondary account switch.

## Consolidated test gate and actual local evidence (2026-12-02)

- Source delta from signed build 1306 (`3b91e8528de1458f602ef117223abe50a27aa97b`) through `3d3581f59eb02cfee9efdfb9530a0ae533e2c593` contains 31 net additional Android JUnit test methods. The previous executed baseline was 313. Expect at least 344 distinct executed Android cases, including all 35 named methods in 11 modified/new test classes. Five additional Python release policy tests increase the expected Guardian suite from 236 to 241 if the same module list is used. These are source-derived expectations, not new full-suite test results.
- Run `python3 -B -m unittest discover -s scripts/qa -p test_post1306_android_reports.py` and, after the protected Gradle task finishes, `python3 -B scripts/qa/post1306_android_reports.py app/build/test-results/testArm64GmsFastUnitTest`. Use a clean checkout and fresh test-report directory, require the Gradle task to succeed, and pin the exact candidate commit. The validator rejects missing methods, duplicates, inadequate total, skipped/failing/error cases and inconsistent counts. It cannot establish report authenticity or substitute for execution.
- Local execution in this pass: Kotlin/JVM session harness 13/13; Node scheduler mock tests 8/8; Python release policy 10/10; Python report validator synthetic XML fixtures 8/8. All tested backend source/test blobs and Kotlin helper blobs matched the pinned GitHub sources. The report validator and its tests must also match the local tested hashes before commit. These are 39 local checks/tests, not 344 actual Android tests.
- Existing private signed builder workflow still pins build 1306 and expects 313/236 tests. Do not reuse it unchanged for the next source revision. Repin only after source integration and versioning are complete; retain dependency audit, disposable PostgreSQL migration, security, locale, branding, release lint and permanent signer gates, and add the scheduler mock suite and report validator. Do not start an extra report-only build merely to update counts. No Android SDK or full source checkout is available in the local runtime; no full Android compilation, signed APK, production deployment or live cleanup apply was performed.
