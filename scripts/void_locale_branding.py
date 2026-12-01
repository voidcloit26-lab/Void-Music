#!/usr/bin/env python3
"""Review or normalize approved localized UI labels without touching legal or storage names."""
import argparse
import pathlib
import re
import xml.etree.ElementTree as ET

APPROVED_KEYS = frozenset({
    'update_includes_features', 'mochy_music_version', 'mochy_music_title',
    'update_allow_unknown_apps', 'last_fm_send_likes_description',
    'wrapped_intro_title', 'wrapped_end_thanks', 'wrapped_logo_content_description',
    'listening_to_mochy', 'visit_mochy', 'tap_to_open', 'tap_to_play',
    'crash_report_subject', 'play_on_app', 'discord_playing_mochy',
    'discord_watching_mochy', 'discord_competing_mochy',
})
LEGACY = re.compile(r'(?<![\w])(?:mochy(?:[-\s]+music)?|metrolist|метролист|متروليست)(?![\w])', re.I)
ELEMENT = re.compile(r'<!--[\s\S]*?-->|(<string\b[^>]*\bname="([^"]+)"[^>]*>)([^<]*)(</string>)')


def normalize(source):
    """Return minimally edited XML and changed keys; reject malformed XML."""
    original = ET.fromstring(source)
    changes = []
    def replace(match):
        opening, key, value, closing = match.groups()
        if opening is None:
            return match.group(0)
        if key not in APPROVED_KEYS or value.lstrip().startswith('@'):
            return match.group(0)
        updated = LEGACY.sub('VOID Music', value)
        if updated != value:
            changes.append(key)
        return opening + updated + closing
    result = ELEMENT.sub(replace, source)
    parsed = ET.fromstring(result)
    if [(x.tag, x.attrib) for x in original] != [(x.tag, x.attrib) for x in parsed]:
        raise ValueError('resource structure changed')
    return result, changes


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', type=pathlib.Path, default=pathlib.Path(__file__).resolve().parents[1] / 'app/src/main/res')
    parser.add_argument('--apply', action='store_true', help='write approved text changes; default is read-only')
    args = parser.parse_args()
    files = sorted(args.root.glob('values-*/*.xml'))
    if not files:
        parser.error('no localized XML resources found')
    pending = []
    for path in files:
        raw = path.read_bytes()
        result, changes = normalize(raw.decode('utf-8'))
        if changes:
            pending.append((path, result, changes))
    for path, result, changes in pending:
        print(f'{path.relative_to(args.root)}: {", ".join(changes)}')
        if args.apply:
            path.write_bytes(result.encode('utf-8'))
    print(f'{len(files)} files inspected; {sum(len(x[2]) for x in pending)} approved changes in {len(pending)} files; mode={"apply" if args.apply else "preview"}')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
