import sqlite3
import unittest
from types import SimpleNamespace
from guardian.attestation_authorization import session_authorizer
from guardian.attestation_enrollment import Enrollment


class Store:
    issuer = "https://example.test"

    def _identity(self, issuer, subject):
        if issuer != self.issuer:
            raise ValueError("wrong issuer")
        return subject

    def _require_device(self, db, account, device):
        if not db.execute("SELECT 1 FROM accounts_v2 WHERE id=? AND device=?",
                          (account, device)).fetchone():
            raise ValueError("wrong device")

    def _membership(self, db, account):
        row = db.execute("SELECT state FROM memberships_v2 WHERE account=?",
                         (account,)).fetchone()
        return SimpleNamespace(status=lambda now: row[0]) if row else None

    def _now(self):
        return 1000


class AuthorizationTests(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:")
        self.addCleanup(self.db.close)
        self.store = Store()
        self.account, self.device = "a"*32, "b"*64
        self.db.executescript("""
            CREATE TABLE accounts_v2(id TEXT, device TEXT);
            CREATE TABLE external_identity_v2(identity TEXT, account TEXT);
            CREATE TABLE memberships_v2(account TEXT, state TEXT);
        """)
        self.db.execute("INSERT INTO accounts_v2 VALUES (?,?)", (self.account,self.device))
        self.db.execute("INSERT INTO external_identity_v2 VALUES (?,?)", ("user_Test",self.account))
        self.db.execute("INSERT INTO memberships_v2 VALUES (?,?)", (self.account,"active"))
        self.session = SimpleNamespace(issuer=self.store.issuer,subject="user_Test",session_id="sess_Test")
        self.verifier = SimpleNamespace(verify=lambda token: self.session)
        self.enrollment = Enrollment(self.account,"user_Test","sess_Test",self.device,b"n"*32)
        self.authorize = session_authorizer(self.store,self.verifier,"test-token")

    def test_active_linked_device(self):
        self.assertTrue(self.authorize(self.db,self.enrollment))

    def test_changed_session_subject_and_issuer_denied(self):
        for field,value in (("session_id","sess_Other"),("subject","user_Other"),("issuer","https://other.test")):
            old = getattr(self.session,field)
            setattr(self.session,field,value)
            self.assertFalse(self.authorize(self.db,self.enrollment))
            setattr(self.session,field,old)

    def test_device_recovery_and_identity_change_denied(self):
        self.db.execute("UPDATE accounts_v2 SET device=?", ("c"*64,))
        self.assertFalse(self.authorize(self.db,self.enrollment))
        self.db.execute("UPDATE accounts_v2 SET device=?", (self.device,))
        self.db.execute("UPDATE external_identity_v2 SET account=?", ("d"*32,))
        self.assertFalse(self.authorize(self.db,self.enrollment))

    def test_membership_rechecked_every_time(self):
        for state in ("expired","revoked","suspended","active"):
            self.db.execute("UPDATE memberships_v2 SET state=?", (state,))
            self.assertEqual(self.authorize(self.db,self.enrollment), state=="active")
        self.db.execute("DELETE FROM memberships_v2")
        self.assertFalse(self.authorize(self.db,self.enrollment))

    def test_failed_verifier_is_denied(self):
        def fail(token):
            raise ValueError("expired token")
        self.verifier.verify = fail
        self.assertFalse(self.authorize(self.db,self.enrollment))
