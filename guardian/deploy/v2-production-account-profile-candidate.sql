-- Candidate only. Review and apply in a separately approved production change window.
-- Adds revisioned, account-scoped app display names. This file is NOT auto-applied.
BEGIN;
DO $guard$
BEGIN
 IF current_database() <> 'void_guardian_v2_prod'
    OR current_user <> 'guardian_v2_prod_owner'
    OR session_user <> current_user
 THEN RAISE EXCEPTION 'production schema owner required'; END IF;
 IF NOT EXISTS (
   SELECT 1 FROM pg_roles WHERE rolname='guardian_v2_prod_runtime'
     AND NOT rolsuper AND NOT rolcreatedb AND NOT rolcreaterole AND NOT rolbypassrls
 ) THEN RAISE EXCEPTION 'least-privilege production runtime role required'; END IF;
 IF NOT EXISTS (
   SELECT 1 FROM pg_catalog.pg_class c
   JOIN pg_catalog.pg_namespace n ON n.oid=c.relnamespace
   WHERE n.nspname='guardian_v2_prod' AND c.relname='accounts_v2'
     AND c.relkind='r' AND c.relowner=current_user::regrole
 ) THEN RAISE EXCEPTION 'owner-controlled account table required'; END IF;
 IF EXISTS (
   SELECT 1 FROM pg_catalog.pg_class c
   JOIN pg_catalog.pg_namespace n ON n.oid=c.relnamespace
   WHERE n.nspname='guardian_v2_prod' AND c.relname='account_profile_v2'
 ) THEN RAISE EXCEPTION 'profile table already exists; reconcile before migration'; END IF;
END
$guard$;
CREATE TABLE guardian_v2_prod.account_profile_v2 (
 account TEXT PRIMARY KEY REFERENCES guardian_v2_prod.accounts_v2(id),
 revision BIGINT NOT NULL CHECK(revision>0),
 display_name TEXT NOT NULL CHECK(length(display_name) BETWEEN 1 AND 32),
 updated_at BIGINT NOT NULL
);
REVOKE ALL ON guardian_v2_prod.account_profile_v2 FROM PUBLIC,guardian_v2_prod_runtime,guardian_v2_prod_business;
GRANT SELECT ON guardian_v2_prod.account_profile_v2 TO guardian_v2_prod_runtime;
GRANT INSERT(account,revision,display_name,updated_at) ON guardian_v2_prod.account_profile_v2 TO guardian_v2_prod_runtime;
GRANT UPDATE(revision,display_name,updated_at) ON guardian_v2_prod.account_profile_v2 TO guardian_v2_prod_runtime;
COMMIT;
