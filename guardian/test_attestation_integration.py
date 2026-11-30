"""Exercise real enrollment signatures across the durable ledger boundary.
Certificate evidence is synthetic; these tests do not validate Google chains.
"""
import hashlib
import tempfile
import threading
import unittest
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from guardian.attestation_enrollment import AttestationDenied, Evidence, PACKAGE, SIGNER, transcript
from guardian.attestation_lifecycle import EnrollmentLedger
from guardian.test_attestation_lifecycle import Store


def public(key):
    return key.public_key().public_bytes(serialization.Encoding.DER,
                                         serialization.PublicFormat.SubjectPublicKeyInfo)


class IntegratedEnrollmentTests(unittest.TestCase):
    def setUp(self):
        root = tempfile.TemporaryDirectory()
        self.addCleanup(root.cleanup)
        self.store = Store(str(Path(root.name) / 'qa.db'))
        self.old = ec.generate_private_key(ec.SECP256R1())
        self.new = ec.generate_private_key(ec.SECP256R1())
        self.old_public = public(self.old)
        self.new_public = public(self.new)
        self.device = hashlib.sha256(self.old_public).hexdigest()
        self.allowed = True
        self.ledger = EnrollmentLedger(self.store, lambda db, e: self.allowed and e.device == self.device,
                                       clock=lambda: 1000)
        self.enrollment = self.ledger.issue('a'*32, 'user_Test', 'sess_Test', self.device)
        signed = transcript(self.enrollment, self.new_public)
        self.old_proof = self.old.sign(signed, ec.ECDSA(hashes.SHA256()))
        self.new_proof = self.new.sign(signed, ec.ECDSA(hashes.SHA256()))

    def evidence(self, chain, challenge):
        return Evidence(self.new_public, challenge, 'TEE', 'TEE', 'VERIFIED',
                        True, True, (PACKAGE,), (SIGNER,))

    def complete(self, verifier=None, proof=None):
        return self.ledger.complete(self.enrollment, self.old_public, [b'synthetic-chain'],
                                    self.old_proof, self.new_proof if proof is None else proof,
                                    verify_chain=verifier or self.evidence)

    def test_valid_proofs_commit_candidate_without_replacing_device(self):
        expected = hashlib.sha256(self.new_public).hexdigest()
        self.assertEqual(self.complete(), expected)
        self.assertEqual(self.ledger.candidate(self.enrollment), expected)
        with self.store.transaction() as db:
            self.assertEqual(db.execute('SELECT device,proposed FROM attestation_verified_v1').fetchone(),
                             (self.device, expected))

    def test_wrong_signature_does_not_consume_enrollment(self):
        with self.assertRaises(AttestationDenied):
            self.complete(proof=self.old_proof)
        self.assertEqual(self.complete(), hashlib.sha256(self.new_public).hexdigest())

    def test_concurrent_valid_completions_only_commit_once(self):
        barrier = threading.Barrier(2)
        def verifier(chain, challenge):
            barrier.wait(timeout=5)
            return self.evidence(chain, challenge)
        def attempt():
            try:
                self.complete(verifier=verifier)
                return True
            except AttestationDenied:
                return False
        with ThreadPoolExecutor(max_workers=2) as pool:
            outcomes = list(pool.map(lambda _: attempt(), range(2)))
        self.assertEqual(sorted(outcomes), [False, True])
        with self.store.transaction() as db:
            self.assertEqual(db.execute('SELECT count(*) FROM attestation_verified_v1').fetchone()[0], 1)

    def test_authorization_changes_during_real_signature_verification(self):
        def revoked(chain, challenge):
            self.allowed = False
            return self.evidence(chain, challenge)
        with self.assertRaises(AttestationDenied):
            self.complete(verifier=revoked)
        with self.store.transaction() as db:
            self.assertEqual(db.execute('SELECT count(*) FROM attestation_verified_v1').fetchone()[0], 0)
