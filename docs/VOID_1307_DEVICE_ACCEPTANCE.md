# VOID Music 1307 — acceptance handoff

Prepared December 2, 2026. The consolidated private 1307 build is recorded as passing in VOID_1307_RELEASE_EVIDENCE.md. The source and builder branch pins were independently rechecked on December 2; physical-device acceptance remains pending. This handoff is documentation only and must not alter either frozen build branch.

## Candidate identity

- Source: `2c1b4fd29d04920c529b5224ccc82d975d3c5813`.
- Private builder: `839bb6be5a033e71b4e2be7824352b3aaff62dcf`.
- Branch: `qa/void-single-owner-1307-20261202`.
- Package: `online.voidbot.music`; version code 79; version name 8.4.12 build#1307.
- Baseline permanent signer SHA-256 (recheck on device artifact): `775089dff319005af0bd78aa0e6ffe9bad1b264d55e8eec4f961d2bf94d43f84` (previous build evidence records signer verification).
- One registered account per installation; multi-account switching is explicitly out of scope.

- Recorded APK SHA-256: `a695b778673b34c59c00b42b3a78637070b9d0c84b75ac86cbdf777749a063b8`.

## Artifact acceptance — before installation

1. Obtain the complete Codemagic artifacts ZIP and build outcome. Check archive integrity and expected files; never execute scripts received in an archive blindly.
2. Match the exact source and builder revisions. Require 241 Guardian tests, 60 security tests, at least 345 distinct Android JUnit cases including all 36 mandatory methods, 8 scheduler tests and 8 report-validator tests. Require zero failures, errors or skips in mandatory suites. These are acceptance thresholds; the separate release evidence records the actual reported executions. Suites may overlap.
3. Inspect disposable PostgreSQL migration/permission tests, dependency and branding reports, default and protected Kotlin compilation, release lint and native build results.
4. Verify actual APK signature, permanent certificate, package/version, ARM64 compatibility and SHA-256; reject debug/test-only artifact contamination or unexpected publishing. Do not distribute the internal QA archive.
5. If any gate fails, retain the existing APK, isolate the exact failure, and batch fixes before another paid build. Never change signing identity or weaken a check to obtain a green build.

## Physical-device acceptance (all pending)

Use a spare/test device or an existing installation with an independently preserved library and securely stored recovery code. Never share the recovery code, MFA code, credentials, private data or signing material in test reports. Never clear app storage to force an upgrade. Before updating, record approximate favorite/playlist/download counts and version, and optionally export a supported backup. Stop on data loss or account-lockout indications.

| ID | Test | Acceptance criterion | Result |
|---|---|---|---|
| D01 | In-place upgrade | Package upgrades without uninstall, existing library/downloads remain | Pending |
| D02 | Cold/warm launch | Record three cold and three warm launch timings in seconds; no crash or stuck loading | Pending |
| D03 | Existing sign-in | Same owner enters music; sign-out then original-account re-login restores access | Pending |
| D04 | First activation | On a separate clean test installation only, valid test activation succeeds once and produces recovery guidance | Pending |
| D05 | Foreign account denial | On a disposable occupied test installation, foreign account cannot enter the library or consume a new-registration code | Pending |
| D06 | Renewal and recovery | Controlled test account only; renewal preserves history, rotated recovery code cannot be replayed, old-device behavior matches lease expiry rules | Pending |
| D07 | Owner administration | MFA/read and mutation window behavior; create/cancel a disposable unused test code; correct history/filter behavior | Pending |
| D08 | Music playback | Search, play, pause, next/previous, seek, queue, crossfade, volume and background playback | Pending |
| D09 | Offline playback | Authorized downloaded track plays offline; no network dependence for cached audio; access locks after verified expiry | Pending |
| D10 | Download service | Existing downloads remain; locked background actions do not start or delete downloads; notifications reveal no track details while locked | Pending |
| D11 | Discord presence | View from another Discord account; title/artist, progress, artwork and configured buttons behave as intended; presence clears on stop | Pending |
| D12 | Cloud consent | Optional VOID metadata backup, export, reviewed restore and opt-out work; no audio upload; no destructive live restore without preview | Pending |
| D13 | Settings security | Encrypted credentials survive locked ordinary edits, stale writes rejected, authorized owner regains settings; custom proxy inactive while locked | Pending |
| D14 | App experience | Check branding, legal notices, locale, mobile layout and errors | Pending |
| D15 | Stability | Record crashes, playback interruptions, observable background battery impact; do not invent measurements | Pending |

Recovery, expiry and destructive backup tests must use disposable staging accounts, not the owner's actual library. Do not consume real activation codes solely for testing. Do not attempt to induce expiry by changing the device clock.

## Verified staging maintenance evidence — December 2

- Both current and active Neon function deployments returned completed status. Enabled native preview trigger next scheduled for December 3, 03:00 UTC / 08:30 IST.
- Direct read-only transaction using the restricted preview identity confirmed the target database, current role and transaction_read_only=on; aggregate result: unused_single=1, consumed_single=0, unused_collective=0, consumed_collective=0. No writes.
- Catalog privilege audit: no superuser, database creation, role creation or RLS bypass; no Guardian schema usage or creation; preview schema usage permitted, creation denied; preview counts executable, direct cleanup and archive execution denied. Initial name-based privilege lookup returned permission denied for the Guardian schema; catalog-OID lookup verified the actual grants without broadening access.
- Manual SQL preview is not evidence of scheduled function execution. First scheduled invocation and authenticated owner/account history verification remain pending. Automatic apply/deletion stays disabled.

## Distribution and service gates

The pinned public source repository contains GPL-3.0 LICENSE, attribution and README; private builder is private. This is not proof that recipients have complete corresponding source, reproducible build instructions, all dependency notices, or redistribution rights for the private Discord SDK. Confirm these before providing binaries to others. Verify provider/content permissions and actual privacy retention, erasure and contact practices; payment and public release stay disabled until reviewed.

Both authorized Render staging deployments were subsequently verified live. Authenticated history checks still require a disposable account, authorized owner session and confirmed archive-aware configuration. No production changes or payment/cleanup activation were performed.

## Release decision

Build evidence is recorded; do not call 1307 final until the remaining device, runtime and distribution gates pass. Keep the signed 1306 baseline and frozen 1307 source/builder branches intact. This handoff does not authorize production release.

## Independent artifact readback — December 2, 2026
Recovered the existing private QA APK from the user's file library, without initiating a build. Actual bytes: 43,471,117; SHA-256 a695b778673b34c59c00b42b3a78637070b9d0c84b75ac86cbdf777749a063b8, exact match to recorded artifact. ZIP testzip found no CRC error across 2,172 entries. Native libraries present for arm64-v8a only. APK Signing Block contains v2 scheme ID 0x7109871a and verity padding block 0x42726577. Custom Python cryptography verification independently checked RSA PKCS#1 v1.5 SHA-256 signature (algorithm 0x0103) over full signed data including trailing four zero bytes, certificate/public-key equality, and Android v2 chunked SHA-256 digest over the three signed APK regions with corrected EOCD central-directory offset. Signer certificate fingerprint exactly matches permanent signer 775089dff319005af0bd78aa0e6ffe9bad1b264d55e8eec4f961d2bf94d43f84. Android binary manifest decoded: package online.voidbot.music, versionCode 79, versionName 8.4.12 build#1307, minSdk 24, targetSdk 37, compileSdk 37, application allowBackup=false, no explicit debuggable/testOnly attributes. No apksigner/aapt/adb installed; this focused independent verifier is not a complete Android platform signature-policy or install test. No APK modifications. Native preview checked at 2026-12-02 17:31 UTC: scheduled occurrence still 2026-12-03 03:00 UTC, no matching invocation logs in preceding 24h, original stage apply schema absent. Physical device, authenticated sessions, independent database concurrency and release clearance remain pending. No Codemagic builds, original staging changes or production deploys.
