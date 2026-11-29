import hashlib
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import patch

from scripts.void_qa_package import APK_NAME, package


class QAPackageTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.apk = self.root / "candidate.apk"
        self.output = self.root / "private-qa.zip"
        with zipfile.ZipFile(self.apk, "w") as archive:
            archive.writestr("AndroidManifest.xml", b"manifest")
            archive.writestr("classes.dex", b"dex")

    @patch("scripts.void_qa_package.verify_tools")
    def test_exact_allowlist_and_checksum(self, verify):
        (self.root / "mapping.txt").write_text("private report")
        package(self.apk, self.output, "apksigner", "aapt")
        verify.assert_called_once()
        with zipfile.ZipFile(self.output) as archive:
            self.assertEqual(set(archive.namelist()), {APK_NAME, "SHA256SUMS.txt", "QA-INSTRUCTIONS.txt"})
            digest = hashlib.sha256(self.apk.read_bytes()).hexdigest()
            self.assertEqual(archive.read(APK_NAME), self.apk.read_bytes())
            self.assertIn(digest, archive.read("SHA256SUMS.txt").decode())

    @patch("scripts.void_qa_package.verify_tools", side_effect=ValueError("invalid signature"))
    def test_invalid_signature_never_publishes(self, verify):
        with self.assertRaises(ValueError):
            package(self.apk, self.output, "apksigner", "aapt")
        self.assertFalse(self.output.exists())

    @patch("scripts.void_qa_package.verify_tools")
    def test_embedded_private_files_never_publish(self, verify):
        with zipfile.ZipFile(self.apk, "a") as archive:
            archive.writestr("assets/secret.jks", b"test")
        with self.assertRaises(ValueError):
            package(self.apk, self.output, "apksigner", "aapt")
        self.assertFalse(self.output.exists())
