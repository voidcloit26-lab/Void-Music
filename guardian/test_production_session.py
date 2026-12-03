import unittest
from guardian.production_session import verify_session, SCHEMA
from guardian.production_target import DATABASE, ROLES


class FakeConnection:
    def __init__(self, service='account', changes=None):
        self.rows = [(DATABASE, ROLES[service], ROLES[service]), (False,),
                     (False, False), (False, False, False), (True,), (SCHEMA,)]
        for i, row in (changes or {}).items():
            self.rows[i] = row
        self.calls = []
        self.index = 0

    def execute(self, sql, params=()):
        self.calls.append((sql, params))
        if sql.startswith('SET LOCAL'):
            return None
        row = self.rows[self.index]
        self.index += 1
        class Cursor:
            def fetchone(self):
                return row
        return Cursor()


class ProductionSessionTests(unittest.TestCase):
    def test_account(self):
        c = FakeConnection()
        verify_session(c, 'account')
        self.assertEqual(c.index, 6)
        self.assertIn('pg_temp', c.calls[-2][0])

    def test_business(self):
        c = FakeConnection('business')
        verify_session(c, 'business')
        self.assertIn(ROLES['account'], c.calls[2][1])

    def test_unknown_service(self):
        c = FakeConnection()
        with self.assertRaises(ValueError): verify_session(c, 'unknown')
        self.assertEqual(c.calls, [])

    def test_wrong_database(self):
        self.reject(0, ('void_guardian_v2_stage', ROLES['account'], ROLES['account']))

    def test_wrong_role(self):
        self.reject(0, (DATABASE, ROLES['business'], ROLES['business']))

    def test_set_role(self):
        self.reject(0, (DATABASE, ROLES['account'], 'admin'))

    def test_privileged_role(self):
        self.reject(1, (True,))

    def test_owner_membership(self):
        self.reject(2, (True, False))

    def test_sibling_membership(self):
        self.reject(2, (False, True))

    def test_creation_privileges(self):
        for row in ((True, False, False), (False, True, False), (False, False, True)):
            with self.subTest(row=row): self.reject(3, row)

    def test_schema_owner(self):
        self.reject(4, (False,))

    def test_missing_metadata(self):
        for i in range(6):
            with self.subTest(i=i): self.reject(i, None)

    def test_search_path(self):
        self.reject(5, ('public',))

    def reject(self, index, row):
        c = FakeConnection(changes={index: row})
        with self.assertRaises(PermissionError): verify_session(c, 'account')
        self.assertEqual(c.index, index+1)


if __name__ == '__main__':
    unittest.main()
