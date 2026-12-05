"""Exercise the extended feature through real signed requests, not a mock store."""
import tempfile
import unittest
from pathlib import Path
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import ec
from guardian.account_protocol_v2 import AccountProtocol, LinkedCloudStore, message
from guardian.access_store import AccessDenied
from guardian.cloud_store import RevisionConflict
from guardian.device_protocol import b64
from guardian.extended_library_v4 import DDL, ExtendedLibraryStore
from guardian.membership_rules import MembershipDenied
from guardian.test_account_protocol_v2 import ISSUER, FakeVerifier, device

class ExtendedProtocolTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.now = 1800000000
        self.store = LinkedCloudStore(str(Path(temp.name)/"test.sqlite"), b"x"*32,
                                      issuer=ISSUER, clock=lambda: self.now)
        self.key, self.pub, self.fp = device()
        self.other_key, self.other_pub, self.other_fp = device()
        self.account, self.recovery = self.store.create_account(self.fp)
        self.other_account, _ = self.store.create_account(self.other_fp)
        self.store.link(self.account, self.fp, ISSUER, "user_a")
        self.store.link(self.other_account, self.other_fp, ISSUER, "user_b")
        with self.store.transaction() as db:
            db.execute(DDL)
        self.extended = ExtendedLibraryStore(self.store)
        self.api = AccountProtocol(self.store, FakeVerifier(), clock=lambda: self.now,
                                   extended_library=self.extended)
        self.data = {"albums": ["MPREbabc"], "artists": ["UC"+"a"*22],
                     "history": [{"song_id": "x"*11, "timestamp_ms": 1000, "played_ms": 200}]}

    def prepare(self, action, body, *, token="a", key=None, pub=None, fp=None):
        key, pub, fp = key or self.key, pub or self.pub, fp or self.fp
        nonce = self.api.challenge(token, pub, action, body)["nonce"]
        subject = "user_b" if token == "b" else "user_a"
        sig = b64(key.sign(message(nonce, fp, "sess_a", subject, action, body), ec.ECDSA(hashes.SHA256())))
        return nonce, sig

    def call(self, action, body):
        nonce, sig = self.prepare(action, body)
        return self.api.execute("a", self.pub, nonce, sig, action, body)

    def activate(self):
        self.call("redeem_free", {"code": self.store.issue_free(self.account, "trial", days=1)})

    def test_capability_requires_enabled_store(self):
        self.assertTrue(self.call("status", {})["extended_library_available"])
        self.api.extended_library = None
        self.assertNotIn("extended_library_available", self.call("status", {}))
        with self.assertRaises(MembershipDenied):
            self.call("extended_read", {})

    def test_signed_write_read_clear_and_expiry(self):
        with self.assertRaises(MembershipDenied):
            self.call("extended_write", {"revision": 0, "library": self.data})
        self.activate()
        self.assertEqual(self.call("extended_write", {"revision": 0, "library": self.data}), {"revision": 1})
        self.assertEqual(self.call("extended_read", {}), {"revision": 1, "library": self.data})
        self.now += 86400
        self.assertEqual(self.call("extended_read", {})["library"], self.data)
        with self.assertRaises(MembershipDenied):
            self.call("extended_write", {"revision": 1, "library": self.data})
        self.assertEqual(self.call("extended_history_clear", {"revision": 1}), {"revision": 2})
        self.assertIsNone(self.call("extended_read", {})["library"]["history"])
        with self.assertRaises(RevisionConflict):
            self.call("extended_clear", {"revision": 1})
        self.assertEqual(self.call("extended_clear", {"revision": 2}), {"revision": 3})

    def test_linked_second_device_appends_history_without_erasing_first_device_events(self):
        self.activate()
        first_event = self.data["history"][0]
        self.assertEqual(
            self.call("extended_write", {"revision": 0, "library": self.data}),
            {"revision": 1},
        )

        second_key, second_pub, second_fp = device()
        link_nonce = self.api.challenge("a", second_pub, "add_device", {})["nonce"]
        link_signature = b64(second_key.sign(
            message(link_nonce, second_fp, "sess_a", "user_a", "add_device", {}),
            ec.ECDSA(hashes.SHA256())))
        self.assertEqual(
            self.api.execute("a", second_pub, link_nonce, link_signature, "add_device", {}),
            {"account": self.account, "device_linked": True},
        )

        second_event = {"song_id": "y"*11, "timestamp_ms": 2000, "played_ms": 500}
        second_snapshot = {"albums": [], "artists": [], "history": [second_event]}
        write_nonce = self.api.challenge("a", second_pub, "extended_write", {
            "revision": 1, "library": second_snapshot,
        })["nonce"]
        write_signature = b64(second_key.sign(
            message(write_nonce, second_fp, "sess_a", "user_a", "extended_write",
                    {"revision": 1, "library": second_snapshot}),
            ec.ECDSA(hashes.SHA256())))
        self.assertEqual(
            self.api.execute("a", second_pub, write_nonce, write_signature,
                             "extended_write", {"revision": 1, "library": second_snapshot}),
            {"revision": 2},
        )
        saved = self.call("extended_read", {})["library"]
        self.assertEqual(saved["history"], [first_event, second_event])

    def test_wrong_session_body_replay_and_cross_account_denied(self):
        self.activate()
        body = {"revision": 0, "library": self.data}
        nonce, sig = self.prepare("extended_write", body)
        with self.assertRaises(AccessDenied):
            self.api.execute("other_session", self.pub, nonce, sig, "extended_write", body)
        with self.assertRaises(AccessDenied):
            self.api.execute("a", self.pub, nonce, sig, "extended_write", {**body, "revision": 1})
        self.assertEqual(self.api.execute("a", self.pub, nonce, sig, "extended_write", body), {"revision": 1})
        with self.assertRaises(AccessDenied):
            self.api.execute("a", self.pub, nonce, sig, "extended_write", body)
        with self.assertRaises(MembershipDenied):
            self.api.challenge("b", self.pub, "extended_read", {})
        nonce, sig = self.prepare("extended_read", {}, token="b", key=self.other_key,
                                  pub=self.other_pub, fp=self.other_fp)
        self.assertEqual(self.api.execute("b", self.other_pub, nonce, sig, "extended_read", {}),
                         {"revision": 0, "library": None})

    def test_recovery_revokes_old_device_and_prepared_request(self):
        self.activate()
        nonce, sig = self.prepare("extended_read", {})
        _, _, replacement = device()
        self.store.recover(self.account, self.recovery, replacement)
        with self.assertRaises(MembershipDenied):
            self.api.execute("a", self.pub, nonce, sig, "extended_read", {})
        self.assertEqual(self.store.resolve(ISSUER, "user_a", replacement), self.account)
        with self.assertRaises(MembershipDenied):
            self.store.resolve(ISSUER, "user_a", self.fp)

if __name__ == "__main__":
    unittest.main()
