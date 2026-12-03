from dataclasses import replace
import unittest
from guardian.migration_reconcile import AccountSnapshot, reconcile


class MigrationReconcileTests(unittest.TestCase):
    annual = AccountSnapshot('a'*32, 'annual', 'enabled', 200, 2, 'b'*64, 'c'*64)
    lifetime = AccountSnapshot('d'*32, 'lifetime', 'enabled', None, None, None, 'e'*64)

    def test_match_order_independent(self):
        self.assertTrue(reconcile([self.annual, self.lifetime], [self.lifetime, self.annual])['matched'])

    def test_missing(self):
        self.assertEqual(reconcile([self.annual], [])['missing'], 1)

    def test_unexpected(self):
        self.assertFalse(reconcile([], [self.annual])['matched'])

    def test_expiry_changed(self):
        self.assertEqual(reconcile([self.annual], [replace(self.annual, expiry=201)])['membership'], 1)

    def test_revocation_changed(self):
        revoked = replace(self.annual, state='revoked')
        self.assertFalse(reconcile([revoked], [self.annual])['matched'])

    def test_suspension_changed(self):
        self.assertFalse(reconcile([replace(self.annual, state='suspended')], [self.annual])['matched'])

    def test_lifetime_changed(self):
        self.assertFalse(reconcile([self.lifetime], [replace(self.lifetime, kind='annual', expiry=200)])['matched'])

    def test_library_revision(self):
        self.assertEqual(reconcile([self.annual], [replace(self.annual, library_revision=1)])['library'], 1)

    def test_library_hash(self):
        self.assertFalse(reconcile([self.annual], [replace(self.annual, library_digest='f'*64)])['matched'])

    def test_history_hash(self):
        self.assertEqual(reconcile([self.annual], [replace(self.annual, history_digest='f'*64)])['history'], 1)

    def test_duplicates(self):
        for source, target in (([self.annual]*2, []), ([], [self.annual]*2)):
            with self.assertRaises(ValueError): reconcile(source, target)

    def test_invalid_rows(self):
        for row in (replace(self.annual, expiry=True), replace(self.lifetime, expiry=200),
                    replace(self.annual, kind=None), replace(self.annual, library_digest=None),
                    replace(self.annual, account='secret'), replace(self.annual, history_digest='bad')):
            with self.subTest(row=row), self.assertRaisesRegex(ValueError, '^Invalid or duplicate migration snapshot$'):
                reconcile([row], [])

    def test_unactivated(self):
        row = replace(self.annual, kind=None, state=None, expiry=None)
        self.assertTrue(reconcile([row], [row])['matched'])
        self.assertFalse(reconcile([row], [self.annual])['matched'])

    def test_no_identifiers_in_report(self):
        self.assertNotIn(self.annual.account, str(reconcile([self.annual], [])))
