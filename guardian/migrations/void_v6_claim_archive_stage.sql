-- Additive staging schema. Do not run cleanup until BOTH services use the history view.
BEGIN;
DO $guard$
BEGIN
 IF current_database() <> 'void_guardian_v2_stage' OR NOT EXISTS (
   SELECT 1 FROM pg_namespace WHERE nspname='guardian_v2_stage'
     AND nspowner=(SELECT oid FROM pg_roles WHERE rolname=current_user)
 ) THEN RAISE EXCEPTION 'expected staging database and schema owner'; END IF;
END
$guard$;
CREATE TABLE IF NOT EXISTS guardian_v2_stage.claim_archive_v6 (
 digest bytea NOT NULL CHECK(octet_length(digest)=32),
 account text NOT NULL REFERENCES guardian_v2_stage.accounts_v2(id),
 kind text NOT NULL CHECK(kind IN ('annual','renewal','lifetime','trial','complimentary')),
 claimed_at bigint NOT NULL,
 collective boolean NOT NULL,
 previous_expiry bigint,
 new_expiry bigint,
 PRIMARY KEY(digest,account)
);
CREATE INDEX IF NOT EXISTS claim_archive_account_v6 ON guardian_v2_stage.claim_archive_v6(account,claimed_at DESC);
CREATE OR REPLACE VIEW guardian_v2_stage.claim_history_v6 AS
 SELECT digest,redeemed_account AS account,kind,redeemed_at AS claimed_at,false AS collective,
        NULL::bigint AS previous_expiry,NULL::bigint AS new_expiry
 FROM guardian_v2_stage.activation_codes_v2 WHERE redeemed_account IS NOT NULL AND redeemed_at IS NOT NULL
 UNION ALL
 SELECT r.digest,r.account,c.kind,r.claimed_at,true,r.previous_expiry,r.new_expiry
 FROM guardian_v2_stage.collective_redemptions_v3 r JOIN guardian_v2_stage.collective_codes_v3 c USING(digest)
 UNION ALL
 SELECT digest,account,kind,claimed_at,collective,previous_expiry,new_expiry
 FROM guardian_v2_stage.claim_archive_v6;
REVOKE ALL ON guardian_v2_stage.claim_archive_v6,guardian_v2_stage.claim_history_v6 FROM PUBLIC,guardian_v2_stage_runtime,guardian_v2_stage_business;
GRANT SELECT ON guardian_v2_stage.claim_history_v6 TO guardian_v2_stage_runtime,guardian_v2_stage_business;

-- Explicit owner-operated maintenance only. No runtime DELETE privileges.
CREATE OR REPLACE FUNCTION guardian_v2_stage.archive_consumed_codes_v6(
 apply_changes boolean DEFAULT false,batch_limit integer DEFAULT 1000
) RETURNS TABLE(single_codes bigint,collective_codes bigint)
LANGUAGE plpgsql SECURITY INVOKER SET search_path=pg_catalog,guardian_v2_stage
AS $body$
DECLARE cutoff bigint; singles bytea[]; collectives bytea[]; expected bigint; copied bigint;
BEGIN
 IF current_database()<>'void_guardian_v2_stage' OR apply_changes IS NULL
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
REVOKE ALL ON FUNCTION guardian_v2_stage.archive_consumed_codes_v6(boolean,integer) FROM PUBLIC,guardian_v2_stage_runtime,guardian_v2_stage_business;
COMMIT;
-- Only after both live services are verified with VOID_V6_CLAIM_ARCHIVE_ENABLED=true:
-- SELECT * FROM guardian_v2_stage.archive_consumed_codes_v6(false,1000);
-- SELECT * FROM guardian_v2_stage.archive_consumed_codes_v6(true,1000);
