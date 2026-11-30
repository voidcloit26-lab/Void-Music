-- Experimental, reviewed staging migration only. Not applied by runtime.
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
  JOIN pg_catalog.pg_namespace n ON n.oid=c.relnamespace
  WHERE n.nspname='guardian_v2_stage' AND c.relname='accounts_v2'
    AND c.relkind='r' AND c.relowner=current_user::regrole
 ) THEN
  RAISE EXCEPTION 'expected owner-controlled account table missing';
 END IF;
END $$;
SET LOCAL search_path TO guardian_v2_stage, pg_catalog;
CREATE TABLE IF NOT EXISTS guardian_v2_stage.attestation_pending_v1 (
 account TEXT PRIMARY KEY REFERENCES guardian_v2_stage.accounts_v2(id),
 binding TEXT NOT NULL CHECK(binding ~ '^[a-f0-9]{64}$'),
 expires_at BIGINT NOT NULL CHECK(expires_at > 0)
);
CREATE TABLE IF NOT EXISTS guardian_v2_stage.attestation_verified_v1 (
 account TEXT PRIMARY KEY REFERENCES guardian_v2_stage.accounts_v2(id),
 binding TEXT NOT NULL CHECK(binding ~ '^[a-f0-9]{64}$'),
 proposed TEXT NOT NULL UNIQUE CHECK(proposed ~ '^[a-f0-9]{64}$'),
 verified_at BIGINT NOT NULL CHECK(verified_at > 0),
 device TEXT NOT NULL CHECK(device ~ '^[a-f0-9]{64}
);
DO $$ BEGIN
 IF (SELECT count(*) FROM pg_catalog.pg_class c JOIN pg_catalog.pg_namespace n ON n.oid=c.relnamespace
     WHERE n.nspname='guardian_v2_stage' AND c.relname IN ('attestation_pending_v1','attestation_verified_v1')
       AND c.relkind='r' AND c.relowner=current_user::regrole) <> 2 THEN
  RAISE EXCEPTION 'unexpected attestation table ownership';
 END IF;
END $$;
REVOKE ALL ON guardian_v2_stage.attestation_pending_v1, guardian_v2_stage.attestation_verified_v1
 FROM PUBLIC, guardian_v2_stage_runtime, guardian_v2_stage_business;
GRANT SELECT, INSERT, DELETE ON guardian_v2_stage.attestation_pending_v1 TO guardian_v2_stage_runtime;
GRANT SELECT, INSERT, DELETE ON guardian_v2_stage.attestation_verified_v1 TO guardian_v2_stage_runtime;
COMMIT;
)
);
DO $$ BEGIN
 IF (SELECT count(*) FROM pg_catalog.pg_class c JOIN pg_catalog.pg_namespace n ON n.oid=c.relnamespace
     WHERE n.nspname='guardian_v2_stage' AND c.relname IN ('attestation_pending_v1','attestation_verified_v1')
       AND c.relkind='r' AND c.relowner=current_user::regrole) <> 2 THEN
  RAISE EXCEPTION 'unexpected attestation table ownership';
 END IF;
END $$;
REVOKE ALL ON guardian_v2_stage.attestation_pending_v1, guardian_v2_stage.attestation_verified_v1
 FROM PUBLIC, guardian_v2_stage_runtime, guardian_v2_stage_business;
GRANT SELECT, INSERT, DELETE ON guardian_v2_stage.attestation_pending_v1 TO guardian_v2_stage_runtime;
GRANT SELECT, INSERT ON guardian_v2_stage.attestation_verified_v1 TO guardian_v2_stage_runtime;
COMMIT;
