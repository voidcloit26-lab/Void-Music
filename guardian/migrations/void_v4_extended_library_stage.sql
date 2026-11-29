-- Isolated staging only. Run as schema owner after reviewed test results.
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
CREATE TABLE IF NOT EXISTS guardian_v2_stage.extended_library_v4 (
 account TEXT PRIMARY KEY REFERENCES guardian_v2_stage.accounts_v2(id),
 revision BIGINT NOT NULL CHECK(revision > 0),
 payload TEXT NOT NULL CHECK(octet_length(payload) <= 524288),
 updated_at BIGINT NOT NULL
);
REVOKE ALL ON guardian_v2_stage.extended_library_v4 FROM PUBLIC, guardian_v2_stage_runtime, guardian_v2_stage_business;
GRANT SELECT, INSERT ON guardian_v2_stage.extended_library_v4 TO guardian_v2_stage_runtime;
GRANT UPDATE(revision,payload,updated_at) ON guardian_v2_stage.extended_library_v4 TO guardian_v2_stage_runtime;
COMMIT;
