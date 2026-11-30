# VOID Music V4 — physical-device acceptance

Candidate under test: 8.4.8 / versionCode 75 / build 1303.
Pinned application source: 106b1c3266d088818a4017ec885ebf6e0804b441.
Pinned builder: 59cd4706b2cd0638cb30835cc83759536a4176be.
Workflow: void-music-v4-security-hardening-signed.

This checklist does not certify a build. The running candidate must not be
replaced with experimental attestation code. Use a disposable tester account
where membership mutation is required; never revoke the permanent owner.

## Artifact and installation gate
- Confirm the build report names the exact pinned source, all expected 593
  tests with zero failures/errors/skips, and successful release compilation.
- Confirm APK package online.voidbot.music, versionCode 75, versionName 8.4.8,
  non-debuggable release, signature verification and exactly the expected
  signer SHA-256 775089dff319005af0bd78aa0e6ffe9bad1b264d55e8eec4f961d2bf94d43f84.
- Confirm the QA archive contains only the APK, SHA256SUMS.txt and
  QA-INSTRUCTIONS.txt; verify APK digest against the report and archive.
- Back up the existing library and recovery material privately before upgrade.
  Install over the official 8.4.7 installation without uninstalling or clearing
  data. Record any update rejection instead of bypassing Android checks.

## Acceptance matrix (record PASS / FAIL / NOT TESTED)
1. Existing owner opens retained library; playlists, favourites, history,
   preferences and previously downloaded tracks are unchanged.
2. Owner sign-in does not demand an invitation. Complete fresh MFA and open
   Owner dashboard; record only sanitized support status on failure.
3. Generate disposable lifetime/trial and limited collective invitation;
   verify redemption limit, single-use rejection, expiry and cancellation.
4. Tester cannot access owner API or other account library. Verify session
   lock, sign-out, account mismatch rejection, and legitimate owner reentry.
   A second account on the same install is intentionally blocked by the
   current single-owner storage policy; do not report multi-account support.
5. Verify English, Hindi and Punjabi search, play, seek, skip, queue,
   repeat/shuffle, lyrics, Audio Lab and equalizer.
6. Verify background playback, notification/media controls, screen-off,
   network disconnect/reconnect and Bluetooth if available.
7. Download a permitted track, verify playback offline within valid lease,
   relaunch offline, and confirm expired lease is not accepted. Reboot may
   require online verification; do not change device clock to bypass it.
8. Verify Discord presence, artwork, progress, pause and disconnect from a
   separate observer account; private SDK is still test-only.
9. Verify cloud backup opt-in and restore on a disposable account. Reinstall
   testing must use a spare device with a valid recovery code and authorized
   test data; never uninstall the owner's working install.
10. Check theme consistency, login options, settings links, update-screen
    behavior and crash-free navigation. Mandatory release distribution remains
    disabled until signed update policy and recovery are separately tested.

## Distribution clearance
The repository's root license is GPLv3. The APK must not be distributed to
other recipients until corresponding-source delivery and copyright/notice
requirements have been reviewed. Preserve required notices; do not remove them
for branding. Confirm written permission for the proprietary native Discord
SDK and compatibility with the covered application before redistribution.
Private testing is not a substitute for licensing clearance. Confirm rights
to any streamed/downloaded content and connected-service terms independently.
Payments stay disabled until a provider, settlement verification, refund
handling, tax and compliance review are actually configured.

Hardware attestation experiments are not in this APK. Do not report remote
attestation or safe account switching as completed features of this candidate.
