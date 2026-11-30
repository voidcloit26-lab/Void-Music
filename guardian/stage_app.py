"""Explicit staging-only WSGI factory. No owner routes or payment processing."""
import os
import base64
import json
from guardian.stage_store import StageStore
from guardian.clerk_session import ClerkSessionVerifier
from guardian.account_api_v2 import AccountAPI
from guardian.account_protocol_v2 import AccountProtocol
from guardian.durable_challenges import DurableChallenges
from guardian.shared_budget import SharedBudget
from guardian.stage_signing import load_signing_pair
from guardian.stage_account_guard import AccountFairness, SharedAccountFairness, authorize_request
from guardian.activation_codes_v2 import ActivationCodes
from guardian.clerk_profile import ClerkProfileLookup
from guardian.owner_identity_policy import OwnerIdentityPolicy
from guardian.owner_bootstrap import OwnerBootstrap
from guardian.stage_release_registry import StageReleaseRegistry
from guardian.version_gate import VersionGate
from guardian.release_download import DownloadTickets, ReleaseFiles, ReleaseDownloadAPI
from guardian.release_policy import verify_policy
from guardian.release_asset_store import PrivateReleaseAssets
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec


def create_app():
    try:
        if os.environ.get('VOID_V2_STAGE_ENABLED') != 'true':
            raise ValueError('explicit staging enablement required')
        issuer = os.environ['VOID_V2_CLERK_ISSUER']
        verifier = ClerkSessionVerifier(issuer=issuer, audience='void-music-api',
            public_key_pem=base64.b64decode(os.environ['VOID_V2_CLERK_RSA_PEM_B64'], validate=True))
        key = load_signing_pair(os.environ['VOID_V2_LEASE_PRIVATE_B64'],
                                os.environ['VOID_V2_LEASE_PUBLIC_KEY'])
        store = StageStore(os.environ['VOID_V2_STAGE_DATABASE_URL'],
            bytes.fromhex(os.environ['VOID_V2_STAGE_PEPPER']), issuer=issuer)
        activation_codes = profile_lookup = None
        if os.environ.get('VOID_V2_ACTIVATION_ENABLED') == 'true':
            with store.transaction() as db:
                db.execute('SELECT digest,kind,days,expires_at,bound_identity,redeemed_account,redeemed_at,cancelled_at FROM activation_codes_v2 LIMIT 0')
                for column in ('redeemed_account','redeemed_at'):
                    if not db.execute("SELECT has_column_privilege(current_user,'guardian_v2_stage.activation_codes_v2',?,'UPDATE')",(column,)).fetchone()[0]:
                        raise PermissionError('activation grants missing')
                for column in ('kind','bound_identity','cancelled_at','expires_at'):
                    if db.execute("SELECT has_column_privilege(current_user,'guardian_v2_stage.activation_codes_v2',?,'UPDATE')",(column,)).fetchone()[0]:
                        raise PermissionError('unsafe activation grants')
                for privilege in ('INSERT','DELETE'):
                    if db.execute("SELECT has_table_privilege(current_user,'guardian_v2_stage.activation_codes_v2',?)",(privilege,)).fetchone()[0]:
                        raise PermissionError('unsafe activation grants')
            collective = os.environ.get('VOID_V3_COLLECTIVE_ENABLED') == 'true'
            if collective:
                from guardian.collective_codes_v3 import verify_stage
                verify_stage(store)
            archive = os.environ.get('VOID_V6_CLAIM_ARCHIVE_ENABLED') == 'true'
            if archive:
                from guardian.claim_archive_v6 import verify_stage
                verify_stage(store)
            activation_codes = ActivationCodes(store, collective=collective, archive_history=archive)
            profile_lookup = ClerkProfileLookup(os.environ['VOID_V2_CLERK_SECRET_KEY'])
        owner_bootstrap = None
        if os.environ.get('VOID_V2_OWNER_IDENTITY_ENABLED') == 'true':
            if profile_lookup is None:
                raise ValueError('verified activation must be enabled')
            policy = OwnerIdentityPolicy(issuer,json.loads(os.environ['VOID_V2_OWNER_IDENTITIES_JSON']))
            owner_bootstrap = OwnerBootstrap(store,policy,profile_lookup)
        if os.environ.get('VOID_V2_OWNER_PROFILE_PROBE') == 'true' and owner_bootstrap is not None:
            from guardian.owner_readiness_probe import check_owner_profile
            check_owner_profile(policy, profile_lookup)
        registry = version_gate = tickets = files = download_api = None
        if os.environ.get('VOID_V2_STABLE_RELEASE_ENABLED') == 'true':
            encoded = os.environ['VOID_V2_RELEASE_PUBLIC_KEY']
            raw = base64.urlsafe_b64decode(encoded + '=' * (-len(encoded) % 4))
            if base64.urlsafe_b64encode(raw).decode('ascii').rstrip('=') != encoded:
                raise ValueError('noncanonical release key')
            release_key = serialization.load_der_public_key(raw)
            if not isinstance(release_key, ec.EllipticCurvePublicKey) or release_key.public_numbers() == key.public_key().public_numbers():
                raise ValueError('separate release policy key required')
            registry = StageReleaseRegistry(store, release_key)
            initial_release = registry.current()
            if initial_release is None:
                raise ValueError('verified initial release required')
            storage = os.environ.get('VOID_V2_RELEASE_STORAGE', 'local')
            if storage == 'private-github':
                files = PrivateReleaseAssets(os.environ['VOID_V2_RELEASE_READ_TOKEN'])
            elif storage == 'local':
                files = ReleaseFiles(os.environ['VOID_V2_RELEASE_DIRECTORY'])
            else:
                raise ValueError('unsupported release storage')
            with files.open_verified(verify_policy(*initial_release, registry.public_key, int(registry.clock()))):
                pass
            tickets = DownloadTickets(store)
            version_gate = VersionGate(registry)
        extended_library = None
        if os.environ.get('VOID_V4_EXTENDED_LIBRARY_ENABLED') == 'true':
            from guardian.extended_library_v4 import ExtendedLibraryStore, verify_stage
            verify_stage(store)
            extended_library = ExtendedLibraryStore(store)
        protocol = AccountProtocol(store, verifier, lease_key=key, challenges=DurableChallenges(store),
                                   activation_codes=activation_codes, profile_lookup=profile_lookup, owner_bootstrap=owner_bootstrap,
                                   require_activation=True, release_registry=registry, version_gate=version_gate, download_tickets=tickets,
                                   extended_library=extended_library)
        fairness = SharedAccountFairness(store) if os.environ.get('VOID_V2_SHARED_FAIRNESS_ENABLED') == 'true' else AccountFairness()
        api = AccountAPI(protocol, sandbox=True, budget=SharedBudget(store, bucket='account'))
        if tickets is not None:
            download_api = ReleaseDownloadAPI(verifier,registry,tickets,files,
                SharedAccountFairness(store, limit=2, scope='release-download'), AccountAPI.reply,
                budget=SharedBudget(store, bucket='release-download', limit=6))
    except Exception:
        raise RuntimeError('V2 staging configuration or database validation failed') from None

    def application(env, start):
        if env.get('PATH_INFO') == '/healthz' and not env.get('QUERY_STRING'):
            if env.get('REQUEST_METHOD') == 'GET':
                return AccountAPI.reply(start,'200 OK',{'status':'ready','mode':'staging-v2'})
            return AccountAPI.reply(start,'405 Method Not Allowed',{'error':'method_not_allowed'})
        if env.get('HTTP_ORIGIN') or env.get('HTTP_COOKIE'):
            return AccountAPI.reply(start,'403 Forbidden',{'error':'access_denied'})
        if (env.get('PATH_INFO') in ('/v2/challenge', '/v2/execute')
                and env.get('REQUEST_METHOD') == 'POST' and not env.get('QUERY_STRING')):
            denied = authorize_request(env, verifier, fairness)
            if denied is not None:
                return AccountAPI.reply(start, *denied)
        if download_api is not None and env.get('PATH_INFO','').startswith('/v2/releases/'):
            return download_api(env,start)
        return api(env,start)
    return application
