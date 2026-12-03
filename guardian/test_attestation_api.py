import base64
import io
import json
import unittest
from unittest.mock import Mock
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec
from guardian.attestation_api import AttestationAPI, MAX_BODY
from guardian.attestation_enrollment import EnrollmentDenied
from guardian.clerk_session import SessionDenied


def b64(data): return base64.urlsafe_b64encode(data).rstrip(b'=').decode('ascii')
def public(): return b64(ec.generate_private_key(ec.SECP256R1()).public_key().public_bytes(serialization.Encoding.DER,serialization.PublicFormat.SubjectPublicKeyInfo))


class AttestationAPITests(unittest.TestCase):
    def setUp(self):
        self.enroll=Mock(); self.enroll.issue.return_value=b'x'*32; self.enroll.complete.return_value='a'*64
        self.auth=Mock(return_value=None); self.budget=Mock(); self.budget.take.return_value=True
        self.app=AttestationAPI(self.enroll,authorize=self.auth,budget=self.budget)
        self.issue={'account':'a'*32,'old_public_key':public()}
        self.complete={**self.issue,'new_public_key':public(),'challenge':b64(b'x'*32),'old_signature':b64(b'a'*70),'new_signature':b64(b'b'*70),'certificate_chain':['bGVhZg==','cm9vdA==']}
    def call(self, path='/v2/attestation/issue', data=None, raw=None, **changes):
        if raw is None: raw=json.dumps(self.issue if data is None else data).encode()
        env={'PATH_INFO':path,'QUERY_STRING':'','REQUEST_METHOD':'POST','HTTP_AUTHORIZATION':'Bearer a.b.c','CONTENT_TYPE':'application/json','CONTENT_LENGTH':str(len(raw)),'wsgi.input':io.BytesIO(raw)}
        env.update(changes); start=Mock()
        result=json.loads(b''.join(self.app(env,start)))
        status,headers=start.call_args.args
        self.assertIn(('Cache-Control','no-store'),headers)
        return int(status.split()[0]),result
    def test_issue(self):
        self.assertEqual(self.call(),(200,{'challenge':b64(b'x'*32),'expires_in':120}))
        self.enroll.issue.assert_called_once()
    def test_complete(self):
        self.assertEqual(self.call('/v2/attestation/complete',self.complete),(200,{'device':'a'*64,'enrolled':True}))
        self.assertEqual(self.enroll.complete.call_args.args[-1],[b'leaf',b'root'])
    def test_no_browser(self):
        for field in ('HTTP_COOKIE','HTTP_ORIGIN'):
            self.assertEqual(self.call(**{field:'x'})[0],403)
        self.enroll.issue.assert_not_called()
    def test_missing_token(self): self.assertEqual(self.call(HTTP_AUTHORIZATION='')[0],401)
    def test_wrong_method(self): self.assertEqual(self.call(REQUEST_METHOD='GET')[0],405)
    def test_query(self): self.assertEqual(self.call(QUERY_STRING='x=1')[0],404)
    def test_wrong_route(self): self.assertEqual(self.call('/v2/lease')[0],404)
    def test_content_type(self): self.assertEqual(self.call(CONTENT_TYPE='text/plain')[0],415)
    def test_length(self):
        self.assertEqual(self.call(CONTENT_LENGTH='bad')[0],411)
        self.assertEqual(self.call(CONTENT_LENGTH=str(MAX_BODY+1))[0],413)
    def test_truncated(self): self.assertEqual(self.call(CONTENT_LENGTH='9999')[0],400)
    def test_duplicate_json(self): self.assertEqual(self.call(raw=b'{"account":"a","account":"b"}')[0],400)
    def test_extra_fields(self): self.assertEqual(self.call(data={**self.issue,'verified':True})[0],400)
    def test_invalid_chain(self):
        for chain in ([],['bad!','cm9vdA=='],['bGVhZg','cm9vdA=='],['A'*21849,'cm9vdA==']):
            self.assertEqual(self.call('/v2/attestation/complete',{**self.complete,'certificate_chain':chain})[0],400)
        self.enroll.complete.assert_not_called()
    def test_budget(self):
        self.budget.take.return_value=False
        self.assertEqual(self.call()[0],429);self.auth.assert_not_called();self.enroll.issue.assert_not_called()
    def test_authorization(self):
        self.auth.return_value=('401 Unauthorized',{'error':'invalid_session'})
        self.assertEqual(self.call()[0],401);self.enroll.issue.assert_not_called()
    def test_enrollment_denied(self):
        self.enroll.issue.side_effect=EnrollmentDenied('private detail')
        self.assertEqual(self.call(),(403,{'error':'access_denied'}))
    def test_session_denied(self):
        self.enroll.issue.side_effect=SessionDenied('private detail')
        self.assertEqual(self.call(),(401,{'error':'invalid_session'}))
    def test_outage(self):
        self.enroll.issue.side_effect=RuntimeError('secret detail')
        self.assertEqual(self.call(),(503,{'error':'unavailable'}))
