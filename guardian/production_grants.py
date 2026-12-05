"""Exact production catalog privilege policy, independent of live connections."""
SCHEMA = 'guardian_v2_prod'
OWNER = 'guardian_v2_prod_owner'
TABLE_PRIVS = ('SELECT', 'INSERT', 'UPDATE', 'DELETE', 'TRUNCATE', 'REFERENCES', 'TRIGGER', 'MAINTAIN')
COLUMN_PRIVS = ('SELECT', 'INSERT', 'UPDATE', 'REFERENCES')
COLUMNS = {name: tuple(cols.split()) for name, cols in {
    'accounts_v2': 'id device recovery created_at',
    'account_profile_v2': 'account revision display_name updated_at',
    'account_devices_v2': 'account device added_at revoked_at',
    'activation_codes_v2': 'digest kind days expires_at bound_identity redeemed_account redeemed_at cancelled_at',
    'business_audit_v2': 'id actor action target detail created_at',
    'business_login_budget_v2': 'singleton window_start used',
    'business_session_v2': 'singleton digest issued_at expires_at',
    'business_settings_v2': 'singleton usd_cents',
    'claim_archive_v6': 'digest account kind claimed_at collective previous_expiry new_expiry',
    'claim_history_v6': 'digest account kind claimed_at collective previous_expiry new_expiry',
    'cloud_library_v2': 'account revision payload updated_at',
    'collective_codes_v3': 'digest kind days expires_at claim_limit used_count cancelled_at',
    'collective_redemptions_v3': 'digest account claimed_at previous_expiry new_expiry',
    'extended_library_v4': 'account revision payload updated_at',
    'external_identity_v2': 'identity account',
    'identity_budget_v2': 'identity window_start used',
    'invitations_v2': 'digest account kind days expires_at redeemed_at',
    'memberships_v2': 'account kind expires_at state',
    'proof_challenges_v2': 'nonce scope device digest expires_at',
    'release_downloads_v2': 'digest identity session_digest account device sequence expires_at',
    'releases_v2': 'sequence payload signature published_at',
    'request_budget_v2': 'bucket window_start used',
    'owner_request_budget_v2': 'singleton window_start used',
}.items()}
TABLES = {
    'account': {'accounts_v2':'SIU','account_profile_v2':'S','account_devices_v2':'S','memberships_v2':'SIU','invitations_v2':'SIU','external_identity_v2':'SI','cloud_library_v2':'SIU','proof_challenges_v2':'SID','request_budget_v2':'SIU','activation_codes_v2':'S','identity_budget_v2':'SIUD','releases_v2':'S','release_downloads_v2':'SID','collective_codes_v3':'S','collective_redemptions_v3':'SI','extended_library_v4':'SI','claim_history_v6':'S'},
    'business': {'memberships_v2':'S','invitations_v2':'I','business_settings_v2':'S','business_audit_v2':'SI','business_session_v2':'SIUD','business_login_budget_v2':'SIU','owner_request_budget_v2':'SIU','activation_codes_v2':'SI','collective_codes_v3':'SI','collective_redemptions_v3':'S','claim_history_v6':'S'},
}
EXTRAS = {
    'account': {'account_profile_v2':{'I':('account','revision','display_name','updated_at'),'U':('revision','display_name','updated_at')},'account_devices_v2':{'I':('account','device','added_at'),'U':('revoked_at')},'activation_codes_v2':{'U':('redeemed_account','redeemed_at')},'collective_codes_v3':{'U':('used_count',)},'extended_library_v4':{'U':('revision','payload','updated_at')}},
    'business': {'accounts_v2':{'S':('id','created_at')},'memberships_v2':{'U':('state',)},'business_settings_v2':{'U':('usd_cents',)},'activation_codes_v2':{'U':('cancelled_at',)},'collective_codes_v3':{'U':('cancelled_at',)}},
}
LETTERS = dict(zip(TABLE_PRIVS, 'SIUDTRGM'))


def expected(service):
    if service not in TABLES:
        raise ValueError('invalid production service')
    table = {name: tuple(LETTERS[p] in TABLES[service].get(name, '') for p in TABLE_PRIVS) for name in COLUMNS}
    column = {(name, col): tuple(LETTERS[p] in TABLES[service].get(name, '') or col in EXTRAS[service].get(name, {}).get(LETTERS[p], ()) for p in COLUMN_PRIVS) for name, cols in COLUMNS.items() for col in cols}
    return table, column


def _matches(rows, expected_rows, key_size):
    found = {}
    for row in rows:
        key = row[0] if key_size == 1 else tuple(row[:key_size])
        values = tuple(row[key_size:])
        if key in found or any(type(v) is not bool for v in values):
            return False
        found[key] = values
    return found == expected_rows


def validate(service, table_rows, column_rows):
    table, column = expected(service)
    if not _matches(table_rows, table, 1) or not _matches(column_rows, column, 2):
        raise PermissionError('Production catalog privilege mismatch')


def verify_grants(conn, service):
    # SQL fragments contain only fixed, internal privilege names.
    table_sql = ','.join("has_table_privilege(current_user,c.oid,'%s')" % p for p in TABLE_PRIVS)
    col_sql = ','.join("has_column_privilege(current_user,c.oid,a.attname,'%s')" % p for p in COLUMN_PRIVS)
    prefix = ' FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace '
    where = " WHERE n.nspname=%s AND c.relkind IN ('r','v')"
    tables = conn.execute('SELECT c.relname,'+table_sql+prefix+where, (SCHEMA,)).fetchall()
    cols = conn.execute('SELECT c.relname,a.attname,'+col_sql+prefix+'JOIN pg_attribute a ON a.attrelid=c.oid'+where+' AND a.attnum>0 AND NOT a.attisdropped', (SCHEMA,)).fetchall()
    validate(service, tables, cols)
    if conn.execute('SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace WHERE n.nspname=%s AND c.relowner<>%s::regrole', (SCHEMA, OWNER)).fetchone() != (0,):
        raise PermissionError('Production object ownership mismatch')
    functions = conn.execute("SELECT p.proname,has_function_privilege(current_user,p.oid,'EXECUTE') FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace WHERE n.nspname=%s", (SCHEMA,)).fetchall()
    if sorted(functions) != [('archive_consumed_codes_v6',False),('cleanup_unclaimed_codes_v5',False)]:
        raise PermissionError('Production maintenance privilege mismatch')
    seq = conn.execute("SELECT c.relname,has_sequence_privilege(current_user,c.oid,'USAGE'),has_sequence_privilege(current_user,c.oid,'SELECT'),has_sequence_privilege(current_user,c.oid,'UPDATE') FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace WHERE n.nspname=%s AND c.relkind='S'", (SCHEMA,)).fetchall()
    if seq != [('business_audit_v2_id_seq',service=='business',False,False)]:
        raise PermissionError('Production sequence privilege mismatch')
    if conn.execute("SELECT has_schema_privilege(current_user,%s,'USAGE'),has_database_privilege(current_user,current_database(),'CONNECT'),has_database_privilege(current_user,current_database(),'TEMP')", (SCHEMA,)).fetchone() != (True, True, False):
        raise PermissionError('Production connection privilege mismatch')
