"""Independent production owner MFA, using existing singleton session/budget tables."""
import hashlib
import hmac
import re
import secrets
import time
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.twofactor.totp import TOTP


class OwnerMfaDenied(PermissionError):
    pass


class OwnerMfa:
    def __init__(self, store, verifier, policy, lookup, *, seed, scope, clock=time.time):
        if type(seed) is not bytes or not 20 <= len(seed) <= 64 or type(scope) is not bytes or len(scope) != 32 or seed == scope:
            raise ValueError('Independent owner MFA secrets required')
        self.store, self.verifier, self.policy, self.lookup = store, verifier, policy, lookup
        self.scope, self.clock = scope, clock
        self.totp = TOTP(seed, 6, hashes.SHA1(), 30)

    def _owner(self, jwt):
        session = self.verifier.verify(jwt)
        if session.issuer != self.policy.issuer or session.subject not in self.policy.owners:
            raise OwnerMfaDenied('Owner authorization required')
        owner = self.policy.authorize(session, self.lookup(session.subject))
        if owner != session.subject:
            raise OwnerMfaDenied('Owner authorization required')
        return session

    def _digest(self, session, token):
        if not isinstance(token, str) or not re.fullmatch(r'[A-Za-z0-9_-]{43}', token):
            raise OwnerMfaDenied('Owner verification required')
        payload = '\0'.join(('void-owner-mfa-v1', session.issuer, session.subject, session.session_id, token)).encode('ascii')
        return hmac.digest(self.scope, payload, hashlib.sha256)

    def _attempt(self):
        # Commit the rate limit before checking the code; failures cannot roll it back.
        with self.store.transaction() as db:
            now = int(self.clock())
            if now <= 0:
                return False
            row = db.execute('SELECT window_start,used FROM business_login_budget_v2 WHERE singleton=1').fetchone()
            if not row or now >= row[0]+60:
                db.execute('INSERT INTO business_login_budget_v2 VALUES (1,?,1) ON CONFLICT(singleton) DO UPDATE SET window_start=excluded.window_start,used=1', (now,))
                return True
            if now < row[0] or row[1] >= 3:
                return False
            db.execute('UPDATE business_login_budget_v2 SET used=used+1 WHERE singleton=1')
            return True

    def unlock(self, jwt, code):
        session = self._owner(jwt)
        if not self._attempt():
            raise OwnerMfaDenied('Owner verification unavailable')
        if not isinstance(code, str) or not re.fullmatch(r'[0-9]{6}', code):
            raise OwnerMfaDenied('Owner verification required')
        with self.store.transaction() as db:
            now = int(self.clock())
            step = now-now%30
            if step <= 30:
                raise OwnerMfaDenied('Owner verification unavailable')
            # Current or immediately preceding interval, never future intervals.
            matches = [t for t in (step, step-30) if hmac.compare_digest(self.totp.generate(t), code.encode('ascii'))]
            row = db.execute('SELECT issued_at FROM business_session_v2 WHERE singleton=1').fetchone()
            if not matches or (row and max(matches) <= row[0]):
                raise OwnerMfaDenied('Owner verification required')
            issued = max(matches)
            token = secrets.token_urlsafe(32)
            db.execute('INSERT INTO business_session_v2 VALUES (1,?,?,?) ON CONFLICT(singleton) DO UPDATE SET digest=excluded.digest,issued_at=excluded.issued_at,expires_at=excluded.expires_at', (self._digest(session,token),issued,issued+300))
        return token

    def verify(self, jwt, token):
        session = self._owner(jwt)
        digest = self._digest(session, token)
        with self.store.transaction() as db:
            now = int(self.clock())
            row = db.execute('SELECT digest,issued_at,expires_at FROM business_session_v2 WHERE singleton=1').fetchone()
            if not row or not 0 < row[1] <= now < row[2] or row[2] != row[1]+300 or not hmac.compare_digest(bytes(row[0]),digest):
                raise OwnerMfaDenied('Owner verification required')
            return session.subject, row[1]

    def lock(self, jwt, token):
        session = self._owner(jwt)
        digest = self._digest(session, token)
        with self.store.transaction() as db:
            # Preserve the consumed TOTP step even when explicitly locking.
            db.execute('UPDATE business_session_v2 SET digest=? WHERE singleton=1 AND digest=?',
                       (secrets.token_bytes(32), digest))
