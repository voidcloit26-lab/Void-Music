-- Disposable QA only. Invoked by the local PostgreSQL preflight runner after
-- applying the exact migration files as their non-login schema owner.
-- No real accounts, credentials or service endpoints are used.
DO $$
DECLARE
 r text := 'guardian_v2_stage_runtime';
 b text := 'guardian_v2_stage_business';
 t text := 'guardian_v2_stage.extended_library_v4';
 c text := 'guardian_v2_stage.collective_codes_v3';
 d text := 'guardian_v2_stage.collective_redemptions_v3';
 privilege text;
 col text;
BEGIN
 IF current_database() <> 'void_guardian_v2_stage' OR current_user <> 'void_qa_admin' THEN
  RAISE EXCEPTION 'disposable QA database only';
 END IF;
 FOREACH privilege IN ARRAY ARRAY['SELECT','INSERT','UPDATE','DELETE','TRUNCATE','TRIGGER'] LOOP
  IF pg_catalog.has_table_privilege(r,t,privilege) <> (privilege IN ('SELECT','INSERT'))
    OR pg_catalog.has_table_privilege(b,t,privilege) THEN
   RAISE EXCEPTION 'unexpected extended table privilege: %', privilege;
  END IF;
  IF pg_catalog.has_table_privilege(r,c,privilege) <> (privilege = 'SELECT')
    OR pg_catalog.has_table_privilege(b,c,privilege) <> (privilege IN ('SELECT','INSERT')) THEN
   RAISE EXCEPTION 'unexpected collective code privilege: %', privilege;
  END IF;
  IF pg_catalog.has_table_privilege(r,d,privilege) <> (privilege IN ('SELECT','INSERT'))
    OR pg_catalog.has_table_privilege(b,d,privilege) <> (privilege = 'SELECT') THEN
   RAISE EXCEPTION 'unexpected redemption privilege: %', privilege;
  END IF;
 END LOOP;
 FOREACH col IN ARRAY ARRAY['account','revision','payload','updated_at'] LOOP
  IF pg_catalog.has_column_privilege(r,t,col,'UPDATE') <> (col <> 'account')
    OR pg_catalog.has_column_privilege(b,t,col,'UPDATE') THEN
   RAISE EXCEPTION 'unexpected extended column privilege: %', col;
  END IF;
 END LOOP;
 IF NOT pg_catalog.has_column_privilege(r,c,'used_count','UPDATE')
   OR pg_catalog.has_column_privilege(r,c,'cancelled_at','UPDATE')
   OR NOT pg_catalog.has_column_privilege(b,c,'cancelled_at','UPDATE')
   OR pg_catalog.has_column_privilege(b,c,'used_count','UPDATE') THEN
  RAISE EXCEPTION 'collective column grants incorrect';
 END IF;
 IF EXISTS (
  SELECT 1 FROM pg_catalog.pg_class cls
  JOIN pg_catalog.pg_namespace ns ON ns.oid=cls.relnamespace
  CROSS JOIN LATERAL pg_catalog.aclexplode(COALESCE(cls.relacl,pg_catalog.acldefault('r',cls.relowner))) acl
  WHERE ns.nspname='guardian_v2_stage' AND cls.relname IN ('extended_library_v4','collective_codes_v3','collective_redemptions_v3')
    AND acl.grantee=0
 ) THEN RAISE EXCEPTION 'public access must be absent'; END IF;
END $$;
BEGIN;
SET LOCAL ROLE guardian_v2_stage_owner;
INSERT INTO guardian_v2_stage.accounts_v2(id) VALUES ('qa-only-account');
SET LOCAL ROLE guardian_v2_stage_business;
INSERT INTO guardian_v2_stage.collective_codes_v3(digest,kind,claim_limit) VALUES (decode('01','hex'),'lifetime',2);
SET LOCAL ROLE guardian_v2_stage_runtime;
UPDATE guardian_v2_stage.collective_codes_v3 SET used_count=1 WHERE digest=decode('01','hex');
INSERT INTO guardian_v2_stage.collective_redemptions_v3(digest,account,claimed_at)
 VALUES (decode('01','hex'),'qa-only-account',1);
INSERT INTO guardian_v2_stage.extended_library_v4(account,revision,payload,updated_at)
 VALUES ('qa-only-account',1,'{}',1);
UPDATE guardian_v2_stage.extended_library_v4 SET revision=2,payload='{}',updated_at=2
 WHERE account='qa-only-account' AND revision=1;
DO $$ BEGIN
 IF (SELECT revision FROM guardian_v2_stage.extended_library_v4 WHERE account='qa-only-account') <> 2 THEN
  RAISE EXCEPTION 'runtime permitted write failed';
 END IF;
 BEGIN
  DELETE FROM guardian_v2_stage.extended_library_v4 WHERE account='qa-only-account';
  RAISE EXCEPTION 'runtime delete unexpectedly permitted';
 EXCEPTION WHEN insufficient_privilege THEN NULL; END;
 BEGIN
  UPDATE guardian_v2_stage.extended_library_v4 SET account='other-account';
  RAISE EXCEPTION 'runtime account rewrite unexpectedly permitted';
 EXCEPTION WHEN insufficient_privilege THEN NULL; END;
END $$;
SET LOCAL ROLE guardian_v2_stage_business;
UPDATE guardian_v2_stage.collective_codes_v3 SET cancelled_at=2 WHERE digest=decode('01','hex');
ROLLBACK;
SELECT 'PASS: exact staging migrations, restricted grants, permitted writes and denied mutations' AS result;
