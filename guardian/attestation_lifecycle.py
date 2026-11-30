"""Experimental durable enrollment ledger; never changes registered keys.

Caller supplies a transaction-aware authorization callback that checks the
verified session, account, active membership and registered device. No API
mount, lease authority, automatic migration or schema provisioning at runtime.
"""
import secrets
import time
from guardian.attestation_enrollment import Enrollment, AttestationDenied, verify_enrollment

DDL = """CREATE TABLE attestation_pending_v1 (
    account TEXT PRIMARY KEY, binding TEXT NOT NULL, expires_at BIGINT NOT NULL
);
CREATE TABLE attestation_verified_v1 (
    account TEXT PRIMARY KEY, binding TEXT NOT NULL, proposed TEXT NOT NULL UNIQUE,
    verified_at BIGINT NOT NULL, device TEXT NOT NULL
);"""


class EnrollmentLedger:
    def __init__(self, store, authorize, *, clock=time.time, limit=1024):
        if not callable(authorize) or type(limit) is not int or not 1 <= limit <= 10000:
            raise ValueError('invalid enrollment configuration')
        self.store, self.authorize, self.clock, self.limit = store, authorize, clock, limit
        with store.transaction() as db:
            db.execute('SELECT account,binding,expires_at FROM attestation_pending_v1 LIMIT 0')
            db.execute('SELECT account,binding,proposed,verified_at,device FROM attestation_verified_v1 LIMIT 0')

    def _check(self, db, enrollment):
        digest = enrollment.challenge().hex()
        if self.authorize(db, enrollment) is not True:
            raise AttestationDenied('enrollment unavailable')
        return digest

    def issue(self, account, subject, session, device):
        enrollment = Enrollment(account, subject, session, device, secrets.token_bytes(32))
        with self.store.transaction() as db:
            binding = self._check(db, enrollment)
            now = int(self.clock())
            db.execute('DELETE FROM attestation_pending_v1 WHERE expires_at<=?', (now,))
            db.execute('DELETE FROM attestation_verified_v1 WHERE verified_at<=?', (now-600,))
            if (db.execute('SELECT 1 FROM attestation_verified_v1 WHERE account=?', (account,)).fetchone()
                or db.execute('SELECT 1 FROM attestation_pending_v1 WHERE account=?', (account,)).fetchone()
                or db.execute('SELECT count(*) FROM attestation_pending_v1').fetchone()[0] >= self.limit):
                raise AttestationDenied('enrollment unavailable')
            db.execute('INSERT INTO attestation_pending_v1 VALUES (?,?,?)', (account,binding,now+120))
        return enrollment

    def _pending(self, db, enrollment):
        binding = self._check(db, enrollment)
        now = int(self.clock())
        row = db.execute('SELECT binding,expires_at FROM attestation_pending_v1 WHERE account=?',
                         (enrollment.account,)).fetchone()
        if not row or row[0] != binding or not now < row[1] <= now+120:
            raise AttestationDenied('enrollment unavailable')
        return binding

    def complete(self, enrollment, registered_key, chain, old_proof, new_proof, *, verify_chain):
        # Do not hold a database lock during external certificate verification.
        with self.store.transaction() as db:
            self._pending(db, enrollment)
        proposed = verify_enrollment(enrollment, registered_key, chain, old_proof, new_proof,
                                     verify_chain=verify_chain)
        with self.store.transaction() as db:
            binding = self._pending(db, enrollment)
            if db.execute('SELECT 1 FROM attestation_verified_v1 WHERE account=? OR proposed=?',
                          (enrollment.account, proposed)).fetchone():
                raise AttestationDenied('enrollment unavailable')
            if db.execute('DELETE FROM attestation_pending_v1 WHERE account=? AND binding=?',
                          (enrollment.account,binding)).rowcount != 1:
                raise AttestationDenied('enrollment unavailable')
            db.execute('INSERT INTO attestation_verified_v1 VALUES (?,?,?,?,?)',
                       (enrollment.account,binding,proposed,int(self.clock()),enrollment.device))
        # This is a verified candidate, not a device rotation or authorization.
        return proposed

    def candidate(self, enrollment):
        """Read-only recovery of the exact candidate after a lost response.
        A future HTTP adapter must verify current registered-device proof
        before invoking this method. This does not issue or renew a lease.
        """
        with self.store.transaction() as db:
            binding = self._check(db, enrollment)
            now = int(self.clock())
            row = db.execute(
                'SELECT proposed,verified_at FROM attestation_verified_v1 WHERE account=? AND binding=? AND device=?',
                (enrollment.account,binding,enrollment.device)
            ).fetchone()
            if not row or not 0 <= now-row[1] < 600:
                raise AttestationDenied('candidate unavailable')
            return row[0]
