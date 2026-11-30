"""Staging-only attestation enrollment policy. No HTTP route or database writes.

A trusted server adapter MUST validate Android certificate chains, roots,
revocation and attestation extension semantics before constructing Evidence.
This module does not implement that adapter. Never deserialize Evidence from
a client. A successful decision is NOT authorization to issue a lease.
"""
from dataclasses import dataclass
import hashlib
import hmac
import re
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

PACKAGE = "online.voidbot.music"
SIGNER = "775089dff319005af0bd78aa0e6ffe9bad1b264d55e8eec4f961d2bf94d43f84"


class AttestationDenied(PermissionError):
    pass


@dataclass(frozen=True)
class Enrollment:
    account: str
    subject: str
    session: str
    device: str
    nonce: bytes

    def challenge(self):
        if not all(isinstance(s, str) and re.fullmatch(p, s) for s, p in (
            (self.account, r"[a-f0-9]{32}"),
            (self.subject, r"user_[A-Za-z0-9]{1,120}"),
            (self.session, r"sess_[A-Za-z0-9]{1,120}"),
            (self.device, r"[a-f0-9]{64}"),
        )) or type(self.nonce) is not bytes or len(self.nonce) != 32:
            raise AttestationDenied("invalid enrollment context")
        context = "\n".join(("VOID-ATTEST-ENROLLMENT-v1", self.account,
                            self.subject, self.session, self.device))
        return hashlib.sha256(context.encode("ascii") + b"\n" + self.nonce).digest()


@dataclass(frozen=True)
class Evidence:
    # Construct only inside the trusted chain-verification adapter.
    public_key: bytes
    challenge: bytes
    attestation_level: str
    key_level: str
    boot_state: str
    device_locked: bool
    generated: bool
    packages: tuple
    signer_digests: tuple


def _key(raw):
    if type(raw) is not bytes or not 1 <= len(raw) <= 256:
        raise AttestationDenied("invalid public key")
    key = serialization.load_der_public_key(raw)
    if not isinstance(key, ec.EllipticCurvePublicKey) or not isinstance(key.curve, ec.SECP256R1):
        raise AttestationDenied("P-256 required")
    if key.public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo) != raw:
        raise AttestationDenied("noncanonical public key")
    return key


def transcript(enrollment, new_public_key):
    return b"VOID-ATTEST-POSSESSION-v1\n" + enrollment.challenge() + hashlib.sha256(new_public_key).digest()


def verify_enrollment(enrollment, registered_key, chain, old_proof, new_proof, *, verify_chain):
    """Check trusted attestation and possession of old and proposed new keys.

    The caller must resolve the registered key from an authenticated account,
    check an unexpired single-use server challenge, consume it transactionally,
    and rotate the key in the same account transaction. No automatic migration.
    """
    try:
        if not isinstance(enrollment, Enrollment) or not callable(verify_chain):
            raise AttestationDenied("trusted verifier required")
        old = _key(registered_key)
        if not hmac.compare_digest(hashlib.sha256(registered_key).hexdigest(), enrollment.device):
            raise AttestationDenied("registered key mismatch")
        if type(chain) not in (list, tuple) or not 1 <= len(chain) <= 10 or any(
            type(cert) is not bytes or not 1 <= len(cert) <= 16384 for cert in chain
        ):
            raise AttestationDenied("invalid certificate chain")
        if any(type(proof) is not bytes or not 1 <= len(proof) <= 128
               for proof in (old_proof, new_proof)):
            raise AttestationDenied("invalid possession proof")
        challenge = enrollment.challenge()
        evidence = verify_chain(tuple(chain), challenge)
        if type(evidence) is not Evidence or evidence.challenge != challenge:
            raise AttestationDenied("attestation challenge mismatch")
        if (evidence.attestation_level not in ("TEE", "STRONGBOX") or
                evidence.key_level not in ("TEE", "STRONGBOX") or
                evidence.boot_state != "VERIFIED" or evidence.device_locked is not True or
                evidence.generated is not True or evidence.packages != (PACKAGE,) or
                evidence.signer_digests != (SIGNER,)):
            raise AttestationDenied("hardware or app identity not verified")
        proposed = _key(evidence.public_key)
        if hmac.compare_digest(registered_key, evidence.public_key):
            raise AttestationDenied("fresh enrollment key required")
        signed = transcript(enrollment, evidence.public_key)
        old.verify(old_proof, signed, ec.ECDSA(hashes.SHA256()))
        proposed.verify(new_proof, signed, ec.ECDSA(hashes.SHA256()))
        return hashlib.sha256(evidence.public_key).hexdigest()
    except Exception:
        raise AttestationDenied("attestation enrollment denied") from None
