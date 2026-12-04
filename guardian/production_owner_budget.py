"""Production-only durable owner request budget; independent of OTP attempts."""
import time


class ProductionOwnerBudget:
    def __init__(self, store, *, clock=time.time):
        self.store, self.clock = store, clock
        with store.transaction() as db:
            db.execute('SELECT singleton,window_start,used FROM owner_request_budget_v2 LIMIT 0')

    def take(self):
        # ProductionTransactions serializes these transactions across processes.
        # The transaction commits before authentication or any owner mutation.
        with self.store.transaction() as db:
            now = int(self.clock())
            if now <= 0:
                return False
            row = db.execute('SELECT window_start,used FROM owner_request_budget_v2 WHERE singleton=1').fetchone()
            if row is None or now >= row[0] + 60:
                db.execute('INSERT INTO owner_request_budget_v2 VALUES (1,?,1) ON CONFLICT(singleton) DO UPDATE SET window_start=excluded.window_start,used=1', (now,))
                return True
            if now < row[0] or not 1 <= row[1] < 60:
                return False
            db.execute('UPDATE owner_request_budget_v2 SET used=used+1 WHERE singleton=1')
            return True
