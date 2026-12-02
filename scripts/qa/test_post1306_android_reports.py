import tempfile
import unittest
from pathlib import Path
import xml.etree.ElementTree as ET
from post1306_android_reports import PACKAGE, REQUIRED, ADDITIONAL_REQUIRED, MINIMUM_TESTS, verify


class AndroidReportGateTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.path = Path(self.tmp.name)
        self.root = ET.Element("testsuite", tests="0", failures="0", errors="0", skipped="0")
        for cls, methods in REQUIRED.items():
            for name in methods:
                ET.SubElement(self.root, "testcase", classname=PACKAGE + cls, name=name)
        for cls, methods in ADDITIONAL_REQUIRED.items():
            for name in methods:
                ET.SubElement(self.root, "testcase", classname=cls, name=name)
        for n in range(MINIMUM_TESTS - len(self.root)):
            ET.SubElement(self.root, "testcase", classname="BaselineTests", name=f"test_{n}")

    def write(self):
        self.root.set("tests", str(len(self.root)))
        ET.ElementTree(self.root).write(self.path / "TEST-suite.xml")

    def test_complete_reports_pass(self):
        self.write()
        self.assertEqual(verify(self.path), (MINIMUM_TESTS, 41))

    def test_missing_required_method_cannot_be_replaced_by_other_test(self):
        self.root.remove(self.root[0])
        ET.SubElement(self.root, "testcase", classname="Other", name="extra")
        self.write()
        with self.assertRaisesRegex(ValueError, "Missing mandatory tests"):
            verify(self.path)

    def test_missing_post_device_method_fails(self):
        target = next(case for case in self.root if case.get("name") == "nativeTrackFallbackUsesOnlySafePublicCovers")
        self.root.remove(target)
        ET.SubElement(self.root, "testcase", classname="Other", name="replacement")
        self.write()
        with self.assertRaisesRegex(ValueError, "Missing mandatory tests"):
            verify(self.path)

    def test_missing_baseline_count_fails(self):
        self.root.remove(self.root[-1])
        self.write()
        with self.assertRaisesRegex(ValueError, "expected at least"):
            verify(self.path)

    def test_failed_suite_fails(self):
        self.root.set("failures", "1")
        self.write()
        with self.assertRaisesRegex(ValueError, "Failure, error or skipped"):
            verify(self.path)

    def test_hidden_skipped_case_fails(self):
        ET.SubElement(self.root[0], "skipped")
        self.write()
        with self.assertRaisesRegex(ValueError, "Unsuccessful testcase"):
            verify(self.path)

    def test_duplicate_case_fails(self):
        ET.SubElement(self.root, "testcase", **self.root[0].attrib)
        self.write()
        with self.assertRaisesRegex(ValueError, "duplicate test identity"):
            verify(self.path)

    def test_inconsistent_count_fails(self):
        self.write()
        self.root.set("tests", "999")
        ET.ElementTree(self.root).write(self.path / "TEST-suite.xml")
        with self.assertRaisesRegex(ValueError, "count mismatch"):
            verify(self.path)

    def test_no_reports_fail(self):
        with self.assertRaisesRegex(ValueError, "No Android JUnit reports"):
            verify(self.path)


if __name__ == "__main__":
    unittest.main()
