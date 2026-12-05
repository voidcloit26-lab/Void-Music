# VOID Music two-device synchronization QA

This is a manual end-to-end checklist for the QA-only Guardian V2 build. It is not a release procedure.

## Preconditions

- Use a dedicated test account with non-sensitive test data.
- Use two installations: the Android phone and a second Android installation (another phone or an Android emulator running on the PC).
- Both installations must use the same Guardian V2 staging environment and the same account.
- The profile feature is in PR #5; the automatic history feature is in PR #7. Until a combined integration build exists, use the PR #5 QA artifact for section D and the PR #7 QA artifact for sections A–C and E–F. A single PR #7 APK does not verify PR #5 profile sync.
- The staging account API must be deployed with PR #2, PR #4 and PR #6 changes, and the staging database migrations must have been reviewed and applied by the database owner.
- Do not use production accounts or production data for this test.
- Download only the Actions artifact named `void-guardian-v2-qa-apk-not-release`. It is a QA artifact, not a signed release APK, and is retained for three days.

**Current infrastructure gate:** as of 2026-12-05, the live staging and production services are still on older branches and the staging/production Neon databases do not contain `account_profile_v2`. Do not expect the new profile/history endpoints to work against those live services until the staging rollout is completed and verified.

## Test matrix

### A. First device: seed a known cloud state

1. Sign in on the phone using the dedicated test account.
2. Set a distinctive test profile name, for example `VOID Phone Test`.
3. Add at least two favourites.
4. Create a playlist with at least three tracks; record its name, playlist ID if visible, and exact track order.
5. Play several eligible non-local tracks long enough to create distinct history events.
6. Open the extended-library backup screen, enable the manual **Include my listening history** option, review the preview, and confirm the backup.
7. Record the cloud revision and event count shown by the app.
8. Enable automatic listening-history sync on the phone only after reviewing the cloud backup.

Expected:
- The cloud snapshot contains the phone's favourites, playlist order and reviewed history.
- No audio files or local file paths are uploaded.
- Automatic-history consent is stored on the phone only.

### B. Second device: link and restore

1. Install the same QA build on the second device.
2. Sign in using the exact same test account.
3. Complete the supported device-link flow.
4. Verify the phone remains signed in and linked.
5. Wait for the second device to read the account cloud library.
6. Verify the profile name, favourites, playlist name and exact track order.
7. Review the cloud history and separately enable automatic history sync on the second device.
8. Allow bounded restore batches to finish; do not force-close the app during the initial restore.

Expected:
- Linking the second device does not revoke the phone's session.
- The second device reads the same account-owned cloud data.
- An empty local second-device snapshot cannot erase the phone's cloud library.
- Restored history contributes to listening-time totals and play counts.
- Each device requires its own explicit history-sync consent.

### C. Bidirectional playback history

1. Play an eligible track on the second device.
2. Allow the event observer's debounce and background sync to run.
3. Return to the phone and trigger a normal account/membership refresh.
4. Verify the new event is restored on the phone.
5. Repeat in the opposite direction.

Expected:
- Events are unioned, not replaced.
- Repeated uploads do not duplicate the same event.
- Each restore pass is bounded to at most 250 events and 100 distinct song metadata lookups.
- Existing history is never silently truncated at the 5,000-event limit.

### D. Profile-name conflict handling

1. Confirm both devices show the same cloud profile name.
2. On one device, make a profile-name edit while offline.
3. On the other device, save a different profile name and allow it to sync.
4. Reconnect the first device and trigger profile sync.
5. Verify the stale edit is retained and the editor offers **Use cloud name** and **Keep my name**.
6. Test both choices separately.

Expected:
- A stale save cannot silently overwrite a newer cloud revision.
- **Use cloud name** fetches the latest server value.
- **Keep my name** performs a fresh cloud read and compare-and-swap write.
- A local name from another signed-in account is not automatically uploaded to this account.

### E. Clear and recovery behaviour

1. Disable automatic history sync on the phone and verify the second device remains independently opted in.
2. Re-enable on the phone.
3. Use the reviewed cloud-history clear action on one device.
4. Verify automatic history sync pauses on the other device rather than re-uploading stale local history.
5. Perform a new reviewed manual history backup, then explicitly re-enable sync.

Expected:
- Clear is a distinct action from ordinary append-only writes.
- A cleared cloud history is not silently repopulated by background sync.
- Re-enabling requires a new reviewed backup and explicit per-device consent.

### F. Local-data boundaries and recovery

1. Include a local-only/private track in the local library and confirm it is excluded from cloud history.
2. Confirm downloaded audio bytes, local file URIs, file paths, provider tokens and credentials are never present in cloud payloads.
3. Sign out and back into the same test account; verify the account-owned profile and cloud library restore.
4. If testing a different account is supported by the installation owner flow, verify the previous account's profile name is not silently seeded into it.

## Pass criteria

- Phone and second device remain linked to the same account.
- Profile name, favourites and playlist order match across devices.
- Listening history moves in both directions and updates derived listening totals.
- No destructive overwrite occurs from an empty or stale device snapshot.
- Profile conflicts require an explicit choice.
- History clear stops automatic re-upload until a reviewed backup and per-device opt-in occur.
- No local audio, local path, credential or provider-token data is uploaded.

Record the app version, QA artifact commit SHA, staging service commit SHA, test account alias (not email), device model/Android version, and pass/fail evidence. Never include access tokens, private keys, passwords or personal listening data in screenshots or logs.
