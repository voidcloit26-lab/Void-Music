import base64
import datetime
import subprocess
import unittest
from unittest.mock import patch
from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.x509.oid import NameOID
from guardian.attestation_adapter import TrustedVerifier
from guardian.attestation_enrollment import AttestationDenied


class AdapterTests(unittest.TestCase):
    def setUp(self):
        key = ec.generate_private_key(ec.SECP256R1())
        now = datetime.datetime.now(datetime.timezone.utc)
        name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, 'synthetic fixture')])
        cert = (x509.CertificateBuilder().subject_name(name).issuer_name(name)
                .public_key(key.public_key()).serial_number(1)
                .not_valid_before(now - datetime.timedelta(minutes=1))
                .not_valid_after(now + datetime.timedelta(minutes=1)).sign(key, hashes.SHA256()))
        self.chain = (cert.public_bytes(serialization.Encoding.DER),)
        self.public = key.public_key().public_bytes(serialization.Encoding.DER,
                                                    serialization.PublicFormat.SubjectPublicKeyInfo)
        self.response = b'VOID-ATTEST-VERIFIED-v1\nTEE\n' + base64.b64encode(self.public) + b'\n'
        self.verifier = TrustedVerifier(('/trusted/java', '-cp', '/trusted/runtime/*', 'Verifier'))

    @patch('guardian.attestation_adapter.subprocess.run')
    def test_bridge_binds_leaf_and_challenge(self, run):
        run.return_value = subprocess.CompletedProcess([], 0, self.response, b'')
        evidence = self.verifier(self.chain, b'n'*32)
        self.assertEqual(evidence.public_key, self.public)
        self.assertEqual(evidence.challenge, b'n'*32)
        self.assertEqual(run.call_args.kwargs['input'], b'\n'.join(map(base64.b64encode, (b'n'*32, *self.chain))) + b'\n')
        self.assertFalse(run.call_args.kwargs['shell'])

    @patch('guardian.attestation_adapter.subprocess.run')
    def test_malformed_or_mismatched_response_denied(self, run):
        for response in (b'', self.response.replace(b'TEE', b'SOFTWARE'),
                         b'VOID-ATTEST-VERIFIED-v1\nTEE\nYWJj\n', self.response+b'extra'):
            run.return_value = subprocess.CompletedProcess([], 0, response, b'')
            with self.assertRaises(AttestationDenied):
                self.verifier(self.chain, b'n'*32)

    @patch('guardian.attestation_adapter.subprocess.run')
    def test_timeout_and_failure_denied(self, run):
        for error in (subprocess.TimeoutExpired('java', 20), subprocess.CalledProcessError(1, 'java')):
            run.side_effect = error
            with self.assertRaises(AttestationDenied):
                self.verifier(self.chain, b'n'*32)

    @patch('guardian.attestation_adapter.subprocess.run')
    def test_bad_input_never_starts_verifier(self, run):
        for chain, challenge in (((), b'n'*32), (self.chain, b'n'), ((b'x'*16385,), b'n'*32)):
            with self.assertRaises(AttestationDenied):
                self.verifier(chain, challenge)
        run.assert_not_called()
