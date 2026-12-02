import tempfile
import unittest
import zipfile
from pathlib import Path

from scripts.void_release_security_gate import credential_findings, verify_manifest_dump, verify_mapping

MANIFEST = """N: android=http://schemas.android.com/apk/res/android
  E: manifest (line=1)
    E: application (line=10)
      A: android:allowBackup(0x01010280)=(type 0x12)0x0
      A: android:usesCleartextTraffic(0x010104ec)=(type 0x12)0x0
      A: android:networkSecurityConfig(0x01010527)=@0x7f160001
      A: android:fullBackupContent(0x010104eb)=@0x7f160002
      A: android:dataExtractionRules(0x0101063e)=@0x7f160003
      E: activity (line=20)
"""


class ReleaseSecurityGateTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)

    def audit(self, data):
        path = self.root / "sample.apk"
        with zipfile.ZipFile(path, "w") as archive:
            archive.writestr("classes.dex", data)
        return credential_findings(path)

    def test_compiled_manifest_passes(self):
        verify_manifest_dump(MANIFEST)

    def test_backup_or_cleartext_enabled_rejected(self):
        for flag in ("allowBackup", "usesCleartextTraffic"):
            with self.subTest(flag=flag), self.assertRaises(ValueError):
                verify_manifest_dump("\n".join(line.replace("0x0", "0xffffffff") if flag in line else line for line in MANIFEST.splitlines()))

    def test_missing_security_resources_rejected(self):
        for flag in ("networkSecurityConfig", "fullBackupContent", "dataExtractionRules"):
            with self.subTest(flag=flag), self.assertRaises(ValueError):
                verify_manifest_dump("\n".join(line for line in MANIFEST.splitlines() if flag not in line))

    def test_debuggable_or_test_only_rejected(self):
        for flag in ("debuggable", "testOnly"):
            with self.subTest(flag=flag), self.assertRaises(ValueError):
                verify_manifest_dump(MANIFEST.replace("      E: activity", f"      A: android:{flag}=(type 0x12)0xffffffff\n      E: activity"))

    def test_renamed_class_required(self):
        path = self.root / "mapping.txt"
        path.write_text("com.mochyy.mochymusic.Player -> a.b:\n", encoding="utf-8")
        self.assertEqual(verify_mapping(path), 1)
        path.write_text("com.mochyy.mochymusic.Player -> com.mochyy.mochymusic.Player:\n", encoding="utf-8")
        with self.assertRaises(ValueError):
            verify_mapping(path)

    def test_public_identifiers_allowed(self):
        self.assertEqual(self.audit(b"pk_test_" + b"a" * 40 + b" https://discord.com/api/webhooks/123"), [])

    def test_additional_credential_patterns(self):
        samples = [b"rk_" + b"live_" + b"a" * 32, b"rnd_" + b"b" * 32,
                   b"https://discord.com/api/webhooks/" + b"1" * 18 + b"/" + b"c" * 64,
                   b"AKIA" + b"D" * 16, b"xoxb-" + b"e" * 32, b"GOCSPX-" + b"f" * 24]
        self.assertEqual(len(self.audit(b"\n".join(samples))), 6)

    def test_boundary_match(self):
        self.assertEqual(self.audit(b" " * (1024 * 1024 - 2) + b"rnd_" + b"a" * 32), ["render-token"])


if __name__ == "__main__":
    unittest.main()
