-- Explicit staging maintenance only: change the reference price, not access.
-- The old migration remains unchanged. Never run against production.
-- Run as the authorized staging schema owner; record the deployment operator.
BEGIN;
DO $guard$
BEGIN
 IF current_database() <> 'void_guardian_v2_stage' OR
    current_user <> 'guardian_v2_stage_owner' THEN
   RAISE EXCEPTION 'wrong reference price migration target';
 END IF;
 IF NOT EXISTS (
   SELECT 1 FROM guardian_v2_stage.business_settings_v2
   WHERE singleton=1 AND usd_cents IN (500,399)
 ) THEN
   RAISE EXCEPTION 'unexpected reference price; do not overwrite owner configuration';
 END IF;
END
$guard$;
WITH changed AS (
 UPDATE guardian_v2_stage.business_settings_v2
 SET usd_cents=399 WHERE singleton=1 AND usd_cents=500
 RETURNING usd_cents
), audited AS (
 INSERT INTO guardian_v2_stage.business_audit_v2(actor,action,target,detail,created_at)
 SELECT 'deployment-operator','price','USD','500->399',
        floor(extract(epoch FROM clock_timestamp()))::bigint FROM changed
 RETURNING id
)
SELECT (SELECT count(*) FROM changed) AS updated_settings,
       (SELECT count(*) FROM audited) AS audit_events;
COMMIT;
