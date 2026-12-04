import sqlite3
import tempfile
import unittest
from concurrent.futures import ThreadPoolExecutor
from contextlib import closing, contextmanager
from pathlib import Path
from guardian.production_owner_budget import ProductionOwnerBudget


class Store:
    def __init__(self, path):
        self.path = path

    @contextmanager
    def transaction(self):
        with closing(sqlite3.connect(self.path, timeout=15)) as db, db:
            db.execute('BEGIN IMMEDIATE')
            yield db


class ProductionOwnerBudgetTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.store = Store(str(Path(tmp.name)/'budget.db'))
        with self.store.transaction() as db:
            db.execute('CREATE TABLE owner_request_budget_v2 (singleton INTEGER PRIMARY KEY CHECK(singleton=1), window_start BIGINT NOT NULL CHECK(window_start>0), used INTEGER NOT NULL CHECK(used BETWEEN 1 AND 60))')
        self.now = 1800000000

    def budget(self):
        return ProductionOwnerBudget(self.store, clock=lambda: self.now)

    def test_persist_and_reset(self):
        for _ in range(60):
            self.assertTrue(self.budget().take())
        self.assertFalse(self.budget().take())
        self.now += 59
        self.assertFalse(self.budget().take())
        self.now += 1
        self.assertTrue(self.budget().take())

    def test_concurrent(self):
        with ThreadPoolExecutor(max_workers=8) as pool:
            self.assertEqual(sum(pool.map(lambda _: self.budget().take(), range(80))), 60)

    def test_backward_clock(self):
        self.assertTrue(self.budget().take())
        self.now -= 1
        self.assertFalse(self.budget().take())

    def test_invalid_clock(self):
        self.now = 0
        self.assertFalse(self.budget().take())

    def test_database_failure_propagates(self):
        budget = self.budget()
        with self.store.transaction() as db:
            db.execute('DROP TABLE owner_request_budget_v2')
        with self.assertRaises(sqlite3.OperationalError):
            budget.take()
