"""Experimental trusted JVM verifier bridge; not mounted on any API."""
import base64
import subprocess
from cryptography import x509
from cryptography.hazmat.primitives import serialization
from guardian.attestation_enrollment import AttestationDenied, Evidence, PACKAGE, SIGNER


class TrustedVerifier:
    """The command must be fixed by the deployment, never by an HTTP caller.
    Install the verified JVM runtime read-only. Do not log raw input/output.
    """
    def __init__(self, command):
        if not isinstance(command, tuple) or not command or not all(
            isinstance(part, str) and part and '\0' not in part for part in command
        ):
            raise ValueError('trusted verifier command required')
        self.command = command

    def __call__(self, chain, challenge):
        try:
            if type(challenge) is not bytes or len(challenge) != 32:
                raise ValueError('invalid challenge')
            if type(chain) not in (tuple, list) or not 1 <= len(chain) <= 10:
                raise ValueError('invalid chain')
            if any(type(cert) is not bytes or not 1 <= len(cert) <= 16384 for cert in chain):
                raise ValueError('invalid certificate')
            payload = b'\n'.join(base64.b64encode(value) for value in (challenge, *chain)) + b'\n'
            result = subprocess.run(self.command, input=payload, capture_output=True,
                                    timeout=20, check=True, shell=False)
            if len(result.stdout) > 1024 or result.stderr:
                raise ValueError('unexpected verifier response')
            header, level, encoded = result.stdout.rstrip(b'\n').split(b'\n')
            if header != b'VOID-ATTEST-VERIFIED-v1' or level not in (b'TEE', b'STRONGBOX'):
                raise ValueError('invalid verification result')
            public = base64.b64decode(encoded, validate=True)
            if base64.b64encode(public) != encoded:
                raise ValueError('noncanonical key encoding')
            cert = x509.load_der_x509_certificate(chain[0])
            leaf = cert.public_key().public_bytes(serialization.Encoding.DER,
                                                    serialization.PublicFormat.SubjectPublicKeyInfo)
            if public != leaf:
                raise ValueError('attested key mismatch')
            # Only the trusted verifier's success conveys these constraints.
            # No client-provided Evidence is accepted here.
            return Evidence(public, challenge, level.decode('ascii'), level.decode('ascii'),
                            'VERIFIED', True, True, (PACKAGE,), (SIGNER,))
        except Exception:
            raise AttestationDenied('attestation verification unavailable or denied') from None
