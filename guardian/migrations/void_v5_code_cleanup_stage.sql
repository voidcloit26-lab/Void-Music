-- STAGING ONLY. Apply as the schema owner after PostgreSQL integration QA.
-- No new DELETE grants to the application roles. No automatic execution on install.
BEGIN;
DO $guard$
BEGIN
 IF current_database() <> 'void_guardian_v2_stage' THEN
   RAISE EXCEPTION 'unexpected database';
 END IF;
 IF NOT EXISTS (
   SELECT 1 FROM pg_namespace WHERE nspname='guardian_v2_stage'
     AND nspowner=(SELECT oid FROM pg_roles WHERE rolname=current_user)
 ) THEN RAISE EXCEPTION 'schema owner required'; END IF;
END
$guard$;

CREATE OR REPLACE FUNCTION guardian_v2_stage.cleanup_unclaimed_codes_v5(
  apply_changes boolean DEFAULT false, batch_limit integer DEFAULT 1000
) RETURNS TABLE(single_codes bigint, collective_codes bigint)
LANGUAGE plpgsql SECURITY INVOKER
SET search_path = pg_catalog, guardian_v2_stage
AS $body$
DECLARE cutoff bigint;
BEGIN
 IF current_database() <> 'void_guardian_v2_stage' OR apply_changes IS NULL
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
REVOKE ALL ON FUNCTION guardian_v2_stage.cleanup_unclaimed_codes_v5(boolean,integer) FROM PUBLIC;
REVOKE ALL ON FUNCTION guardian_v2_stage.cleanup_unclaimed_codes_v5(boolean,integer) FROM guardian_v2_stage_runtime, guardian_v2_stage_business;
COMMIT;
-- Preview: SELECT * FROM guardian_v2_stage.cleanup_unclaimed_codes_v5(false,1000);
-- Apply only from approved maintenance identity:
-- SELECT * FROM guardian_v2_stage.cleanup_unclaimed_codes_v5(true,1000);
-- Claimed records are deliberately excluded: customer and owner history both depend on them.
