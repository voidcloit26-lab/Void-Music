import hashlib
import unittest
from dataclasses import replace
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from guardian.attestation_enrollment import (
    AttestationDenied, Enrollment, Evidence, PACKAGE, SIGNER,
    transcript, verify_enrollment,
)


def public(key):
    return key.public_key().public_bytes(
        serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)


class EnrollmentTests(unittest.TestCase):
    def setUp(self):
        self.old = ec.generate_private_key(ec.SECP256R1())
        self.new = ec.generate_private_key(ec.SECP256R1())
        self.registered = public(self.old)
        self.context = Enrollment("a"*32, "user_Test", "sess_Test",
                                  hashlib.sha256(self.registered).hexdigest(), b"n"*32)
        self.evidence = Evidence(public(self.new), self.context.challenge(), "TEE", "TEE",
                                 "VERIFIED", True, True, (PACKAGE,), (SIGNER,))
        signed = transcript(self.context, self.evidence.public_key)
        self.old_proof = self.old.sign(signed, ec.ECDSA(hashes.SHA256()))
        self.new_proof = self.new.sign(signed, ec.ECDSA(hashes.SHA256()))

    def verify(self, **changes):
        arguments = dict(enrollment=self.context, registered_key=self.registered,
                         chain=[b"synthetic-chain"], old_proof=self.old_proof,
                         new_proof=self.new_proof,
                         verify_chain=lambda chain, challenge: self.evidence)
        arguments.update(changes)
        return verify_enrollment(**arguments)

    def test_valid_dual_proof(self):
        self.assertEqual(self.verify(), hashlib.sha256(public(self.new)).hexdigest())

    def test_context_is_bound(self):
        for field, value in (("account", "b"*32), ("subject", "user_Other"),
                             ("session", "sess_Other"), ("device", "c"*64),
                             ("nonce", b"x"*32)):
            with self.subTest(field=field), self.assertRaises(AttestationDenied):
                self.verify(enrollment=replace(self.context, **{field:value}))

    def test_invalid_hardware_and_app_claims(self):
        for field, value in (
            ("attestation_level", "SOFTWARE"), ("key_level", "SOFTWARE"),
            ("boot_state", "UNVERIFIED"), ("device_locked", False),
            ("generated", False), ("packages", ("wrong.package",)),
            ("signer_digests", ("0"*64,)), ("challenge", b"wrong"),
        ):
            with self.subTest(field=field), self.assertRaises(AttestationDenied):
                self.verify(verify_chain=lambda chain, challenge: replace(self.evidence, **{field:value}))

    def test_wrong_proofs_and_key(self):
        for changes in (dict(old_proof=self.new_proof), dict(new_proof=self.old_proof),
                        dict(registered_key=public(self.new))):
            with self.subTest(changes=list(changes)), self.assertRaises(AttestationDenied):
                self.verify(**changes)

    def test_untrusted_adapter_failure_is_denied(self):
        def fail(chain, challenge):
            raise RuntimeError("chain rejected")
        for verifier in (fail, None, lambda chain, challenge: {"trusted": True}):
            with self.assertRaises(AttestationDenied):
                self.verify(verify_chain=verifier)

    def test_bounds_and_bad_context(self):
        for chain in ([], [b"x"*16385], [b"x"]*11):
            with self.assertRaises(AttestationDenied):
                self.verify(chain=chain)
        with self.assertRaises(AttestationDenied):
            self.verify(enrollment=replace(self.context, nonce=b"short"))


if __name__ == "__main__":
    unittest.main()
