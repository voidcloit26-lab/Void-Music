# Guardian V2 multi-device rollout

This change separates normal secondary-device enrollment from lost-device recovery.

## Behavior

- Existing V2 accounts are backfilled into `account_devices_v2`.
- A verified Clerk identity can enroll a new device through the signed `add_device` action.
- Secondary enrollment does not revoke other active devices or rotate the recovery credential.
- Explicit recovery still rotates the recovery credential and revokes every other active device.
- Every device must prove possession of its own P-256 key. A Clerk session alone does not grant playback or membership.
- The legacy `accounts_v2.device` column remains as the original/most recently recovered device for compatibility; authorization is checked against `account_devices_v2`.

## Staging order

1. Review `v2-stage-multi-device.sql`.
2. Back up the staging Neon branch.
3. Run the migration as `guardian_v2_stage_owner` against database `void_guardian_v2_stage`:
   `psql "$STAGE_OWNER_DATABASE_URL" -v ON_ERROR_STOP=1 -f guardian/deploy/v2-stage-multi-device.sql`
4. Verify that every row in `accounts_v2` has a matching active row in `account_devices_v2`.
5. Verify the runtime role has table SELECT, column INSERT on `account`, `device`, `added_at`, and column UPDATE only on `revoked_at`. The business role receives no access.
6. Deploy the matching Guardian V2 staging branch manually and run the full Guardian test suite plus two-device Android tests.

Do not deploy the application branch before the staging migration: `StageStore` intentionally fails closed if the table or exact grants are missing.

## Production

`v2-production-multi-device-candidate.sql` is a review candidate only. Do not run it until staging behavior, Android integration, account restoration, and rollback have been approved. Production database changes and Render deployments are not part of this branch work.

## Rollback

The migration is additive and does not remove or rewrite existing account rows, memberships, cloud-library snapshots, or recovery hashes. Do not drop the new table after devices have been enrolled. Roll back application code only after all new-device writes have been disabled and a reconciliation plan is approved.
