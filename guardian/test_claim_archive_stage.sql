-- Disposable local PostgreSQL fixture. Run only after V5 and V6 migrations.
BEGIN;
SET LOCAL ROLE guardian_v2_stage_owner;
CREATE TABLE IF NOT EXISTS guardian_v2_stage.activation_codes_v2 (
 digest bytea PRIMARY KEY, kind text NOT NULL, days integer, expires_at bigint,
 bound_identity bytea, redeemed_account text REFERENCES guardian_v2_stage.accounts_v2(id),
 redeemed_at bigint, cancelled_at bigint
);
INSERT INTO guardian_v2_stage.accounts_v2(id) VALUES ('qa-archive-a'),('qa-archive-b');
INSERT INTO guardian_v2_stage.activation_codes_v2
 SELECT decode(lpad(i::text,64,'0'),'hex'),'renewal',NULL,NULL,NULL,'qa-archive-a',
 t-90000,NULL FROM generate_series(1,2) i CROSS JOIN
 (SELECT floor(extract(epoch FROM clock_timestamp()))::bigint t) clock;
INSERT INTO guardian_v2_stage.collective_codes_v3(digest,kind,claim_limit,used_count)
 SELECT decode(lpad(i::text,64,'0'),'hex'),'annual',2,CASE WHEN i=11 THEN 2 ELSE 1 END FROM generate_series(11,12) i;
INSERT INTO guardian_v2_stage.collective_redemptions_v3(digest,account,claimed_at,previous_expiry,new_expiry)
 SELECT decode(lpad(i::text,64,'0'),'hex'),a,t-90000,t-100,t+31536000
 FROM (VALUES(11,'qa-archive-a'),(11,'qa-archive-b'),(12,'qa-archive-a')) AS x(i,a)
 CROSS JOIN (SELECT floor(extract(epoch FROM clock_timestamp()))::bigint t) clock;
DO $test$
DECLARE before_rows jsonb; after_rows jsonb; result record;
BEGIN
 SELECT jsonb_agg(to_jsonb(h) ORDER BY h.digest,h.account) INTO before_rows FROM guardian_v2_stage.claim_history_v6 h;
 SELECT * INTO result FROM guardian_v2_stage.archive_consumed_codes_v6();
 IF result.single_codes<>2 OR result.collective_codes<>1 OR (SELECT count(*) FROM guardian_v2_stage.claim_archive_v6)<>0 THEN
  RAISE EXCEPTION 'preview failed';
 END IF;
 SELECT * INTO result FROM guardian_v2_stage.archive_consumed_codes_v6(true,1);
 IF result.single_codes<>1 OR result.collective_codes<>1 THEN RAISE EXCEPTION 'bounded archive failed'; END IF;
 SELECT * INTO result FROM guardian_v2_stage.archive_consumed_codes_v6(true,1000);
 IF result.single_codes<>1 OR result.collective_codes<>0 THEN RAISE EXCEPTION 'remaining archive failed'; END IF;
 SELECT * INTO result FROM guardian_v2_stage.archive_consumed_codes_v6(true,1000);
 IF result.single_codes<>0 OR result.collective_codes<>0 THEN RAISE EXCEPTION 'archive not idempotent'; END IF;
 SELECT jsonb_agg(to_jsonb(h) ORDER BY h.digest,h.account) INTO after_rows FROM guardian_v2_stage.claim_history_v6 h;
 IF before_rows IS DISTINCT FROM after_rows OR (SELECT count(*) FROM guardian_v2_stage.claim_archive_v6)<>4
 OR (SELECT count(*) FROM guardian_v2_stage.collective_codes_v3 WHERE used_count<claim_limit)<>1 THEN
  RAISE EXCEPTION 'claim history changed or live collective removed';
 END IF;
END
$test$;
SET LOCAL ROLE guardian_v2_stage_runtime;
DO $runtime$
BEGIN
 IF (SELECT count(*) FROM guardian_v2_stage.claim_history_v6)<>5 THEN RAISE EXCEPTION 'runtime view unavailable'; END IF;
 IF has_table_privilege(current_user,'guardian_v2_stage.claim_archive_v6','SELECT')
 OR has_function_privilege(current_user,'guardian_v2_stage.archive_consumed_codes_v6(boolean,integer)','EXECUTE') THEN
  RAISE EXCEPTION 'runtime archive privileges too broad';
 END IF;
END
$runtime$;
SET LOCAL ROLE guardian_v2_stage_business;
DO $business$
BEGIN
 IF (SELECT count(*) FROM guardian_v2_stage.claim_history_v6)<>5 THEN RAISE EXCEPTION 'business view unavailable'; END IF;
 IF has_table_privilege(current_user,'guardian_v2_stage.claim_archive_v6','SELECT')
 OR has_function_privilege(current_user,'guardian_v2_stage.archive_consumed_codes_v6(boolean,integer)','EXECUTE') THEN
  RAISE EXCEPTION 'business archive privileges too broad';
 END IF;
END
$business$;
ROLLBACK;
SELECT 'PASS: archive preview, batching, history equality, replay source removal and restricted roles' AS result;
