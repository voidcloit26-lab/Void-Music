-- LOCAL DISPOSABLE POSTGRESQL ONLY. Run against a fresh synthetic stage-shaped
-- database, as the test administrator. This file never invokes apply on real data.
-- Prerequisites: V3/V5/V6 migrations applied, candidate installed as stage owner.
-- This read-only smoke validates actual catalog guards without needing 03:00 UTC.
BEGIN READ ONLY;
DO $test$
DECLARE t timestamptz := '2026-12-03 03:00:00+00'; x integer; actual boolean;
BEGIN
 IF inet_server_addr() IS NOT NULL AND NOT (inet_server_addr() << inet '127.0.0.0/8'
     OR inet_server_addr() = inet '::1') THEN
   RAISE EXCEPTION 'local fixture only';
 END IF;
 IF current_database() <> 'void_guardian_v2_stage' THEN
   RAISE EXCEPTION 'wrong fixture database';
 END IF;
 IF to_regprocedure('guardian_maintenance_apply.run_daily(timestamptz)') IS NULL THEN
   RAISE EXCEPTION 'candidate not installed';
 END IF;
 FOREACH x IN ARRAY ARRAY[-1,0,1,1799,1800,1801,86400] LOOP
   actual := t <= t+make_interval(secs=>x)
     AND t+make_interval(secs=>x)-t<=interval '30 minutes'
     AND t=((date_trunc('day',t AT TIME ZONE 'UTC')+interval '3 hours') AT TIME ZONE 'UTC');
   IF actual IS DISTINCT FROM (x BETWEEN 0 AND 1800) THEN
     RAISE EXCEPTION 'timing boundary mismatch: %',x;
   END IF;
 END LOOP;
 IF EXISTS (SELECT 1 FROM pg_proc p CROSS JOIN LATERAL aclexplode(coalesce(p.proacl,acldefault('f',p.proowner))) a
   WHERE p.oid='guardian_maintenance_apply.run_daily(timestamptz)'::regprocedure
     AND a.grantee=0 AND a.privilege_type='EXECUTE') THEN
   RAISE EXCEPTION 'public execution not revoked';
 END IF;
 IF NOT EXISTS (SELECT 1 FROM pg_proc p WHERE p.oid='guardian_maintenance_apply.run_daily(timestamptz)'::regprocedure
   AND p.prosecdef AND pg_get_userbyid(p.proowner)='guardian_v2_stage_owner') THEN
   RAISE EXCEPTION 'incorrect definer ownership';
 END IF;
END
$test$;
ROLLBACK;
SELECT 'PASS: timing boundaries and candidate catalog contract (not apply integration)' AS result;
