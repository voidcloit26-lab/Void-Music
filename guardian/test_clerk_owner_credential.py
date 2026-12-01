import unittest
from guardian.clerk_session import VerifiedSession
from guardian.owner_identity_policy import OwnerIdentityPolicy
from guardian.clerk_owner_credential import ClerkOwnerCredential
from guardian.business_store import BusinessDenied
from guardian.clerk_profile import ProfileUnavailable
class FakeVerifier:
    def __init__(self,session): self.session=session
    def verify(self,token): return self.session
class OwnerCredentialTests(unittest.TestCase):
    def setUp(self):
        self.issuer="https://example.clerk.accounts.dev"
        self.now=1800000000
        self.policy=OwnerIdentityPolicy(self.issuer,{"user_owner":"owner@gmail.com"})
        self.profile={"id":"user_owner","primary_email_address_id":"id_1","email_addresses":[{"id":"id_1","email_address":"owner@gmail.com","verification":{"status":"verified"}}]}
        self.verifier=FakeVerifier(VerifiedSession(self.issuer,"user_owner","sess_test",(0,0),self.now))
        self.auth=ClerkOwnerCredential(self.verifier,self.policy,lambda _:self.profile,clock=lambda:self.now)
    def test_fresh_owner(self):
        self.assertEqual(self.auth("token"),("user_owner",self.now-60))
    def test_customer_denied(self):
        self.verifier.session=VerifiedSession(self.issuer,"user_other","sess_test",(0,0),self.now)
        with self.assertRaises(BusinessDenied): self.auth("token")
    def test_stale_and_missing_factors(self):
        for fva,iat in ((None,self.now),((0,-1),self.now),((4,4),self.now-1),((0,0),self.now-301)):
            self.verifier.session=VerifiedSession(self.issuer,"user_owner","sess_test",fva,iat)
            with self.assertRaises(BusinessDenied): self.auth("token")
    def test_revoked_profile(self):
        self.profile["banned"]=True
        with self.assertRaises(BusinessDenied): self.auth("token")
    def test_diagnostics_do_not_expose_credentials_or_identity(self):
        for fva, iat, reason in (
            (None, self.now, "mfa_missing"),
            ((0, -1), self.now, "mfa_missing"),
            ((0, 0), self.now-301, "token_freshness"),
            ((4, 4), self.now-1, "mfa_window"),
        ):
            with self.subTest(reason=reason):
                self.verifier.session=VerifiedSession(self.issuer,"user_owner","sess_test",fva,iat)
                with self.assertLogs("guardian.clerk_owner_credential", level="WARNING") as captured:
                    with self.assertRaises(BusinessDenied):
                        self.auth("private-token-not-for-logs")
                self.assertEqual(captured.output, [
                    "WARNING:guardian.clerk_owner_credential:Guardian owner credential denied: stage="+reason
                ])

    def test_profile_lookup_failure_remains_fail_closed(self):
        def unavailable(_):
            raise RuntimeError("private-profile-data")
        auth=ClerkOwnerCredential(self.verifier,self.policy,unavailable,clock=lambda:self.now)
        with self.assertLogs("guardian.clerk_owner_credential",level="WARNING") as captured:
            with self.assertRaises(BusinessDenied):
                auth("private-token-not-for-logs")
        self.assertEqual(captured.output, [
            "WARNING:guardian.clerk_owner_credential:Guardian owner credential denied: stage=profile_lookup"
        ])

    def test_typed_identity_outage_remains_unavailable(self):
        def unavailable(_):
            raise ProfileUnavailable("private-profile-data")
        auth=ClerkOwnerCredential(self.verifier,self.policy,unavailable,clock=lambda:self.now)
        with self.assertLogs("guardian.clerk_owner_credential",level="WARNING") as captured:
            with self.assertRaises(ProfileUnavailable):
                auth("private-token-not-for-logs")
        self.assertEqual(captured.output, [
            "WARNING:guardian.clerk_owner_credential:Guardian owner credential unavailable: stage=profile_lookup"
        ])

if __name__=="__main__": unittest.main()
