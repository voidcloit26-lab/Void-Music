import tempfile
import unittest
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
from guardian.activation_codes_v2 import ActivationCodes, DDL
from guardian.account_protocol_v2 import LinkedCloudStore
from guardian.business_store import BusinessDenied
from guardian.membership_rules import MembershipDenied, annual_end

class Store(LinkedCloudStore):
    def _owner(self,credential,*,read_only=False):
        if credential!="owner-test": raise BusinessDenied("denied")
        return "owner"
    def _audit(self,db,*fields):
        db.execute("INSERT INTO test_audit VALUES (?)", (fields[1],))

class ActivationTests(unittest.TestCase):
    issuer="https://example.clerk.accounts.dev"
    def setUp(self):
        temp=tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.now=1800000000
        self.store=Store(str(Path(temp.name)/"qa.sqlite"),b"x"*32,issuer=self.issuer,clock=lambda:self.now)
        with self.store.transaction() as db:
            db.execute(DDL)
            db.execute("CREATE TABLE test_audit(action TEXT)")
        self.codes=ActivationCodes(self.store)
    def issue(self,kind="lifetime",**kw):
        return self.codes.issue("owner-test",kind,**kw)[0]
    def register(self,code,subject="user_first",device="a"*64):
        return self.codes.register(self.issuer,subject,device,code)
    def test_first_use_and_replay(self):
        code=self.issue()
        a,r,m=self.register(code)
        self.assertEqual(m.kind,"lifetime")
        self.assertEqual(self.store.resolve(self.issuer,"user_first","a"*64),a)
        self.assertEqual(len(r),43)
        with self.assertRaises(MembershipDenied): self.register(code,"user_other","b"*64)
    def test_failed_registration_rolls_back(self):
        with self.assertRaises(MembershipDenied): self.register("x"*43)
        self.assertEqual(self.register(self.issue())[2].kind,"lifetime")
    def test_subject_binding(self):
        code=self.issue(subject="user_first")
        with self.assertRaises(MembershipDenied): self.register(code,"user_other","b"*64)
        self.register(code)
    def test_annual_renewal(self):
        a,_,m=self.register(self.issue("annual"))
        code=self.issue("renewal")
        self.now+=100
        new=self.codes.redeem(self.issuer,"user_first","a"*64,code)
        self.assertEqual(new.expires_at,annual_end(m.expires_at))
        self.now=new.expires_at+100
        later=self.codes.redeem(self.issuer,"user_first","a"*64,self.issue("renewal"))
        self.assertEqual(later.expires_at,annual_end(self.now))
        self.assertEqual(self.store.resolve(self.issuer,"user_first","a"*64),a)
    def test_cancel_and_expiry(self):
        code=self.issue(ttl=1)
        self.now+=1
        with self.assertRaises(MembershipDenied): self.register(code)
        new=self.issue(ttl=None)
        code_id=self.store._digest("activation-v2",new).hex()
        self.assertTrue(self.codes.cancel("owner-test",code_id))
        self.assertFalse(self.codes.cancel("owner-test",code_id))
        with self.assertRaises(MembershipDenied): self.register(new)
    def test_bulk_cancel_preserves_claimed_membership_and_is_idempotent(self):
        used=self.issue()
        account,_,_=self.register(used)
        live=self.issue()
        expired=self.issue(ttl=1)
        self.now+=1
        ids=[self.store._digest("activation-v2",v).hex() for v in (used,live,expired)]
        self.assertEqual(self.codes.cancel_many("owner-test",ids),{"changed":1,"unchanged":2})
        self.assertEqual(self.codes.cancel_many("owner-test",ids),{"changed":0,"unchanged":3})
        self.assertEqual(self.store.membership(account,"a"*64).kind,"lifetime")
        with self.assertRaises(MembershipDenied):
            self.register(live,"user_other","b"*64)

    def test_bulk_cancel_validates_every_id_before_write(self):
        code=self.issue()
        id=self.store._digest("activation-v2",code).hex()
        for bad in ([],[id,id],[id,"invalid"],[id]*41,id):
            with self.assertRaises(ValueError):
                self.codes.cancel_many("owner-test",bad)
        with self.assertRaises(BusinessDenied):
            self.codes.cancel_many("member",[id])
        self.register(code)

    def test_bulk_collective_preserves_previous_claim(self):
        self.enable_collective()
        code=self.issue("annual",claim_limit=3)
        account,_,member=self.register(code)
        id=self.store._digest("activation-v2",code).hex()
        self.assertEqual(self.codes.cancel_many("owner-test",[id]),{"changed":1,"unchanged":0})
        self.assertEqual(self.store.membership(account,"a"*64),member)
        with self.assertRaises(MembershipDenied):
            self.register(code,"user_other","b"*64)
        self.assertEqual(self.codes.history("owner-test",account)["total_claims"],1)

    def test_bulk_cancellation_rolls_back_on_audit_failure(self):
        codes=self.codes.issue("owner-test","lifetime",count=2)
        ids=[self.store._digest("activation-v2",value).hex() for value in codes]
        original=self.store._audit
        def fail(db,*fields):
            original(db,*fields)
            raise RuntimeError("simulated audit failure")
        self.store._audit=fail
        try:
            with self.assertRaises(RuntimeError):
                self.codes.cancel_many("owner-test",ids)
        finally:
            self.store._audit=original
        self.assertEqual(self.codes.cancel_many("owner-test",ids),{"changed":2,"unchanged":0})

    def test_normal_user_cannot_issue(self):
        with self.assertRaises(BusinessDenied): self.codes.issue("member","annual")
        with self.assertRaises(BusinessDenied): self.codes.list("member")
        with self.assertRaises(BusinessDenied): self.codes.cancel("member","a"*64)
    def test_concurrent_first_use(self):
        code=self.issue()
        def attempt(i):
            try:
                self.register(code,"user_test"+str(i),format(i+1,"064x"))
                return True
            except MembershipDenied:
                return False
        with ThreadPoolExecutor(max_workers=4) as pool:
            self.assertEqual(sum(pool.map(attempt,range(6))),1)
    def test_renewal_cannot_create_account(self):
        with self.assertRaises(MembershipDenied): self.register(self.issue("renewal"))
        self.register(self.issue("annual"))
    def test_suspended_cannot_renew(self):
        a,_,_=self.register(self.issue("annual"))
        self.store.set_state(a,"suspended")
        with self.assertRaises(MembershipDenied):
            self.codes.redeem(self.issuer,"user_first","a"*64,self.issue("renewal"))
    def test_batch_and_no_raw_code(self):
        codes=self.codes.issue("owner-test","trial",days=7,count=5)
        self.assertEqual(len(set(codes)),5)
        rows=self.codes.list("owner-test")
        self.assertEqual(len(rows),5)
        self.assertFalse(any(code in str(rows) for code in codes))

    def enable_collective(self):
        from guardian.collective_codes_v3 import DDL, REDEMPTIONS_DDL, INDEX_DDL
        with self.store.transaction() as db:
            for sql in (DDL, REDEMPTIONS_DDL, INDEX_DDL):
                db.execute(sql)
        self.codes.collective = True

    def test_collective_cap_and_history(self):
        self.enable_collective()
        code = self.issue("annual", claim_limit=2)
        a, _, _ = self.register(code)
        b, _, _ = self.register(code, "user_second", "b"*64)
        with self.assertRaises(MembershipDenied):
            self.register(code, "user_third", "c"*64)
        with self.store.transaction() as db:
            self.assertEqual(db.execute("SELECT used_count FROM collective_codes_v3").fetchone()[0], 2)
            rows = db.execute("SELECT account,new_expiry FROM collective_redemptions_v3").fetchall()
            self.assertEqual({r[0] for r in rows}, {a,b})
            self.assertTrue(all(r[1] == annual_end(self.now) for r in rows))

    def test_collective_renewal_once_per_account(self):
        self.enable_collective()
        _, _, old = self.register(self.issue("annual"))
        code = self.issue("renewal", claim_limit=5)
        new = self.codes.redeem(self.issuer, "user_first", "a"*64, code)
        self.assertEqual(new.expires_at, annual_end(old.expires_at))
        with self.assertRaises(MembershipDenied):
            self.codes.redeem(self.issuer, "user_first", "a"*64, code)
        with self.store.transaction() as db:
            self.assertEqual(db.execute("SELECT used_count FROM collective_codes_v3").fetchone()[0], 1)

    def test_collective_concurrent_cap(self):
        self.enable_collective()
        code = self.issue("annual", claim_limit=3)
        def attempt(i):
            try:
                self.register(code, "user_c"+str(i), format(i+1,"064x"))
                return True
            except MembershipDenied:
                return False
        with ThreadPoolExecutor(max_workers=4) as pool:
            self.assertEqual(sum(pool.map(attempt, range(8))), 3)

    def test_collective_cancel_expiry_and_disabled(self):
        with self.assertRaises(ValueError):
            self.issue("annual", claim_limit=2)
        self.enable_collective()
        code = self.issue("annual", claim_limit=3)
        self.register(code)
        self.assertTrue(self.codes.cancel("owner-test", self.store._digest("activation-v2",code).hex()))
        with self.assertRaises(MembershipDenied):
            self.register(code, "user_other", "b"*64)
        expired = self.issue("annual", claim_limit=2, ttl=1)
        self.now += 1
        with self.assertRaises(MembershipDenied):
            self.register(expired, "user_other", "b"*64)

    def test_collective_rejects_subject_and_batch(self):
        self.enable_collective()
        for args in ({"subject":"user_first"}, {"count":2}, {"claim_limit":101}):
            with self.assertRaises(ValueError):
                self.codes.issue("owner-test", "annual", **({"claim_limit":2} | args))

    def test_archive_history_preserves_claim_count_and_rejects_replay(self):
        self.enable_collective()
        code=self.issue("annual")
        account,_,_=self.register(code)
        digest=self.store._digest("activation-v2",code)
        before=self.codes.history("owner-test",account)
        with self.store.transaction() as db:
            db.execute("CREATE TABLE claim_archive_v6(digest BLOB,account TEXT,kind TEXT,claimed_at INTEGER,collective INTEGER,previous_expiry INTEGER,new_expiry INTEGER)")
            db.execute("CREATE VIEW claim_history_v6 AS SELECT digest,redeemed_account AS account,kind,redeemed_at AS claimed_at,0 AS collective,NULL AS previous_expiry,NULL AS new_expiry FROM activation_codes_v2 WHERE redeemed_at IS NOT NULL UNION ALL SELECT r.digest,r.account,c.kind,r.claimed_at,1,r.previous_expiry,r.new_expiry FROM collective_redemptions_v3 r JOIN collective_codes_v3 c ON c.digest=r.digest UNION ALL SELECT * FROM claim_archive_v6")
            db.execute("INSERT INTO claim_archive_v6 SELECT digest,redeemed_account,kind,redeemed_at,0,NULL,NULL FROM activation_codes_v2 WHERE digest=?",(digest,))
            db.execute("DELETE FROM activation_codes_v2 WHERE digest=?",(digest,))
        self.codes.archive_history=True
        self.assertEqual(self.codes.history("owner-test",account),before)
        with self.assertRaises(MembershipDenied):
            self.register(code,"user_other","b"*64)
        from unittest.mock import patch
        with patch("guardian.activation_codes_v2.secrets.token_urlsafe",return_value=code):
            with self.assertRaises(BusinessDenied):
                self.issue("annual")

    def test_archive_requires_collective_schema(self):
        with self.assertRaises(ValueError):
            ActivationCodes(self.store,archive_history=True)

    def test_owner_claim_history_includes_single_and_collective(self):
        self.enable_collective()
        account, _, _ = self.register(self.issue("annual"))
        self.now += 1
        shared = self.issue("renewal", claim_limit=2)
        self.codes.redeem(self.issuer,"user_first","a"*64,shared)
        history = self.codes.history("owner-test",account)
        self.assertEqual(history["total_claims"],2)
        self.assertEqual(history["renewals"],1)
        self.assertEqual([event["claim_number"] for event in history["events"]],[2,1])
        self.assertTrue(history["events"][0]["collective"])
        self.assertFalse(history["events"][1]["collective"])
        self.assertNotIn(shared,str(history))
        with self.assertRaises(BusinessDenied):
            self.codes.history("member",account)
        with self.assertRaises(MembershipDenied):
            self.codes.history("owner-test","f"*32)

if __name__=="__main__": unittest.main()
