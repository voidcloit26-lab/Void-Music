import tempfile
import unittest
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from guardian.cloud_store import CloudStore, RevisionConflict, normalize
from guardian.membership_rules import MembershipDenied

class CloudStoreTests(unittest.TestCase):
    def setUp(self):
        temp=tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.path=str(Path(temp.name)/"test.sqlite")
        self.now=1800000000
        self.s=CloudStore(self.path,b"x"*32,clock=lambda:self.now)
        self.a,self.recovery=self.s.create_account("a"*64)
        self.b,_=self.s.create_account("b"*64)
        self.s.redeem(self.a,"a"*64,self.s.issue_free(self.a,"trial",days=1))
        self.data={"favorites":["song_a"],"playlists":[{"id":"p1","name":"My songs","tracks":["song_a"]}],"preferences":{"theme":"dark","shuffle":True}}

    def test_restore_after_device_replacement(self):
        self.assertEqual(self.s.write_library(self.a,"a"*64,0,self.data),1)
        self.s.recover(self.a,self.recovery,"c"*64)
        reopened=CloudStore(self.path,b"x"*32,clock=lambda:self.now)
        self.assertEqual(reopened.read_library(self.a,"c"*64),(1,self.data))
        with self.assertRaises(MembershipDenied):
            reopened.read_library(self.a,"a"*64)

    def test_account_isolation(self):
        self.s.write_library(self.a,"a"*64,0,self.data)
        self.assertEqual(self.s.read_library(self.b,"b"*64),(0,None))
        with self.assertRaises(MembershipDenied):
            self.s.read_library(self.a,"b"*64)
        with self.assertRaises(MembershipDenied):
            self.s.write_library(self.b,"b"*64,0,self.data)

    def test_expired_export_and_clear(self):
        self.s.write_library(self.a,"a"*64,0,self.data)
        self.now+=86400
        self.assertEqual(self.s.read_library(self.a,"a"*64),(1,self.data))
        with self.assertRaises(MembershipDenied):
            self.s.write_library(self.a,"a"*64,1,self.data)
        self.assertEqual(self.s.clear_library(self.a,"a"*64,1),2)
        self.assertEqual(self.s.read_library(self.a,"a"*64)[1]["favorites"],[])

    def test_concurrent_revision_conflict(self):
        def attempt(_):
            try:
                self.s.write_library(self.a,"a"*64,0,self.data)
                return True
            except RevisionConflict:
                return False
        with ThreadPoolExecutor(max_workers=4) as pool:
            self.assertEqual(sum(pool.map(attempt,range(8))),1)
        self.s.clear_library(self.a,"a"*64,1)
        with self.assertRaises(RevisionConflict):
            self.s.write_library(self.a,"a"*64,1,self.data)

    def test_metadata_validation(self):
        for bad in ({**self.data,"history":[]},{**self.data,"favorites":["/local/file.mp3"]},{**self.data,"favorites":["https://example.com"]},{**self.data,"favorites":["a","a"]},{**self.data,"preferences":{"token":"secret"}},{**self.data,"preferences":{"shuffle":1}}):
            with self.assertRaises(ValueError):
                normalize(bad)
    def test_empty_snapshot_cannot_replace_existing_library(self):
        self.s.write_library(self.a,"a"*64,0,self.data)
        empty={"favorites":[],"playlists":[],"preferences":{}}
        with self.assertRaisesRegex(RevisionConflict,"review favorite removals before saving"):
            self.s.write_library(self.a,"a"*64,1,empty)
        self.assertEqual(self.s.read_library(self.a,"a"*64),(1,self.data))

    def test_explicit_clear_remains_available(self):
        self.s.write_library(self.a,"a"*64,0,self.data)
        self.assertEqual(self.s.clear_library(self.a,"a"*64,1),2)
        self.assertEqual(self.s.read_library(self.a,"a"*64),(2,{"favorites":[],"playlists":[],"preferences":{}}))
    def test_default_preferences_do_not_bypass_empty_music_guard(self):
        self.s.write_library(self.a,"a"*64,0,self.data)
        empty_music={"favorites":[],"playlists":[],"preferences":{"theme":"system","repeat":"off","shuffle":False}}
        with self.assertRaisesRegex(RevisionConflict,"review favorite removals before saving"):
            self.s.write_library(self.a,"a"*64,1,empty_music)
        self.assertEqual(self.s.read_library(self.a,"a"*64),(1,self.data))

    def test_preferences_only_library_can_still_be_updated(self):
        original={"favorites":[],"playlists":[],"preferences":{"theme":"dark"}}
        updated={"favorites":[],"playlists":[],"preferences":{"theme":"light"}}
        self.s.write_library(self.a,"a"*64,0,original)
        self.assertEqual(self.s.write_library(self.a,"a"*64,1,updated),2)
        self.assertEqual(self.s.read_library(self.a,"a"*64),(2,updated))
    def test_ordinary_write_allows_additions_and_preference_updates(self):
        updated={
            "favorites":["song_a","song_b"],
            "playlists":[
                {"id":"p1","name":"My songs","tracks":["song_a","song_b"]},
                {"id":"p2","name":"New playlist","tracks":["song_b"]}
            ],
            "preferences":{"theme":"light","shuffle":False}
        }
        self.s.write_library(self.a,"a"*64,0,self.data)
        self.assertEqual(self.s.write_library(self.a,"a"*64,1,updated),2)
        self.assertEqual(self.s.read_library(self.a,"a"*64),(2,updated))

    def test_ordinary_write_rejects_partial_destructive_changes(self):
        cases=[
            ({"favorites":[],"playlists":self.data["playlists"],"preferences":self.data["preferences"]},
             "review favorite removals"),
            ({"favorites":self.data["favorites"],"playlists":[],"preferences":self.data["preferences"]},
             "review playlist removals"),
            ({"favorites":self.data["favorites"],"playlists":[{"id":"p1","name":"My songs","tracks":[]}],"preferences":self.data["preferences"]},
             "review playlist track removals"),
            ({"favorites":self.data["favorites"],"playlists":[{"id":"p1","name":"Renamed","tracks":["song_a"]}],"preferences":self.data["preferences"]},
             "review playlist changes"),
        ]
        self.s.write_library(self.a,"a"*64,0,self.data)
        for replacement, message in cases:
            with self.subTest(message=message):
                with self.assertRaisesRegex(RevisionConflict,message):
                    self.s.write_library(self.a,"a"*64,1,replacement)
        self.assertEqual(self.s.read_library(self.a,"a"*64),(1,self.data))

    def test_reviewed_replacement_allows_explicit_music_removal(self):
        replacement={"favorites":[],"playlists":[],"preferences":{"theme":"system"}}
        self.s.write_library(self.a,"a"*64,0,self.data)
        self.assertEqual(self.s.replace_library_reviewed(self.a,"a"*64,1,replacement),2)
        self.assertEqual(self.s.read_library(self.a,"a"*64),(2,replacement))
    def test_preferences_only_update_preserves_existing_music(self):
        updated={**self.data,"preferences":{"theme":"light","repeat":"all","shuffle":False}}
        self.s.write_library(self.a,"a"*64,0,self.data)
        self.assertEqual(self.s.write_library(self.a,"a"*64,1,updated),2)
        self.assertEqual(self.s.read_library(self.a,"a"*64),(2,updated))

    def test_ordinary_write_rejects_playlist_reordering(self):
        original={
            "favorites":["song_a"],
            "playlists":[
                {"id":"p1","name":"First","tracks":["song_a"]},
                {"id":"p2","name":"Second","tracks":["song_a"]}
            ],
            "preferences":{}
        }
        reordered={**original,"playlists":list(reversed(original["playlists"]))}
        self.s.write_library(self.a,"a"*64,0,original)
        with self.assertRaisesRegex(RevisionConflict,"review playlist removals or reordering"):
            self.s.write_library(self.a,"a"*64,1,reordered)
        self.assertEqual(self.s.read_library(self.a,"a"*64),(1,original))

    def test_profile_name_is_revisioned_and_account_scoped(self):
        self.assertEqual(self.s.read_profile(self.a, "a"*64), (0, None))
        revision, name = self.s.write_profile(self.a, "a"*64, 0, "  VOID Listener  ")
        self.assertEqual((revision, name), (1, "VOID Listener"))
        self.assertEqual(self.s.read_profile(self.a, "a"*64), (1, "VOID Listener"))
        self.assertEqual(self.s.read_profile(self.b, "b"*64), (0, None))

    def test_profile_name_rejects_stale_writes_and_invalid_values(self):
        self.s.write_profile(self.a, "a"*64, 0, "VOID Listener")
        with self.assertRaisesRegex(RevisionConflict, "refresh profile"):
            self.s.write_profile(self.a, "a"*64, 0, "Different Name")
        for bad in ("", "   ", "A"*33, "bad\\nname", "bad\\u202ename"):
            with self.subTest(name=repr(bad)):
                with self.assertRaises(ValueError):
                    self.s.write_profile(self.a, "a"*64, 1, bad)
        self.assertEqual(self.s.read_profile(self.a, "a"*64), (1, "VOID Listener"))

    def test_profile_name_requires_active_membership_and_linked_device(self):
        self.now += 86400
        with self.assertRaises(MembershipDenied):
            self.s.write_profile(self.a, "a"*64, 0, "VOID Listener")
        with self.assertRaises(MembershipDenied):
            self.s.read_profile(self.a, "b"*64)

