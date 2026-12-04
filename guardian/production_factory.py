"""Production account/business WSGI factories; do not mount until release gates pass."""
import base64
import hashlib
import json
import os
import re
from urllib.parse import urlsplit

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec

PRODUCTION_HOST = 'ep-silent-firefly-bidt1x34.c-5.ap-southeast-1.aws.neon.tech'
NONPRODUCTION_HOSTS = (
    'ep-delicate-forest-bikvzdcm.c-5.ap-southeast-1.aws.neon.tech',
    'ep-soft-darkness-bi59qqr2.c-5.ap-southeast-1.aws.neon.tech',
    'ep-dry-dream-bixqphwd.c-5.ap-southeast-1.aws.neon.tech',
    'ep-raspy-thunder-bif1lmxv.c-5.ap-southeast-1.aws.neon.tech',
    'ep-crimson-band-bi8rghyc.c-5.ap-southeast-1.aws.neon.tech',
    'ep-royal-glade-bi5ln77o.c-5.ap-southeast-1.aws.neon.tech',
    'ep-raspy-dream-binfij33.c-5.ap-southeast-1.aws.neon.tech',
)
STAGE_ISSUER = 'https://living-tadpole-5182.clerk.accounts.dev'
STAGE_LEASE = 'MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEQd2EkFTXZBKBZW0S2HRm2kVFUFUjS9KmxUHDa1c8RktpEJ-gcHU33Z5UmiXk5p2pVi-R1tZI4NpuEGBOV3z8Cw'


def _public(value):
    if not isinstance(value, str) or not re.fullmatch(r'[A-Za-z0-9_-]{64,256}', value):
        raise ValueError('Invalid release trust anchor')
    raw = base64.urlsafe_b64decode(value + '=' * (-len(value) % 4))
    if base64.urlsafe_b64encode(raw).decode('ascii').rstrip('=') != value:
        raise ValueError('Noncanonical public key')
    key = serialization.load_der_public_key(raw)
    if not isinstance(key, ec.EllipticCurvePublicKey) or not isinstance(key.curve, ec.SECP256R1):
        raise ValueError('P-256 public key required')
    return key


def _pem(key):
    return key.public_bytes(serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo)


def _origin(value):
    if not isinstance(value, str) or not re.fullmatch(r'https://[a-z0-9.-]{3,253}', value):
        raise ValueError('Canonical HTTPS origin required')
    host = urlsplit(value).hostname
    if not host or '.' not in host or any(not part or len(part)>63 or part.startswith('-') or part.endswith('-') for part in host.split('.')):
        raise ValueError('Canonical HTTPS host required')
    if host in ('void-guardian-v2-stage.onrender.com','void-guardian-v2-business-stage.onrender.com'):
        raise ValueError('Production origin cannot target staging')
    return value


def read_configuration(service, env):
    """Validate configuration without network I/O. Never echo secret values."""
    if (env.get('VOID_PROD_ENABLED') != 'true' or
            env.get('VOID_PROD_RELEASE_APPROVED') != 'true' or
            env.get('VOID_PROD_EDGE_RATE_LIMIT_VERIFIED') != 'true' or
            env.get('VOID_PROD_PREFLIGHT_ENABLED','false') != 'false'):
        raise RuntimeError('Production configuration incomplete or invalid')
    return validate_configuration(service, env)


def validate_configuration(service, env):
    """Offline isolation validation only; does not authorize startup or routes."""
    from guardian.production_identity import validate_identity
    from guardian.production_target import connection_options
    try:
        if service not in ('account','business'):
            raise ValueError
        if env.get('VOID_V2_STAGE_ENABLED') == 'true' or env.get('VOID_V2_UNIFIED_BUSINESS_ENABLED') == 'true':
            raise ValueError
        if env['VOID_PROD_DATABASE_HOST'] != PRODUCTION_HOST:
            raise ValueError
        dsn = env['VOID_PROD_DATABASE_URL']
        connection_options(dsn,service=service,approved_host=PRODUCTION_HOST,staging_hosts=NONPRODUCTION_HOSTS)
        account_origin = _origin(env['VOID_PROD_ACCOUNT_ORIGIN'])
        business_origin = _origin(env['VOID_PROD_BUSINESS_ORIGIN'])
        if account_origin == business_origin:
            raise ValueError
        issuer = _origin(env['VOID_PROD_CLERK_ISSUER'])
        if issuer.endswith('.accounts.dev') or issuer == STAGE_ISSUER:
            raise ValueError
        clerk_pem = base64.b64decode(env['VOID_PROD_CLERK_RSA_PEM_B64'],validate=True)
        secret = env['VOID_PROD_CLERK_SECRET_KEY']
        if not re.fullmatch(r'sk_live_[A-Za-z0-9_-]{8,512}',secret):
            raise ValueError
        lease = _public(env['VOID_PROD_LEASE_PUBLIC_KEY'])
        release = _public(env['VOID_PROD_RELEASE_PUBLIC_KEY'])
        old_issuers = json.loads(env['VOID_PROD_NONPROD_ISSUERS_JSON'])
        old_clerk = json.loads(env['VOID_PROD_NONPROD_CLERK_KEYS_JSON'])
        old_signing = json.loads(env['VOID_PROD_NONPROD_SIGNING_KEYS_JSON'])
        if any(type(v) is not list or not v or len(v)>32 for v in (old_issuers,old_clerk,old_signing)):
            raise ValueError
        validate_identity(issuer=issuer,approved_issuer=env['VOID_PROD_APPROVED_CLERK_ISSUER'],clerk_public=clerk_pem,
                          lease_public=_pem(lease),release_public=_pem(release),staging_issuers=[STAGE_ISSUER,*old_issuers],
                          staging_clerk_keys=[base64.b64decode(v,validate=True) for v in old_clerk],
                          staging_signing_keys=[_pem(_public(v)) for v in [STAGE_LEASE,*old_signing]])
        pepper = bytes.fromhex(env['VOID_PROD_PEPPER_HEX'])
        denied = json.loads(env['VOID_PROD_NONPROD_PEPPER_HASHES_JSON'])
        if not 32 <= len(pepper) <= 64 or type(denied) is not list or not denied or any(not isinstance(v,str) or not re.fullmatch(r'[a-f0-9]{64}',v) for v in denied) or hashlib.sha256(pepper).hexdigest() in denied:
            raise ValueError
        parties = json.loads(env['VOID_PROD_AUTHORIZED_PARTIES_JSON'])
        if type(parties) is not list or len(parties)>16 or any(_origin(v)!=v for v in parties):
            raise ValueError
        owners = json.loads(env['VOID_PROD_OWNER_IDENTITIES_JSON'])
        if type(owners) is not dict or len(owners)!=1:
            raise ValueError
        return dict(dsn=dsn,issuer=issuer,clerk_pem=clerk_pem,secret=secret,lease=lease,release=release,pepper=pepper,parties=parties,owners=owners)
    except Exception:
        raise RuntimeError('Production configuration incomplete or invalid') from None


def _common(service, env):
    from guardian.clerk_session import ClerkSessionVerifier
    from guardian.clerk_profile import ClerkProfileLookup
    from guardian.owner_identity_policy import OwnerIdentityPolicy
    from guardian.owner_readiness_probe import check_owner_profile
    config = read_configuration(service,env)
    verifier = ClerkSessionVerifier(issuer=config['issuer'],audience='void-music-api',public_key_pem=config['clerk_pem'],authorized_parties=config['parties'])
    lookup = ClerkProfileLookup(config['secret'],production=True)
    policy = OwnerIdentityPolicy(config['issuer'],config['owners'])
    if not check_owner_profile(policy,lookup):
        raise RuntimeError('Production owner profile not verified')
    return config,verifier,lookup,policy


def create_account_app():
    from guardian.production_stores import ProductionAccountStore
    from guardian.production_http import wrap, reply
    from guardian.stage_signing import load_signing_pair
    from guardian.stage_release_registry import StageReleaseRegistry
    from guardian.release_policy import verify_policy
    from guardian.release_asset_store import PrivateReleaseAssets
    from guardian.release_download import DownloadTickets, ReleaseDownloadAPI
    from guardian.version_gate import VersionGate
    from guardian.activation_codes_v2 import ActivationCodes
    from guardian.owner_bootstrap import OwnerBootstrap
    from guardian.extended_library_v4 import ExtendedLibraryStore
    from guardian.account_protocol_v2 import AccountProtocol
    from guardian.account_api_v2 import AccountAPI
    from guardian.durable_challenges import DurableChallenges
    from guardian.shared_budget import SharedBudget
    from guardian.stage_account_guard import SharedAccountFairness, authorize_request
    try:
        config,verifier,lookup,policy = _common('account',os.environ)
        if os.environ.get('VOID_PROD_OWNER_TOTP_SEED') or os.environ.get('VOID_PROD_OWNER_MFA_SCOPE_HEX'):
            raise ValueError('Owner MFA secrets not allowed in account service')
        key = load_signing_pair(os.environ['VOID_PROD_LEASE_PRIVATE_B64'],os.environ['VOID_PROD_LEASE_PUBLIC_KEY'])
        store = ProductionAccountStore(config['dsn'],config['pepper'],issuer=config['issuer'],approved_host=PRODUCTION_HOST,staging_hosts=NONPRODUCTION_HOSTS)
        registry = StageReleaseRegistry(store,config['release'],production=True)
        initial = registry.current()
        if initial is None:
            raise ValueError('Verified release required')
        assets = PrivateReleaseAssets(os.environ['VOID_PROD_RELEASE_READ_TOKEN'])
        with assets.open_verified(verify_policy(*initial,registry.public_key,int(registry.clock()))):
            pass
        tickets = DownloadTickets(store)
        protocol = AccountProtocol(store,verifier,lease_key=key,challenges=DurableChallenges(store),activation_codes=ActivationCodes(store,collective=True,archive_history=True),profile_lookup=lookup,owner_bootstrap=OwnerBootstrap(store,policy,lookup),require_activation=True,release_registry=registry,version_gate=VersionGate(registry),download_tickets=tickets,extended_library=ExtendedLibraryStore(store))
        api = AccountAPI(protocol,sandbox=True,budget=SharedBudget(store,bucket='account'))
        fairness = SharedAccountFairness(store)
        downloads = ReleaseDownloadAPI(verifier,registry,tickets,assets,SharedAccountFairness(store,limit=2,scope='release-download'),reply,budget=SharedBudget(store,bucket='release-download',limit=6))
        return wrap('account',api,readiness=lambda:registry.current() is not None,authorize=lambda env:authorize_request(env,verifier,fairness),downloads=downloads)
    except Exception:
        raise RuntimeError('Production account startup rejected') from None


def create_business_app():
    from guardian.production_stores import ProductionBusinessStore
    from guardian.production_http import wrap
    from guardian.production_owner_mfa import OwnerMfa
    from guardian.production_owner_budget import ProductionOwnerBudget
    from guardian.production_owner_http import wrap_owner_mfa, credential, owner_verifier
    from guardian.activation_codes_v2 import ActivationCodes
    from guardian.business_api_v2 import BusinessAPI
    try:
        config,verifier,lookup,policy = _common('business',os.environ)
        if os.environ.get('VOID_PROD_LEASE_PRIVATE_B64') or os.environ.get('VOID_PROD_RELEASE_READ_TOKEN'):
            raise ValueError('Customer-only secrets not allowed in business service')
        seed = base64.b32decode(os.environ['VOID_PROD_OWNER_TOTP_SEED'],casefold=False)
        scope = bytes.fromhex(os.environ['VOID_PROD_OWNER_MFA_SCOPE_HEX'])
        if seed == config['pepper'] or scope == config['pepper']:
            raise ValueError('Independent owner MFA secrets required')
        # The store constructor validates database grants but does not authenticate.
        # Closure is populated before the HTTP application is returned.
        def verify_owner(value):
            return owner_verifier(mfa)(value)
        store = ProductionBusinessStore(config['dsn'],config['pepper'],approved_host=PRODUCTION_HOST,staging_hosts=NONPRODUCTION_HOSTS,owner_id=next(iter(policy.owners)),verify_owner=verify_owner)
        mfa = OwnerMfa(store,verifier,policy,lookup,seed=seed,scope=scope)
        api = BusinessAPI(store,sandbox=True,clerk_mode=True,limit=60,budget=ProductionOwnerBudget(store),activation=ActivationCodes(store,issuer=config['issuer'],collective=True,archive_history=True),credential_adapter=credential)
        api = wrap_owner_mfa(api,mfa,take=api._take)
        def readiness():
            with store.transaction() as db:
                return db.execute('SELECT 1').fetchone() == (1,)
        return wrap('business',api,readiness=readiness)
    except Exception:
        raise RuntimeError('Production business startup rejected') from None
