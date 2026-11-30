import unittest
from dataclasses import replace
from guardian.payment_settlement_policy import Quote, Evidence, SettlementDenied, validate_settlement


class SettlementPolicyTests(unittest.TestCase):
    def setUp(self):
        self.q = Quote('a'*32, 'b'*32, 'test-provider', 'test-network', 'TEST',
                       'test-recipient', 399, 12345, 1000, 1300, 6)
        self.e = Evidence(self.q.invoice, self.q.provider, self.q.network, self.q.asset,
                          self.q.recipient, self.q.atomic_units, 'c'*64, 0, 1200, 1320, 6, 'confirmed')
        self.now = 1320

    def test_confirmed_payment_and_immutable_usd_quote(self):
        result = validate_settlement(self.q, self.e, self.now)
        self.assertEqual(result.usd_cents, 399)
        self.assertEqual(result.account, self.q.account)
        self.assertEqual(result.unique_output, ('test-network', 'c'*64, 0))

    def test_invoice_recipient_network_asset_and_provider_mismatch(self):
        for field, value in (('invoice', 'd'*32), ('recipient', 'wrong-address'),
                             ('network', 'other-network'), ('asset', 'OTHER'), ('provider', 'other-provider')):
            with self.subTest(field=field), self.assertRaises(SettlementDenied):
                validate_settlement(self.q, replace(self.e, **{field: value}), self.now)

    def test_wrong_amount_and_noninteger_amount(self):
        for value in (12344, 12346, 12345.0, True):
            with self.subTest(value=value), self.assertRaises(SettlementDenied):
                validate_settlement(self.q, replace(self.e, atomic_units=value), self.now)

    def test_late_payment_and_stale_provider_evidence(self):
        for evidence, now in ((replace(self.e, received_at=1300), self.now),
                              (self.e, 1381), (self.e, 1319), (replace(self.e, received_at=999), self.now)):
            with self.assertRaises(SettlementDenied):
                validate_settlement(self.q, evidence, now)

    def test_unconfirmed_or_reversed_payment(self):
        for evidence in (replace(self.e, confirmations=5), replace(self.e, state='reversed'),
                         replace(self.e, state='pending')):
            with self.assertRaises(SettlementDenied):
                validate_settlement(self.q, evidence, self.now)

    def test_invalid_reference_and_output(self):
        for evidence in (replace(self.e, txid='bad'), replace(self.e, output_index=-1),
                         replace(self.e, output_index=True)):
            with self.assertRaises(SettlementDenied):
                validate_settlement(self.q, evidence, self.now)

    def test_client_dictionary_not_evidence(self):
        with self.assertRaises(SettlementDenied):
            validate_settlement(self.q, vars(self.e), self.now)

    def test_invalid_quotes(self):
        for quote in (replace(self.q, usd_cents=True), replace(self.q, expires_at=9999),
                      replace(self.q, min_confirmations=0), replace(self.q, account='other')):
            with self.assertRaises(SettlementDenied):
                validate_settlement(quote, self.e, self.now)
