#!/usr/bin/env python3
"""Create a clean owner-only QA archive, not a production distribution."""
import argparse
import hashlib
import os
import tempfile
import zipfile
from pathlib import Path

from scripts.void_release_artifact_audit import audit_entries, verify_tools

APK_NAME = "VOID-Music-V4-Security-Test.apk"
NOTICE = """VOID Music — owner-only staging test

This package is for authorized private device QA, not distribution.
Install the APK over your existing official installation; do not uninstall
or clear data. Verify the SHA-256 digest before installation.
The staging services, private SDK and membership payments are not approved
for public distribution. Final distribution requires licensing clearance,
GPL corresponding-source access, and physical-device verification.
Do not share this package or internal build reports publicly.
"""

def package(apk, output, apksigner, aapt):
    apk, output = Path(apk), Path(output)
    if not apk.is_file() or apk.resolve() == output.resolve():
        raise ValueError("Invalid APK or output path")
    verify_tools(apk, apksigner, aapt)
    if audit_entries(apk):
        raise ValueError("APK hygiene gate failed")
    with apk.open("rb") as source:
        digest = hashlib.file_digest(source, "sha256").hexdigest()
    output.parent.mkdir(parents=True, exist_ok=True)
    fd, temporary = tempfile.mkstemp(prefix=".void-qa-", suffix=".zip", dir=output.parent)
    os.close(fd)
    try:
        with zipfile.ZipFile(temporary, "w", compression=zipfile.ZIP_DEFLATED) as archive:
            archive.write(apk, APK_NAME)
            archive.writestr("SHA256SUMS.txt", digest + "  " + APK_NAME + "\n")
            archive.writestr("QA-INSTRUCTIONS.txt", NOTICE)
        with zipfile.ZipFile(temporary) as archive:
            if set(archive.namelist()) != {APK_NAME, "SHA256SUMS.txt", "QA-INSTRUCTIONS.txt"} or archive.testzip() is not None:
                raise ValueError("Unexpected archive contents")
            with archive.open(APK_NAME) as source:
                if hashlib.file_digest(source, "sha256").hexdigest() != digest:
                    raise ValueError("Archived APK checksum mismatch")
        os.replace(temporary, output)
    finally:
        if os.path.exists(temporary):
            os.unlink(temporary)

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--apksigner", required=True, type=Path)
    parser.add_argument("--aapt", required=True, type=Path)
    args = parser.parse_args()
    package(args.apk, args.output, args.apksigner, args.aapt)
    print("PASS: owner-only QA package assembled; production distribution not approved.")

if __name__ == "__main__":
    main()
