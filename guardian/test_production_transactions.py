import unittest
from unittest.mock import Mock, patch
from guardian.production_transactions import ProductionTransactions, LOCK


class ProductionTransactionTests(unittest.TestCase):
    def setUp(self):
        self.conn = Mock()
        self.ctx = Mock()
        self.ctx.__enter__ = Mock(return_value=self.conn)
        self.ctx.__exit__ = Mock(return_value=False)
        self.tx = Mock()
        self.tx.__enter__ = Mock(return_value=None)
        self.tx.__exit__ = Mock(return_value=False)
        self.conn.transaction.return_value = self.tx
        self.connect = Mock(return_value=self.ctx)
        self.options = {'host':'ep-prod.example.neon.tech','user':'guardian_v2_prod_runtime','dbname':'void_guardian_v2_prod','password':'synthetic','sslmode':'verify-full','channel_binding':'require'}
        for name, value in [('connection_options',self.options),('verify_session',None),('verify_grants',None)]:
            p=patch('guardian.production_transactions.'+name, return_value=value)
            setattr(self,name,p.start());self.addCleanup(p.stop)

    def store(self):
        return ProductionTransactions('synthetic',service='account',approved_host='ep-prod.example.neon.tech',staging_hosts=['ep-stage.example.neon.tech'],connector=self.connect)

    def test_startup(self):
        self.store()
        self.verify_session.assert_called_once_with(self.conn,'account')
        self.verify_grants.assert_called_once_with(self.conn,'account')
        self.conn.execute.assert_any_call('SELECT pg_advisory_xact_lock(%s)',(LOCK,))
        self.assertEqual(self.connect.call_args.kwargs['sslmode'],'verify-full')
        self.assertEqual(self.connect.call_args.kwargs['channel_binding'],'require')

    def test_failed_identity_no_lock_or_grant_check(self):
        self.verify_session.side_effect=PermissionError('wrong target')
        with self.assertRaises(PermissionError): self.store()
        self.verify_grants.assert_not_called()
        self.assertNotIn('SELECT pg_advisory_xact_lock(%s)',[c.args[0] for c in self.conn.execute.call_args_list])
        self.assertIs(self.tx.__exit__.call_args.args[0],PermissionError)

    def test_failed_grants_abort_startup(self):
        self.verify_grants.side_effect=PermissionError('wrong grants')
        with self.assertRaises(PermissionError): self.store()
        self.assertIs(self.tx.__exit__.call_args.args[0],PermissionError)

    def test_transaction_rechecks_identity(self):
        s=self.store()
        with s.transaction() as db: db.execute('SELECT id FROM accounts_v2 WHERE id=?',('synthetic',))
        self.assertEqual(self.verify_session.call_count,2)
        self.conn.execute.assert_called_with('SELECT id FROM accounts_v2 WHERE id=%s',('synthetic',))

    def test_stale_connection_never_yields(self):
        s=self.store();self.verify_session.side_effect=PermissionError('wrong target')
        with self.assertRaises(PermissionError):
            with s.transaction(): self.fail('unsafe transaction yielded')

    def test_failed_configuration_no_connection(self):
        self.connection_options.side_effect=ValueError('bad config')
        with self.assertRaises(ValueError): self.store()
        self.connect.assert_not_called()

    def test_application_exception_rolls_back(self):
        s=self.store()
        with self.assertRaises(RuntimeError):
            with s.transaction(): raise RuntimeError('synthetic failure')
        self.assertIs(self.tx.__exit__.call_args.args[0],RuntimeError)
