-- REVIEW CANDIDATE ONLY. Full-claim retention variant; not deployed.
-- Requires verified archive-full-claim-only-review.sql first. Do not run on live staging.
-- Requires disposable PostgreSQL validation, explicit apply approval, archive-aware
-- readers, recovery checkpoint, and separately provisioned restricted login.
-- No role creation, grant to a scheduler, or invocation is included.
BEGIN;
DO $install_guard$
BEGIN
  IF current_database() <> 'void_guardian_v2_stage'
     OR current_user <> 'guardian_v2_stage_owner'
     OR NOT EXISTS (SELECT 1 FROM pg_namespace WHERE nspname='guardian_v2_stage'
       AND nspowner=(SELECT oid FROM pg_roles WHERE rolname=current_user))
  THEN RAISE EXCEPTION 'unexpected maintenance install target'; END IF;
END
$install_guard$;
CREATE SCHEMA guardian_maintenance_apply AUTHORIZATION guardian_v2_stage_owner;
REVOKE ALL ON SCHEMA guardian_maintenance_apply FROM PUBLIC;
CREATE TABLE guardian_maintenance_apply.runs (
  scheduled_at timestamptz PRIMARY KEY,
  completed_at timestamptz NOT NULL,
  result jsonb NOT NULL
);
REVOKE ALL ON guardian_maintenance_apply.runs FROM PUBLIC;

CREATE FUNCTION guardian_maintenance_apply.run_daily(occurrence timestamptz)
RETURNS jsonb LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO pg_catalog
SET lock_timeout TO '5s'
AS $body$
DECLARE
  observed timestamptz;
  before_state jsonb;
  after_state jsonb;
  prior jsonb;
  u record;
  a record;
  outcome jsonb;
BEGIN
  IF current_database() <> 'void_guardian_v2_stage'
     OR current_user <> 'guardian_v2_stage_owner'
     OR session_user <> 'guardian_v2_stage_apply'
     OR current_setting('transaction_read_only') <> 'off'
     OR current_setting('transaction_isolation') <> 'read committed'
     OR occurrence IS NULL OR NOT isfinite(occurrence)
  THEN RAISE EXCEPTION 'apply identity or transaction mismatch'; END IF;

  -- Fixed daily 03:00 UTC occurrence; never accept an arbitrary caller run ID.
  IF occurrence <> ((date_trunc('day', occurrence AT TIME ZONE 'UTC')
                     + interval '3 hours') AT TIME ZONE 'UTC')
  THEN RAISE EXCEPTION 'invalid scheduled occurrence'; END IF;

  PERFORM pg_advisory_xact_lock(82941725011040);
  observed := clock_timestamp();
  IF occurrence > observed OR observed - occurrence > interval '30 minutes'
  THEN RAISE EXCEPTION 'stale or future occurrence'; END IF;

  -- Same transactional lock as existing writers. Also prevent concurrent DML
  -- from a writer that does not participate in the advisory-lock convention.
  LOCK TABLE guardian_v2_stage.accounts_v2,
    guardian_v2_stage.memberships_v2,
    guardian_v2_stage.activation_codes_v2,
    guardian_v2_stage.collective_codes_v3,
    guardian_v2_stage.collective_redemptions_v3,
    guardian_v2_stage.claim_archive_v6
    IN SHARE ROW EXCLUSIVE MODE;

  -- Waiting for table locks must not allow an otherwise stale run to proceed.
  observed := clock_timestamp();
  IF occurrence > observed OR observed - occurrence > interval '30 minutes'
  THEN RAISE EXCEPTION 'stale or future occurrence'; END IF;

  -- Reject drift of the live claim view or unexpected trigger/cascade side effects.
  IF encode(sha256(convert_to(pg_get_viewdef(
       'guardian_v2_stage.claim_history_v6'::regclass,true),'UTF8')),'hex')
       <> '573f3530c2c6d476c53daee3d4bc4335aa2e1b2a5823cb9a994961256856a2c3'
     OR EXISTS (SELECT 1 FROM pg_trigger t WHERE NOT t.tgisinternal AND t.tgenabled<>'D'
       AND t.tgrelid IN ('guardian_v2_stage.accounts_v2'::regclass,
        'guardian_v2_stage.memberships_v2'::regclass,'guardian_v2_stage.activation_codes_v2'::regclass,
        'guardian_v2_stage.collective_codes_v3'::regclass,'guardian_v2_stage.collective_redemptions_v3'::regclass,
        'guardian_v2_stage.claim_archive_v6'::regclass,'guardian_v2_stage.claim_history_v6'::regclass))
     OR EXISTS (SELECT 1 FROM pg_constraint c WHERE c.contype='f'
       AND c.confdeltype IN ('c','n','d')
       AND c.confrelid IN ('guardian_v2_stage.activation_codes_v2'::regclass,
        'guardian_v2_stage.collective_codes_v3'::regclass,'guardian_v2_stage.collective_redemptions_v3'::regclass,
        'guardian_v2_stage.claim_archive_v6'::regclass))
  THEN RAISE EXCEPTION 'maintenance relation drift'; END IF;

  -- No mutation if the reviewed underlying function definitions drift.
  IF encode(sha256(convert_to(pg_get_functiondef(
       'guardian_v2_stage.cleanup_unclaimed_codes_v5(boolean,integer)'::regprocedure),'UTF8')),'hex')
       <> 'bc694cf0edbf0f66aee11bb8c920413b5317cda400b4361bd8a013226c144464'
     OR encode(sha256(convert_to(pg_get_functiondef(
       'guardian_v2_stage.archive_consumed_codes_v6(boolean,integer)'::regprocedure),'UTF8')),'hex')
       <> '397a5c4274e28b890762a6bee0940d80248c4ee367730d6208cf551cb65eb2bc'
  THEN RAISE EXCEPTION 'maintenance definition drift'; END IF;

  SELECT result INTO prior FROM guardian_maintenance_apply.runs
    WHERE scheduled_at=occurrence;
  IF FOUND THEN RETURN jsonb_build_object('mode','duplicate','original',prior); END IF;

  -- Conservative staging-only bound on invariant snapshots; stop rather than
  -- silently compare only part of the account/membership/history population.
  IF (SELECT count(*) FROM (SELECT 1 FROM guardian_v2_stage.accounts_v2 LIMIT 10001) s)>10000
     OR (SELECT count(*) FROM (SELECT 1 FROM guardian_v2_stage.memberships_v2 LIMIT 10001) s)>10000
     OR (SELECT count(*) FROM (SELECT 1 FROM guardian_v2_stage.claim_history_v6 LIMIT 10001) s)>10000
  THEN RAISE EXCEPTION 'invariant snapshot bound exceeded'; END IF;

  SELECT jsonb_build_array(
    (SELECT coalesce(jsonb_agg(to_jsonb(x) ORDER BY to_jsonb(x)),'[]'::jsonb) FROM guardian_v2_stage.accounts_v2 x),
    (SELECT coalesce(jsonb_agg(to_jsonb(x) ORDER BY to_jsonb(x)),'[]'::jsonb) FROM guardian_v2_stage.memberships_v2 x),
    (SELECT coalesce(jsonb_agg(to_jsonb(x) ORDER BY to_jsonb(x)),'[]'::jsonb) FROM guardian_v2_stage.claim_history_v6 x)
  ) INTO before_state;

  -- Fixed cap of ten parent codes per category: at most forty parent codes.
  -- A collective code currently has at most 100 claims, so archival can
  -- move at most 1,010 claims per occurrence. Validate constraints in QA.
  SELECT * INTO STRICT u FROM guardian_v2_stage.cleanup_unclaimed_codes_v5(true,10);
  SELECT * INTO STRICT a FROM guardian_v2_stage.archive_consumed_codes_v6(true,10);
  IF u.single_codes IS NULL OR u.collective_codes IS NULL
     OR a.single_codes IS NULL OR a.collective_codes IS NULL
     OR u.single_codes NOT BETWEEN 0 AND 10 OR u.collective_codes NOT BETWEEN 0 AND 10
     OR a.single_codes NOT BETWEEN 0 AND 10 OR a.collective_codes NOT BETWEEN 0 AND 10
  THEN RAISE EXCEPTION 'maintenance batch bound violated'; END IF;

  SELECT jsonb_build_array(
    (SELECT coalesce(jsonb_agg(to_jsonb(x) ORDER BY to_jsonb(x)),'[]'::jsonb) FROM guardian_v2_stage.accounts_v2 x),
    (SELECT coalesce(jsonb_agg(to_jsonb(x) ORDER BY to_jsonb(x)),'[]'::jsonb) FROM guardian_v2_stage.memberships_v2 x),
    (SELECT coalesce(jsonb_agg(to_jsonb(x) ORDER BY to_jsonb(x)),'[]'::jsonb) FROM guardian_v2_stage.claim_history_v6 x)
  ) INTO after_state;
  IF before_state IS DISTINCT FROM after_state
  THEN RAISE EXCEPTION 'maintenance invariant changed'; END IF;

  outcome := jsonb_build_object('mode','apply','unused_single',u.single_codes,
    'unused_collective',u.collective_codes,'consumed_single',a.single_codes,
    'consumed_collective',a.collective_codes);
  INSERT INTO guardian_maintenance_apply.runs(scheduled_at,completed_at,result)
    VALUES(occurrence,clock_timestamp(),outcome);
  RETURN outcome;
END
$body$;
REVOKE ALL ON FUNCTION guardian_maintenance_apply.run_daily(timestamptz) FROM PUBLIC;
-- Deployment, owner execution, grant, and scheduler provisioning are separate gates.
COMMIT;
