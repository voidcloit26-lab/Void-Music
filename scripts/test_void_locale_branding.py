import unittest
from scripts.void_locale_branding import normalize


class LocaleBrandingTest(unittest.TestCase):
    def test_visible_labels(self):
        text = '<resources><string name="mochy_music_version">mochy-music %1$s</string><string name="tap_to_open">اضغط لفتح متروليست</string></resources>'
        result, keys = normalize(text)
        self.assertEqual(keys, ['mochy_music_version', 'tap_to_open'])
        self.assertIn('VOID Music %1$s', result)
        self.assertIn('اضغط لفتح VOID Music', result)
        self.assertEqual(normalize(result), (result, []))

    def test_attribution_identifiers_and_aliases_preserved(self):
        text = '<resources><!-- <string name="tap_to_open">Mochy</string> --><string name="wrapped_special_thanks">Original Mochy</string><string name="backup">Mochy backups</string><string name="tap_to_open">@string/mochy</string><item name="mochy">Mochy</item></resources>'
        self.assertEqual(normalize(text), (text, []))

    def test_markup_preserved(self):
        text = '<resources><string name="tap_to_play"><b>Mochy</b></string></resources>'
        self.assertEqual(normalize(text), (text, []))

    def test_malformed_xml_fails(self):
        with self.assertRaises(Exception):
            normalize('<resources><string>')


if __name__ == '__main__':
    unittest.main()
