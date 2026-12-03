"""Offline production DSN preflight. No connection or provisioning."""
import re
from urllib.parse import parse_qsl, unquote, urlsplit

DATABASE = 'void_guardian_v2_prod'
ROLES = {'account': 'guardian_v2_prod_runtime', 'business': 'guardian_v2_prod_business'}
HOST = re.compile(r'ep-[a-z0-9-]+(?:\.[a-z0-9-]+)*\.neon\.tech', re.ASCII)


def connection_options(url, *, service, approved_host, staging_hosts):
    try:
        if service not in ROLES or not isinstance(url, str) or not 1 <= len(url) <= 4096:
            raise ValueError
        if any(ord(c) < 33 or ord(c) == 127 for c in url):
            raise ValueError
        if not isinstance(approved_host, str) or not HOST.fullmatch(approved_host):
            raise ValueError
        if not isinstance(staging_hosts, (tuple, list, set, frozenset)) or not staging_hosts:
            raise ValueError
        if any(not isinstance(h, str) or not HOST.fullmatch(h) for h in staging_hosts):
            raise ValueError
        def endpoint(host):
            return host.split('.', 1)[0].removesuffix('-pooler')
        if endpoint(approved_host) in {endpoint(h) for h in staging_hosts}:
            raise ValueError
        parsed = urlsplit(url)
        if parsed.scheme not in ('postgresql', 'postgres') or '#' in url:
            raise ValueError
        if parsed.hostname != approved_host or parsed.port not in (None, 5432):
            raise ValueError
        if parsed.username != ROLES[service] or parsed.path != '/' + DATABASE:
            raise ValueError
        password = unquote(parsed.password or '', errors='strict')
        if not password or any(ord(c) < 32 or ord(c) == 127 for c in password):
            raise ValueError
        pairs = parse_qsl(parsed.query, strict_parsing=True, max_num_fields=2)
        if len(pairs) != 2 or dict(pairs) != {'sslmode': 'verify-full', 'channel_binding': 'require'}:
            raise ValueError
        return dict(host=approved_host, port=5432, dbname=DATABASE, user=ROLES[service],
                    password=password, sslmode='verify-full', channel_binding='require')
    except (ValueError, UnicodeError, TypeError, KeyError):
        raise ValueError('Approved isolated production database configuration required') from None
