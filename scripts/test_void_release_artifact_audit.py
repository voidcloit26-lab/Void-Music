import tempfile
import unittest
import zipfile
from pathlib import Path

from scripts.void_release_artifact_audit import audit_entries


class ReleaseArtifactAuditTest(unittest.TestCase):
    def audit(self, extra):
        with tempfile.TemporaryDirectory() as root:
            apk = Path(root) / "test.apk"
            with zipfile.ZipFile(apk, "w") as archive:
                archive.writestr("AndroidManifest.xml", b"manifest")
                archive.writestr("classes.dex", b"dex")
                for name, value in extra:
                    archive.writestr(name, value)
            return audit_entries(apk)

    def test_public_config_not_secret(self):
        self.assertEqual(self.audit([("assets/config", b"pk_test_" + b"a"*40),
                                     ("assets/public", b"-----BEGIN PUBLIC KEY-----")]), [])

    def test_private_build_files_and_credentials(self):
        result = self.audit([("assets/mapping.txt", b"mapping"),
                             ("assets/secret.jks", b"key"),
                             ("assets/key", b"-----BEGIN PRIVATE KEY-----"),
                             ("classes2.dex", b"sk_" + b"live_" + b"a"*32),
                             ("assets/db", b"postgresql://user:password@localhost/db")])
        self.assertEqual({kind for kind, _ in result},
                         {"private-build-file", "private-key", "clerk-secret", "database-credential-url"})

    def test_traversal_and_duplicate_entries(self):
        import warnings
        with warnings.catch_warnings():
            warnings.simplefilter("ignore", UserWarning)
            result = self.audit([("../bad", b"x"), ("assets/a", b"x"), ("assets/a", b"y")])
        self.assertEqual(len(result), 2)
        self.assertTrue(all(kind == "invalid-or-duplicate-entry" for kind, _ in result))

    def test_chunk_boundary_pattern(self):
        value = b"x" * (1024*1024 - 10) + b"-----BEGIN PRIVATE KEY-----"
        self.assertEqual(self.audit([("assets/data", value)]), [("private-key", "assets/data")])


if __name__ == "__main__":
    unittest.main()
