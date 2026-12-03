import json
import unittest
from unittest.mock import Mock
from guardian.production_http import wrap, reply


class ProductionHTTPTests(unittest.TestCase):
    def setUp(self):
        self.api=Mock(side_effect=lambda env,start:reply(start,'200 OK',{'api':True}))
        self.download=Mock(side_effect=lambda env,start:reply(start,'200 OK',{'download':True}))
        self.ready=Mock(return_value=True)
        self.auth=Mock(return_value=None)
        self.account=wrap('account',self.api,readiness=self.ready,authorize=self.auth,downloads=self.download)
        self.business=wrap('business',self.api,readiness=self.ready)

    def call(self, app, path, method='POST', **extra):
        start=Mock(); env={'PATH_INFO':path,'REQUEST_METHOD':method};env.update(extra)
        body=json.loads(b''.join(app(env,start)))
        status,headers=start.call_args.args
        self.assertIn(('Cache-Control','no-store'),headers)
        return int(status.split()[0]),body

    def test_account(self):
        self.assertEqual(self.call(self.account,'/v2/execute'),(200,{'api':True}))
        self.auth.assert_called_once();self.api.assert_called_once()

    def test_business(self):
        self.assertEqual(self.call(self.business,'/owner/v2/summary')[0],200)
        self.auth.assert_not_called()

    def test_role_separation(self):
        self.assertEqual(self.call(self.account,'/owner/v2/summary')[0],404)
        self.assertEqual(self.call(self.business,'/v2/execute')[0],404)
        self.api.assert_not_called()

    def test_legacy_routes(self):
        for path in ('/owner/v2/price','/owner/v2/issue'):
            self.assertEqual(self.call(self.business,path)[0],404)
        self.api.assert_not_called()

    def test_unmounted_attestation(self):
        self.assertEqual(self.call(self.account,'/v2/attestation/issue')[0],404)
        self.api.assert_not_called()

    def test_auth_denial(self):
        self.auth.return_value=('401 Unauthorized',{'error':'invalid_session'})
        self.assertEqual(self.call(self.account,'/v2/execute')[0],401)
        self.api.assert_not_called()

    def test_auth_outage(self):
        self.auth.side_effect=RuntimeError('private detail')
        self.assertEqual(self.call(self.account,'/v2/execute'),(503,{'error':'unavailable'}))
        self.api.assert_not_called()

    def test_health(self):
        self.assertEqual(self.call(self.account,'/healthz','GET'),(200,{'status':'ready','mode':'production-account'}))
        self.assertEqual(self.call(self.business,'/healthz','GET')[0],200)

    def test_health_outage(self):
        self.ready.side_effect=RuntimeError('secret')
        self.assertEqual(self.call(self.business,'/healthz','GET'),(503,{'status':'unavailable'}))

    def test_health_not_ready(self):
        self.ready.return_value=False
        self.assertEqual(self.call(self.account,'/healthz','GET')[0],503)

    def test_method(self):
        self.assertEqual(self.call(self.account,'/v2/challenge','GET')[0],405)
        self.assertEqual(self.call(self.account,'/healthz')[0],405)
        self.auth.assert_not_called();self.ready.assert_not_called()

    def test_browser_and_query(self):
        for app in (self.account,self.business):
            for field in ('HTTP_COOKIE','HTTP_ORIGIN'):
                self.assertEqual(self.call(app,'/healthz','GET',**{field:'x'})[0],403)
            self.assertEqual(self.call(app,'/healthz','GET',QUERY_STRING='x=1')[0],404)
        self.ready.assert_not_called()

    def test_download_separation(self):
        self.assertEqual(self.call(self.account,'/v2/releases/1','GET')[0],200)
        self.assertEqual(self.call(self.business,'/v2/releases/1','GET')[0],404)
        self.download.assert_called_once()

    def test_configuration(self):
        with self.assertRaises(ValueError):wrap('account',self.api,readiness=self.ready)
        with self.assertRaises(ValueError):wrap('business',self.api,readiness=self.ready,downloads=self.download)
        with self.assertRaises(ValueError):wrap('other',self.api,readiness=self.ready)
