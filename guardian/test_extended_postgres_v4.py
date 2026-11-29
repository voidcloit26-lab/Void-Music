"""Disposable PostgreSQL integration for the extended library store.
Never connect to Neon, staging or production; use the existing guarded local adapter.
"""
import os
import secrets
import unittest
from concurrent.futures import ThreadPoolExecutor
from guardian.cloud_store import RevisionConflict
from guardian.extended_library_v4 import DDL, EMPTY, ExtendedLibraryStore
from guardian.membership_rules import MembershipDenied
from guardian.postgres_identity_test_store import PostgresIdentityTestStore


@unittest.skipUnless(os.getenv("VOID_GUARDIAN_V2_LOCAL_TEST_URL"), "local PostgreSQL not provisioned")
class ExtendedPostgresTests(unittest.TestCase):
    def setUp(self):
        self.url = os.environ["VOID_GUARDIAN_V2_LOCAL_TEST_URL"]
        self.schema = "void_v2_test_" + secrets.token_hex(16)
        self.now = 1800000000
        self.identity = self.open()
        self.addCleanup(self.cleanup)
        with self.identity.transaction() as db:
            db.execute(DDL)
        self.a, self.recovery = self.identity.create_account("a"*64)
        self.b, _ = self.identity.create_account("b"*64)
        self.identity.redeem(self.a, "a"*64, self.identity.issue_free(self.a, "trial", days=1))
        self.data = {"albums": ["MPREbabc"], "artists": ["UC"+"a"*22],
                     "history": [{"song_id": "b"*11, "timestamp_ms": 1000, "played_ms": 200}]}
        self.store = ExtendedLibraryStore(self.identity)

    def open(self):
        return PostgresIdentityTestStore(self.url, b"x"*32, schema=self.schema,
                                         sandbox=True, clock=lambda: self.now)

    def cleanup(self):
        from psycopg import sql
        with self.identity._connection() as conn:
            conn.execute(sql.SQL("DROP SCHEMA {} CASCADE").format(sql.Identifier(self.schema)))

    def test_concurrent_cas_and_reopen(self):
        # Independent connections, with the same transaction lock used by the
        # existing disposable adapter. At most one revision-zero writer wins.
        def attempt(_):
            try:
                ExtendedLibraryStore(self.open()).write(self.a, "a"*64, 0, self.data)
                return True
            except RevisionConflict:
                return False
        with ThreadPoolExecutor(max_workers=4) as pool:
            self.assertEqual(sum(pool.map(attempt, range(8))), 1)
        reopened = ExtendedLibraryStore(self.open())
        self.assertEqual(reopened.read(self.a, "a"*64), (1, self.data))
        self.assertEqual(reopened.read(self.b, "b"*64), (0, None))
        with self.assertRaises(MembershipDenied):
            reopened.read(self.a, "b"*64)

    def test_expiry_recovery_and_history_erasure(self):
        self.assertEqual(self.store.write(self.a, "a"*64, 0, self.data), 1)
        self.identity.recover(self.a, self.recovery, "c"*64)
        with self.assertRaises(MembershipDenied):
            self.store.read(self.a, "a"*64)
        self.now += 86400
        self.assertEqual(self.store.read(self.a, "c"*64), (1, self.data))
        with self.assertRaises(MembershipDenied):
            self.store.write(self.a, "c"*64, 1, EMPTY)
        self.assertEqual(self.store.clear_history(self.a, "c"*64, 1), 2)
        self.assertEqual(self.store.read(self.a, "c"*64),
                         (2, {**self.data, "history": None}))
        with self.assertRaises(RevisionConflict):
            self.store.clear(self.a, "c"*64, 1)
        self.assertEqual(self.store.clear(self.a, "c"*64, 2), 3)
        self.assertEqual(self.store.read(self.a, "c"*64), (3, EMPTY))
