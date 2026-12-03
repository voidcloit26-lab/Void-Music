"""Offline production identity trust separation. No credential or network I/O."""
from urllib.parse import urlsplit
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec, rsa


def _issuer(value):
    if not isinstance(value, str) or not value.isascii() or any(ord(c) <= 32 or ord(c) == 127 for c in value):
        raise ValueError
    u = urlsplit(value)
    if u.scheme != 'https' or not u.hostname or u.netloc != u.hostname or u.path or u.query or u.fragment or '.' not in u.hostname or value != 'https://' + u.hostname:
        raise ValueError
    return u.hostname


def _key(value, kind):
    if not isinstance(value, bytes) or not 1 <= len(value) <= 8192:
        raise ValueError
    key = serialization.load_pem_public_key(value)
    if kind == 'rsa':
        if not isinstance(key, rsa.RSAPublicKey) or key.key_size < 2048:
            raise ValueError
    elif not isinstance(key, ec.EllipticCurvePublicKey) or not isinstance(key.curve, ec.SECP256R1):
        raise ValueError
    return key.public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)


def validate_identity(*, issuer, approved_issuer, clerk_public, lease_public, release_public,
                      staging_issuers, staging_clerk_keys, staging_signing_keys):
    """Validate independently inventoried public trust anchors before startup.

    Does not authenticate a Clerk tenant or prove ownership of private keys.
    The inventory must include all active and still-trusted staging keys.
    """
    try:
        for group in (staging_issuers, staging_clerk_keys, staging_signing_keys):
            if not isinstance(group, (list, tuple)) or not group:
                raise ValueError
        host = _issuer(issuer)
        if host != _issuer(approved_issuer) or host in {_issuer(x) for x in staging_issuers}:
            raise ValueError
        clerk = _key(clerk_public, 'rsa')
        lease = _key(lease_public, 'ec')
        release = _key(release_public, 'ec')
        old_clerk = {_key(x, 'rsa') for x in staging_clerk_keys}
        old_signing = {_key(x, 'ec') for x in staging_signing_keys}
        if clerk in old_clerk or lease == release or lease in old_signing or release in old_signing:
            raise ValueError
    except (TypeError, ValueError, UnicodeError) as exc:
        raise ValueError('Independent production identity trust required') from None
