"""Production database adapter; never creates schemas or enables login roles."""
from contextlib import contextmanager
from guardian.production_target import connection_options
from guardian.production_session import verify_session
from guardian.production_grants import verify_grants

LOCK = 82941725011040


class Transaction:
    def __init__(self, conn):
        self.conn = conn

    def execute(self, statement, params=()):
        # All SQL statements are fixed internal store queries, with bound values.
        return self.conn.execute(statement.replace('?', '%s'), params)


class ProductionTransactions:
    def __init__(self, database_url, *, service, approved_host, staging_hosts, connector=None):
        self._options = connection_options(database_url, service=service, approved_host=approved_host, staging_hosts=staging_hosts)
        self._service = service
        self._connector = connector
        with self._connection() as conn:
            verify_grants(conn, service)

    @contextmanager
    def _connection(self):
        import certifi
        connect = self._connector
        if connect is None:
            from psycopg import connect
        with connect(**self._options, sslrootcert=certifi.where(), connect_timeout=8,
                     application_name='void-guardian-v2-prod-'+self._service) as conn:
            with conn.transaction():
                conn.execute('SET TRANSACTION ISOLATION LEVEL READ COMMITTED')
                conn.execute("SET LOCAL lock_timeout = '8s'")
                conn.execute("SET LOCAL statement_timeout = '10s'")
                verify_session(conn, self._service)
                conn.execute('SELECT pg_advisory_xact_lock(%s)', (LOCK,))
                yield conn

    @contextmanager
    def transaction(self):
        with self._connection() as conn:
            yield Transaction(conn)
