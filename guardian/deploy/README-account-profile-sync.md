# Account profile-name synchronization (V2)

## Contract

The app's editable profile name is account data, not an authentication identity field.
The V2 API stores it in `account_profile_v2`, keyed by the Guardian account ID.

- `profile_name_read` returns `{revision, display_name}`; an account without a saved name returns revision `0` and `null`.
- `profile_name_write` accepts `{revision, display_name}` and uses compare-and-swap.
- Every request is bound to the verified Clerk subject, active device proof, and resolved account.
- A stale revision returns a conflict; clients must re-read before attempting another update.
- Names are trimmed, NFC-normalized, 1–32 Unicode code points, and reject control/bidi override characters.
- The profile name is separate from Clerk first/last name and from cloud music-library metadata.

## Database

- SQLite test/prototype storage creates the table through `CloudStore`.
- Staging candidate: `v2-stage-account-profile.sql`.
- Existing-production candidate: `v2-production-account-profile-candidate.sql`.
- Fresh-production schema includes the table in `v2-production-initial.sql`.
- Runtime access is SELECT plus column-scoped INSERT/UPDATE; the business role receives no access.
- Production catalog checks include the exact table and column privilege inventory.

## Required rollout

1. Merge and validate the multi-device and empty-snapshot safeguard PR.
2. Review and merge the backend profile API change.
3. Back up and inspect the staging database; apply the staging candidate manually as the staging schema owner.
4. Verify the staging runtime role's exact grants and run account/device isolation tests.
5. Implement the Android bridge from `ProfileStore` to the signed profile actions. On a newly linked device, pull a non-empty cloud name; on a first linked device, upload a non-empty local name only when no cloud name exists. Use revisions and surface conflicts rather than silently overwriting.
6. Test phone-to-PC and PC-to-phone, including offline edits and account switching.
7. Only after staging acceptance, prepare a separately approved production migration and deployment.

**No SQL in this directory is automatically applied by the app or CI.** Do not apply either migration candidate to production as part of this PR. This backend endpoint alone does not complete Android profile synchronization.
