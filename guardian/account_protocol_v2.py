"""Isolated V2 account protocol. Not mounted on the live Guardian API.

A verified Clerk token alone does not authorize a device. Every operation
requires a single-use P-256 proof bound to its exact action, body and session.
Includes unactivated registration, linked recovery and account operations.
No owner or payment routes.
"""
from dataclasses import asdict
import hashlib
import json
import secrets
import threading
import time

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import ec

from guardian.access_store import AccessDenied
from guardian.device_protocol import NONCE_RE, read_device_key, unb64, b64
from guardian.offline_lease import issue as issue_lease
from guardian.membership_rules import MembershipDenied
from guardian.external_identity_store import ExternalIdentityStore
from guardian.cloud_store import CloudStore
from guardian.durable_challenges import DurableChallenges, ChallengeDenied
from guardian.clerk_profile import verified_primary_email
from guardian.version_gate import UpdateRequired
from guardian.release_policy import verify_policy
from guardian.release_download import DownloadUnavailable


class ChallengeBusy(AccessDenied):
    """Temporary challenge allocation failure, not an entitlement denial."""


class LinkedCloudStore(ExternalIdentityStore, CloudStore):
    """SQLite-only composition; one identity and cloud database."""


ACTIONS = {
    "register": set(),
    "register_with_code": {"code"},
    "identity_role": set(),
    "add_device": set(),
    "register_owner": set(),
    "redeem_activation": {"code"},
    "recover": {"recovery"},
    "rotate_recovery": set(),
    "lease": set(),
    "lease_versioned": {"version_code", "signer_sha256"},
    "status": set(),
    "profile": set(),
    "profile_name_read": set(),
    "profile_name_write": {"revision", "display_name"},
    "redeem_free": {"code"},
    "cloud_read": set(),
    "cloud_write": {"revision", "library"},
    "cloud_replace_reviewed": {"revision", "library"},
    "backup_for_upgrade": {"revision", "library"},
    "cloud_clear": {"revision"},
    "extended_read": set(),
    "extended_write": {"revision", "library"},
    "extended_clear": {"revision"},
    "extended_history_clear": {"revision"},
    "release_policy": set(),
    "release_download": {"sequence"},
}
MAX_BODY = 600 * 1024


def canonical_body(action, body):
    if action not in ACTIONS or not isinstance(body, dict) or set(body) != ACTIONS[action]:
        raise ValueError("invalid action body")
    if action == "release_download" and (type(body["sequence"]) is not int or not 1 <= body["sequence"] <= 2**63-1):
        raise ValueError("invalid release sequence")
    if action == "lease_versioned":
        import re
        if type(body["version_code"]) is not int or not 1 <= body["version_code"] <= 2100000000:
            raise ValueError("invalid installed version")
        if not isinstance(body["signer_sha256"], str) or not re.fullmatch(r"[a-f0-9]{64}", body["signer_sha256"]):
            raise ValueError("invalid installed signer")
    if "revision" in body and (type(body["revision"]) is not int or not 0 <= body["revision"] < 2**63-1):
        raise ValueError("invalid revision")
    if action == "profile_name_write":
        normalized = CloudStore.normalize_display_name(body["display_name"])
        if normalized != body["display_name"]:
            raise ValueError("display name must be trimmed and normalized")
    if "recovery" in body and (not isinstance(body["recovery"], str) or len(body["recovery"]) != 43):
        raise ValueError("invalid recovery credential")
    if "code" in body and (not isinstance(body["code"], str) or len(body["code"]) != 43):
        raise ValueError("invalid key")
    data = json.dumps(body, sort_keys=True, ensure_ascii=True, separators=(",", ":"), allow_nan=False).encode("ascii")
    if len(data) > MAX_BODY:
        raise ValueError("request too large")
    return data


def message(nonce, fingerprint, session_id, subject, action, body):
    digest = hashlib.sha256(canonical_body(action, body)).hexdigest()
    return ("VOID-ACCOUNT-PROOF-v2\n" + nonce + "\n" + fingerprint + "\n" +
            session_id + "\n" + subject + "\n" + action + "\n" + digest).encode("ascii")


class AccountProtocol:
    def __init__(self, store, verifier, *, clock=time.monotonic, max_pending=1024, lease_key=None, challenges=None, activation_codes=None, profile_lookup=None, owner_bootstrap=None, release_registry=None, require_activation=False, version_gate=None, download_tickets=None, extended_library=None):
        self.store, self.verifier, self.clock = store, verifier, clock
        self.lease_key = lease_key
        self.challenges = challenges
        self.activation_codes = activation_codes
        self.profile_lookup = profile_lookup
        self.owner_bootstrap = owner_bootstrap
        self.release_registry = release_registry
        self.version_gate = version_gate
        self.download_tickets = download_tickets
        self.extended_library = extended_library
        if extended_library is not None and extended_library.identity is not store:
            raise ValueError("extended library must use the authenticated identity store")
        self.require_activation = require_activation is True
        self.max_pending = max_pending
        self.pending = {}
        self.lock = threading.Lock()

    def challenge(self, token, public_key, action, body):
        session = self.verifier.verify(token)
        _, fingerprint = read_device_key(public_key)
        canonical_body(action, body)
        if action.startswith("extended_") and self.extended_library is None:
            raise MembershipDenied("extended library disabled")
        if self.version_gate is not None and action == "lease":
            raise UpdateRequired("legacy lease protocol disabled")
        if action == "lease_versioned" and self.version_gate is None:
            raise MembershipDenied("versioned leases disabled")
        if self.require_activation and action in ("register", "redeem_free"):
            raise MembershipDenied("legacy activation disabled")
        if action == "release_download" and (self.download_tickets is None or self.release_registry is None):
            raise MembershipDenied("release download disabled")
        if action == "release_policy" and self.release_registry is None:
            raise MembershipDenied("release checks disabled")
        # Registration, recovery and verified secondary-device enrollment may begin before device linkage.
        if action in ("register_with_code", "redeem_activation") and self.activation_codes is None:
            raise MembershipDenied("activation upgrade disabled")
        if action not in ("register", "recover", "register_with_code", "identity_role", "register_owner", "add_device"):
            self.store.resolve(session.issuer, session.subject, fingerprint)
        if self.challenges is not None:
            scope = DurableChallenges.scope(session.issuer, session.subject)
            try:
                nonce = self.challenges.issue(scope, fingerprint, lambda n: message(
                    n, fingerprint, session.session_id, session.subject, action, body))
            except ChallengeDenied as exc:
                raise ChallengeBusy("challenge unavailable") from exc
            return {"nonce": nonce, "expires_in": 60}
        nonce = secrets.token_urlsafe(32)
        signed = message(nonce, fingerprint, session.session_id, session.subject, action, body)
        with self.lock:
            now = self.clock()
            self.pending = {n: p for n, p in self.pending.items() if p[1] > now}
            if len(self.pending) >= self.max_pending:
                raise ChallengeBusy("try again later")
            if any(p[2] == fingerprint for p in self.pending.values()):
                raise ChallengeBusy("challenge already pending")
            self.pending[nonce] = (signed, now+60, fingerprint)
        return {"nonce": nonce, "expires_in": 60}

    def execute(self, token, public_key, nonce, signature, action, body):
        session = self.verifier.verify(token)
        key, fingerprint = read_device_key(public_key)
        if not isinstance(nonce, str) or not NONCE_RE.fullmatch(nonce):
            raise AccessDenied("invalid nonce")
        signed = message(nonce, fingerprint, session.session_id, session.subject, action, body)
        if self.challenges is None:
            with self.lock:
                pending = self.pending.get(nonce)
            if not pending or pending[0] != signed or pending[1] <= self.clock():
                raise AccessDenied("invalid challenge")
        try:
            key.verify(unb64(signature, 256), signed, ec.ECDSA(hashes.SHA256()))
        except InvalidSignature as exc:
            raise AccessDenied("invalid device proof") from exc
        if self.challenges is not None:
            try:
                self.challenges.consume(nonce, DurableChallenges.scope(session.issuer, session.subject), fingerprint, signed)
            except ChallengeDenied as exc:
                raise AccessDenied("invalid challenge") from exc
        else:
            with self.lock:
                if self.pending.get(nonce) != pending or pending[1] <= self.clock():
                    raise AccessDenied("invalid challenge")
                del self.pending[nonce]
        if self.require_activation and action in ("register", "redeem_free"):
            raise MembershipDenied("legacy activation disabled")
        if action == "add_device":
            account = self.store.register_device(session.issuer, session.subject, fingerprint)
            return {"account": account, "device_linked": True}
        if action == "identity_role":
            role = self.owner_bootstrap.role(session) if self.owner_bootstrap is not None else "member"
            identity = self.store._identity(session.issuer, session.subject)
            device = self.store._device(fingerprint)
            with self.store.transaction() as db:
                row = db.execute("SELECT 1 FROM external_identity_v2 e JOIN account_devices_v2 d ON d.account=e.account WHERE e.identity=? AND d.device=? AND d.revoked_at IS NULL",
                                 (identity,device)).fetchone()
                linked = db.execute("SELECT 1 FROM external_identity_v2 WHERE identity=?",(identity,)).fetchone()
                if linked:
                    onboarding = "linked" if row else "recovery_required"
                elif db.execute("SELECT 1 FROM account_devices_v2 WHERE device=?",(device,)).fetchone() or db.execute("SELECT 1 FROM accounts_v2 WHERE device=?",(device,)).fetchone():
                    onboarding = "device_conflict"
                elif role == "owner":
                    onboarding = "owner_setup"
                elif self.require_activation and self.activation_codes is None:
                    onboarding = "configuration_required"
                else:
                    onboarding = "activation_required"
            return {"role": role, "onboarding": onboarding,
                    "activation_available": self.activation_codes is not None,
                    "owner_configured": self.owner_bootstrap is not None}
        if action == "register_owner":
            if self.owner_bootstrap is None:
                raise MembershipDenied("owner bootstrap disabled")
            account,recovery,member=self.owner_bootstrap.register(session,fingerprint)
            return {"account":account,"recovery":recovery,"membership":asdict(member),"status":"active","role":"owner"}
        if action == "register_with_code":
            if self.activation_codes is None:
                raise MembershipDenied("activation upgrade disabled")
            if self.profile_lookup is None:
                raise MembershipDenied("verified onboarding unavailable")
            verified_primary_email(session.subject, self.profile_lookup(session.subject))
            account, recovery, member = self.activation_codes.register(session.issuer, session.subject, fingerprint, body["code"])
            return {"account":account,"recovery":recovery,"membership":asdict(member),"status":member.status(self.store._now())}
        if action == "redeem_activation":
            if self.activation_codes is None:
                raise MembershipDenied("activation upgrade disabled")
            member = self.activation_codes.redeem(session.issuer,session.subject,fingerprint,body["code"])
            return {"membership":asdict(member)}
        if action == "register":
            if self.activation_codes is not None:
                raise MembershipDenied("activation code required")
            account, recovery = self.store.register(session.issuer, session.subject, fingerprint)
            return {"account": account, "recovery": recovery, "status": "unactivated"}
        if action == "recover":
            account, recovery = self.store.recover_linked(session.issuer, session.subject, body["recovery"], fingerprint)
            return {"account": account, "recovery": recovery}
        # Resolve again after proof; store operations recheck registered device
        # in their own transaction, so a concurrent recovery cannot reuse it.
        account = self.store.resolve(session.issuer, session.subject, fingerprint)
        if action == "release_download":
            if self.download_tickets is None or self.release_registry is None:
                raise MembershipDenied("release download disabled")
            release = self.release_registry.current()
            if release is None:
                raise DownloadUnavailable("release unavailable")
            policy = verify_policy(*release, self.release_registry.public_key, int(self.release_registry.clock()))
            if body["sequence"] != policy.sequence:
                from guardian.cloud_store import RevisionConflict
                raise RevisionConflict("release changed")
            ticket = self.download_tickets.issue(session, account, fingerprint, policy.sequence)
            return {"ticket": ticket, "expires_in": 120}
        if action == "release_policy":
            if self.release_registry is None:
                raise MembershipDenied("release checks disabled")
            # Only linked devices, including expired members, may check for an update.
            # A missing policy is unavailable, not an instruction to lock the app.
            release = self.release_registry.current()
            if release is None:
                raise MembershipDenied("release policy unavailable")
            payload, signature = release
            self.store.resolve(session.issuer, session.subject, fingerprint)
            return {"payload": b64(payload), "signature": b64(signature), "server_time": self.store._now()}
        if action == "rotate_recovery":
            return {"recovery": self.store.rotate_linked_recovery(session.issuer, session.subject, fingerprint)}
        if action in ("lease", "lease_versioned"):
            release_policy = None
            if action == "lease" and self.version_gate is not None:
                raise UpdateRequired("legacy lease protocol disabled")
            if action == "lease_versioned":
                if self.version_gate is None:
                    raise MembershipDenied("versioned leases disabled")
                release_policy = self.version_gate.require_supported(body["version_code"], body["signer_sha256"])
            if self.lease_key is None:
                raise MembershipDenied("lease issuance disabled")
            member = self.store.membership(account, fingerprint)
            if member is None:
                raise MembershipDenied("inactive")
            now = self.store._now()
            max_seconds = 86400
            if release_policy is not None:
                max_seconds = min(max_seconds, release_policy.expires_at - now)
                if max_seconds <= 0:
                    raise DownloadUnavailable("release policy expired")
            payload, signature = issue_lease(member, account, fingerprint, now, self.lease_key,
                                             max_seconds=max_seconds)
            return {"payload": b64(payload), "signature": b64(signature)}
        if action == "profile":
            if self.profile_lookup is None or self.activation_codes is None:
                raise MembershipDenied("profile unavailable")
            email = verified_primary_email(session.subject, self.profile_lookup(session.subject))
            with self.store.transaction() as db:
                self.store._require_device(db, account, self.store._device(fingerprint))
                if self.activation_codes.archive_history:
                    rows = db.execute("SELECT kind,COUNT(*) FROM claim_history_v6 WHERE account=? GROUP BY kind",(account,)).fetchall()
                    collective_rows = []
                else:
                    rows = db.execute(
                        "SELECT kind, COUNT(*) FROM activation_codes_v2 WHERE redeemed_account=? AND redeemed_at IS NOT NULL GROUP BY kind",
                        (account,)).fetchall()
                    collective_rows = db.execute(
                        "SELECT c.kind, COUNT(*) FROM collective_redemptions_v3 r JOIN collective_codes_v3 c ON c.digest=r.digest WHERE r.account=? GROUP BY c.kind",
                        (account,)).fetchall() if self.activation_codes.collective else []
            counts = {kind: int(count) for kind, count in rows}
            for kind, count in collective_rows:
                counts[kind] = counts.get(kind, 0) + int(count)
            return {"account": account, "email": email, "total_claims": sum(counts.values()),
                    "renewals": counts.get("renewal", 0)}
        if action == "profile_name_read":
            revision, display_name = self.store.read_profile(account, fingerprint)
            return {"revision": revision, "display_name": display_name}
        if action == "profile_name_write":
            revision, display_name = self.store.write_profile(
                account, fingerprint, body["revision"], body["display_name"])
            return {"revision": revision, "display_name": display_name}
        if action == "status":
            member = self.store.membership(account, fingerprint)
            now = self.store._now()
            result = {"account": account, "membership": asdict(member) if member else None,
                      "status": member.status(now) if member else "unactivated"}
            if self.activation_codes is not None:
                result["server_time"] = now
            if self.extended_library is not None:
                result["extended_library_available"] = True
            return result
        if action == "redeem_free":
            result = self.store.redeem(account, fingerprint, body["code"])
            return {"membership": asdict(result)}
        if action.startswith("extended_"):
            if self.extended_library is None:
                raise MembershipDenied("extended library disabled")
            if action == "extended_read":
                revision, library = self.extended_library.read(account, fingerprint)
                return {"revision": revision, "library": library}
            if action == "extended_write":
                return {"revision": self.extended_library.write(account, fingerprint, body["revision"], body["library"])}
            if action == "extended_clear":
                return {"revision": self.extended_library.clear(account, fingerprint, body["revision"])}
            if action == "extended_history_clear":
                return {"revision": self.extended_library.clear_history(account, fingerprint, body["revision"])}
        if action == "cloud_read":
            revision, library = self.store.read_library(account, fingerprint)
            return {"revision": revision, "library": library}
        if action == "backup_for_upgrade":
            revision, recovery = self.store.backup_for_upgrade(account, fingerprint, body["revision"], body["library"])
            return {"revision": revision, "recovery": recovery}
        if action == "cloud_write":
            return {"revision": self.store.write_library(account, fingerprint, body["revision"], body["library"])}
        if action == "cloud_replace_reviewed":
            return {"revision": self.store.replace_library_reviewed(account, fingerprint, body["revision"], body["library"])}
        if action == "cloud_clear":
            return {"revision": self.store.clear_library(account, fingerprint, body["revision"])}
        raise MembershipDenied("action unavailable")
