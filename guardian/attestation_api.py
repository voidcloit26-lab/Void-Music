"""Unmounted JSON adapter for verified device re-enrollment.

Caller must supply a trusted session/chain verifier and shared request budget.
No certificate evidence is accepted as verified merely because it is JSON.
"""
import base64
import binascii
import json
import re

from guardian.attestation_enrollment import EnrollmentDenied
from guardian.device_protocol import read_device_key, unb64
from guardian.access_store import AccessDenied
from guardian.clerk_session import SessionDenied
from guardian.membership_rules import MembershipDenied

ROUTES = {
    '/v2/attestation/issue': {'account','old_public_key'},
    '/v2/attestation/complete': {'account','old_public_key','new_public_key','challenge','old_signature','new_signature','certificate_chain'},
}
MAX_BODY = 96 * 1024


def _unique(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError('Duplicate JSON key')
        result[key] = value
    return result


def _reject_constant(_):
    raise ValueError('Invalid JSON constant')


def _certificates(value):
    if type(value) is not list or not 2 <= len(value) <= 8:
        raise ValueError('Invalid certificate chain')
    result = []
    for entry in value:
        if type(entry) is not str or not 1 <= len(entry) <= 21848:
            raise ValueError('Invalid certificate evidence')
        cert = base64.b64decode(entry, validate=True)
        if not 1 <= len(cert) <= 16384 or base64.b64encode(cert).decode('ascii') != entry:
            raise ValueError('Invalid certificate evidence')
        result.append(cert)
    if sum(map(len,result)) > 65536:
        raise ValueError('Certificate evidence too large')
    return result


class AttestationAPI:
    def __init__(self, enrollment, *, authorize, budget):
        if not callable(authorize) or not callable(getattr(budget,'take',None)):
            raise ValueError('Shared authorization and budget required')
        self.enrollment, self.authorize, self.budget = enrollment, authorize, budget

    @staticmethod
    def reply(start, status, value):
        body = json.dumps(value,separators=(',',':'),ensure_ascii=True).encode('ascii')
        headers = [('Content-Type','application/json'),('Cache-Control','no-store'),('X-Content-Type-Options','nosniff'),('Content-Length',str(len(body)))]
        if status.startswith('429'):
            headers.append(('Retry-After','60'))
        start(status,headers)
        return [body]

    def __call__(self, env, start):
        def reply(status, value): return self.reply(start,status,value)
        path = env.get('PATH_INFO','')
        if path not in ROUTES or env.get('QUERY_STRING'):
            return reply('404 Not Found',{'error':'not_found'})
        if env.get('REQUEST_METHOD') != 'POST':
            return reply('405 Method Not Allowed',{'error':'method_not_allowed'})
        if env.get('HTTP_ORIGIN') or env.get('HTTP_COOKIE'):
            return reply('403 Forbidden',{'error':'access_denied'})
        auth = env.get('HTTP_AUTHORIZATION','')
        if not isinstance(auth,str) or len(auth)>8199 or not re.fullmatch(r'Bearer [A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+',auth):
            return reply('401 Unauthorized',{'error':'invalid_session'})
        content_type = env.get('CONTENT_TYPE','')
        if not isinstance(content_type,str) or content_type.split(';',1)[0].strip().lower() != 'application/json':
            return reply('415 Unsupported Media Type',{'error':'invalid_request'})
        try:
            length = int(env.get('CONTENT_LENGTH',''))
        except (TypeError,ValueError):
            return reply('411 Length Required',{'error':'invalid_request'})
        if not 0 < length <= MAX_BODY:
            return reply('413 Payload Too Large',{'error':'invalid_request'})
        try:
            if not self.budget.take():
                return reply('429 Too Many Requests',{'error':'retry_later'})
            denied = self.authorize(env)
            if denied is not None:
                return reply(*denied)
            raw = env['wsgi.input'].read(length)
            if len(raw)!=length:
                raise ValueError('Truncated request')
            data = json.loads(raw.decode('utf-8'),object_pairs_hook=_unique,parse_constant=_reject_constant)
            if type(data) is not dict or set(data)!=ROUTES[path] or not isinstance(data['account'],str) or not re.fullmatch(r'[a-f0-9]{32}',data['account']):
                raise ValueError('Invalid enrollment request')
            old_key,_ = read_device_key(data['old_public_key'])
            token = auth[7:]
            if path.endswith('/issue'):
                challenge = self.enrollment.issue(token,data['account'],old_key)
                return reply('200 OK',{'challenge':base64.urlsafe_b64encode(challenge).rstrip(b'=').decode('ascii'),'expires_in':120})
            new_key,_ = read_device_key(data['new_public_key'])
            device = self.enrollment.complete(token,data['account'],old_key,new_key,unb64(data['challenge'],43),unb64(data['old_signature'],108),unb64(data['new_signature'],108),_certificates(data['certificate_chain']))
            return reply('200 OK',{'device':device,'enrolled':True})
        except SessionDenied:
            return reply('401 Unauthorized',{'error':'invalid_session'})
        except (EnrollmentDenied,MembershipDenied,AccessDenied,PermissionError):
            return reply('403 Forbidden',{'error':'access_denied'})
        except (ValueError,TypeError,UnicodeError,RecursionError,binascii.Error):
            return reply('400 Bad Request',{'error':'invalid_request'})
        except Exception:
            return reply('503 Service Unavailable',{'error':'unavailable'})
