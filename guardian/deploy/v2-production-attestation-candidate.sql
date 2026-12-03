-- Review candidate for isolated production QA only. Do not mount enrollment routes.
BEGIN;
DO $guard$
BEGIN
 IF current_database() <> 'void_guardian_v2_prod'
 OR current_user <> 'guardian_v2_prod_owner'
 OR session_user <> current_user
 OR NOT EXISTS (SELECT 1 FROM pg_namespace WHERE nspname='guardian_v2_prod' AND nspowner=current_user::regrole)
 OR EXISTS (SELECT 1 FROM pg_roles WHERE rolname IN ('guardian_v2_prod_runtime','guardian_v2_prod_business') AND rolcanlogin)
 THEN RAISE EXCEPTION 'isolated production preflight required'; END IF;
END
$guard$;
CREATE TABLE guardian_v2_prod.attestation_challenges_v1 (
 account TEXT PRIMARY KEY REFERENCES guardian_v2_prod.accounts_v2(id),
 challenge BYTEA UNIQUE NOT NULL CHECK(octet_length(challenge)=32),
 identity BYTEA NOT NULL CHECK(octet_length(identity)=32),
 session_digest BYTEA NOT NULL CHECK(octet_length(session_digest)=32),
 old_device TEXT NOT NULL CHECK(old_device ~ '^[0-9a-f]{64}$'),
 issued_at BIGINT NOT NULL CHECK(issued_at>0),
 expires_at BIGINT NOT NULL CHECK(expires_at=issued_at+120)
);
CREATE TABLE guardian_v2_prod.attested_devices_v1 (
 account TEXT PRIMARY KEY REFERENCES guardian_v2_prod.accounts_v2(id),
 device TEXT UNIQUE NOT NULL CHECK(device ~ '^[0-9a-f]{64}$'),
 verified_at BIGINT NOT NULL CHECK(verified_at>0)
);
REVOKE ALL ON guardian_v2_prod.attestation_challenges_v1,guardian_v2_prod.attested_devices_v1 FROM PUBLIC,guardian_v2_prod_business;
GRANT SELECT,INSERT,DELETE ON guardian_v2_prod.attestation_challenges_v1 TO guardian_v2_prod_runtime;
GRANT SELECT,INSERT ON guardian_v2_prod.attested_devices_v1 TO guardian_v2_prod_runtime;
GRANT UPDATE(device,verified_at) ON guardian_v2_prod.attested_devices_v1 TO guardian_v2_prod_runtime;
COMMIT;
