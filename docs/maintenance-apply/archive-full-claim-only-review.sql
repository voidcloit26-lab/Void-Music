-- REVIEW ONLY. Do not install on original staging before isolated migration
-- acceptance, recovery checkpoint and explicit exact-target authorization.
-- Preserves all rows: this changes only the eligibility predicate.
BEGIN;
SET LOCAL search_path = pg_catalog;
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '20s';
DO $review$
DECLARE
  original text;
  revised text;
  signature constant regprocedure := 'guardian_v2_stage.archive_consumed_codes_v6(boolean,integer)'::regprocedure;
BEGIN
  IF current_database() <> 'void_guardian_v2_stage'
     OR current_user <> 'guardian_v2_stage_owner'
     OR to_regnamespace('guardian_maintenance_apply') IS NOT NULL
     OR NOT EXISTS (SELECT 1 FROM pg_proc WHERE oid=signature
                   AND NOT prosecdef AND pg_get_userbyid(proowner)=current_user)
  THEN RAISE EXCEPTION 'unexpected archive revision target'; END IF;
  PERFORM pg_advisory_xact_lock(82941725011040);
  original := pg_get_functiondef(signature);
  IF encode(sha256(convert_to(original,'UTF8')),'hex') <> 'c647130bfb97fad9462d8d834de6d2f4aeeb53dc31318dae2d0e621b1e0877be'
  THEN RAISE EXCEPTION 'unexpected archive definition'; END IF;
  revised := replace(original,
    '(c.used_count=c.claim_limit OR c.cancelled_at<=cutoff OR c.expires_at<=cutoff)',
    'c.used_count=c.claim_limit');
  IF encode(sha256(convert_to(revised,'UTF8')),'hex') <> '397a5c4274e28b890762a6bee0940d80248c4ee367730d6208cf551cb65eb2bc'
  THEN RAISE EXCEPTION 'unexpected revised definition'; END IF;
  -- CREATE OR REPLACE keeps the existing function owner and ACL. Do not grant
  -- new privileges. Never call the function with apply_changes=true here.
  EXECUTE revised;
  IF encode(sha256(convert_to(pg_get_functiondef(signature),'UTF8')),'hex') <> '397a5c4274e28b890762a6bee0940d80248c4ee367730d6208cf551cb65eb2bc'
  THEN RAISE EXCEPTION 'archive revision readback mismatch'; END IF;
END
$review$;
COMMIT;
