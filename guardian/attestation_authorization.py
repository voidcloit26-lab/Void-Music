"""Server-only enrollment authorization, using the identity store transaction.

A new callback must be constructed from the bearer credential of EACH request.
No raw user identities, tokens or recovery secrets are persisted by this adapter.
"""
from guardian.attestation_enrollment import Enrollment


def session_authorizer(store, verifier, token):
    def authorize(db, enrollment):
        try:
            if not isinstance(enrollment, Enrollment):
                return False
            session = verifier.verify(token)
            if session.subject != enrollment.subject or session.session_id != enrollment.session:
                return False
            identity = store._identity(session.issuer, session.subject)
            row = db.execute(
                "SELECT account FROM external_identity_v2 WHERE identity=?", (identity,)
            ).fetchone()
            if not row or row[0] != enrollment.account:
                return False
            store._require_device(db, enrollment.account, enrollment.device)
            member = store._membership(db, enrollment.account)
            return member is not None and member.status(store._now()) == "active"
        except Exception:
            return False
    return authorize
