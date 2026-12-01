-- Stage only. Execute with psql and an approved schema-owner connection.
-- Read-only enforced; never change false to true in this file.
\set ON_ERROR_STOP on
BEGIN READ ONLY;
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '20s';
DO $guard$
DECLARE
  r text;
  signature text;
BEGIN
  IF current_database() <> 'void_guardian_v2_stage'
     OR current_user <> 'guardian_v2_stage_owner'
     OR current_setting('transaction_read_only') <> 'on' THEN
    RAISE EXCEPTION 'maintenance preview identity or transaction mismatch';
  END IF;
  FOREACH signature IN ARRAY ARRAY[
    'guardian_v2_stage.cleanup_unclaimed_codes_v5(boolean,integer)',
    'guardian_v2_stage.archive_consumed_codes_v6(boolean,integer)'
  ] LOOP
    IF NOT EXISTS (SELECT 1 FROM pg_catalog.pg_proc
       WHERE oid = to_regprocedure(signature) AND NOT prosecdef) THEN
      RAISE EXCEPTION 'maintenance function missing or not security invoker: %', signature;
    END IF;
    IF EXISTS (
      SELECT 1 FROM pg_catalog.pg_proc p
      CROSS JOIN LATERAL aclexplode(coalesce(p.proacl, acldefault('f', p.proowner))) acl
      WHERE p.oid = to_regprocedure(signature) AND acl.grantee = 0 AND acl.privilege_type = 'EXECUTE'
    ) THEN
      RAISE EXCEPTION 'public execute permission on maintenance function';
    END IF;
  END LOOP;
  FOREACH r IN ARRAY ARRAY['guardian_v2_stage_runtime','guardian_v2_stage_business'] LOOP
    IF has_function_privilege(r,'guardian_v2_stage.cleanup_unclaimed_codes_v5(boolean,integer)','EXECUTE')
       OR has_function_privilege(r,'guardian_v2_stage.archive_consumed_codes_v6(boolean,integer)','EXECUTE')
       OR has_table_privilege(r,'guardian_v2_stage.claim_archive_v6','SELECT,INSERT,UPDATE,DELETE,TRUNCATE')
       OR NOT has_table_privilege(r,'guardian_v2_stage.claim_history_v6','SELECT') THEN
      RAISE EXCEPTION 'maintenance permission drift: %', r;
    END IF;
  END LOOP;
END
$guard$;
SELECT * FROM guardian_v2_stage.cleanup_unclaimed_codes_v5(false,1000);
SELECT * FROM guardian_v2_stage.archive_consumed_codes_v6(false,1000);
SELECT (SELECT count(*) FROM guardian_v2_stage.accounts_v2) AS accounts,
       (SELECT count(*) FROM guardian_v2_stage.memberships_v2) AS memberships,
       (SELECT count(*) FROM guardian_v2_stage.claim_history_v6) AS claims;
ROLLBACK;
