"""Unprivileged policy after trusted server-side Android certificate verification.

Never construct VerifiedAttestation from client JSON. This module does not
verify certificate chains, consume a challenge, rebind a device or grant access.
"""
from dataclasses import dataclass
from hmac import compare_digest
import re

PACKAGE = 'online.voidbot.music'
SIGNER = '775089dff319005af0bd78aa0e6ffe9bad1b264d55e8eec4f961d2bf94d43f84'
HARDWARE = frozenset(('TRUSTED_ENVIRONMENT', 'STRONGBOX'))


@dataclass(frozen=True)
class AttestationTicket:
    challenge: bytes
    account: str
    subject: str
    session: str
    issued_at: int
    expires_at: int


@dataclass(frozen=True)
class VerifiedAttestation:
    challenge: bytes
    key_sha256: str
    package: str
    signer_sha256: tuple
    attestation_level: str
    key_level: str
    boot_state: str
    device_locked: bool
    verified_at: int
    revocations_checked_at: int


def _matches(pattern, value):
    return isinstance(value, str) and re.fullmatch(pattern, value) is not None


def require_verified(ticket, evidence, *, account, subject, session, proof_key_sha256, now):
    """Validate evidence only; caller must atomically consume ticket and rebind.

    A verified issuer/session and existing account-control proof are required by
    the caller. The trusted verifier must check current Google trust anchors,
    the full chain, extension provenance, key properties and revocation status.
    """
    try:
        if type(ticket) is not AttestationTicket or type(evidence) is not VerifiedAttestation:
            raise ValueError
        if not _matches(r'[a-f0-9]{32}', account) or not _matches(r'user_[A-Za-z0-9]{1,120}', subject) or not _matches(r'sess_[A-Za-z0-9]{1,120}', session):
            raise ValueError
        if (ticket.account, ticket.subject, ticket.session) != (account, subject, session):
            raise ValueError
        if type(now) is not int or type(ticket.issued_at) is not int or type(ticket.expires_at) is not int or not 0 < ticket.issued_at <= now < ticket.expires_at <= ticket.issued_at+120:
            raise ValueError
        if type(ticket.challenge) is not bytes or len(ticket.challenge) != 32 or type(evidence.challenge) is not bytes or not compare_digest(ticket.challenge, evidence.challenge):
            raise ValueError
        if not _matches(r'[a-f0-9]{64}', proof_key_sha256) or not _matches(r'[a-f0-9]{64}', evidence.key_sha256) or not compare_digest(evidence.key_sha256, proof_key_sha256):
            raise ValueError
        if evidence.package != PACKAGE or evidence.signer_sha256 != (SIGNER,):
            raise ValueError
        if evidence.attestation_level not in HARDWARE or evidence.key_level not in HARDWARE or evidence.boot_state != 'VERIFIED' or evidence.device_locked is not True:
            raise ValueError
        if type(evidence.verified_at) is not int or not ticket.issued_at <= evidence.verified_at <= now:
            raise ValueError
        if type(evidence.revocations_checked_at) is not int or not 0 <= evidence.verified_at-evidence.revocations_checked_at <= 3600:
            raise ValueError
        return evidence.key_sha256
    except (TypeError, ValueError, AttributeError):
        raise PermissionError('Hardware enrollment evidence rejected') from None
