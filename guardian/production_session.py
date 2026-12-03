"""Production transaction identity gate. Not a deployed service or migration."""
from guardian.production_target import DATABASE, ROLES

SCHEMA = 'guardian_v2_prod'
OWNER = 'guardian_v2_prod_owner'


def verify_session(conn, service):
    """Run inside a transaction before any application query, fail closed.

    Connection must already have passed production_target.connection_options.
    Does not replace the per-table and column grant audit.
    """
    if service not in ROLES:
        raise ValueError('Invalid production service')
    role = ROLES[service]
    other = ROLES['business' if service == 'account' else 'account']
    if conn.execute('SELECT current_database(), current_user, session_user').fetchone() != (DATABASE, role, role):
        raise PermissionError('Unexpected production session identity')
    if conn.execute('SELECT rolsuper OR rolcreatedb OR rolcreaterole OR rolbypassrls OR rolreplication FROM pg_roles WHERE rolname=current_user').fetchone() != (False,):
        raise PermissionError('Unsafe production role')
    if conn.execute("SELECT pg_has_role(current_user, %s, 'MEMBER'), pg_has_role(current_user, %s, 'MEMBER')", (OWNER, other)).fetchone() != (False, False):
        raise PermissionError('Unsafe production role membership')
    if conn.execute("SELECT has_schema_privilege(current_user, %s, 'CREATE'), has_database_privilege(current_user, current_database(), 'CREATE'), has_schema_privilege(current_user, 'public', 'CREATE')", (SCHEMA,)).fetchone() != (False, False, False):
        raise PermissionError('Unsafe production creation privileges')
    if conn.execute("SELECT n.nspowner = r.oid FROM pg_namespace n JOIN pg_roles r ON r.rolname=%s WHERE n.nspname=%s", (OWNER, SCHEMA)).fetchone() != (True,):
        raise PermissionError('Unexpected production schema owner')
    conn.execute('SET LOCAL search_path TO guardian_v2_prod, pg_catalog, pg_temp')
    if conn.execute('SELECT current_schema()').fetchone() != (SCHEMA,):
        raise PermissionError('Unexpected production search path')
