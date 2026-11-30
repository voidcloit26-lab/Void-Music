-- Disposable PostgreSQL stage fixture only; never run this file against Neon.
-- The existing QA runner constructs the stage-shaped local schema first.
BEGIN;
SET LOCAL ROLE guardian_v2_stage_owner;
CREATE TABLE IF NOT EXISTS guardian_v2_stage.activation_codes_v2 (
 digest bytea PRIMARY KEY, kind text NOT NULL, days integer, expires_at bigint,
 bound_identity bytea, redeemed_account text REFERENCES guardian_v2_stage.accounts_v2(id),
 redeemed_at bigint, cancelled_at bigint
);
INSERT INTO guardian_v2_stage.accounts_v2(id) VALUES ('qa-cleanup-account');
INSERT INTO guardian_v2_stage.activation_codes_v2
 SELECT decode(lpad(i::text,64,'0'),'hex'),'lifetime',NULL,
 CASE WHEN i IN (1,3) THEN t-90000 WHEN i=4 THEN t+3600 ELSE NULL END,
 NULL,CASE WHEN i=3 THEN 'qa-cleanup-account' ELSE NULL END,
 CASE WHEN i=3 THEN t-90000 ELSE NULL END,
 CASE WHEN i=2 THEN t-90000 WHEN i=5 THEN t-60 ELSE NULL END
 FROM generate_series(1,6) i CROSS JOIN (SELECT floor(extract(epoch FROM clock_timestamp()))::bigint t) clock;
INSERT INTO guardian_v2_stage.collective_codes_v3(digest,kind,days,expires_at,claim_limit,used_count,cancelled_at)
 SELECT decode(lpad(i::text,64,'0'),'hex'),'lifetime',NULL,
 CASE WHEN i IN (11,13,14) THEN t-90000 WHEN i=15 THEN t+3600 ELSE NULL END,
 2,CASE WHEN i=13 THEN 1 WHEN i=14 THEN 2 ELSE 0 END,
 CASE WHEN i=12 THEN t-90000 ELSE NULL END
 FROM generate_series(11,15) i CROSS JOIN (SELECT floor(extract(epoch FROM clock_timestamp()))::bigint t) clock;
INSERT INTO guardian_v2_stage.collective_redemptions_v3(digest,account,claimed_at)
 SELECT decode(lpad(i::text,64,'0'),'hex'),'qa-cleanup-account',floor(extract(epoch FROM clock_timestamp()))::bigint-90000
 FROM (VALUES (13),(14)) AS ids(i);
DO $test$
DECLARE preview record; changed record; again record;
BEGIN
 IF has_function_privilege('guardian_v2_stage_runtime','guardian_v2_stage.cleanup_unclaimed_codes_v5(boolean,integer)','EXECUTE')
 OR has_function_privilege('guardian_v2_stage_business','guardian_v2_stage.cleanup_unclaimed_codes_v5(boolean,integer)','EXECUTE') THEN
  RAISE EXCEPTION 'runtime or business may execute cleanup';
 END IF;
 SELECT * INTO preview FROM guardian_v2_stage.cleanup_unclaimed_codes_v5();
 IF preview.single_codes<>2 OR preview.collective_codes<>2 OR (SELECT count(*) FROM guardian_v2_stage.activation_codes_v2)<>6
 OR (SELECT count(*) FROM guardian_v2_stage.collective_codes_v3)<>5 THEN RAISE EXCEPTION 'dry run changed rows or miscounted'; END IF;
 SELECT * INTO changed FROM guardian_v2_stage.cleanup_unclaimed_codes_v5(true,1);
 IF changed.single_codes<>1 OR changed.collective_codes<>1 THEN RAISE EXCEPTION 'batch bound failed'; END IF;
 SELECT * INTO changed FROM guardian_v2_stage.cleanup_unclaimed_codes_v5(true,1000);
 IF changed.single_codes<>1 OR changed.collective_codes<>1 THEN RAISE EXCEPTION 'remaining cleanup failed'; END IF;
 SELECT * INTO again FROM guardian_v2_stage.cleanup_unclaimed_codes_v5(true,1000);
 IF again.single_codes<>0 OR again.collective_codes<>0 THEN RAISE EXCEPTION 'cleanup not idempotent'; END IF;
 IF (SELECT count(*) FROM guardian_v2_stage.activation_codes_v2)<>4
 OR (SELECT count(*) FROM guardian_v2_stage.activation_codes_v2 WHERE redeemed_account='qa-cleanup-account')<>1
 OR (SELECT count(*) FROM guardian_v2_stage.collective_codes_v3)<>3
 OR (SELECT count(*) FROM guardian_v2_stage.collective_redemptions_v3 WHERE account='qa-cleanup-account')<>2
 OR NOT EXISTS (SELECT 1 FROM guardian_v2_stage.accounts_v2 WHERE id='qa-cleanup-account') THEN
  RAISE EXCEPTION 'cleanup affected claim history or active codes';
 END IF;
 RAISE NOTICE 'PASS: preview, batch limit, idempotency, restricted roles, claim preservation';
END
$test$;
ROLLBACK;
