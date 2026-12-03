import sqlite3
import unittest
from contextlib import contextmanager
from types import SimpleNamespace
from guardian.production_owner_mfa import OwnerMfa, OwnerMfaDenied


class Store:
    def __init__(self):
        self.db=sqlite3.connect(':memory:')
        self.db.executescript('CREATE TABLE business_session_v2(singleton INT PRIMARY KEY,digest BLOB,issued_at INT,expires_at INT); CREATE TABLE business_login_budget_v2(singleton INT PRIMARY KEY,window_start INT,used INT);')
    @contextmanager
    def transaction(self):
        with self.db: yield self.db


class OwnerMfaTests(unittest.TestCase):
    def setUp(self):
        self.store=Store(); self.addCleanup(self.store.db.close)
        self.now=10000; self.issuer='https://example.com'; self.subject='user_owner'; self.session='sess_one'
        self.policy=SimpleNamespace(issuer=self.issuer,owners={self.subject:'owner@example.com'},authorize=lambda s,p: s.subject if p else None)
        self.mfa=OwnerMfa(self.store,SimpleNamespace(verify=self.jwt),self.policy,lambda _:True,seed=b'a'*20,scope=b'b'*32,clock=lambda:self.now)
    def jwt(self,value):
        if value!='valid': raise OwnerMfaDenied('invalid token')
        return SimpleNamespace(issuer=self.issuer,subject=self.subject,session_id=self.session)
    def code(self): return self.mfa.totp.generate(self.now).decode('ascii')
    def unlock(self): return self.mfa.unlock('valid',self.code())
    def test_success(self): self.assertEqual(self.mfa.verify('valid',self.unlock())[0],self.subject)
    def test_replay(self):
        self.unlock()
        with self.assertRaises(OwnerMfaDenied): self.unlock()
    def test_expiry(self):
        t=self.unlock(); self.now+=300
        with self.assertRaises(OwnerMfaDenied): self.mfa.verify('valid',t)
    def test_wrong_token(self):
        self.unlock()
        with self.assertRaises(OwnerMfaDenied): self.mfa.verify('valid','x'*43)
    def test_other_session(self):
        t=self.unlock();self.session='sess_two'
        with self.assertRaises(OwnerMfaDenied): self.mfa.verify('valid',t)
    def test_nonowner(self):
        self.subject='user_other'
        with self.assertRaises(OwnerMfaDenied):self.unlock()
    def test_invalid_jwt(self):
        with self.assertRaises(OwnerMfaDenied): self.mfa.unlock('bad',self.code())
    def test_attempts_persist(self):
        for _ in range(3):
            with self.assertRaises(OwnerMfaDenied): self.mfa.unlock('valid','bad')
        with self.assertRaises(OwnerMfaDenied): self.unlock()
        self.now+=60; self.unlock()
    def test_replacement(self):
        t=self.unlock();self.now+=30;new=self.unlock()
        with self.assertRaises(OwnerMfaDenied):self.mfa.verify('valid',t)
        self.mfa.verify('valid',new)
    def test_profile_denied(self):
        t=self.unlock();self.mfa.lookup=lambda _:False
        with self.assertRaises(OwnerMfaDenied):self.mfa.verify('valid',t)
    def test_clock_rollback(self):
        t=self.unlock();self.now-=60
        with self.assertRaises(OwnerMfaDenied):self.mfa.verify('valid',t)
    def test_previous_interval(self):
        code=self.code();self.now+=30
        self.mfa.verify('valid',self.mfa.unlock('valid',code))
    def test_future_interval(self):
        code=self.mfa.totp.generate(self.now+30).decode('ascii')
        with self.assertRaises(OwnerMfaDenied):self.mfa.unlock('valid',code)

    def test_lock_preserves_replay_fence(self):
        t=self.unlock()
        self.mfa.lock('valid',t)
        with self.assertRaises(OwnerMfaDenied):self.mfa.verify('valid',t)
        with self.assertRaises(OwnerMfaDenied):self.unlock()
