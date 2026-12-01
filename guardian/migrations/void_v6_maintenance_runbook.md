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
