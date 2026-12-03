import io
import json
import unittest
from unittest.mock import Mock
from guardian.production_owner_http import wrap_owner_mfa, credential, owner_verifier
from guardian.production_owner_mfa import OwnerMfaDenied
from guardian.business_store import OwnerMfaExpired


class OwnerHttpTests(unittest.TestCase):
    def setUp(self):
        self.mfa=Mock()
        self.mfa.unlock.return_value='x'*43
        self.api=Mock(return_value=[b'{}'])
        self.app=wrap_owner_mfa(self.api,self.mfa)

    def call(self,path='/owner/v2/mfa/unlock',raw=b'{"code":"123456"}',**extra):
        env={'PATH_INFO':path,'REQUEST_METHOD':'POST','HTTP_AUTHORIZATION':'Bearer a.b.c','CONTENT_TYPE':'application/json','CONTENT_LENGTH':str(len(raw)),'wsgi.input':io.BytesIO(raw)}
        env.update(extra);start=Mock()
        body=json.loads(b''.join(self.app(env,start)))
        status,headers=start.call_args.args
        self.assertIn(('Cache-Control','no-store'),headers)
        return int(status.split()[0]),body

    def test_unlock(self):
        self.assertEqual(self.call(),(200,{'owner_session':'x'*43}))
        self.mfa.unlock.assert_called_once_with('a.b.c','123456')

    def test_lock(self):
        self.assertEqual(self.call('/owner/v2/mfa/lock',b'{}',HTTP_X_VOID_OWNER_SESSION='x'*43),(200,{'locked':True}))
        self.mfa.lock.assert_called_once_with('a.b.c','x'*43)

    def test_lock_without_stepup(self):
        self.assertEqual(self.call('/owner/v2/mfa/lock',b'{}')[0],403)
        self.mfa.lock.assert_not_called()

    def test_malformed(self):
        for raw in (b'{"code":"1","code":"2"}',b'{"code":123456}',b'{"code":"1","owner":true}',b'[]'):
            self.assertEqual(self.call(raw=raw)[0],400)
        self.mfa.unlock.assert_not_called()

    def test_browser(self):
        self.assertEqual(self.call(HTTP_COOKIE='x')[0],403)
        self.assertEqual(self.call(HTTP_ORIGIN='x')[0],403)

    def test_wrong_method(self):
        self.assertEqual(self.call(REQUEST_METHOD='GET')[0],405)

    def test_missing_jwt(self):
        self.assertEqual(self.call(HTTP_AUTHORIZATION='')[0],401)

    def test_large_body(self):
        self.assertEqual(self.call(CONTENT_LENGTH='129')[0],413)

    def test_denied(self):
        self.mfa.unlock.side_effect=OwnerMfaDenied('private')
        self.assertEqual(self.call(),(403,{'error':'owner_reverification_required'}))

    def test_outage(self):
        self.mfa.unlock.side_effect=RuntimeError('private')
        self.assertEqual(self.call(),(503,{'error':'unavailable'}))

    def test_other_route_delegated(self):
        self.app({'PATH_INFO':'/owner/v2/summary'},Mock())
        self.api.assert_called_once()

    def test_adapter(self):
        self.assertEqual(credential('a.b.c',{'HTTP_X_VOID_OWNER_SESSION':'x'*43}),('a.b.c','x'*43))
        with self.assertRaises(OwnerMfaExpired):credential('a.b.c',{})

    def test_verifier(self):
        verify=owner_verifier(self.mfa)
        verify(('a.b.c','x'*43))
        self.mfa.verify.assert_called_once_with('a.b.c','x'*43)
        with self.assertRaises(OwnerMfaExpired):verify('a.b.c')
        self.mfa.verify.side_effect=OwnerMfaDenied('private')
        with self.assertRaises(OwnerMfaExpired):verify(('a.b.c','x'*43))
