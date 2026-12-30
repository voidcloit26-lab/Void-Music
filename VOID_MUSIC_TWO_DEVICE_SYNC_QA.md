# VOID Music two-device synchronization QA

This is a manual end-to-end checklist for the QA-only Guardian V2 build. It is not a release procedure.

## Preconditions

- Use a dedicated test account with non-sensitive test data.
- Use two installations: the Android phone and a second Android installation (another phone or an Android emulator running on the PC).
- Both installations must use the same Guardian V2 staging environment and the same account.
- Use the single QA-only APK artifact produced by the combined two-device integration PR. It includes profile-name sync and automatic listening-history sync in the same build.
- The staging account API must include the reviewed PR #2, PR #4 and PR #8 backend changes, and the staging database migrations must have been reviewed and applied by the database owner.
- Do not use production accounts or production data for this test.
- Download only the Actions artifact named `void-guardian-v2-qa-apk-not-release` from the combined integration PR. It is a QA artifact, not a signed release APK, and is retained for three days.

## Verified sync behavior contract (source review: 2026-12-30)

- Profile name sync is a separate account-bound operation and may apply the cloud name after a verified session refresh.
- The base cloud library contains eligible favorites and **independent editable playlists**, not every provider-managed playlist or the entire local music library.
- First base backup is explicitly reviewed. After consent, automatic base sync is additive upload-only; it does **not** automatically restore a new device.
- A second device must use **Restore my saved library** in VOID Account and confirm the reviewed restore. Sign-in or device linking alone does not populate favorites/playlists.
- Automatic base backup should be enabled on the second device only after its local snapshot matches the cloud baseline. A mismatch requires review.
- Album/artist metadata uses a separate extended backup and reviewed restore. Its automatic mode uploads additions but does not automatically restore.
- Listening history requires a reviewed manual history backup and separate explicit consent on each device. Its automatic pass appends local events and restores missing cloud events.
- Explicit playback-preference sync currently covers repeat and shuffle, not theme. Downloads, audio bytes, local paths and provider credentials are excluded.


**Historical infrastructure note (2026-12-05):** the staging/production services and Neon schemas were recorded as older than the profile/history integration at that time. This is stale evidence, not a statement about today's live state. Recheck the exact Render service commit, Neon migration state and environment before running QA. PR #9 did not itself deploy services or apply migrations. Do not run this test against production.

## Test matrix

### A. First device: seed a known cloud state

1. Sign in on the phone using the dedicated test account.
2. Set a distinctive test profile name, for example `VOID Phone Test`.
3. Add at least two favourites.
4. Create a playlist with at least three tracks; record its name, playlist ID if visible, and exact track order.
5. Play several eligible non-local tracks long enough to create distinct history events.
6. In VOID Account, open the base library backup controls, review **Review first cloud backup**, and confirm the favorites/independent-playlist snapshot. Record its revision.
7. Open the extended-library backup controls, enable the manual **Include my listening history** option, review the preview, and confirm the extended history backup.
8. Record the base and extended cloud revisions and the history event count shown by the app.
9. Enable automatic base-library backup only after the local/cloud snapshot match is confirmed. Enable automatic listening-history sync on the phone only after reviewing the history backup.

Expected:
- The cloud snapshot contains the phone's favourites, playlist order and reviewed history.
- No audio files or local file paths are uploaded.
- Automatic-history consent is stored on the phone only.

### B. Second device: link and restore

1. Install the same QA build on the second device.
2. Sign in using the exact same test account.
3. Complete the supported **Link this device** flow, which must send the `add_device` action.
4. Do **not** use **Recover existing account** for ordinary second-device setup. The `recover` action intentionally revokes the other registered devices and rotates the recovery secret.
5. Verify the phone remains signed in and linked.
6. Verify the profile name after the verified account refresh. Do not assume favorites/playlists will appear automatically.
7. In VOID Account, choose **Restore my saved library**, review the preview and confirm the base restore. This explicit action is required on a fresh device; sign-in/linking alone does not restore the base library.
8. Open the extended-library controls and use **Review extended restore** to review and confirm albums/artists and any selected history restore. Separately enable automatic history sync on Device B only after its own consent flow succeeds.
9. Enable automatic base-library backup on Device B only if the app confirms the local snapshot matches the remote baseline. If there are local-only differences, stop and review; do not force a baseline.
10. Allow bounded history/catalog restore batches to finish; do not force-close the app during the initial restore.

Expected:
- Linking the second device does not revoke the phone's session.
- Ordinary second-device setup uses `add_device`; `recover` is reserved for account recovery and intentionally revokes other devices.
- The profile name is associated with the same verified account.
- After the explicit **Restore my saved library** action, eligible favorites and independent playlists are present with the same order.
- Provider-managed playlists, local/private tracks, downloads and audio bytes are not expected in the base cloud snapshot.
- Extended albums/artists appear only after the reviewed extended restore.
- History appears after the reviewed restore or after Device B's own history-sync consent and a successful bounded pass.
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
3. Sign out and back into the same test account; verify the account-owned profile, then explicitly restore the base library again. Re-enable history sync only through that device's own consent flow.
4. If testing a different account is supported by the installation owner flow, verify the previous account's profile name is not silently seeded into it.

## G. Reconnect and session-restoration safety

1. On Device A, link the test account using the supported `add_device` path and verify the local library owner marker is MATCH.
2. Confirm the signed Guardian lease is cached and playback is authorized.
3. While the app is active, exercise controlled offline→online transitions and token refresh/session restoration using a test build with sanitized state-transition logging.
4. Verify a temporary Clerk initialization/user/session-flow gap locks playback safely but does not delete the encrypted cached lease or local library-owner marker.
5. Restore the same Clerk subject/session and verify the existing lease can be revalidated without recovery or a new account registration.
6. Separately test a true session replacement, explicit sign-out, account switch, authoritative server revocation, Keystore read failure and corrupt cache. Each must follow its explicitly defined recovery path.
7. Verify that only explicit sign-out/account switch or an authoritative revocation clears the lease cache. Never log raw tokens, recovery codes, cookies or private profile data.

Expected:
- Unknown/initializing auth state is not treated as proof of permanent revocation.
- Playback remains fail-closed while authorization is uncertain.
- A transient state does not destroy the cached lease or force a new account registration.
- Explicit revocation and sign-out still invalidate access.
- Re-login and ownership verification succeed for the same account after a recoverable transient interruption.

## Pass criteria

- Phone and second device remain linked to the same account.
- Profile name matches after account refresh; eligible favorites and independent playlist order match after explicit base restore.
- Listening history moves in both directions and updates derived listening totals.
- No destructive overwrite occurs from an empty or stale device snapshot.
- Profile conflicts require an explicit choice.
- History clear stops automatic re-upload until a reviewed backup and per-device opt-in occur.
- No local audio, local path, credential or provider-token data is uploaded.

Record the app version, QA artifact commit SHA, staging service commit SHA, test account alias (not email), device model/Android version, and pass/fail evidence. Never include access tokens, private keys, passwords or personal listening data in screenshots or logs.
