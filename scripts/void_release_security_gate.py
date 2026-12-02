#!/usr/bin/env python3
"""Extra release checks. Report categories and counts only, never secret values."""
import argparse
import re
import subprocess
import zipfile
from pathlib import Path

PATTERNS = {
    "payment-secret": rb"\b(?:sk|rk)_(?:live|test)_[A-Za-z0-9]{24,}\b",
    "render-token": rb"\brnd_[A-Za-z0-9]{24,}\b",
    "discord-webhook": rb"https://(?:canary\.|ptb\.)?discord(?:app)?\.com/api(?:/v[0-9]+)?/webhooks/[0-9]{15,22}/[A-Za-z0-9_-]{40,}",
    "aws-access-key-id": rb"\b(?:AKIA|ASIA)[A-Z0-9]{16}\b",
    "slack-token": rb"\bxox[baprs]-[A-Za-z0-9-]{20,}\b",
    "google-oauth-secret": rb"\bGOCSPX-[A-Za-z0-9_-]{20,}\b",
}


def credential_findings(apk):
    found = set()
    with zipfile.ZipFile(apk) as archive:
        for info in archive.infolist():
            if info.is_dir():
                continue
            with archive.open(info) as stream:
                tail = b""
                while True:
                    chunk = stream.read(1024 * 1024)
                    if not chunk:
                        break
                    data = tail + chunk
                    for name, pattern in PATTERNS.items():
                        if re.search(pattern, data):
                            found.add(name)
                    tail = data[-4096:]
    return sorted(found)


def verify_manifest_dump(dump):
    lines = dump.splitlines()
    apps = [i for i, line in enumerate(lines) if re.match(r"^\s*E: application(?:\s|$)", line)]
    if len(apps) != 1:
        raise ValueError("Expected one application element in compiled manifest")
    attrs = {}
    for line in lines[apps[0] + 1:]:
        if re.match(r"^\s*E:", line):
            break
        match = re.match(r"^\s*A: android:(\w+)(?:\(0x[0-9a-fA-F]+\))?=(.*)$", line)
        if match:
            name, value = match.groups()
            if name in attrs:
                raise ValueError("Duplicate application attribute")
            attrs[name] = value.strip()
    def false(value):
        return bool(re.fullmatch(r"(?:false|\(type 0x12\)0x0+)", value, re.I))
    for name in ("allowBackup", "usesCleartextTraffic"):
        if not false(attrs.get(name, "")):
            raise ValueError("Release must explicitly disable " + name)
    for name in ("debuggable", "testOnly"):
        if name in attrs and not false(attrs[name]):
            raise ValueError("Release must disable " + name)
    for name in ("networkSecurityConfig", "fullBackupContent", "dataExtractionRules"):
        value = attrs.get(name, "")
        if not re.fullmatch(r"@0x[0-9a-fA-F]{8}", value) or int(value[1:], 16) == 0:
            raise ValueError("Missing compiled security resource: " + name)


def verify_mapping(mapping):
    renamed = 0
    with Path(mapping).open(encoding="utf-8") as stream:
        for line in stream:
            match = re.fullmatch(r"(com\.mochyy\.mochymusic\.[^\s]+) -> ([^\s]+):\s*", line)
            if match and match[1] != match[2]:
                renamed += 1
    if not renamed:
        raise ValueError("No renamed application classes in release R8 mapping")
    return renamed


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--aapt", required=True, type=Path)
    parser.add_argument("--mapping", required=True, type=Path)
    args = parser.parse_args()
    dump = subprocess.run([str(args.aapt), "dump", "xmltree", str(args.apk), "AndroidManifest.xml"],
                          check=True, capture_output=True, text=True).stdout
    verify_manifest_dump(dump)
    renamed = verify_mapping(args.mapping)
    findings = credential_findings(args.apk)
    if findings:
        raise SystemExit("Forbidden credential patterns: " + ", ".join(findings))
    print("PASS: compiled release manifest, additional credential patterns, R8 renamed application classes:", renamed)


if __name__ == "__main__":
    main()
