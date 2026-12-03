import json
import sqlite3
import unittest
from contextlib import contextmanager
from dataclasses import dataclass, replace
from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import ec
from guardian.attested_lease import AttestedLeaseIssuer
from guardian.attestation_policy import SIGNER
from guardian.release_policy import ReleasePolicy
from guardian.membership_rules import MembershipDenied


@dataclass(frozen=True)
class Session:
    issuer:str='https://accounts.example.com'
    subject:str='user_Test'


@dataclass
class Member:
    expires_at:int|None
    state:str
    def status(self,now):
        if self.state!='enabled': return self.state
        return 'expired' if self.expires_at is not None and now>=self.expires_at else 'active'
    def lease_until(self,now,max_seconds):
        if self.status(now)!='active':raise MembershipDenied('inactive')
        return min(now+max_seconds,self.expires_at) if self.expires_at is not None else now+max_seconds


class Store:
    def __init__(self):
        self.db=sqlite3.connect(':memory:');self.now=10000;self.account='a'*32;self.device='b'*64
        self.db.executescript('''CREATE TABLE accounts_v2(id TEXT PRIMARY KEY,device TEXT);
        CREATE TABLE external_identity_v2(identity BLOB PRIMARY KEY,account TEXT);
        CREATE TABLE attested_devices_v1(account TEXT PRIMARY KEY,device TEXT,verified_at INT);
        CREATE TABLE memberships_v2(account TEXT PRIMARY KEY,expires_at INT,state TEXT);
        CREATE TABLE releases_v2(sequence INT PRIMARY KEY,payload BLOB,signature BLOB);''')
        self.db.execute('INSERT INTO accounts_v2 VALUES (?,?)',(self.account,self.device))
        self.db.execute('INSERT INTO external_identity_v2 VALUES (?,?)',(b'i'*32,self.account))
        self.db.execute('INSERT INTO attested_devices_v1 VALUES (?,?,?)',(self.account,self.device,9900))
        self.db.execute('INSERT INTO memberships_v2 VALUES (?,?,?)',(self.account,None,'enabled'));self.db.commit()
    @contextmanager
    def transaction(self):
        with self.db:yield self.db
    def _account(self,v):return v
    def _device(self,v):return v
    def _identity(self,issuer,subject):return b'i'*32 if subject=='user_Test' else b'z'*32
    def _now(self):return self.now
    def _membership(self,db,account):
        row=db.execute('SELECT expires_at,state FROM memberships_v2 WHERE account=?',(account,)).fetchone()
        return Member(*row) if row else None


class AttestedLeaseTests(unittest.TestCase):
    def setUp(self):
        self.store=Store();self.addCleanup(self.store.db.close)
        self.lease,self.release=[ec.generate_private_key(ec.SECP256R1()) for _ in range(2)]
        self.policy=ReleasePolicy(1,80,79,'8.5.0','f'*64,SIGNER,1000,9900,10500)
        self.install(self.policy)
        self.issuer=AttestedLeaseIssuer(self.store,self.lease,self.release.public_key(),max_attestation_age=1000)
    def install(self,policy,sequence=None,signing_key=None):
        payload=policy.canonical();sig=(signing_key or self.release).sign(payload,ec.ECDSA(hashes.SHA256()))
        with self.store.db:self.store.db.execute('INSERT OR REPLACE INTO releases_v2 VALUES (?,?,?)',(policy.sequence if sequence is None else sequence,payload,sig))
    def call(self,**kw):
        args=dict(session=Session(),account=self.store.account,device=self.store.device,version_code=80,signer=SIGNER);args.update(kw);return self.issuer(**args)
    def mutate(self,sql,params=()):
        with self.store.db:self.store.db.execute(sql,params)
    def test_signed_lease(self):
        payload,sig=self.call();self.lease.public_key().verify(sig,payload,ec.ECDSA(hashes.SHA256()));self.assertEqual(json.loads(payload)['expires_at'],10500)
    def test_membership_cap(self):
        self.mutate('UPDATE memberships_v2 SET expires_at=10050');self.assertEqual(json.loads(self.call()[0])['expires_at'],10050)
    def test_attestation_cap(self):
        self.mutate('UPDATE attested_devices_v1 SET verified_at=9050');self.assertEqual(json.loads(self.call()[0])['expires_at'],10050)
    def test_missing_marker(self):
        self.mutate('DELETE FROM attested_devices_v1')
        with self.assertRaises(MembershipDenied):self.call()
    def test_stale_marker(self):
        self.mutate('UPDATE attested_devices_v1 SET verified_at=9000')
        with self.assertRaises(MembershipDenied):self.call()
    def test_future_marker(self):
        self.mutate('UPDATE attested_devices_v1 SET verified_at=10001')
        with self.assertRaises(MembershipDenied):self.call()
    def test_wrong_device(self):
        with self.assertRaises(MembershipDenied):self.call(device='c'*64)
    def test_wrong_identity(self):
        with self.assertRaises(MembershipDenied):self.call(session=Session(subject='user_Other'))
    def test_rebound_device(self):
        self.mutate('UPDATE accounts_v2 SET device=?',('c'*64,))
        with self.assertRaises(MembershipDenied):self.call(device='c'*64)
    def test_inactive(self):
        for state in ('suspended','revoked'):
            self.mutate('UPDATE memberships_v2 SET state=?',(state,))
            with self.assertRaises(MembershipDenied):self.call()
    def test_expired(self):
        self.mutate('UPDATE memberships_v2 SET expires_at=10000')
        with self.assertRaises(MembershipDenied):self.call()
    def test_wrong_signer(self):
        with self.assertRaises(MembershipDenied):self.call(signer='c'*64)
    def test_unsupported_version(self):
        for version in (78,81,True):
            with self.assertRaises(MembershipDenied):self.call(version_code=version)
    def test_no_release(self):
        self.mutate('DELETE FROM releases_v2')
        with self.assertRaises(MembershipDenied):self.call()
    def test_bad_signature(self):
        self.install(self.policy,signing_key=self.lease)
        with self.assertRaises(InvalidSignature):self.call()
    def test_registry_sequence(self):
        self.install(self.policy,sequence=2)
        with self.assertRaises(MembershipDenied):self.call()
    def test_same_keys(self):
        with self.assertRaises(ValueError):AttestedLeaseIssuer(self.store,self.lease,self.lease.public_key(),max_attestation_age=1000)
    def test_age_bounds(self):
        for age in (0,30*86400+1,True):
            with self.assertRaises(ValueError):AttestedLeaseIssuer(self.store,self.lease,self.release.public_key(),max_attestation_age=age)
