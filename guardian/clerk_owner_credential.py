"""Unified Clerk owner authorization. Never trusts a client-supplied role."""
import time
import logging

_log = logging.getLogger(__name__)
from guardian.business_store import BusinessDenied, OwnerMfaExpired
from guardian.clerk_profile import ProfileUnavailable

class ClerkOwnerCredential:
    def __init__(self, verifier, policy, lookup, *, clock=time.time, max_mfa_age=300):
        if type(max_mfa_age) is not int or max_mfa_age not in (300,1800):
            raise ValueError("unsupported owner MFA window")
        self.max_mfa_age=max_mfa_age
        self.verifier,self.policy,self.lookup,self.clock=verifier,policy,lookup,clock
    def __call__(self, token):
        stage = "session_verification"
        try:
            session=self.verifier.verify(token)
            stage = "owner_identity"
            if session.issuer!=self.policy.issuer or session.subject not in self.policy.owners:
                raise BusinessDenied("owner authorization required")
            stage = "mfa_missing" if session.factor_age is None else "token_freshness"
            now=int(self.clock())
            if type(session.issued_at) is not int or not 0<=now-session.issued_at<=300:
                raise BusinessDenied("fresh authentication required")
            age=list(session.factor_age) if session.factor_age is not None else None
            stage = "mfa_missing" if age is None or -1 in age else "mfa_age"
            if not isinstance(age,list) or len(age)!=2 or any(type(v) is not int or v<0 for v in age):
                raise BusinessDenied("fresh multi-factor authentication required")
            if max(age) >= self.max_mfa_age//60:
                raise OwnerMfaExpired("fresh authentication required")
            if self.max_mfa_age == 300:
                self.policy.require_fresh_mfa(age)
            stage = "mfa_window"
            # Ages are rounded down to whole minutes; conservatively add a minute.
            auth_time=session.issued_at-60*(max(age)+1)
            if not 0<=now-auth_time<=self.max_mfa_age:
                raise OwnerMfaExpired("fresh authentication required")
            stage = "profile_lookup"
            profile = self.lookup(session.subject)
            stage = "profile_authorization"
            owner=self.policy.authorize(session,profile)
            return owner,auth_time
        except OwnerMfaExpired:
            _log.warning("Guardian owner credential denied: stage=%s", stage)
            raise
        except ProfileUnavailable:
            _log.warning("Guardian owner credential unavailable: stage=%s", stage)
            raise
        except Exception:
            _log.warning("Guardian owner credential denied: stage=%s", stage)
            raise BusinessDenied("owner authorization required") from None
