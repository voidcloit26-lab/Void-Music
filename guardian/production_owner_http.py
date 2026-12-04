"""Production owner step-up HTTP boundary; mounted only on business service."""
import json
import re
from guardian.business_api_v2 import BusinessAPI, unique, invalid_constant
from guardian.business_store import BusinessDenied, OwnerMfaExpired
from guardian.clerk_session import SessionDenied
from guardian.production_http import reply
from guardian.production_owner_mfa import OwnerMfaDenied


def credential(jwt, env):
    token = env.get('HTTP_X_VOID_OWNER_SESSION', '')
    if not isinstance(token, str) or not re.fullmatch(r'[A-Za-z0-9_-]{43}', token):
        raise OwnerMfaExpired('Owner verification required')
    return jwt, token


def owner_verifier(mfa):
    def verify(value):
        if type(value) is not tuple or len(value) != 2:
            raise OwnerMfaExpired('Owner verification required')
        try:
            return mfa.verify(*value)
        except OwnerMfaDenied:
            raise OwnerMfaExpired('Owner verification required') from None
    return verify


def wrap_owner_mfa(api, mfa, *, take):
    # Share the existing business route budget, including malformed MFA attempts.
    # Do not reach Clerk/profile lookup or the database after budget exhaustion.
    if not callable(take):
        raise ValueError('Owner request budget required')
    def application(env, start):
        path = env.get('PATH_INFO', '')
        if path not in ('/owner/v2/mfa/unlock', '/owner/v2/mfa/lock'):
            return api(env, start)
        def respond(status, value): return reply(start, status, value)
        if env.get('QUERY_STRING') or env.get('HTTP_ORIGIN') or env.get('HTTP_COOKIE'):
            return respond('403 Forbidden', {'error':'access_denied'})
        if env.get('REQUEST_METHOD') != 'POST':
            return respond('405 Method Not Allowed', {'error':'method_not_allowed'})
        try:
            allowed = take()
        except Exception:
            return respond('503 Service Unavailable', {'error':'unavailable'})
        if allowed is not True:
            return BusinessAPI._reply(start, '429 Too Many Requests', {'error':'retry_later'})
        auth = env.get('HTTP_AUTHORIZATION', '')
        if not isinstance(auth, str) or len(auth)>8199 or not re.fullmatch(r'Bearer [A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+', auth):
            return respond('401 Unauthorized', {'error':'owner_auth_required'})
        if env.get('CONTENT_TYPE','').split(';',1)[0].strip().lower() != 'application/json':
            return respond('415 Unsupported Media Type', {'error':'invalid_request'})
        try:
            length = int(env.get('CONTENT_LENGTH',''))
            if not 0 < length <= 128:
                return respond('413 Payload Too Large', {'error':'invalid_request'})
            raw = env['wsgi.input'].read(length)
            if len(raw) != length:
                raise ValueError('truncated request')
            data = json.loads(raw.decode('utf-8'), object_pairs_hook=unique, parse_constant=invalid_constant)
            if type(data) is not dict:
                raise ValueError('invalid request')
            if path.endswith('/unlock'):
                if set(data) != {'code'} or type(data['code']) is not str:
                    raise ValueError('invalid request')
                token = mfa.unlock(auth[7:], data['code'])
                return respond('200 OK', {'owner_session':token})
            if data:
                raise ValueError('invalid request')
            mfa.lock(*credential(auth[7:], env))
            return respond('200 OK', {'locked':True})
        except (OwnerMfaDenied, BusinessDenied, SessionDenied):
            return respond('403 Forbidden', {'error':'owner_reverification_required'})
        except (ValueError, TypeError, UnicodeError, RecursionError):
            return respond('400 Bad Request', {'error':'invalid_request'})
        except Exception:
            return respond('503 Service Unavailable', {'error':'unavailable'})
    return application
