"""Transactional re-enrollment for existing accounts; not an HTTP endpoint.

The verifier must authenticate the Clerk session and independently validate the
Android certificate chain. Neither a JWT nor client-supplied claims suffice.
"""
import hashlib
import hmac
import secrets
import time

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from guardian.attestation_policy import AttestationTicket, require_verified


class EnrollmentDenied(PermissionError):
    pass


def fingerprint(key):
    if not isinstance(key, ec.EllipticCurvePublicKey) or not isinstance(key.curve, ec.SECP256R1):
        raise EnrollmentDenied('P-256 enrollment key required')
    return hashlib.sha256(key.public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)).hexdigest()


def enrollment_message(challenge, account, session, old_device, new_device):
    return ('VOID-ATTEST-REBIND-v1\n' + challenge.hex() + '\n' + account + '\n' + session.subject + '\n' + session.session_id + '\n' + old_device + '\n' + new_device).encode('ascii')


class AttestationEnrollment:
    def __init__(self, store, session_verifier, chain_verifier, *, clock=time.time, capacity=1024):
        if not callable(chain_verifier) or type(capacity) is not int or not 1 <= capacity <= 10000:
            raise ValueError('Invalid enrollment configuration')
        self.store, self.session_verifier, self.chain_verifier = store, session_verifier, chain_verifier
        self.clock, self.capacity = clock, capacity

    def _binding(self, token, account, old_key):
        session = self.session_verifier.verify(token)
        account = self.store._account(account)
        device = fingerprint(old_key)
        identity = self.store._identity(session.issuer, session.subject)
        sid = hmac.digest(self.store.pepper, ('attestation-session-v1:' + session.session_id).encode('ascii'), 'sha256')
        return session, account, device, identity, sid

    @staticmethod
    def _require_current(db, account, device, identity):
        row = db.execute('SELECT a.device,m.state FROM accounts_v2 a JOIN external_identity_v2 e ON e.account=a.id JOIN memberships_v2 m ON m.account=a.id WHERE a.id=? AND e.identity=?', (account, identity)).fetchone()
        if not row or row[0] != device or row[1] != 'enabled':
            raise EnrollmentDenied('Current account control required')

    def issue(self, token, account, old_key):
        session, account, device, identity, sid = self._binding(token, account, old_key)
        now = int(self.clock())
        if now <= 0:
            raise EnrollmentDenied('Invalid enrollment time')
        challenge = secrets.token_bytes(32)
        with self.store.transaction() as db:
            self._require_current(db, account, device, identity)
            db.execute('DELETE FROM attestation_challenges_v1 WHERE expires_at<=?', (now,))
            if db.execute('SELECT count(*) FROM attestation_challenges_v1').fetchone()[0] >= self.capacity:
                raise EnrollmentDenied('Enrollment unavailable')
            if db.execute('SELECT 1 FROM attestation_challenges_v1 WHERE account=?', (account,)).fetchone():
                raise EnrollmentDenied('Enrollment already pending')
            db.execute('INSERT INTO attestation_challenges_v1(account,challenge,identity,session_digest,old_device,issued_at,expires_at) VALUES (?,?,?,?,?,?,?)', (account,challenge,identity,sid,device,now,now+120))
        return challenge

    def complete(self, token, account, old_key, new_key, challenge, old_signature, new_signature, certificate_chain):
        session, account, old_device, identity, sid = self._binding(token, account, old_key)
        new_device = fingerprint(new_key)
        if type(challenge) is not bytes or len(challenge) != 32 or old_device == new_device:
            raise EnrollmentDenied('Invalid enrollment proof')
        if any(type(s) is not bytes or not 1 <= len(s) <= 80 for s in (old_signature,new_signature)):
            raise EnrollmentDenied('Invalid enrollment proof')
        if not isinstance(certificate_chain, (tuple,list)) or not 2 <= len(certificate_chain) <= 8 or any(type(c) is not bytes or not 1 <= len(c) <= 16384 for c in certificate_chain) or sum(map(len,certificate_chain)) > 65536:
            raise EnrollmentDenied('Invalid certificate evidence')
        message = enrollment_message(challenge, account, session, old_device, new_device)
        try:
            old_key.verify(old_signature,message,ec.ECDSA(hashes.SHA256()))
            new_key.verify(new_signature,message,ec.ECDSA(hashes.SHA256()))
        except (InvalidSignature, ValueError):
            raise EnrollmentDenied('Invalid enrollment proof') from None
        # Potential remote certificate/revocation verification runs outside the
        # shared database lock. The trusted verifier is not a client JSON parser.
        evidence = self.chain_verifier(tuple(certificate_chain))
        # Revalidate authentication after potentially slow external verification.
        after = self._binding(token, account, old_key)
        if after[0] != session or after[1:] != (account,old_device,identity,sid):
            raise EnrollmentDenied('Enrollment session changed')
        now = int(self.clock())
        with self.store.transaction() as db:
            self._require_current(db, account, old_device, identity)
            row = db.execute('SELECT challenge,identity,session_digest,old_device,issued_at,expires_at FROM attestation_challenges_v1 WHERE account=?', (account,)).fetchone()
            if not row or (bytes(row[0]),bytes(row[1]),bytes(row[2]),row[3]) != (challenge,identity,sid,old_device):
                raise EnrollmentDenied('Invalid enrollment challenge')
            ticket = AttestationTicket(challenge,account,session.subject,session.session_id,row[4],row[5])
            require_verified(ticket,evidence,account=account,subject=session.subject,session=session.session_id,proof_key_sha256=new_device,now=now)
            if db.execute('SELECT 1 FROM accounts_v2 WHERE device=?', (new_device,)).fetchone():
                raise EnrollmentDenied('Enrollment key already assigned')
            # All writes roll back together. No membership or library changes.
            if db.execute('DELETE FROM attestation_challenges_v1 WHERE account=? AND challenge=?', (account,challenge)).rowcount != 1:
                raise EnrollmentDenied('Enrollment challenge consumed')
            if db.execute('UPDATE accounts_v2 SET device=? WHERE id=? AND device=?', (new_device,account,old_device)).rowcount != 1:
                raise EnrollmentDenied('Enrollment device changed')
            db.execute('INSERT INTO attested_devices_v1(account,device,verified_at) VALUES (?,?,?) ON CONFLICT(account) DO UPDATE SET device=excluded.device,verified_at=excluded.verified_at', (account,new_device,evidence.verified_at))
        return new_device
