import io
import unittest
from unittest.mock import patch
from urllib.error import HTTPError, URLError
from guardian.clerk_profile import ClerkProfileLookup, verified_primary_email, verified_display_name, ProfileUnavailable
from guardian.clerk_session import SessionDenied

class ProfileTests(unittest.TestCase):
    def setUp(self):
        self.profile={"id":"user_test","primary_email_address_id":"id_1","email_addresses":[
            {"id":"id_1","email_address":"member@gmail.com","verification":{"status":"verified"}}]}
    def test_verified(self):
        self.assertEqual(verified_primary_email("user_test",self.profile),"member@gmail.com")
    def test_unverified(self):
        self.profile["email_addresses"][0]["verification"]["status"]="unverified"
        with self.assertRaises(SessionDenied): verified_primary_email("user_test",self.profile)
    def test_mismatched_identity(self):
        with self.assertRaises(SessionDenied): verified_primary_email("user_other",self.profile)
    def test_locked(self):
        with self.assertRaises(SessionDenied): verified_primary_email("user_test",dict(self.profile,locked=True))
    def test_missing_primary(self):
        with self.assertRaises(SessionDenied): verified_primary_email("user_test",dict(self.profile,primary_email_address_id="other"))
    def test_invalid_secret_and_subject(self):
        with self.assertRaises(ValueError): ClerkProfileLookup("pk_test_not_secret")
        lookup=ClerkProfileLookup("sk_test_synthetic")
        with self.assertRaises(SessionDenied): lookup("../jwks")
    def test_backend_rejection_is_not_user_signout(self):
        lookup = ClerkProfileLookup("sk_test_synthetic")
        with patch.object(lookup._opener, "open", side_effect=HTTPError("https://example.test", 401, "denied", {}, None)):
            with self.assertLogs("guardian.clerk_profile", level="WARNING") as logs:
                with self.assertRaises(ProfileUnavailable):
                    lookup("user_test")
            self.assertIn("401", logs.output[0])
            self.assertNotIn("sk_test_", logs.output[0])
            self.assertNotIn("user_test", logs.output[0])

    def test_allowlist_diagnostic_redacts_metadata(self):
        lookup = ClerkProfileLookup("sk_test_synthetic")
        raw = b'{"errors":[{"code":"secret_key_ip_not_allowed","meta":{"ip":"198.51.100.7"},"message":"private"}]}'
        error = HTTPError("https://example.test", 403, "denied", {}, io.BytesIO(raw))
        with patch.object(lookup._opener, "open", side_effect=error):
            with self.assertLogs("guardian.clerk_profile", level="WARNING") as logs:
                with self.assertRaises(ProfileUnavailable):
                    lookup("user_test")
            self.assertIn("secret_key_ip_not_allowed", logs.output[0])
            self.assertNotIn("198.51.100.7", logs.output[0])
            self.assertNotIn("private", logs.output[0])

    def test_documented_headers_and_html_error_redaction(self):
        lookup = ClerkProfileLookup("sk_test_synthetic")
        rejected = HTTPError("https://example.test", 403, "denied", {}, io.BytesIO(b"<html>private response</html>"))
        with patch.object(lookup._opener, "open", side_effect=rejected) as opened:
            with self.assertLogs("guardian.clerk_profile", level="WARNING") as logs:
                with self.assertRaises(ProfileUnavailable):
                    lookup("user_test")
            request = opened.call_args.args[0]
            self.assertEqual(request.get_header("Clerk-api-version"), "2026-08-20")
            self.assertEqual(request.get_header("User-agent"), "VOID-Guardian/2.0")
            self.assertIn("response_kind=html", logs.output[0])
            self.assertNotIn("private response", logs.output[0])
            self.assertNotIn("user_test", logs.output[0])

    def test_network_error_is_not_user_signout(self):
        lookup = ClerkProfileLookup("sk_test_synthetic")
        with patch.object(lookup._opener, "open", side_effect=URLError("private test URL")):
            with self.assertLogs("guardian.clerk_profile", level="WARNING") as logs:
                with self.assertRaises(ProfileUnavailable):
                    lookup("user_test")
            self.assertNotIn("private test URL", logs.output[0])

    def test_verified_display_name_uses_first_and_last_name(self):
        profile=dict(self.profile, first_name="  Ada  ", last_name="Lovelace")
        self.assertEqual(verified_display_name("user_test",profile),"Ada Lovelace")

    def test_verified_display_name_falls_back_to_username(self):
        profile=dict(self.profile, username="ada_l")
        self.assertEqual(verified_display_name("user_test",profile),"ada_l")

    def test_verified_display_name_is_optional_and_bounded(self):
        self.assertIsNone(verified_display_name("user_test",self.profile))
        profile=dict(self.profile, first_name="A"*81, username="safe_name")
        self.assertEqual(verified_display_name("user_test",profile),"safe_name")
        profile=dict(self.profile, first_name="\u0001bad", last_name="Name")
        self.assertEqual(verified_display_name("user_test",profile),"Name")

    def test_verified_display_name_rejects_mismatched_or_locked_profile(self):
        with self.assertRaises(SessionDenied):
            verified_display_name("user_other",dict(self.profile,first_name="Ada"))
        with self.assertRaises(SessionDenied):
            verified_display_name("user_test",dict(self.profile,locked=True,first_name="Ada"))

if __name__=="__main__": unittest.main()
