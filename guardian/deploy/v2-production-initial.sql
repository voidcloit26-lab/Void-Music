-- VOID Guardian V2: initial isolated production schema, no customer data.
-- Pinned source: 511039b52c84149ae172acc7d7ecc524e49e586a. Only run on a newly provisioned empty project.
-- No login credentials, active release, or maintenance scheduling are created.
BEGIN;
DO $initial_guard$
BEGIN
 IF current_database() <> 'void_guardian_v2_prod'
    OR current_user <> 'guardian_v2_prod_owner' OR session_user <> current_user
    OR EXISTS (SELECT 1 FROM pg_namespace WHERE nspname = 'guardian_v2_prod')
    OR EXISTS (SELECT 1 FROM pg_roles WHERE rolname IN ('guardian_v2_prod_runtime','guardian_v2_prod_business'))
 THEN RAISE EXCEPTION 'fresh production owner/database required'; END IF;
END
$initial_guard$;
CREATE ROLE guardian_v2_prod_runtime NOLOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
CREATE ROLE guardian_v2_prod_business NOLOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
REVOKE ALL ON DATABASE void_guardian_v2_prod FROM PUBLIC;
GRANT CONNECT ON DATABASE void_guardian_v2_prod TO guardian_v2_prod_runtime, guardian_v2_prod_business;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
ALTER DEFAULT PRIVILEGES REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;

-- Adapted from guardian/deploy/v2-stage.sql (5d42fb5e8f9f2c84a8de4d30b0d1a2f6ec28ecc4)
CREATE SCHEMA guardian_v2_prod;
SET LOCAL search_path TO guardian_v2_prod, pg_catalog, pg_temp;
CREATE TABLE accounts_v2 (
 id TEXT PRIMARY KEY, device TEXT UNIQUE NOT NULL,
 recovery BYTEA UNIQUE NOT NULL, created_at BIGINT NOT NULL
);
CREATE TABLE memberships_v2 (
 account TEXT PRIMARY KEY REFERENCES accounts_v2(id),
 kind TEXT NOT NULL CHECK(kind IN ('annual','lifetime','trial','complimentary')),
 expires_at BIGINT,
 state TEXT NOT NULL CHECK(state IN ('enabled','suspended','revoked')),
 CHECK((kind='lifetime' AND expires_at IS NULL) OR (kind<>'lifetime' AND expires_at>0 AND expires_at IS NOT NULL))
);
CREATE TABLE invitations_v2 (
 digest BYTEA PRIMARY KEY, account TEXT NOT NULL REFERENCES accounts_v2(id),
 kind TEXT NOT NULL CHECK(kind IN ('lifetime','trial','complimentary')),
 days INTEGER, expires_at BIGINT NOT NULL, redeemed_at BIGINT
);
CREATE TABLE external_identity_v2 (
 identity BYTEA PRIMARY KEY, account TEXT UNIQUE NOT NULL REFERENCES accounts_v2(id)
);
CREATE TABLE cloud_library_v2 (
 account TEXT PRIMARY KEY REFERENCES accounts_v2(id),
 revision BIGINT NOT NULL CHECK(revision>0), payload TEXT NOT NULL, updated_at BIGINT NOT NULL
);
CREATE TABLE account_profile_v2 (
 account TEXT PRIMARY KEY REFERENCES accounts_v2(id),
 revision BIGINT NOT NULL CHECK(revision>0),
 display_name TEXT NOT NULL CHECK(length(display_name) BETWEEN 1 AND 32),
 updated_at BIGINT NOT NULL
);
CREATE TABLE proof_challenges_v2 (
 nonce TEXT PRIMARY KEY, scope TEXT NOT NULL, device TEXT NOT NULL,
 digest TEXT NOT NULL, expires_at BIGINT NOT NULL, UNIQUE(scope, device)
);
CREATE TABLE request_budget_v2 (
 bucket TEXT PRIMARY KEY, window_start BIGINT NOT NULL, used INTEGER NOT NULL CHECK(used>0)
);
REVOKE ALL ON SCHEMA guardian_v2_prod FROM PUBLIC;
GRANT USAGE ON SCHEMA guardian_v2_prod TO guardian_v2_prod_runtime;
GRANT SELECT, INSERT, UPDATE ON accounts_v2,memberships_v2,invitations_v2,cloud_library_v2,request_budget_v2 TO guardian_v2_prod_runtime;
REVOKE ALL ON account_profile_v2 FROM PUBLIC,guardian_v2_prod_runtime,guardian_v2_prod_business;
GRANT SELECT ON account_profile_v2 TO guardian_v2_prod_runtime;
GRANT INSERT(account,revision,display_name,updated_at) ON account_profile_v2 TO guardian_v2_prod_runtime;
GRANT UPDATE(revision,display_name,updated_at) ON account_profile_v2 TO guardian_v2_prod_runtime;
GRANT SELECT, INSERT ON external_identity_v2 TO guardian_v2_prod_runtime;
GRANT SELECT, INSERT, DELETE ON proof_challenges_v2 TO guardian_v2_prod_runtime;

-- Adapted from guardian/deploy/v2-stage-business.sql (aac455859aca0b27ed198fafbc2f03d4a313550c)
SET LOCAL search_path TO guardian_v2_prod, pg_catalog, pg_temp;
CREATE TABLE business_settings_v2 (
 singleton INTEGER PRIMARY KEY CHECK(singleton=1),
 usd_cents INTEGER NOT NULL CHECK(usd_cents BETWEEN 1 AND 1000000)
);
-- Internal legacy reference only; not a public offer or payment activation.
INSERT INTO business_settings_v2 VALUES (1,399);
CREATE TABLE business_audit_v2 (
 id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 actor TEXT NOT NULL, action TEXT NOT NULL, target TEXT NOT NULL,
 detail TEXT NOT NULL, created_at BIGINT NOT NULL
);
REVOKE ALL ON business_settings_v2,business_audit_v2 FROM PUBLIC,guardian_v2_prod_runtime;
GRANT USAGE ON SCHEMA guardian_v2_prod TO guardian_v2_prod_business;
GRANT SELECT(id,created_at) ON accounts_v2 TO guardian_v2_prod_business;
GRANT SELECT ON memberships_v2 TO guardian_v2_prod_business;
GRANT UPDATE(state) ON memberships_v2 TO guardian_v2_prod_business;
GRANT INSERT ON invitations_v2 TO guardian_v2_prod_business;
GRANT SELECT ON business_settings_v2 TO guardian_v2_prod_business;
GRANT UPDATE(usd_cents) ON business_settings_v2 TO guardian_v2_prod_business;
GRANT SELECT,INSERT ON business_audit_v2 TO guardian_v2_prod_business;
GRANT USAGE ON SEQUENCE business_audit_v2_id_seq TO guardian_v2_prod_business;

-- Adapted from guardian/deploy/v2-stage-business-auth.sql (e7ae6bbbbe50d24f2e94bee59c35f5195e025514)
SET LOCAL search_path TO guardian_v2_prod, pg_catalog, pg_temp;
CREATE TABLE business_session_v2 (
 singleton INTEGER PRIMARY KEY CHECK(singleton=1), digest BYTEA NOT NULL CHECK(octet_length(digest)=32),
 issued_at BIGINT NOT NULL, expires_at BIGINT NOT NULL CHECK(expires_at=issued_at+300)
);
CREATE TABLE business_login_budget_v2 (
 singleton INTEGER PRIMARY KEY CHECK(singleton=1), window_start BIGINT NOT NULL,
 used INTEGER NOT NULL CHECK(used BETWEEN 1 AND 3)
);
REVOKE ALL ON business_session_v2,business_login_budget_v2 FROM PUBLIC,guardian_v2_prod_runtime;
GRANT SELECT,INSERT,UPDATE,DELETE ON business_session_v2 TO guardian_v2_prod_business;
GRANT SELECT,INSERT,UPDATE ON business_login_budget_v2 TO guardian_v2_prod_business;

-- Adapted from guardian/deploy/v2-stage-activation-codes.sql (0b8e888d3426e3b256de211a49625dbe9d6a2cc4)
SET LOCAL search_path TO guardian_v2_prod, pg_catalog, pg_temp;
CREATE TABLE activation_codes_v2 (
 digest BYTEA PRIMARY KEY CHECK(octet_length(digest)=32),
 kind TEXT NOT NULL CHECK(kind IN ('annual','renewal','lifetime','trial','complimentary')),
 days INTEGER, expires_at BIGINT, bound_identity BYTEA,
 redeemed_account TEXT REFERENCES accounts_v2(id), redeemed_at BIGINT, cancelled_at BIGINT,
 CHECK((redeemed_account IS NULL)=(redeemed_at IS NULL)),
 CHECK(cancelled_at IS NULL OR redeemed_at IS NULL),
 CHECK(bound_identity IS NULL OR octet_length(bound_identity)=32),
 CHECK((kind IN ('trial','complimentary') AND days IS NOT NULL AND days BETWEEN 1 AND 365) OR
       (kind NOT IN ('trial','complimentary') AND days IS NULL))
);
REVOKE ALL ON activation_codes_v2 FROM PUBLIC;
GRANT SELECT ON activation_codes_v2 TO guardian_v2_prod_runtime;
GRANT UPDATE(redeemed_account,redeemed_at) ON activation_codes_v2 TO guardian_v2_prod_runtime;
GRANT SELECT,INSERT ON activation_codes_v2 TO guardian_v2_prod_business;
GRANT UPDATE(cancelled_at) ON activation_codes_v2 TO guardian_v2_prod_business;

-- Adapted from guardian/deploy/v2-stage-identity-budget.sql (256d5ea4dfc8e8568c07ed76757a1d151ead467f)
CREATE TABLE IF NOT EXISTS guardian_v2_prod.identity_budget_v2 (
 identity TEXT PRIMARY KEY CHECK(length(identity)=64),
 window_start BIGINT NOT NULL CHECK(window_start>0),
 used INTEGER NOT NULL CHECK(used BETWEEN 1 AND 120)
);
GRANT SELECT,INSERT,UPDATE,DELETE ON guardian_v2_prod.identity_budget_v2 TO guardian_v2_prod_runtime;

-- Adapted from guardian/deploy/v2-stage-releases.sql (e8b64d762e61bcad5ed1c58b68a5fd76147a9c73)
CREATE TABLE IF NOT EXISTS guardian_v2_prod.releases_v2 (
 sequence BIGINT PRIMARY KEY CHECK(sequence>0),
 payload BYTEA NOT NULL CHECK(octet_length(payload) BETWEEN 1 AND 4096),
 signature BYTEA NOT NULL CHECK(octet_length(signature) BETWEEN 1 AND 80),
 published_at BIGINT NOT NULL CHECK(published_at>0)
);
REVOKE ALL ON guardian_v2_prod.releases_v2 FROM PUBLIC, guardian_v2_prod_runtime;
GRANT SELECT ON guardian_v2_prod.releases_v2 TO guardian_v2_prod_runtime;

-- Adapted from guardian/deploy/v2-stage-release-downloads.sql (7b1b31c5232e659c67026709df94771ddb7476c5)
CREATE TABLE IF NOT EXISTS guardian_v2_prod.release_downloads_v2 (
 digest BYTEA PRIMARY KEY CHECK(octet_length(digest)=32),
 identity BYTEA UNIQUE NOT NULL CHECK(octet_length(identity)=32),
 session_digest BYTEA NOT NULL CHECK(octet_length(session_digest)=32),
 account TEXT NOT NULL REFERENCES guardian_v2_prod.accounts_v2(id),
 device TEXT NOT NULL CHECK(length(device)=64),
 sequence BIGINT NOT NULL CHECK(sequence>0),
 expires_at BIGINT NOT NULL CHECK(expires_at>0)
);
GRANT SELECT,INSERT,DELETE ON guardian_v2_prod.release_downloads_v2 TO guardian_v2_prod_runtime;

-- Adapted from guardian/migrations/void_v3_collective_stage.sql (1abc5fb613f417678063b1eb79bafd17fd8edb38)
SET LOCAL search_path TO guardian_v2_prod, pg_catalog, pg_temp;
CREATE TABLE IF NOT EXISTS guardian_v2_prod.collective_codes_v3 (
 digest BYTEA PRIMARY KEY, kind TEXT NOT NULL, days INTEGER, expires_at BIGINT,
 claim_limit INTEGER NOT NULL CHECK(claim_limit BETWEEN 2 AND 100),
 used_count INTEGER NOT NULL DEFAULT 0 CHECK(used_count BETWEEN 0 AND claim_limit),
 cancelled_at BIGINT
);
CREATE TABLE IF NOT EXISTS guardian_v2_prod.collective_redemptions_v3 (
 digest BYTEA NOT NULL REFERENCES guardian_v2_prod.collective_codes_v3(digest),
 account TEXT NOT NULL REFERENCES guardian_v2_prod.accounts_v2(id),
 claimed_at BIGINT NOT NULL, previous_expiry BIGINT, new_expiry BIGINT,
 PRIMARY KEY(digest, account)
);
CREATE INDEX IF NOT EXISTS collective_redemptions_account_v3 ON guardian_v2_prod.collective_redemptions_v3(account);
REVOKE ALL ON guardian_v2_prod.collective_codes_v3, guardian_v2_prod.collective_redemptions_v3 FROM PUBLIC, guardian_v2_prod_runtime, guardian_v2_prod_business;
GRANT SELECT ON guardian_v2_prod.collective_codes_v3, guardian_v2_prod.collective_redemptions_v3 TO guardian_v2_prod_runtime, guardian_v2_prod_business;
GRANT UPDATE(used_count) ON guardian_v2_prod.collective_codes_v3 TO guardian_v2_prod_runtime;
GRANT INSERT ON guardian_v2_prod.collective_redemptions_v3 TO guardian_v2_prod_runtime;
GRANT INSERT ON collective_codes_v3 TO guardian_v2_prod_business;
GRANT UPDATE(cancelled_at) ON collective_codes_v3 TO guardian_v2_prod_business;

-- Adapted from guardian/migrations/void_v4_extended_library_stage.sql (b6a57e182f4ffdf4996158c4446535abc80be4c8)
SET LOCAL search_path TO guardian_v2_prod, pg_catalog, pg_temp;
CREATE TABLE IF NOT EXISTS guardian_v2_prod.extended_library_v4 (
 account TEXT PRIMARY KEY REFERENCES guardian_v2_prod.accounts_v2(id),
 revision BIGINT NOT NULL CHECK(revision > 0),
 payload TEXT NOT NULL CHECK(octet_length(payload) <= 524288),
 updated_at BIGINT NOT NULL
);
REVOKE ALL ON guardian_v2_prod.extended_library_v4 FROM PUBLIC, guardian_v2_prod_runtime, guardian_v2_prod_business;
GRANT SELECT, INSERT ON guardian_v2_prod.extended_library_v4 TO guardian_v2_prod_runtime;
GRANT UPDATE(revision,payload,updated_at) ON guardian_v2_prod.extended_library_v4 TO guardian_v2_prod_runtime;

-- Adapted from guardian/migrations/void_v5_code_cleanup_stage.sql (d55a026aa77c021475e08ea7159c77c13911d7ff)
CREATE OR REPLACE FUNCTION guardian_v2_prod.cleanup_unclaimed_codes_v5(
  apply_changes boolean DEFAULT false, batch_limit integer DEFAULT 1000
) RETURNS TABLE(single_codes bigint, collective_codes bigint)
LANGUAGE plpgsql SECURITY INVOKER
SET search_path=pg_catalog,guardian_v2_prod,pg_temp
AS $body$
DECLARE cutoff bigint;
BEGIN
 IF current_database() <> 'void_guardian_v2_prod' OR current_user <> 'guardian_v2_prod_owner' OR apply_changes IS NULL
    OR batch_limit IS NULL OR batch_limit NOT BETWEEN 1 AND 10000 THEN
   RAISE EXCEPTION 'invalid maintenance target or limits';
 END IF;
 -- Same advisory lock as both Guardian writers.
 PERFORM pg_advisory_xact_lock(82941725011040);
 cutoff := floor(extract(epoch FROM clock_timestamp()))::bigint - 86400;
 IF NOT apply_changes THEN
   RETURN QUERY SELECT
    (SELECT count(*) FROM (SELECT 1 FROM activation_codes_v2
     WHERE redeemed_account IS NULL AND redeemed_at IS NULL AND
      (cancelled_at <= cutoff OR expires_at <= cutoff) LIMIT batch_limit) s),
    (SELECT count(*) FROM (SELECT 1 FROM collective_codes_v3 c
     WHERE used_count=0 AND (cancelled_at <= cutoff OR expires_at <= cutoff)
       AND NOT EXISTS (SELECT 1 FROM collective_redemptions_v3 r WHERE r.digest=c.digest)
     LIMIT batch_limit) c);
   RETURN;
 END IF;
 RETURN QUERY WITH single_deleted AS (
   DELETE FROM activation_codes_v2 WHERE digest IN (
     SELECT digest FROM activation_codes_v2
     WHERE redeemed_account IS NULL AND redeemed_at IS NULL AND
       (cancelled_at <= cutoff OR expires_at <= cutoff)
     ORDER BY digest LIMIT batch_limit
   ) RETURNING 1
 ), collective_deleted AS (
   DELETE FROM collective_codes_v3 c WHERE digest IN (
     SELECT c2.digest FROM collective_codes_v3 c2 WHERE used_count=0
      AND (cancelled_at <= cutoff OR expires_at <= cutoff)
      AND NOT EXISTS (SELECT 1 FROM collective_redemptions_v3 r WHERE r.digest=c2.digest)
     ORDER BY c2.digest LIMIT batch_limit
   ) RETURNING 1
 )
 SELECT (SELECT count(*) FROM single_deleted),(SELECT count(*) FROM collective_deleted);
END
$body$;
REVOKE ALL ON FUNCTION guardian_v2_prod.cleanup_unclaimed_codes_v5(boolean,integer) FROM PUBLIC;
REVOKE ALL ON FUNCTION guardian_v2_prod.cleanup_unclaimed_codes_v5(boolean,integer) FROM guardian_v2_prod_runtime, guardian_v2_prod_business;

-- Adapted from guardian/migrations/void_v6_claim_archive_stage.sql (a25b20a49ba04b3fbf3e8a91bc34bc3609839e51)
CREATE TABLE IF NOT EXISTS guardian_v2_prod.claim_archive_v6 (
 digest bytea NOT NULL CHECK(octet_length(digest)=32),
 account text NOT NULL REFERENCES guardian_v2_prod.accounts_v2(id),
 kind text NOT NULL CHECK(kind IN ('annual','renewal','lifetime','trial','complimentary')),
 claimed_at bigint NOT NULL,
 collective boolean NOT NULL,
 previous_expiry bigint,
 new_expiry bigint,
 PRIMARY KEY(digest,account)
);
CREATE INDEX IF NOT EXISTS claim_archive_account_v6 ON guardian_v2_prod.claim_archive_v6(account,claimed_at DESC);
CREATE OR REPLACE VIEW guardian_v2_prod.claim_history_v6 AS
 SELECT digest,redeemed_account AS account,kind,redeemed_at AS claimed_at,false AS collective,
        NULL::bigint AS previous_expiry,NULL::bigint AS new_expiry
 FROM guardian_v2_prod.activation_codes_v2 WHERE redeemed_account IS NOT NULL AND redeemed_at IS NOT NULL
 UNION ALL
 SELECT r.digest,r.account,c.kind,r.claimed_at,true,r.previous_expiry,r.new_expiry
 FROM guardian_v2_prod.collective_redemptions_v3 r JOIN guardian_v2_prod.collective_codes_v3 c USING(digest)
 UNION ALL
 SELECT digest,account,kind,claimed_at,collective,previous_expiry,new_expiry
 FROM guardian_v2_prod.claim_archive_v6;
REVOKE ALL ON guardian_v2_prod.claim_archive_v6,guardian_v2_prod.claim_history_v6 FROM PUBLIC,guardian_v2_prod_runtime,guardian_v2_prod_business;
GRANT SELECT ON guardian_v2_prod.claim_history_v6 TO guardian_v2_prod_runtime,guardian_v2_prod_business;


CREATE OR REPLACE FUNCTION guardian_v2_prod.archive_consumed_codes_v6(
 apply_changes boolean DEFAULT false,batch_limit integer DEFAULT 1000
) RETURNS TABLE(single_codes bigint,collective_codes bigint)
LANGUAGE plpgsql SECURITY INVOKER SET search_path=pg_catalog,guardian_v2_prod,pg_temp
AS $body$
DECLARE cutoff bigint; singles bytea[]; collectives bytea[]; expected bigint; copied bigint;
BEGIN
 IF current_database() <> 'void_guardian_v2_prod' OR current_user <> 'guardian_v2_prod_owner' OR apply_changes IS NULL
   OR batch_limit IS NULL OR batch_limit NOT BETWEEN 1 AND 10000 THEN
   RAISE EXCEPTION 'invalid maintenance target or limits';
 END IF;
 PERFORM pg_advisory_xact_lock(82941725011040);
 cutoff := floor(extract(epoch FROM clock_timestamp()))::bigint-86400;
 SELECT ARRAY(SELECT digest FROM activation_codes_v2
  WHERE redeemed_account IS NOT NULL AND redeemed_at<=cutoff ORDER BY digest LIMIT batch_limit) INTO singles;
 SELECT ARRAY(SELECT c.digest FROM collective_codes_v3 c
  WHERE c.used_count>0
    AND (c.used_count=c.claim_limit OR c.cancelled_at<=cutoff OR c.expires_at<=cutoff)
    AND c.used_count=(SELECT count(*) FROM collective_redemptions_v3 r WHERE r.digest=c.digest)
    AND NOT EXISTS (SELECT 1 FROM collective_redemptions_v3 r WHERE r.digest=c.digest AND r.claimed_at>cutoff)
  ORDER BY c.digest LIMIT batch_limit) INTO collectives;
 IF NOT apply_changes THEN RETURN QUERY SELECT cardinality(singles)::bigint,cardinality(collectives)::bigint; RETURN; END IF;
 INSERT INTO claim_archive_v6(digest,account,kind,claimed_at,collective)
 SELECT digest,redeemed_account,kind,redeemed_at,false FROM activation_codes_v2 WHERE digest=ANY(singles);
 GET DIAGNOSTICS copied=ROW_COUNT;
 IF copied<>cardinality(singles) THEN RAISE EXCEPTION 'single archive count mismatch'; END IF;
 SELECT count(*) INTO expected FROM collective_redemptions_v3 WHERE digest=ANY(collectives);
 INSERT INTO claim_archive_v6(digest,account,kind,claimed_at,collective,previous_expiry,new_expiry)
 SELECT r.digest,r.account,c.kind,r.claimed_at,true,r.previous_expiry,r.new_expiry
 FROM collective_redemptions_v3 r JOIN collective_codes_v3 c USING(digest) WHERE r.digest=ANY(collectives);
 GET DIAGNOSTICS copied=ROW_COUNT;
 IF copied<>expected THEN RAISE EXCEPTION 'collective archive count mismatch'; END IF;
 DELETE FROM collective_redemptions_v3 WHERE digest=ANY(collectives);
 GET DIAGNOSTICS copied=ROW_COUNT;
 IF copied<>expected THEN RAISE EXCEPTION 'collective deletion mismatch'; END IF;
 DELETE FROM collective_codes_v3 WHERE digest=ANY(collectives);
 GET DIAGNOSTICS copied=ROW_COUNT;
 IF copied<>cardinality(collectives) THEN RAISE EXCEPTION 'collective code deletion mismatch'; END IF;
 DELETE FROM activation_codes_v2 WHERE digest=ANY(singles);
 GET DIAGNOSTICS copied=ROW_COUNT;
 IF copied<>cardinality(singles) THEN RAISE EXCEPTION 'single deletion mismatch'; END IF;
 RETURN QUERY SELECT cardinality(singles)::bigint,cardinality(collectives)::bigint;
END
$body$;
REVOKE ALL ON FUNCTION guardian_v2_prod.archive_consumed_codes_v6(boolean,integer) FROM PUBLIC,guardian_v2_prod_runtime,guardian_v2_prod_business;

COMMIT;
