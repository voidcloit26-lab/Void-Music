"""Production-only lease candidate; requires verified session and device proof.

The caller must consume the action-bound nonce and verify device possession
before invoking this method. It must never be exposed as an unauthenticated API.
"""
from guardian.membership_rules import MembershipDenied
from guardian.offline_lease import issue
from guardian.release_policy import verify_policy
from guardian.attestation_policy import SIGNER


class AttestedLeaseIssuer:
    def __init__(self, store, lease_key, release_key, *, max_attestation_age):
        if type(max_attestation_age) is not int or not 1 <= max_attestation_age <= 30*86400:
            raise ValueError('Explicit bounded attestation lifetime required')
        if lease_key.public_key().public_numbers() == release_key.public_numbers():
            raise ValueError('Independent release key required')
        self.store, self.lease_key, self.release_key = store, lease_key, release_key
        self.max_attestation_age = max_attestation_age

    def __call__(self, session, account, device, version_code, signer):
        if type(version_code) is not int or not 1 <= version_code <= 2100000000 or signer != SIGNER:
            raise MembershipDenied('Supported official release required')
        account,device = self.store._account(account),self.store._device(device)
        identity = self.store._identity(session.issuer,session.subject)
        # Shared production lock fences device recovery, membership changes,
        # attestation rebind and release registry publication in this transaction.
        with self.store.transaction() as db:
            now = self.store._now()
            linked = db.execute('SELECT 1 FROM external_identity_v2 e JOIN accounts_v2 a ON a.id=e.account WHERE e.identity=? AND a.id=? AND a.device=?', (identity,account,device)).fetchone()
            if not linked:
                raise MembershipDenied('Current account control required')
            attested = db.execute('SELECT verified_at FROM attested_devices_v1 WHERE account=? AND device=?', (account,device)).fetchone()
            if not attested or type(attested[0]) is not int or not 0 < attested[0] <= now or now-attested[0] >= self.max_attestation_age:
                raise MembershipDenied('Current hardware enrollment required')
            member = self.store._membership(db,account)
            if member is None or member.status(now) != 'active':
                raise MembershipDenied('Active membership required')
            release = db.execute('SELECT sequence,payload,signature FROM releases_v2 ORDER BY sequence DESC LIMIT 1').fetchone()
            if not release:
                raise MembershipDenied('Verified release unavailable')
            sequence,payload,signature = release
            policy = verify_policy(bytes(payload),bytes(signature),self.release_key,now)
            if sequence != policy.sequence or policy.signer_sha256 != SIGNER or not policy.minimum <= version_code <= policy.latest:
                raise MembershipDenied('Supported official release required')
            duration = min(86400,policy.expires_at-now,attested[0]+self.max_attestation_age-now)
            if duration <= 0:
                raise MembershipDenied('Lease lifetime unavailable')
            return issue(member,account,device,now,self.lease_key,max_seconds=duration)
