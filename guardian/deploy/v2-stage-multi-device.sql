-- Additive multi-device identity registry for Guardian V2.
-- Run only against void_guardian_v2_stage as guardian_v2_stage_owner.
-- This migration does not change existing account IDs, memberships or recovery hashes.
BEGIN;
DO $guard$
BEGIN
 IF current_database() <> 'void_guardian_v2_stage'
    OR current_user <> 'guardian_v2_stage_owner'
    OR session_user <> current_user
 THEN RAISE EXCEPTION 'staging schema owner required'; END IF;
 IF NOT EXISTS (
   SELECT 1 FROM pg_roles WHERE rolname='guardian_v2_stage_runtime'
     AND NOT rolsuper AND NOT rolcreatedb AND NOT rolcreaterole AND NOT rolbypassrls
 ) THEN RAISE EXCEPTION 'least-privilege staging runtime role required'; END IF;
END
$guard$;
CREATE TABLE guardian_v2_stage.account_devices_v2 (
 account TEXT NOT NULL REFERENCES guardian_v2_stage.accounts_v2(id),
 device TEXT NOT NULL UNIQUE CHECK(device ~ '^[0-9a-f]{64}$'),
 added_at BIGINT NOT NULL CHECK(added_at > 0),
 revoked_at BIGINT CHECK(revoked_at IS NULL OR revoked_at >= added_at),
 PRIMARY KEY(account,device)
);
INSERT INTO guardian_v2_stage.account_devices_v2(account,device,added_at)
SELECT id,device,created_at FROM guardian_v2_stage.accounts_v2
ON CONFLICT(device) DO NOTHING;
CREATE INDEX account_devices_v2_active_account_idx
 ON guardian_v2_stage.account_devices_v2(account,added_at)
 WHERE revoked_at IS NULL;
REVOKE ALL ON guardian_v2_stage.account_devices_v2 FROM PUBLIC,guardian_v2_stage_runtime,guardian_v2_stage_business;
GRANT SELECT ON guardian_v2_stage.account_devices_v2 TO guardian_v2_stage_runtime;
GRANT INSERT(account,device,added_at) ON guardian_v2_stage.account_devices_v2 TO guardian_v2_stage_runtime;
GRANT UPDATE(revoked_at) ON guardian_v2_stage.account_devices_v2 TO guardian_v2_stage_runtime;
COMMIT;
