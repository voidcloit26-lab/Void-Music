"""Fail closed when the optional stage claim-history migration is missing."""
def verify_stage(store):
    schema = "guardian_v2_stage."
    with store.transaction() as db:
        db.execute("SELECT digest,account,kind,claimed_at,collective,previous_expiry,new_expiry FROM claim_history_v6 LIMIT 0")
        for privilege in ("SELECT","INSERT","UPDATE","DELETE","TRUNCATE"):
            if db.execute("SELECT has_table_privilege(current_user,?,?)",(schema+"claim_archive_v6",privilege)).fetchone()[0]:
                raise PermissionError("application roles cannot directly access archived claim storage")
        for function in ("archive_consumed_codes_v6","cleanup_unclaimed_codes_v5"):
            if db.execute("SELECT has_function_privilege(current_user,?,'EXECUTE')",
                          (schema+function+"(boolean,integer)",)).fetchone()[0]:
                raise PermissionError("application roles cannot execute maintenance")
        for privilege in ("INSERT","UPDATE","DELETE"):
            if db.execute("SELECT has_table_privilege(current_user,?,?)",(schema+"claim_history_v6",privilege)).fetchone()[0]:
                raise PermissionError("claim history view must be read-only")
