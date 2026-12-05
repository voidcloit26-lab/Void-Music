import tempfile
import unittest
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from guardian.account_protocol_v2 import AccountProtocol, LinkedCloudStore, message, ChallengeBusy
from guardian.clerk_session import VerifiedSession, SessionDenied
from guardian.device_protocol import b64, read_device_key
from guardian.access_store import AccessDenied
from guardian.membership_rules import MembershipDenied
from guardian.cloud_store import RevisionConflict

ISSUER = "https://example.clerk.accounts.dev"

class FakeVerifier:
    def verify(self, token):
        if token not in ("a","b","other_session"):
            raise SessionDenied("invalid")
        return VerifiedSession(ISSUER, "user_b" if token=="b" else "user_a",
                               "sess_other" if token=="other_session" else "sess_a")

def device():
    key=ec.generate_private_key(ec.SECP256R1())
    pub=b64(key.public_key().public_bytes(serialization.Encoding.DER,serialization.PublicFormat.SubjectPublicKeyInfo))
    return key,pub,read_device_key(pub)[1]

class ProtocolTests(unittest.TestCase):
    def setUp(self):
        tmp=tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.store=LinkedCloudStore(str(Path(tmp.name)/"test.sqlite"),b"x"*32,issuer=ISSUER)
        self.key,self.pub,self.fp=device()
        self.other,self.other_pub,self.other_fp=device()
        self.account,self.recovery=self.store.create_account(self.fp)
        self.store.link(self.account,self.fp,ISSUER,"user_a")
        self.clock=100
        self.api=AccountProtocol(self.store,FakeVerifier(),clock=lambda:self.clock)

    def prepare(self,action,body):
        nonce=self.api.challenge("a",self.pub,action,body)["nonce"]
        sig=b64(self.key.sign(message(nonce,self.fp,"sess_a","user_a",action,body),ec.ECDSA(hashes.SHA256())))
        return nonce,sig

    def call(self,action,body):
        nonce,sig=self.prepare(action,body)
        return self.api.execute("a",self.pub,nonce,sig,action,body)

    def test_status_redeem_and_cloud(self):
        self.assertEqual(self.call("status",{})["status"],"unactivated")
        code=self.store.issue_free(self.account,"lifetime")
        self.call("redeem_free",{"code":code})
        self.assertEqual(self.call("status",{})["status"],"active")
        data={"favorites":["track"],"playlists":[],"preferences":{}}
        self.assertEqual(self.call("cloud_write",{"revision":0,"library":data}),{"revision":1})
        self.assertEqual(self.call("cloud_read",{})["library"],data)
        empty={"favorites":[],"playlists":[],"preferences":{}}
        with self.assertRaises(RevisionConflict):
            self.call("cloud_write",{"revision":1,"library":empty})
        self.assertEqual(self.call("cloud_replace_reviewed",{"revision":1,"library":empty}),{"revision":2})
        self.assertEqual(self.call("cloud_read",{})["library"],empty)
        self.assertEqual(self.call("cloud_clear",{"revision":2}),{"revision":3})

    def test_verified_sign_in_links_second_device_without_recovery(self):
        nonce=self.api.challenge("a",self.other_pub,"add_device",{})["nonce"]
        signature=b64(self.other.sign(message(nonce,self.other_fp,"sess_a","user_a","add_device",{}),ec.ECDSA(hashes.SHA256())))
        self.assertEqual(self.api.execute("a",self.other_pub,nonce,signature,"add_device",{}),
                         {"account":self.account,"device_linked":True})
        first=self.api.challenge("a",self.pub,"status",{})
        self.assertEqual(first["expires_in"],60)
        first_proof=b64(self.key.sign(message(first["nonce"],self.fp,"sess_a","user_a","status",{}),ec.ECDSA(hashes.SHA256())))
        self.assertEqual(self.api.execute("a",self.pub,first["nonce"],first_proof,"status",{})["account"],self.account)
        second=self.api.challenge("a",self.other_pub,"status",{})["nonce"]
        proof=b64(self.other.sign(message(second,self.other_fp,"sess_a","user_a","status",{}),ec.ECDSA(hashes.SHA256())))
        self.assertEqual(self.api.execute("a",self.other_pub,second,proof,"status",{})["account"],self.account)

        self.call("redeem_free",{"code":self.store.issue_free(self.account,"lifetime")})
        library={"favorites":["shared_track"],"playlists":[],"preferences":{"theme":"dark"}}
        self.assertEqual(self.call("cloud_write",{"revision":0,"library":library}),{"revision":1})

        read_nonce=self.api.challenge("a",self.other_pub,"cloud_read",{})["nonce"]
        read_proof=b64(self.other.sign(message(read_nonce,self.other_fp,"sess_a","user_a","cloud_read",{}),ec.ECDSA(hashes.SHA256())))
        self.assertEqual(self.api.execute("a",self.other_pub,read_nonce,read_proof,"cloud_read",{})["library"],library)

        empty={"favorites":[],"playlists":[],"preferences":{"theme":"system"}}
        write_nonce=self.api.challenge("a",self.other_pub,"cloud_write",{"revision":1,"library":empty})["nonce"]
        write_proof=b64(self.other.sign(message(write_nonce,self.other_fp,"sess_a","user_a","cloud_write",{"revision":1,"library":empty}),ec.ECDSA(hashes.SHA256())))
        with self.assertRaises(RevisionConflict):
            self.api.execute("a",self.other_pub,write_nonce,write_proof,"cloud_write",{"revision":1,"library":empty})

    def test_profile_name_syncs_across_linked_devices_with_revision_checks(self):
        self.call("redeem_free", {"code": self.store.issue_free(self.account, "lifetime")})
        add_nonce = self.api.challenge("a", self.other_pub, "add_device", {})["nonce"]
        add_signature = b64(self.other.sign(
            message(add_nonce, self.other_fp, "sess_a", "user_a", "add_device", {}),
            ec.ECDSA(hashes.SHA256())))
        self.assertEqual(
            self.api.execute("a", self.other_pub, add_nonce, add_signature, "add_device", {}),
            {"account": self.account, "device_linked": True})

        saved = self.call("profile_name_write", {"revision": 0, "display_name": "VOID Listener"})
        self.assertEqual(saved, {"revision": 1, "display_name": "VOID Listener"})

        read_body = {}
        read_nonce = self.api.challenge("a", self.other_pub, "profile_name_read", read_body)["nonce"]
        read_signature = b64(self.other.sign(
            message(read_nonce, self.other_fp, "sess_a", "user_a", "profile_name_read", read_body),
            ec.ECDSA(hashes.SHA256())))
        self.assertEqual(
            self.api.execute("a", self.other_pub, read_nonce, read_signature, "profile_name_read", read_body),
            {"revision": 1, "display_name": "VOID Listener"})

        stale_body = {"revision": 0, "display_name": "Stale Device Name"}
        stale_nonce = self.api.challenge("a", self.other_pub, "profile_name_write", stale_body)["nonce"]
        stale_signature = b64(self.other.sign(
            message(stale_nonce, self.other_fp, "sess_a", "user_a", "profile_name_write", stale_body),
            ec.ECDSA(hashes.SHA256())))
        with self.assertRaises(RevisionConflict):
            self.api.execute("a", self.other_pub, stale_nonce, stale_signature, "profile_name_write", stale_body)

    def test_invalid_token_device_and_identity(self):
        for token,pub in (("bad",self.pub),("b",self.pub),("a",self.other_pub)):
            with self.assertRaises((SessionDenied,MembershipDenied)):
                self.api.challenge(token,pub,"status",{})

    def test_action_session_and_body_binding(self):
        nonce,sig=self.prepare("cloud_clear",{"revision":0})
        for token,action,body in (("other_session","cloud_clear",{"revision":0}),("a","status",{}),("a","cloud_clear",{"revision":1})):
            with self.assertRaises(AccessDenied):
                self.api.execute(token,self.pub,nonce,sig,action,body)
        self.assertEqual(self.api.execute("a",self.pub,nonce,sig,"cloud_clear",{"revision":0}),{"revision":1})
        with self.assertRaises(AccessDenied):
            self.api.execute("a",self.pub,nonce,sig,"cloud_clear",{"revision":0})

    def test_expired_and_replaced_device(self):
        nonce,sig=self.prepare("status",{})
        self.clock+=60
        with self.assertRaises(AccessDenied):
            self.api.execute("a",self.pub,nonce,sig,"status",{})
        nonce,sig=self.prepare("status",{})
        self.store.recover(self.account,self.recovery,self.other_fp)
        with self.assertRaises(MembershipDenied):
            self.api.execute("a",self.pub,nonce,sig,"status",{})
        other_nonce=self.api.challenge("a",self.other_pub,"status",{})["nonce"]
        other_sig=b64(self.other.sign(message(other_nonce,self.other_fp,"sess_a","user_a","status",{}),ec.ECDSA(hashes.SHA256())))
        self.assertEqual(self.api.execute("a",self.other_pub,other_nonce,other_sig,"status",{})["status"],"unactivated")

    def test_pending_challenges_are_retryable_and_do_not_replace_proofs(self):
        from guardian.durable_challenges import DDL, DurableChallenges
        with self.store.transaction() as db:
            db.execute(DDL)
        for durable in (False, True):
            self.api.challenges = DurableChallenges(self.store, clock=lambda:self.clock) if durable else None
            nonce,sig=self.prepare("status",{})
            with self.assertRaises(ChallengeBusy):
                self.api.challenge("a",self.pub,"status",{})
            self.assertEqual(self.api.execute("a",self.pub,nonce,sig,"status",{})["status"],"unactivated")
            with self.assertRaises(AccessDenied):
                self.api.execute("a",self.pub,nonce,sig,"status",{})
            with self.assertRaises(MembershipDenied):
                self.api.challenge("a",self.other_pub,"status",{})

    def test_concurrent_replay(self):
        nonce,sig=self.prepare("status",{})
        def attempt(_):
            try:
                self.api.execute("a",self.pub,nonce,sig,"status",{})
                return True
            except AccessDenied:
                return False
        with ThreadPoolExecutor(max_workers=4) as pool:
            self.assertEqual(sum(pool.map(attempt,range(8))),1)

    def test_signed_lease_requires_active_membership(self):
        from guardian.offline_lease import verify
        from guardian.device_protocol import unb64
        self.api.lease_key=ec.generate_private_key(ec.SECP256R1())
        with self.assertRaises(MembershipDenied):
            self.call("lease",{})
        self.call("redeem_free",{"code":self.store.issue_free(self.account,"lifetime")})
        response=self.call("lease",{})
        now=self.store._now()
        lease=verify(unb64(response["payload"]),unb64(response["signature"]),self.api.lease_key.public_key(),
                     account=self.account,device=self.fp,now=now,trusted_floor=now)
        self.assertLessEqual(lease.expires_at-lease.issued_at,86400)
        self.store.set_state(self.account,"suspended")
        with self.assertRaises(MembershipDenied):
            self.call("lease",{})

    def test_profile_verified_email_and_redemption_counts(self):
        from guardian.activation_codes_v2 import ActivationCodes, DDL
        self.api.activation_codes = ActivationCodes(self.store)
        self.api.profile_lookup = lambda subject: {
            "id": subject, "primary_email_address_id": "id_1",
            "email_addresses": [{"id": "id_1", "email_address": "member@example.com",
                                 "verification": {"status": "verified"}}]}
        with self.store.transaction() as db:
            db.execute(DDL)
            for i, kind in enumerate(("annual", "renewal", "renewal")):
                db.execute("INSERT INTO activation_codes_v2 VALUES (?,?,NULL,NULL,NULL,?,?,NULL)",
                           (bytes([i])*32, kind, self.account, 1800000000+i))
        self.assertEqual(self.call("profile", {}), {
            "account": self.account, "email": "member@example.com", "total_claims": 3, "renewals": 2})
        with self.assertRaises(MembershipDenied):
            self.api.challenge("a", self.other_pub, "profile", {})
        with self.assertRaises(MembershipDenied):
            self.api.challenge("b", self.pub, "profile", {})

    def test_profile_requires_verified_email_and_enabled_activation(self):
        from guardian.activation_codes_v2 import ActivationCodes
        with self.assertRaises(MembershipDenied):
            self.call("profile", {})
        self.api.activation_codes = ActivationCodes(self.store)
        self.api.profile_lookup = lambda subject: {
            "id": subject, "primary_email_address_id": "id_1",
            "email_addresses": [{"id": "id_1", "email_address": "member@example.com",
                                 "verification": {"status": "unverified"}}]}
        with self.assertRaises(SessionDenied):
            self.call("profile", {})
