"""Local signed-token and SQLite integration; never contacts Clerk or Neon."""
import io
import json
import tempfile
import time
import unittest
from pathlib import Path

import jwt
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa

from guardian.business_api_v2 import BusinessAPI
from guardian.business_store import BusinessStore
from guardian.clerk_owner_credential import ClerkOwnerCredential
from guardian.clerk_session import ClerkSessionVerifier
from guardian.membership_rules import MembershipDenied
from guardian.owner_identity_policy import OwnerIdentityPolicy


class OwnerSignedSessionAPITests(unittest.TestCase):
    issuer = 'https://example.clerk.accounts.dev'
    audience = 'void-music-api'

    @classmethod
    def setUpClass(cls):
        cls.key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        cls.other_key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        cls.pem = cls.key.public_key().public_bytes(
            serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo)

    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.now = int(time.time())
        self.profile = {'id':'user_owner','primary_email_address_id':'id_1',
            'email_addresses':[{'id':'id_1','email_address':'owner@gmail.com',
                'verification':{'status':'verified'}}]}
        policy = OwnerIdentityPolicy(self.issuer, {'user_owner':'owner@gmail.com'})
        verifier = ClerkSessionVerifier(issuer=self.issuer, audience=self.audience, public_key_pem=self.pem)
        lookup = lambda subject: self.profile
        write = ClerkOwnerCredential(verifier,policy,lookup,clock=lambda:self.now)
        read = ClerkOwnerCredential(verifier,policy,lookup,clock=lambda:self.now,max_mfa_age=1800)
        self.store = BusinessStore(str(Path(tmp.name)/'qa.sqlite'), b'x'*32, sandbox=True,
            owner_id='user_owner',verify_owner=write,verify_owner_read=read,clock=lambda:self.now)
        self.account,self.recovery = self.store.create_account('a'*64)
        self.api = BusinessAPI(self.store,sandbox=True,clerk_mode=True)

    def token(self, *, key=None, omit=(), **overrides):
        claims = {'iss':self.issuer,'aud':self.audience,'sub':'user_owner','sid':'sess_owner',
                  'iat':self.now,'nbf':self.now-1,'exp':self.now+60,'fva':[0,0]}
        claims.update(overrides)
        for name in omit:
            claims.pop(name,None)
        return jwt.encode(claims,key or self.key,algorithm='RS256')

    def call(self, action, data=None, token=None):
        body=json.dumps(data or {}).encode()
        status=[]
        env={'PATH_INFO':'/owner/v2/'+action,'REQUEST_METHOD':'POST','CONTENT_TYPE':'application/json',
             'CONTENT_LENGTH':str(len(body)),'HTTP_AUTHORIZATION':'Bearer '+(token or self.token()),
             'wsgi.input':io.BytesIO(body)}
        response=b''.join(self.api(env,lambda code,headers:status.append(int(code.split()[0]))))
        return status[0],json.loads(response)

    def test_fresh_owner_uses_real_database(self):
        self.assertEqual(self.call('summary')[0],200)
        self.assertEqual(self.call('price',{'cents':499}),(200,{'cents':499}))
        status, result=self.call('issue',{'account':self.account,'kind':'lifetime'})
        self.assertEqual(status,200)
        self.store.redeem(self.account,'a'*64,result['code'])
        self.assertEqual(self.call('member',{'account':self.account})[1]['status'],'active')
        self.assertNotIn(result['code'],str(self.call('audit')))
        self.assertEqual(self.call('state',{'account':self.account,'state':'suspended'})[0],200)

    def test_read_window_does_not_allow_sensitive_changes(self):
        token=self.token(fva=[6,6])
        for route, body in [('summary',{}),('member',{'account':self.account}),('audit',{})]:
            self.assertEqual(self.call(route,body,token)[0],200)
        for route, body in [('price',{'cents':999}),('issue',{'account':self.account,'kind':'lifetime'}),
                           ('state',{'account':self.account,'state':'revoked'})]:
            self.assertEqual(self.call(route,body,token),(403,{'error':'owner_reverification_required'}))
        self.assertEqual(self.store.price(self.token()),399)
        self.assertEqual(self.store.audit(self.token()),[])
        with self.store.transaction() as db:
            self.assertEqual(db.execute('SELECT count(*) FROM invitations_v2').fetchone()[0],0)
            self.assertEqual(db.execute('SELECT count(*) FROM memberships_v2').fetchone()[0],0)

    def test_read_window_expires(self):
        self.assertEqual(self.call('summary',token=self.token(fva=[28,28]))[0],200)
        self.assertEqual(self.call('summary',token=self.token(fva=[30,30])),
                         (403,{'error':'owner_reverification_required'}))

    def test_invalid_signature_and_issuer_audience(self):
        for token in (self.token(key=self.other_key),self.token(iss='https://wrong.example'),
                      self.token(aud='wrong'),self.token(sub='user_other')):
            with self.subTest(token_kind='invalid'):
                self.assertEqual(self.call('summary',token=token),(403,{'error':'access_denied'}))

    def test_pending_impersonated_or_untrusted_party_rejected(self):
        for changes in ({'sts':'pending'},{'act':{'sub':'user_other'}},{'azp':'https://wrong.example'}):
            with self.subTest(changes=changes):
                self.assertEqual(self.call('summary',token=self.token(**changes))[0],403)

    def test_missing_mfa_and_malformed_fva(self):
        for token in (self.token(omit=('fva',)),self.token(fva=[0,-1]),self.token(fva=[True,0]),
                      self.token(fva=[0]),self.token(fva=[-2,0])):
            self.assertEqual(self.call('summary',token=token),(403,{'error':'access_denied'}))

    def test_expired_signed_token_denied(self):
        token=self.token(iat=self.now-200,nbf=self.now-201,exp=self.now-100)
        self.assertEqual(self.call('summary',token=token),(403,{'error':'access_denied'}))

    def test_owner_profile_still_checked(self):
        self.profile['locked']=True
        self.assertEqual(self.call('summary',token=self.token(fva=[6,6]))[0],403)
        self.profile['locked']=False
        self.profile['email_addresses'][0]['verification']['status']='unverified'
        self.assertEqual(self.call('summary')[0],403)

    def test_recovery_replaces_previous_credential_without_extra_account(self):
        replacement=self.store.recover(self.account,self.recovery,'b'*64)
        self.assertNotEqual(replacement,self.recovery)
        with self.assertRaises(MembershipDenied):
            self.store.recover(self.account,self.recovery,'c'*64)
        with self.store.transaction() as db:
            self.assertEqual(db.execute('SELECT count(*) FROM accounts_v2').fetchone()[0],1)
            self.assertEqual(db.execute('SELECT device FROM accounts_v2').fetchone()[0],'b'*64)


if __name__=='__main__':
    unittest.main()
