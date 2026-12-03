# Migration reconciliation rehearsal — 2026-12-03

Offline module only. No staging customer data was read or copied. No migration or backup restoration was performed.

Run from repository root: python -m unittest guardian.test_production_target guardian.test_migration_reconcile -v

28/28 synthetic tests passed locally (14 configuration, 14 reconciliation). Account snapshots use stable IDs, membership kind/state/expiry, library revision and canonical library/history digests. Comparison rejects malformed or duplicate entries and returns only aggregate discrepancy counts. It detects changed entitlements, missing/extra accounts and library/history differences.

Before integrating: design a versioned canonical manifest format for all applicable library/history and claim records, trusted consistent snapshot exporters, independent source/target identity and expected inventory checks (empty snapshots alone prove nothing), issuer/subject ownership mapping with fresh authentication, device key re-enrollment and recovery/code digest rotation. Do not copy staging HMAC digests as production credentials. Confirm account counts and source freeze/cutover journal. Rehearse an actual backup/restore with synthetic records and verify post-cutover write reconciliation before rollback. No equal-manifest result authorizes production access, credential migration or release.
