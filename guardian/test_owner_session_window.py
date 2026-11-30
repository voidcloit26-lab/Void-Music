"""Boundary regression for read-only owner freshness. No live services."""
import unittest
import io
import json
from types import SimpleNamespace
from guardian.business_store import BusinessStore, BusinessDenied, OwnerMfaExpired
from guardian.clerk_owner_credential import ClerkOwnerCredential
from guardian.clerk_session import VerifiedSession
from guardian.owner_identity_policy import OwnerIdentityPolicy
from guardian.activation_codes_v2 import ActivationCodes
from guardian.business_api_v2 import BusinessAPI

class OwnerSessionWindowTests(unittest.TestCase):
    def setUp(self):
        self.now = 1800000000
        self.issuer = "https://example.clerk.accounts.dev"
        self.policy = OwnerIdentityPolicy(self.issuer, {"user_owner":"owner@gmail.com"})
        self.profile = {"id":"user_owner","primary_email_address_id":"id_1",
            "email_addresses":[{"id":"id_1","email_address":"owner@gmail.com",
                "verification":{"status":"verified"}}]}
        self.session = VerifiedSession(self.issuer,"user_owner","sess_test",(0,0),self.now)
        verifier = SimpleNamespace(verify=lambda token: self.session)
        lookup = lambda subject: self.profile
        self.write = ClerkOwnerCredential(verifier,self.policy,lookup,clock=lambda:self.now)
        self.read = ClerkOwnerCredential(verifier,self.policy,lookup,clock=lambda:self.now,max_mfa_age=1800)
        self.store = object.__new__(BusinessStore)
        self.store.owner_id = "user_owner"
        self.store.verify_owner = self.write
        self.store.verify_owner_read = self.read
        self.store._now = lambda: self.now

    def age(self, ages, token_age=0, subject="user_owner"):
        self.session = VerifiedSession(self.issuer,subject,"sess_test",ages,self.now-token_age)

    def test_recent_both_scopes(self):
        self.assertEqual(self.store._owner("token"),"user_owner")
        self.assertEqual(self.store._owner("token",read_only=True),"user_owner")

    def test_read_after_write_expiry(self):
        self.age((6,6))
        self.assertEqual(self.store._owner("token",read_only=True),"user_owner")
        with self.assertRaises(BusinessDenied):
            self.store._owner("token")
        with self.assertRaises(BusinessDenied):
            ActivationCodes(self.store).issue("token","lifetime")
        with self.assertRaises(BusinessDenied):
            ActivationCodes(self.store).cancel("token","a"*64)
        with self.assertRaises(BusinessDenied):
            self.store.change_state("token","a"*32,"revoked")
        with self.assertRaises(BusinessDenied):
            self.store.change_price("token",399)

    def test_read_exact_boundary(self):
        self.age((29,29))
        self.assertEqual(self.read("token")[0],"user_owner")
        self.age((29,29),token_age=1)
        with self.assertRaises(BusinessDenied):
            self.read("token")

    def test_missing_or_invalid_second_factor(self):
        for ages in (None,(0,-1),(0,30),(True,0),(0,),(-2,0)):
            self.age(ages)
            for verifier in (self.read,self.write):
                with self.subTest(ages=ages), self.assertRaises(BusinessDenied):
                    verifier("token")

    def test_stale_token_and_wrong_identity(self):
        self.age((0,0),token_age=301)
        with self.assertRaises(BusinessDenied):
            self.read("token")
        self.age((0,0),subject="user_other")
        with self.assertRaises(BusinessDenied):
            self.read("token")

    def test_profile_lock_and_changed_email(self):
        self.profile["locked"] = True
        with self.assertRaises(BusinessDenied):
            self.read("token")
        self.profile["locked"] = False
        self.profile["email_addresses"][0]["email_address"] = "other@gmail.com"
        with self.assertRaises(BusinessDenied):
            self.read("token")

    def test_expired_mutation_returns_specific_error_without_retry(self):
        self.age((6,6))
        api = BusinessAPI(self.store,sandbox=True,clerk_mode=True,activation=ActivationCodes(self.store))
        body = b'{"kind":"lifetime"}'
        result = {}
        def start(status, headers):
            result["status"] = status
        response = json.loads(b"".join(api({
            "PATH_INFO":"/owner/v2/codes/create","REQUEST_METHOD":"POST",
            "HTTP_AUTHORIZATION":"Bearer a.b.c","CONTENT_TYPE":"application/json",
            "CONTENT_LENGTH":str(len(body)),"wsgi.input":io.BytesIO(body)},start)))
        self.assertEqual(result["status"],"403 Forbidden")
        self.assertEqual(response,{"error":"owner_reverification_required"})

    def test_wrong_owner_does_not_get_reverification_hint(self):
        self.age((6,6),subject="user_other")
        with self.assertRaises(BusinessDenied) as ctx:
            self.write("token")
        self.assertNotIsInstance(ctx.exception,OwnerMfaExpired)

    def test_unconfigured_read_verifier_defaults_to_strict(self):
        self.store.verify_owner_read = None
        self.age((6,6))
        with self.assertRaises(BusinessDenied):
            self.store._owner("token",read_only=True)

if __name__ == "__main__":
    unittest.main()
