-- Staging database only. Execute as schema owner after QA, never as runtime.
BEGIN;
DO $$ BEGIN
 IF current_database() <> 'void_guardian_v2_stage' OR current_user <> 'guardian_v2_stage_owner' THEN
  RAISE EXCEPTION 'unexpected database or migration role';
 END IF;
 IF NOT EXISTS (
  SELECT 1 FROM pg_catalog.pg_namespace
  WHERE nspname = 'guardian_v2_stage' AND nspowner = current_user::regrole
 ) THEN
  RAISE EXCEPTION 'expected owner-controlled staging schema missing';
 END IF;
 IF NOT EXISTS (
  SELECT 1 FROM pg_catalog.pg_class c
  JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
  WHERE n.nspname = 'guardian_v2_stage' AND c.relname = 'accounts_v2'
    AND c.relkind = 'r' AND c.relowner = current_user::regrole
 ) THEN
  RAISE EXCEPTION 'expected owner-controlled account table missing';
 END IF;
END $$;
SET LOCAL search_path TO guardian_v2_stage, pg_catalog;
CREATE TABLE IF NOT EXISTS guardian_v2_stage.collective_codes_v3 (
 digest BYTEA PRIMARY KEY, kind TEXT NOT NULL, days INTEGER, expires_at BIGINT,
 claim_limit INTEGER NOT NULL CHECK(claim_limit BETWEEN 2 AND 100),
 used_count INTEGER NOT NULL DEFAULT 0 CHECK(used_count BETWEEN 0 AND claim_limit),
 cancelled_at BIGINT
);
CREATE TABLE IF NOT EXISTS guardian_v2_stage.collective_redemptions_v3 (
 digest BYTEA NOT NULL REFERENCES guardian_v2_stage.collective_codes_v3(digest),
 account TEXT NOT NULL REFERENCES guardian_v2_stage.accounts_v2(id),
 claimed_at BIGINT NOT NULL, previous_expiry BIGINT, new_expiry BIGINT,
 PRIMARY KEY(digest, account)
);
CREATE INDEX IF NOT EXISTS collective_redemptions_account_v3 ON guardian_v2_stage.collective_redemptions_v3(account);
REVOKE ALL ON guardian_v2_stage.collective_codes_v3, guardian_v2_stage.collective_redemptions_v3 FROM PUBLIC, guardian_v2_stage_runtime, guardian_v2_stage_business;
GRANT SELECT ON guardian_v2_stage.collective_codes_v3, guardian_v2_stage.collective_redemptions_v3 TO guardian_v2_stage_runtime, guardian_v2_stage_business;
GRANT UPDATE(used_count) ON guardian_v2_stage.collective_codes_v3 TO guardian_v2_stage_runtime;
GRANT INSERT ON guardian_v2_stage.collective_redemptions_v3 TO guardian_v2_stage_runtime;
GRANT INSERT ON collective_codes_v3 TO guardian_v2_stage_business;
GRANT UPDATE(cancelled_at) ON collective_codes_v3 TO guardian_v2_stage_business;
COMMIT;
