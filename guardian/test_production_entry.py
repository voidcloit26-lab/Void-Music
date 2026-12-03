import json
import os
import unittest
from unittest.mock import Mock, patch
from guardian.production_entry import create_account_entry, create_business_entry


class ProductionEntryTests(unittest.TestCase):
    def call(self, app, path, method='GET', **extra):
        env={'PATH_INFO':path,'REQUEST_METHOD':method}
        env.update(extra);start=Mock()
        body=json.loads(b''.join(app(env,start)))
        status,headers=start.call_args.args
        self.assertIn(('Cache-Control','no-store'),headers)
        return int(status.split()[0]),body

    def test_liveness_not_readiness(self):
        with patch.dict(os.environ,{'VOID_PROD_ENABLED':'false'}):
            for factory in (create_account_entry,create_business_entry):
                app=factory()
                self.assertEqual(self.call(app,'/livez'),(200,{'status':'alive'}))
                self.assertEqual(self.call(app,'/healthz'),(503,{'status':'configuration_required'}))

    def test_closed_routes(self):
        with patch.dict(os.environ,{'VOID_PROD_ENABLED':'false'}):
            for factory in (create_account_entry,create_business_entry):
                for path in ('/v2/challenge','/v2/execute','/owner/v2/summary','/owner/v2/mfa/unlock'):
                    self.assertEqual(self.call(factory(),path,'POST')[0],404)

    def test_wrong_method(self):
        with patch.dict(os.environ,{'VOID_PROD_ENABLED':'false'}):
            app=create_account_entry()
            self.assertEqual(self.call(app,'/livez','POST')[0],405)
            self.assertEqual(self.call(app,'/healthz','POST')[0],405)

    def test_query_not_allowed(self):
        with patch.dict(os.environ,{'VOID_PROD_ENABLED':'false'}):
            self.assertEqual(self.call(create_business_entry(),'/livez',QUERY_STRING='secret=x')[0],404)

    def test_invalid_flag(self):
        with patch.dict(os.environ,{'VOID_PROD_ENABLED':'yes'}):
            with self.assertRaises(RuntimeError):create_account_entry()
