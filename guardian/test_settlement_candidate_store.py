import sqlite3
import tempfile
import unittest
from contextlib import contextmanager
from concurrent.futures import ThreadPoolExecutor
from dataclasses import replace
from pathlib import Path
from guardian.payment_settlement_policy import Quote, Evidence, SettlementDenied
from guardian.settlement_candidate_store import DDL, record_candidate


class Store:
    def __init__(self, path):
        self.path = path
        with self.transaction() as db:
            db.execute(DDL)

    @contextmanager
    def transaction(self):
        db = sqlite3.connect(self.path, isolation_level=None)
        try:
            db.execute('BEGIN IMMEDIATE')
            yield db
            db.commit()
        except BaseException:
            db.rollback()
            raise
        finally:
            db.close()


class CandidateTests(unittest.TestCase):
    def setUp(self):
        root = tempfile.TemporaryDirectory()
        self.addCleanup(root.cleanup)
        self.store = Store(str(Path(root.name)/'qa.db'))
        self.q = Quote('a'*32, 'b'*32, 'test-provider', 'test-network', 'TEST',
                       'test-recipient', 399, 12345, 1000, 1300, 6)
        self.e = Evidence(self.q.invoice, self.q.provider, self.q.network, self.q.asset,
                          self.q.recipient, self.q.atomic_units, 'c'*64, 0, 1200, 1320, 6, 'confirmed')
        self.allowed = True

    def record(self, q=None, e=None):
        return record_candidate(self.store, q or self.q, e or self.e,
                                authorize=lambda db, account: self.allowed, clock=lambda: 1320)

    def test_same_invoice_is_idempotent(self):
        self.assertTrue(self.record())
        self.assertFalse(self.record())

    def test_same_output_cannot_fund_another_invoice(self):
        self.record()
        q = replace(self.q, invoice='d'*32, account='e'*32)
        with self.assertRaises(SettlementDenied):
            self.record(q, replace(self.e, invoice=q.invoice))

    def test_invoice_cannot_change_output(self):
        self.record()
        with self.assertRaises(SettlementDenied):
            self.record(e=replace(self.e, txid='d'*64))

    def test_ineligible_and_reversed_payments_do_not_reserve(self):
        self.allowed = False
        with self.assertRaises(SettlementDenied): self.record()
        self.allowed = True
        with self.assertRaises(SettlementDenied): self.record(e=replace(self.e, state='reversed'))
        self.assertTrue(self.record())

    def test_concurrent_retries_only_insert_once(self):
        with ThreadPoolExecutor(max_workers=4) as pool:
            self.assertEqual(sum(pool.map(lambda _: self.record(), range(8))), 1)
        with self.store.transaction() as db:
            self.assertEqual(db.execute('SELECT count(*) FROM settlement_candidates_v1').fetchone()[0], 1)
