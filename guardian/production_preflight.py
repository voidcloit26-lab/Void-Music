"""Read-only, setup-only production diagnostics. No application routes or credentials in logs."""
import base64
import json
import logging
from urllib.request import Request, build_opener
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from guardian.clerk_profile import ClerkProfileLookup, NoRedirect
from guardian.clerk_session import ClerkSessionVerifier
from guardian.owner_identity_policy import OwnerIdentityPolicy
from guardian.owner_readiness_probe import check_owner_profile
from guardian.production_factory import PRODUCTION_HOST, NONPRODUCTION_HOSTS
from guardian.production_transactions import ProductionTransactions

ISSUER = 'https://clerk.music.voidbot.online'


def check_jwks(issuer, pem, opener=None):
    if issuer != ISSUER:
        raise ValueError('wrong issuer')
    key = serialization.load_pem_public_key(pem)
    if not isinstance(key, rsa.RSAPublicKey) or key.key_size < 2048:
        raise ValueError('wrong key')
    request = Request(issuer+'/.well-known/jwks.json', headers={'Accept':'application/json'})
    with (opener or build_opener(NoRedirect())).open(request, timeout=8) as response:
        if response.status != 200:
            raise ValueError('JWKS unavailable')
        raw = response.read(65537)
    if len(raw) > 65536:
        raise ValueError('JWKS too large')
    keys = json.loads(raw).get('keys')
    if not isinstance(keys, list) or not 1 <= len(keys) <= 32:
        raise ValueError('invalid JWKS')
    numbers = key.public_numbers()
    def number(v):
        if not isinstance(v,str) or not 1 <= len(v) <= 2048:
            raise ValueError('invalid key number')
        raw = base64.b64decode(v+'='*(-len(v)%4),altchars=b'-_',validate=True)
        if base64.urlsafe_b64encode(raw).decode().rstrip('=') != v:
            raise ValueError('noncanonical key number')
        return int.from_bytes(raw,'big')
    for k in keys:
        if not isinstance(k,dict) or k.get('kty') != 'RSA' or k.get('use','sig') != 'sig' or k.get('alg','RS256') != 'RS256':
            continue
        try:
            if number(k['n']) == numbers.n and number(k['e']) == numbers.e:
                return True
        except (ValueError,KeyError,TypeError):
            continue
    return False


def run(service, env):
    if service not in ('account','business') or env.get('VOID_PROD_ENABLED') != 'false' or env.get('VOID_PROD_PREFLIGHT_ENABLED') != 'true':
        raise RuntimeError('Explicit locked setup required')
    if env.get('VOID_PROD_RELEASE_APPROVED') != 'false' or env.get('VOID_PROD_EDGE_RATE_LIMIT_VERIFIED') != 'false':
        raise RuntimeError('Release switches must remain disabled')
    logger = logging.getLogger(__name__)
    def check(name, action):
        try:
            passed = action() is True
        except Exception:
            passed = False
        logger.warning('VOID_PROD_PREFLIGHT %s %s %s',service,name,'PASS' if passed else 'FAIL')
        return passed
    def db():
        if env['VOID_PROD_DATABASE_HOST'] != PRODUCTION_HOST:
            return False
        store = ProductionTransactions(env['VOID_PROD_DATABASE_URL'], service=service, approved_host=PRODUCTION_HOST, staging_hosts=NONPRODUCTION_HOSTS)
        with store.transaction() as conn:
            return conn.execute('SELECT 1').fetchone() == (1,)
    def identity():
        issuer = env['VOID_PROD_CLERK_ISSUER']
        if issuer != ISSUER or env['VOID_PROD_APPROVED_CLERK_ISSUER'] != issuer:
            return False
        pem = base64.b64decode(env['VOID_PROD_CLERK_RSA_PEM_B64'],validate=True)
        ClerkSessionVerifier(issuer=issuer,audience='void-music-api',public_key_pem=pem)
        return check_jwks(issuer,pem)
    def profile():
        if env['VOID_PROD_CLERK_ISSUER'] != ISSUER:
            return False
        owners = json.loads(env['VOID_PROD_OWNER_IDENTITIES_JSON'])
        if type(owners) is not dict or len(owners)!=1:
            return False
        policy = OwnerIdentityPolicy(ISSUER,owners)
        return check_owner_profile(policy,ClerkProfileLookup(env['VOID_PROD_CLERK_SECRET_KEY'],production=True))
    def secret_format():
        pepper = bytes.fromhex(env['VOID_PROD_PEPPER_HEX'])
        if not 32 <= len(pepper) <= 64:
            return False
        if service == 'account':
            return not env.get('VOID_PROD_OWNER_TOTP_SEED') and not env.get('VOID_PROD_OWNER_MFA_SCOPE_HEX')
        if env.get('VOID_PROD_LEASE_PRIVATE_B64') or env.get('VOID_PROD_RELEASE_READ_TOKEN'):
            return False
        seed = base64.b32decode(env['VOID_PROD_OWNER_TOTP_SEED'],casefold=False)
        scope = bytes.fromhex(env['VOID_PROD_OWNER_MFA_SCOPE_HEX'])
        return 20 <= len(seed) <= 64 and len(scope)==32 and len({pepper,seed,scope})==3
    def signing():
        from guardian.production_factory import _public, _pem, STAGE_LEASE
        from guardian.stage_signing import load_signing_pair
        from cryptography.hazmat.primitives import hashes
        from cryptography.hazmat.primitives.asymmetric import ec
        lease_value = env['VOID_PROD_LEASE_PUBLIC_KEY']
        release_value = env['VOID_PROD_RELEASE_PUBLIC_KEY']
        lease, release = _public(lease_value), _public(release_value)
        if len({_pem(lease), _pem(release), _pem(_public(STAGE_LEASE))}) != 3:
            return False
        if service == 'account':
            private = load_signing_pair(env['VOID_PROD_LEASE_PRIVATE_B64'],lease_value)
            challenge = b'VOID production preflight only; not a membership lease'
            sig = private.sign(challenge, ec.ECDSA(hashes.SHA256()))
            lease.verify(sig, challenge, ec.ECDSA(hashes.SHA256()))
        else:
            if env.get('VOID_PROD_LEASE_PRIVATE_B64'):
                return False
        return not env.get('VOID_PROD_RELEASE_PRIVATE_B64')
    results = [check('database_grants',db),check('clerk_jwks',identity),check('owner_profile',profile),check('secret_format',secret_format),check('signing_keys',signing)]
    def release_reader():
        if service == 'business':
            return not env.get('VOID_PROD_RELEASE_READ_TOKEN')
        from guardian.release_asset_store import PrivateReleaseAssets
        reader = PrivateReleaseAssets(env['VOID_PROD_RELEASE_READ_TOKEN'])
        releases = reader._json('/repos/' + reader.REPO + '/releases?per_page=1')
        return isinstance(releases, list)
    results.append(check('release_reader',release_reader))
    def isolation():
        from guardian.production_factory import validate_configuration
        validate_configuration(service, env)
        return True
    results.append(check('full_isolation_configuration',isolation))
    logger.warning('VOID_PROD_PREFLIGHT %s total=%d/%d; routes remain locked',service,sum(results),len(results))
    return all(results)
