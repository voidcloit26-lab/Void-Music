#!/usr/bin/env python3
"""Fail-closed offline APK hygiene gate. Never print matched secret values.

Use with Android build-tools apksigner and aapt. This is a pattern-based
screen, not a proof of absence of secrets or a substitute for device testing.
"""
import argparse
import hashlib
import re
import subprocess
import zipfile
from pathlib import Path, PurePosixPath

OFFICIAL_CERT = "775089dff319005af0bd78aa0e6ffe9bad1b264d55e8eec4f961d2bf94d43f84"
PACKAGE = "online.voidbot.music"
PRIVATE_NAMES = {"mapping.txt", "seeds.txt", "usage.txt", "local.properties",
                 ".env", "google-service-account.json", "credentials.json"}
PRIVATE_SUFFIXES = {".jks", ".keystore", ".p12", ".pfx", ".aar", ".env"}
PATTERNS = {
    "private-key": re.compile(rb"-----BEGIN (?:RSA |EC |OPENSSH |ENCRYPTED )?PRIVATE KEY-----"),
    "github-token": re.compile(rb"(?:gh[pousr]_[A-Za-z0-9]{36,}|github_pat_[A-Za-z0-9_]{50,})"),
    "clerk-secret": re.compile(rb"sk_(?:live|test)_[A-Za-z0-9_-]{24,}"),
    "database-credential-url": re.compile(rb"(?:postgres(?:ql)?|mysql)://[^\s:/@]{1,100}:[^\s@]{1,250}@"),
}

def audit_entries(apk):
    findings = []
    with zipfile.ZipFile(apk) as archive:
        seen = set()
        for info in archive.infolist():
            name = info.filename
            p = PurePosixPath(name)
            if name in seen or p.is_absolute() or ".." in p.parts or "\\" in name:
                findings.append(("invalid-or-duplicate-entry", name))
            seen.add(name)
            if p.name.lower() in PRIVATE_NAMES or p.suffix.lower() in PRIVATE_SUFFIXES:
                findings.append(("private-build-file", name))
            if info.is_dir():
                continue
            # Scan every uncompressed entry, with overlap for boundary matches.
            with archive.open(info) as stream:
                tail = b""
                detected = set()
                while True:
                    chunk = stream.read(1024 * 1024)
                    if not chunk:
                        break
                    data = tail + chunk
                    for label, pattern in PATTERNS.items():
                        if label not in detected and pattern.search(data):
                            findings.append((label, name))
                            detected.add(label)
                    tail = data[-4096:]
        if "AndroidManifest.xml" not in seen or "classes.dex" not in seen:
            findings.append(("missing-required-apk-entry", "archive"))
    return findings

def verify_tools(apk, apksigner, aapt):
    sig = subprocess.run([str(apksigner), "verify", "--verbose", "--print-certs", str(apk)],
                         check=True, capture_output=True, text=True).stdout
    counts = re.findall(r"^Number of signers:\s*(\d+)\s*$", sig, re.M)
    digests = re.findall(r"^(?:Signer #[1-9]\d*|V2 Signer):? certificate SHA-256 digest:\s*([a-fA-F0-9]{64})\s*$", sig, re.M)
    if counts != ["1"] or [d.lower() for d in digests] != [OFFICIAL_CERT]:
        raise ValueError("Unexpected signer identity")
    if not re.search(r"^Verified using v2 scheme.*:\s*true\s*$", sig, re.M):
        raise ValueError("APK V2 verification required")
    badging = subprocess.run([str(aapt), "dump", "badging", str(apk)],
                             check=True, capture_output=True, text=True).stdout
    if not badging.startswith("package: name='" + PACKAGE + "'") or re.search(r"^application-debuggable", badging, re.M):
        raise ValueError("Unexpected package or debuggable release")

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--apksigner", type=Path, required=True)
    parser.add_argument("--aapt", type=Path, required=True)
    args = parser.parse_args()
    verify_tools(args.apk, args.apksigner, args.aapt)
    findings = audit_entries(args.apk)
    for category, entry in findings:
        print(f"FAIL: {category}: {entry}")
    if findings:
        raise SystemExit("APK artifact hygiene gate failed")
    with args.apk.open("rb") as source:
        digest = hashlib.file_digest(source, "sha256").hexdigest()
    print("PASS: official APK signature, release identity, and artifact hygiene patterns")
    print("SHA-256:", digest)

if __name__ == "__main__":
    main()
