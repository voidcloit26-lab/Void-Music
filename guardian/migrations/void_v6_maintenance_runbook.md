# Guardian daily maintenance (stage only)

Do not enable deletion before the V5/V6 disposable PostgreSQL tests pass, both account and business services have been deployed with `VOID_V6_CLAIM_ARCHIVE_ENABLED=true`, and their claim history totals and health are verified. Keep both readers archive-aware during rollback. Never use the application's runtime or business identity for maintenance.

1. Apply the additive V5 and V6 migrations as the schema owner. Verify grants and take a recovery checkpoint.
2. Deploy both compatible service versions. Verify archive history access, including an actual owner history and account profile request.
3. Preview counts using the schema-owner connection: `SELECT * FROM guardian_v2_stage.cleanup_unclaimed_codes_v5(false,1000);` and `SELECT * FROM guardian_v2_stage.archive_consumed_codes_v6(false,1000);`.
4. Verify Neon pg_cron availability and supported database/role configuration. If the existing scheduler cannot execute in the intended database as an approved maintenance identity, stop rather than granting broad privileges or using application credentials.
5. With operator approval, schedule one daily job (03:00 UTC) executing the two bounded functions, in a transaction, using an approved maintenance identity. Start in preview mode; switch to apply only after the preview and history checks are reviewed. Use the name `void-guardian-stage-code-maintenance`; verify no duplicate jobs. Never embed a database password in job SQL.
6. Confirm history totals, code replay rejection, job results, and storage trends. Disable the job immediately if errors or history mismatches occur.

Example job SQL (preview; change false to true only after the gates above):
```sql
SELECT * FROM guardian_v2_stage.cleanup_unclaimed_codes_v5(false,1000);
SELECT * FROM guardian_v2_stage.archive_consumed_codes_v6(false,1000);
```

The archive preserves minimal claim identifiers, membership kind and timestamps; it is not a promise of a net decrease in physical PostgreSQL storage. PostgreSQL can reuse freed pages; ordinary vacuum does not necessarily shrink allocated disk space. No deletion of accounts, memberships, playlists, recovery hashes or security audit records is scheduled. No scheduler is installed by this repository.

## Guarded preview verification — 2026-12-01

Use `void_stage_maintenance_preview.sql` with an approved staging schema-owner connection. It fails closed on wrong database/role, non-read-only execution, missing or security-definer maintenance functions, public execute grants, application-role maintenance permissions, or unexpected archive/history grants. Lock and statement timeouts prevent an unbounded wait. The equivalent SQL transaction was executed successfully against the intended staging database through the Neon connector: one unused single code eligible, no eligible collective codes or consumed-code archives, one account and membership retained, no claim-history entries. Only aggregate counts and permissions were inspected; no data was modified. These counts are a point-in-time observation, not a future guarantee.

The staging compute currently reports `cron.database_name=postgres`, `cron.use_background_workers=off`, and pg_cron not installed in the target database. Do not force a global configuration change or install a scheduler in the wrong database. The daily external preview is not an apply job. Automatic deletion remains blocked until authenticated account/profile and owner-history verification, a supported scheduler identity, reviewed preview results, and operator approval are all present.

## Neon-native scheduler alternative — 2026-12-02

Neon Functions and scheduled triggers are available on this staging branch. An isolated aggregate-only schema, preview role, and hardcoded preview function were created and tested through the Neon connector. Role `guardian_v2_stage_preview` has no access to the Guardian schema or any Guardian table/view, and no direct maintenance execution permission. Its only maintenance entry point is `guardian_maintenance_preview.counts()`, which accepts no parameters, requires a read-only transaction, verifies database and login identity, and calls the existing functions only with false and a bounded limit of 1000. The verified result was one unused single code and zero in other categories. No account/code data was modified.

Function source: `guardian/maintenance_neon/index.mjs`. Test locally with `node --test guardian/maintenance_neon/index.test.mjs`. Package just index.mjs at ZIP root. Deploy slug `guardianpreview`, explicitly overriding both DATABASE_URL and DATABASE_URL_UNPOOLED with the restricted role's connection string, never owner/runtime credentials. The handler validates Neon trigger provenance, exact branch and role, fixed schedule name, and the response shape; it uses a read-only HTTP SQL batch and logs aggregate counts only. Schedule UTC 0 3 * * * (08:30 IST), route /preview. Confirm deployment, trigger identity, and first execution logs before treating scheduled preview as operational. Keep the existing external preview until native invocation is verified. Apply/deletion is NOT implemented in this handler and needs separate explicit approval, authenticated history QA and reviewed retention controls.

### Deployment and regression verification (2026-12-02)

- Neon project `flat-bonus-98518766`, staging branch `br-crimson-resonance-biipjrjf`, database `void_guardian_v2_stage`.
- Function `guardianpreview`: active deployment 1, completed. Scheduled trigger `trigger-be982908-8080-417e-adbf-a97799184b36` enabled, cron `0 3 * * *` UTC, next occurrence 2026-12-03 03:00 UTC (08:30 IST). No other native trigger was observed.
- Dedicated read-only role successfully returned aggregate counts through its sole preview entry point. Direct maintenance execution and access to all Guardian base relations and views were denied by the permission audit.
- Handler and original test file matched their Git blob hashes. Expanded local Node.js 22 regression suite: eight tests passed, no failures or skips, including wrong destination, malformed counts, database outage, credential-safe logging and repeated delivery. These are mocked handler tests, not a live scheduled invocation. Production runtime is Node.js 24.
- No change to deployed handler in this pass. First live scheduled invocation remains unverified. Inspect function logs for the actual scheduled occurrence and success before proceeding.
- Neon documents at-least-once, possibly out-of-order trigger delivery, with a stable invocation ID across retries. Any future apply design must atomically record a unique execution key with the bounded database changes and reject stale or duplicate occurrences. Do not enable apply from a preview success alone.
- Keep automatic deletion disabled until explicit approval of the exact target, authenticated owner/account history verification, disposable PostgreSQL apply/replay tests, and rollback/recovery checks. Preserve the existing external preview until the native run is confirmed.
