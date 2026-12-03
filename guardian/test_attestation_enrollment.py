import sqlite3
import unittest
from contextlib import contextmanager
from dataclasses import dataclass, replace
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import ec
from guardian.attestation_policy import VerifiedAttestation, PACKAGE, SIGNER
from guardian.attestation_enrollment import AttestationEnrollment, fingerprint, enrollment_message


@dataclass(frozen=True)
class Session:
    issuer: str = 'https://accounts.example.com'
    subject: str = 'user_Test'
    session_id: str = 'sess_Test'


class Store:
    pepper = b'x'*32
    def __init__(self, old):
        self.db = sqlite3.connect(':memory:')
        self.db.executescript('''CREATE TABLE accounts_v2(id TEXT PRIMARY KEY,device TEXT UNIQUE);
        CREATE TABLE external_identity_v2(identity BLOB PRIMARY KEY,account TEXT UNIQUE);
        CREATE TABLE memberships_v2(account TEXT PRIMARY KEY,state TEXT);
        CREATE TABLE attestation_challenges_v1(account TEXT PRIMARY KEY,challenge BLOB UNIQUE,identity BLOB,session_digest BLOB,old_device TEXT,issued_at INT,expires_at INT);
        CREATE TABLE attested_devices_v1(account TEXT PRIMARY KEY,device TEXT UNIQUE,verified_at INT);''')
        self.account = 'a'*32
        self.db.execute('INSERT INTO accounts_v2 VALUES (?,?)',(self.account,old))
        self.db.execute('INSERT INTO external_identity_v2 VALUES (?,?)',(b'i'*32,self.account))
        self.db.execute('INSERT INTO memberships_v2 VALUES (?,?)',(self.account,'enabled'))
        self.db.commit()
    @contextmanager
    def transaction(self):
        with self.db: yield self.db
    def _account(self,value):
        if value != self.account: raise ValueError('invalid account')
        return value
    def _identity(self,issuer,subject): return b'i'*32 if subject=='user_Test' else b'z'*32


class EnrollmentTests(unittest.TestCase):
    def setUp(self):
        self.old,self.new = [ec.generate_private_key(ec.SECP256R1()) for _ in range(2)]
        self.old_fp,self.new_fp = map(lambda k:fingerprint(k.public_key()),(self.old,self.new))
        self.store=Store(self.old_fp); self.addCleanup(self.store.db.close)
        self.session=Session(); self.now=10000
        self.service=AttestationEnrollment(self.store,self,lambda chain:self.evidence,clock=lambda:self.now)
        self.challenge=self.service.issue('token',self.store.account,self.old.public_key())
        self.evidence=VerifiedAttestation(self.challenge,self.new_fp,PACKAGE,(SIGNER,),'TRUSTED_ENVIRONMENT','TRUSTED_ENVIRONMENT','VERIFIED',True,10000,10000)
    def verify(self,token):
        if token!='token': raise PermissionError('invalid token')
        return self.session
    def finish(self,**changes):
        msg=enrollment_message(self.challenge,self.store.account,self.session,self.old_fp,self.new_fp)
        args=dict(token='token',account=self.store.account,old_key=self.old.public_key(),new_key=self.new.public_key(),challenge=self.challenge,old_signature=self.old.sign(msg,ec.ECDSA(hashes.SHA256())),new_signature=self.new.sign(msg,ec.ECDSA(hashes.SHA256())),certificate_chain=[b'leaf',b'root'])
        args.update(changes);return self.service.complete(**args)
    def current(self): return self.store.db.execute('SELECT device FROM accounts_v2 WHERE id=?',(self.store.account,)).fetchone()[0]
    def rejected(self,**changes):
        with self.assertRaises(PermissionError): self.finish(**changes)
        self.assertEqual(self.current(),self.old_fp)
        self.assertEqual(self.store.db.execute('SELECT count(*) FROM attested_devices_v1').fetchone()[0],0)
    def test_success_and_replay(self):
        self.assertEqual(self.finish(),self.new_fp)
        self.assertEqual(self.current(),self.new_fp)
        self.assertEqual(self.store.db.execute('SELECT count(*) FROM attestation_challenges_v1').fetchone()[0],0)
        self.assertEqual(self.store.db.execute('SELECT device FROM attested_devices_v1').fetchone()[0],self.new_fp)
        with self.assertRaises(PermissionError):self.finish()
    def test_old_signature(self):self.rejected(old_signature=b'bad')
    def test_new_signature(self):self.rejected(new_signature=b'bad')
    def test_wrong_challenge(self):self.rejected(challenge=b'y'*32)
    def test_wrong_session(self):self.session=replace(self.session,session_id='sess_Other');self.rejected()
    def test_wrong_identity(self):self.session=replace(self.session,subject='user_Other');self.rejected()
    def test_expiry(self):self.now=10120;self.rejected()
    def test_invalid_evidence(self):self.evidence=replace(self.evidence,device_locked=False);self.rejected()
    def test_key_mismatch(self):self.evidence=replace(self.evidence,key_sha256='f'*64);self.rejected()
    def test_suspension(self):
        with self.store.db:self.store.db.execute("UPDATE memberships_v2 SET state='suspended'")
        self.rejected()
    def test_duplicate_challenge(self):
        with self.assertRaises(PermissionError):self.service.issue('token',self.store.account,self.old.public_key())
    def test_chain_limit(self):self.rejected(certificate_chain=[b'x'*16385,b'root'])
    def test_atomic_rollback(self):
        with self.store.db:self.store.db.execute("CREATE TRIGGER fail_record BEFORE INSERT ON attested_devices_v1 BEGIN SELECT RAISE(ABORT,'synthetic failure'); END")
        with self.assertRaises(sqlite3.IntegrityError):self.finish()
        self.assertEqual(self.current(),self.old_fp)
        self.assertEqual(self.store.db.execute('SELECT count(*) FROM attestation_challenges_v1').fetchone()[0],1)
