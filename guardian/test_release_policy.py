import unittest
from dataclasses import replace
from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import ec
from guardian.release_policy import ReleasePolicy, verify_policy

class ReleasePolicyTests(unittest.TestCase):
    def setUp(self):
        self.now = 1700000000
        self.key = ec.generate_private_key(ec.SECP256R1())
        self.policy = ReleasePolicy(1, 74, 74, "1.0.0", "a"*64, "b"*64,
                                    70000000, self.now, self.now + 3600)

    def verify(self, policy, previous=None):
        payload = policy.canonical()
        sig = self.key.sign(payload, ec.ECDSA(hashes.SHA256()))
        return verify_policy(payload, sig, self.key.public_key(), self.now, previous)

    def test_mandatory_and_current(self):
        p = self.verify(self.policy)
        self.assertEqual(p.decision(73), "required")
        self.assertEqual(p.decision(74), "current")
        self.assertEqual(p.decision(75), "current")

    def test_optional_and_emergency_policy(self):
        p = self.verify(replace(self.policy, sequence=2, minimum=73), self.policy)
        self.assertEqual(p.decision(73), "available")

    def test_replay_and_sequence_reuse(self):
        with self.assertRaises(ValueError):
            self.verify(self.policy, replace(self.policy, sequence=2))
        with self.assertRaises(ValueError):
            self.verify(replace(self.policy, minimum=73), self.policy)
        self.assertEqual(self.verify(self.policy, self.policy), self.policy)

    def test_invalid_signature(self):
        payload = self.policy.canonical()
        sig = self.key.sign(payload, ec.ECDSA(hashes.SHA256()))
        with self.assertRaises(InvalidSignature):
            verify_policy(replace(self.policy, minimum=73).canonical(), sig,
                          self.key.public_key(), self.now)

    def test_invalid_metadata(self):
        for policy in (replace(self.policy, expires_at=self.now),
                       replace(self.policy, minimum=75),
                       replace(self.policy, package="other.app"),
                       replace(self.policy, channel="test"),
                       replace(self.policy, apk_sha256="bad"),
                       replace(self.policy, apk_bytes=0),
                       replace(self.policy, latest=True)):
            with self.subTest(policy=policy), self.assertRaises(ValueError):
                self.verify(policy)

    def test_invalid_text_field_types(self):
        for field in ("version_name", "apk_sha256", "signer_sha256", "package", "channel"):
            for value in (None, True, 74, [], {}):
                with self.subTest(field=field, value=value), self.assertRaises(ValueError):
                    self.verify(replace(self.policy, **{field: value}))

    def test_signed_malformed_payloads_fail_closed(self):
        import json
        fields = json.loads(self.policy.canonical())
        incomplete = dict(fields)
        del incomplete["package"]
        extra = dict(fields, unexpected=True)
        for payload in (b"[]", b"null", b"{}", b'{"broken":', b"\xff",
                        json.dumps(incomplete).encode("ascii"),
                        json.dumps(extra).encode("ascii"),
                        b'{"sequence":1,' + self.policy.canonical()[1:]):
            sig = self.key.sign(payload, ec.ECDSA(hashes.SHA256()))
            with self.subTest(payload=payload[:60]), self.assertRaises(ValueError):
                verify_policy(payload, sig, self.key.public_key(), self.now)

    def test_invalid_verification_time(self):
        for now in (None, True, 0, -1, float(self.now), str(self.now)):
            with self.subTest(now=now), self.assertRaises(ValueError):
                self.policy.validate(now)

    def test_epoch_bounds_match_android(self):
        from guardian.release_policy import MAX_EPOCH
        for issued, expires, now in (
            (MAX_EPOCH + 1, MAX_EPOCH + 2, MAX_EPOCH),
            (MAX_EPOCH - 1, MAX_EPOCH + 1, MAX_EPOCH - 1),
            (self.now + 300, self.now + 1, self.now),
            (self.now + 1, self.now + 1, self.now),
        ):
            with self.subTest(issued=issued, expires=expires, now=now), self.assertRaises(ValueError):
                replace(self.policy, issued_at=issued, expires_at=expires).validate(now)
        with self.assertRaises(ValueError):
            self.policy.validate(MAX_EPOCH + 1)
        self.assertEqual(replace(self.policy, issued_at=MAX_EPOCH - 2, expires_at=MAX_EPOCH)
                         .validate(MAX_EPOCH - 1).expires_at, MAX_EPOCH)

    def test_invalid_prior_policy_state(self):
        for prior in ({}, "stale", 3):
            with self.subTest(prior=prior), self.assertRaises(ValueError):
                self.verify(self.policy, prior)

if __name__ == "__main__":
    unittest.main()
