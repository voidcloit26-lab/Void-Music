import unittest
from guardian.production_grants import expected, validate, TABLE_PRIVS, COLUMN_PRIVS


class ProductionGrantTests(unittest.TestCase):
    def rows(self, service):
        tables, cols = expected(service)
        return [(k,*v) for k,v in tables.items()], [(*k,*v) for k,v in cols.items()]

    def test_account(self):
        validate('account', *self.rows('account'))

    def test_business(self):
        validate('business', *self.rows('business'))

    def test_wrong_role(self):
        with self.assertRaises(PermissionError): validate('account', *self.rows('business'))

    def test_missing_table(self):
        t,c = self.rows('account')
        with self.assertRaises(PermissionError): validate('account', t[:-1], c)

    def test_extra_table(self):
        t,c = self.rows('account')
        with self.assertRaises(PermissionError): validate('account', t+[('unknown',)+(False,)*8], c)

    def test_duplicate_table(self):
        t,c = self.rows('account')
        with self.assertRaises(PermissionError): validate('account', t+[t[0]], c)

    def test_missing_column(self):
        t,c = self.rows('business')
        with self.assertRaises(PermissionError): validate('business', t, c[:-1])

    def test_non_boolean(self):
        t,c = self.rows('account')
        t[0] = (t[0][0],1,*t[0][2:])
        with self.assertRaises(PermissionError): validate('account',t,c)

    def test_each_table_permission_flip_rejected(self):
        for service in ('account','business'):
            t,c = self.rows(service)
            for i,row in enumerate(t):
                for j in range(1,len(row)):
                    changed=list(row); changed[j]=not changed[j]
                    with self.assertRaises(PermissionError): validate(service,t[:i]+[tuple(changed)]+t[i+1:],c)

    def test_each_column_permission_flip_rejected(self):
        for service in ('account','business'):
            t,c = self.rows(service)
            for i,row in enumerate(c):
                for j in range(2,len(row)):
                    changed=list(row); changed[j]=not changed[j]
                    with self.assertRaises(PermissionError): validate(service,t,c[:i]+[tuple(changed)]+c[i+1:])

    def test_inventory_size(self):
        t,c=self.rows('account')
        self.assertEqual((len(t),len(c),len(TABLE_PRIVS),len(COLUMN_PRIVS)),(22,102,8,4))

    def test_owner_budget_isolation(self):
        for service in ('account','business'):
            tables,cols=expected(service)
            want=(True,True,True,False,False,False,False,False) if service=='business' else (False,)*8
            self.assertEqual(tables['owner_request_budget_v2'],want)
            for column in ('singleton','window_start','used'):
                self.assertEqual(cols[('owner_request_budget_v2',column)],(True,True,True,False) if service=='business' else (False,)*4)
        self.assertEqual(expected('business')[0]['request_budget_v2'],(False,)*8)
