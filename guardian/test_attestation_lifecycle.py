import sqlite3
import tempfile
import unittest
from contextlib import contextmanager
from pathlib import Path
from unittest.mock import patch
from dataclasses import replace
from guardian.attestation_lifecycle import DDL, EnrollmentLedger, AttestationDenied


class Store:
    def __init__(self, path):
        self.path = path
        with self.transaction() as db:
            db.executescript(DDL)

    @contextmanager
    def transaction(self):
        db = sqlite3.connect(self.path, isolation_level=None)
        try:
            db.execute('BEGIN IMMEDIATE')
            yield db
            db.commit()
        except BaseException:
            db.rollback()
            raise
        finally:
            db.close()


class LifecycleTests(unittest.TestCase):
    def setUp(self):
        root = tempfile.TemporaryDirectory()
        self.addCleanup(root.cleanup)
        self.store = Store(str(Path(root.name)/'qa.db'))
        self.now = 1000
        self.allowed = True
        self.context = ('a'*32,'user_Test','sess_Test','b'*64)
        self.ledger = EnrollmentLedger(self.store, lambda db,e: self.allowed,
                                       clock=lambda: self.now, limit=1)

    def issue(self):
        return self.ledger.issue(*self.context)

    def complete(self, enrollment):
        return self.ledger.complete(enrollment,b'old',[],b'oldproof',b'newproof',verify_chain=None)

    @patch('guardian.attestation_lifecycle.verify_enrollment', return_value='c'*64)
    def test_single_use_and_persisted_candidate(self, verify):
        enrollment = self.issue()
        self.assertEqual(self.complete(enrollment), 'c'*64)
        with self.assertRaises(AttestationDenied): self.complete(enrollment)
        with self.assertRaises(AttestationDenied): self.issue()
        verify.assert_called_once()
        with self.store.transaction() as db:
            self.assertEqual(db.execute('SELECT proposed FROM attestation_verified_v1').fetchall(), [('c'*64,)])

    @patch('guardian.attestation_lifecycle.verify_enrollment')
    def test_wrong_session_and_expiry_rejected_before_verifier(self, verify):
        enrollment = self.issue()
        with self.assertRaises(AttestationDenied): self.complete(replace(enrollment, session='sess_Other'))
        self.now += 120
        with self.assertRaises(AttestationDenied): self.complete(enrollment)
        verify.assert_not_called()
        self.issue()

    @patch('guardian.attestation_lifecycle.verify_enrollment')
    def test_revocation_during_verification(self, verify):
        enrollment = self.issue()
        def revoked(*args, **kwargs):
            self.allowed = False
            return 'c'*64
        verify.side_effect = revoked
        with self.assertRaises(AttestationDenied): self.complete(enrollment)
        with self.store.transaction() as db:
            self.assertEqual(db.execute('SELECT count(*) FROM attestation_verified_v1').fetchone()[0],0)

    @patch('guardian.attestation_lifecycle.verify_enrollment', side_effect=AttestationDenied('bad chain'))
    def test_failed_verification_does_not_record_candidate(self, verify):
        enrollment = self.issue()
        with self.assertRaises(AttestationDenied): self.complete(enrollment)
        with self.store.transaction() as db:
            self.assertEqual(db.execute('SELECT count(*) FROM attestation_pending_v1').fetchone()[0],1)
            self.assertEqual(db.execute('SELECT count(*) FROM attestation_verified_v1').fetchone()[0],0)

    def test_capacity_and_unauthorized_issue(self):
        self.allowed = False
        with self.assertRaises(AttestationDenied): self.issue()
        self.allowed = True
        self.issue()
        with self.assertRaises(AttestationDenied): self.ledger.issue('d'*32,*self.context[1:])

    @patch('guardian.attestation_lifecycle.verify_enrollment', return_value='c'*64)
    def test_lost_response_recovery_bound_to_original_context(self, verify):
        enrollment = self.issue()
        self.complete(enrollment)
        self.assertEqual(self.ledger.candidate(enrollment), 'c'*64)
        for altered in (replace(enrollment, session='sess_Other'),
                        replace(enrollment, device='d'*64),
                        replace(enrollment, nonce=b'x'*32)):
            with self.assertRaises(AttestationDenied): self.ledger.candidate(altered)
        self.allowed = False
        with self.assertRaises(AttestationDenied): self.ledger.candidate(enrollment)
        verify.assert_called_once()

    @patch('guardian.attestation_lifecycle.verify_enrollment', return_value='c'*64)
    def test_expired_candidate_allows_retry(self, verify):
        enrollment = self.issue()
        self.complete(enrollment)
        self.now += 600
        with self.assertRaises(AttestationDenied): self.ledger.candidate(enrollment)
        fresh = self.issue()
        self.assertNotEqual(fresh.nonce, enrollment.nonce)
        self.assertEqual(self.complete(fresh), 'c'*64)
