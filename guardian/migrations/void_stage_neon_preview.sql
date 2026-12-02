-- Stage only. Create the aggregate-only interface before provisioning the dedicated
-- read_only role guardian_v2_stage_preview scoped to guardian_maintenance_preview.
-- Do not give that role access to Guardian tables or the underlying maintenance functions.
BEGIN;
DO $guard$ BEGIN
 IF current_database() <> 'void_guardian_v2_stage' OR current_user <> 'guardian_v2_stage_owner'
 OR EXISTS (SELECT 1 FROM pg_namespace WHERE nspname='guardian_maintenance_preview')
 THEN RAISE EXCEPTION 'wrong maintenance target or already exists'; END IF;
END $guard$;
CREATE SCHEMA guardian_maintenance_preview AUTHORIZATION guardian_v2_stage_owner;
REVOKE ALL ON SCHEMA guardian_maintenance_preview FROM PUBLIC;
CREATE FUNCTION guardian_maintenance_preview.counts() RETURNS jsonb LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $body$
DECLARE u record; a record;
BEGIN
 IF current_database() <> 'void_guardian_v2_stage' OR current_user <> 'guardian_v2_stage_owner'
 OR session_user <> 'guardian_v2_stage_preview' OR current_setting('transaction_read_only') <> 'on'
 THEN RAISE EXCEPTION 'preview identity or transaction mismatch'; END IF;
 SELECT * INTO STRICT u FROM guardian_v2_stage.cleanup_unclaimed_codes_v5(false,1000);
 SELECT * INTO STRICT a FROM guardian_v2_stage.archive_consumed_codes_v6(false,1000);
 RETURN jsonb_build_object('mode','preview','unused_single',u.single_codes,'unused_collective',u.collective_codes,'consumed_single',a.single_codes,'consumed_collective',a.collective_codes);
END $body$;
REVOKE ALL ON FUNCTION guardian_maintenance_preview.counts() FROM PUBLIC;
COMMIT;
-- After creating the scoped read_only role through Neon, as schema owner:
-- GRANT USAGE ON SCHEMA guardian_maintenance_preview TO guardian_v2_stage_preview;
-- GRANT EXECUTE ON FUNCTION guardian_maintenance_preview.counts() TO guardian_v2_stage_preview;
-- ALTER ROLE guardian_v2_stage_preview IN DATABASE void_guardian_v2_stage SET default_transaction_read_only = on;
-- ALTER ROLE guardian_v2_stage_preview IN DATABASE void_guardian_v2_stage SET statement_timeout = '20s';
-- ALTER ROLE guardian_v2_stage_preview IN DATABASE void_guardian_v2_stage SET lock_timeout = '5s';
