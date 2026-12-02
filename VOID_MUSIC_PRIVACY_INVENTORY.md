# VOID Music — technical privacy inventory (staging review)
 
This is an internal engineering inventory, not a published privacy policy or legal clearance. On 2026-12-01 the Guardian staging database schema was inspected using information_schema metadata only. No individual records, secrets or backup payloads were retrieved.

| Category | Observed staging schema |
|---|---|
| Account and device binding | accounts_v2: account identifier, device identifier, recovery field, creation time; external_identity_v2: identity/account mapping |
| Membership and activation | memberships_v2, activation_codes_v2, invitations_v2, collective_codes_v3, collective_redemptions_v3: code digests, membership kind, expiry, cancellation, redemption identifiers/timestamps, collective limits and previous/new expiry |
| Historical claims | claim_archive_v6, claim_history_v6: digest, account, kind, claim time, collective flag, previous/new expiry |
| Optional cloud library | cloud_library_v2 and extended_library_v4: account, revision, payload, update time |
| Security and throttling | proof_challenges_v2, identity_budget_v2, request_budget_v2, business_login_budget_v2, business_session_v2: challenge/identity/session identifiers or digests, windows, counts and expiry |
| Owner operations | business_audit_v2: actor, action, target, detail and time; business_settings_v2: reference price |
| Release service | releases_v2, release_downloads_v2: signed release metadata, download token/session digests, identity, account/device binding and expiry |

## Retention and safeguards

- The maintenance preview currently covers only expired/cancelled unclaimed activation codes and archived consumed code history; it does not delete account, membership, library or security audit data.
- Archive history remains readable through its restricted view by application roles. Direct archive table access and maintenance execution are denied to those roles.
- The installed app preserves the existing local-library owner marker on sign-out; a mismatched account is denied, not silently routed to that library. Multi-account storage isolation is a future implementation, not a shipped capability.
- Optional cloud backup disclosures must accurately describe eligible online data; do not claim all app data is local. Native Discord artwork sharing is separately controlled; do not claim unrelated providers are owned by VOID.
- The schema alone cannot establish actual backup contents, retention periods, encryption at rest, deletion SLA, data residency of all providers, external processor logs, or legal obligations.

## Before public distribution

Review actual payload schemas and retention/erasure workflows; confirm operator contact, data request handling, third-party processors and their terms, authorization boundaries, restoration tests, and corresponding source/SDK distribution permissions. Keep staging-only and payments-disabled restrictions until separately approved. Do not publish this internal inventory as a privacy policy.

## Additional local source change (not shipped)

The development branch now records a 32-character internal owner account ID and a domain-separated SHA-256 digest of the verified Clerk subject in an app-private no-backup identity record. This is pseudonymous account-related data, not anonymous data. It excludes tokens, passwords and recovery codes; it is retained locally across sign-out to prevent ambiguous enrollment routing. New enrollment still requires verified owner evidence in the current process. Public privacy wording and erasure handling must account for this record before multi-account release. No new server payload or live data collection was activated by the source change.

## Protected third-party backup separation (development only)

Legacy Dropbox, OneDrive and WebDAV credentials and pending OAuth records are retained locally, but the protected build will no longer open them or offer provider sign-in/listing/upload/restore. It cancels the old scheduled backup work when invoked. This is not credential deletion, remote token revocation or a promise that historic provider-side data is erased. Separate opt-in VOID Account synchronization is unaffected. Review retention and explicit owner-authorized erasure before public distribution.

## Approved single-account scope — 2026-12-02

Secondary enrollment is excluded. The development-only extra hashed subject identity record described above is no longer written or read by the application runtime; no migration or deletion of an existing record is performed. The original internal-account ownership marker remains necessary. New account registration is denied on a claimed or unreadable installation. Original-account recovery, renewals and remote account operations retain their existing authorization requirements. No multi-account release work is required.

## Pinned 1307 payload and disclosure correction — December 2, 2026
Reviewed exact source 2c1b4fd29d04920c529b5224ccc82d975d3c5813: CloudMetadata.kt, ExtendedLibraryV1.kt, guardian/cloud_store.py, guardian/extended_library_v4.py and discord/PresenceSettings.kt. Base schema permits favorites, playlist ID/name/ordered tracks, and theme/repeat/shuffle. Extended schema permits public album/artist IDs and separately opted-in song ID, timestamp_ms and played_ms. This is listening history, distinct from excluded search history. Both backend normalizers cap serialized payload at 512 KiB; extended history max 5,000 records and albums/artists max 1,000 each. Opt-out does not erase prior remote history: _replace preserves existing history when incoming history is null unless clearing. clear_history clears history specifically; clear and clear_library save revisioned empty snapshots. Account/identity, membership, audit, external service logs and backups are separate, and no full-account deletion workflow or verified processor retention period is established by these stores. Default presence and public-artwork sharing flags are false in PresenceSettings; runtime confirmation still required. Main manifest declares microphone, overlay, local audio/storage, local network/Bluetooth, notification, package-install and foreground-service permissions; audit merged manifest and feature-scoped runtime use before public distribution. No data payload, account record, production setting or APK was modified. No assertion that opt-out race correction on later finalization source is contained in 1307.
