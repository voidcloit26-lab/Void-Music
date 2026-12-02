"""Independent-session lock probe, synthetic QA ONLY. Requires psycopg 3.
Set VOID_QA_APPLY_DSN securely in your shell; never paste credentials into chat.
Run with python3 maintenance-lock-probe.py. No new maintenance occurrence is sent.
"""
import os
import psycopg
from psycopg.conninfo import conninfo_to_dict

HOST = "ep-soft-darkness-bi59qqr2.c-5.ap-southeast-1.aws.neon.tech"
DB = "void_guardian_apply_qa"
ROLE = "guardian_v2_stage_apply"
OCCURRENCE = "2026-12-06T03:00:00Z"  # Already committed synthetic fixture only.
dsn = os.environ["VOID_QA_APPLY_DSN"]
cfg = conninfo_to_dict(dsn)
if cfg.get("host") != HOST or cfg.get("dbname") != DB or cfg.get("user") != ROLE or cfg.get("sslmode") not in ("require", "verify-full"):
    raise SystemExit("Incorrect isolated target; refusing.")
if any(k in cfg for k in ("hostaddr", "service", "options")):
    raise SystemExit("Unexpected connection override; refusing.")
if cfg.get('port', '5432') != '5432':
    raise SystemExit('Unexpected endpoint port; refusing.')
with psycopg.connect(dsn, connect_timeout=10, options='-c statement_timeout=20000') as holder, psycopg.connect(dsn, connect_timeout=10, options='-c statement_timeout=20000') as waiter:
    for con in (holder, waiter):
        db, login, pid = con.execute("SELECT current_database(),session_user,pg_backend_pid()").fetchone()
        if (db, login) != (DB, ROLE):
            raise SystemExit("Unexpected session identity.")
        con.rollback()
    p1 = holder.execute("SELECT pg_backend_pid()").fetchone()[0]
    p2 = waiter.execute("SELECT pg_backend_pid()").fetchone()[0]
    if p1 == p2:
        raise SystemExit("Not independent sessions.")
    # First prove this exact occurrence already exists; roll back even if a bad
    # fixture unexpectedly performs an apply. Never commit from this probe.
    existing = waiter.execute("SELECT guardian_maintenance_apply.run_daily(%s::timestamptz)", (OCCURRENCE,)).fetchone()[0]
    waiter.rollback()
    if existing.get("mode") != "duplicate":
        raise SystemExit("Existing replay receipt not found; refusing.")
    holder.execute("SELECT pg_advisory_xact_lock(82941725011040)")
    try:
        waiter.execute("SELECT guardian_maintenance_apply.run_daily(%s::timestamptz)", (OCCURRENCE,))
        raise AssertionError("Expected lock timeout, got a response")
    except psycopg.errors.LockNotAvailable:
        print("PASS: overlapping independent sessions rejected by lock timeout")
    finally:
        waiter.rollback()
        holder.rollback()
    result = waiter.execute("SELECT guardian_maintenance_apply.run_daily(%s::timestamptz)", (OCCURRENCE,)).fetchone()[0]
    if result.get("mode") != "duplicate":
        raise AssertionError("Expected existing occurrence, never new apply")
    waiter.rollback()
    print("PASS: committed occurrence replay after lock release")
