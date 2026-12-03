# VOID Guardian production preflight evidence — 2026-12-03

Public release remains NO-GO. Build 1309 remains the private QA baseline.

## Actual infrastructure execution

- Neon organization plan verified Free; new isolated project little-bonus-72704693 (void-guardian-v2-production), PostgreSQL 17, AWS Singapore. Initial create request rejected a custom suspend interval; retried with provider defaults, without plan upgrade.
- Main branch br-solitary-frog-bidcb112 (production-preflight), database void_guardian_v2_prod. Exact schema commit fc774acaf7512fdbf3c5e0c7081faf7801898d2f applied in a single PostgreSQL transaction (80 statements).
- Verified inventory: 19 tables, 1 claim history view, 2 maintenance functions. Both application roles NOLOGIN, NOINHERIT; no elevated role flags, owner/sibling membership, database TEMP/CREATE or schema CREATE. Maintenance execution denied for both roles. Main accounts table confirmed empty.
- Actual PostgreSQL catalog audit: 40 table/view-role rows x 8 privileges + 190 column-role rows x 4 privileges = 1,080/1,080 matched. No missing/truncated rows. Includes owner/private library and recovery separation, activation column-level grant separation, append-only business audit, read-only release registry.
- Synthetic QA branch br-bold-morning-bi62adj3: four synthetic accounts/memberships (annual, lifetime, suspended, revoked), one legacy library, one extended library, two claim-history records. Separate copy br-restless-tooth-bisdxuec restored the same five SHA-256 dataset digests exactly. The provider rejected a snapshot of the non-root QA branch; used a child recovery copy for the synthetic rows instead.
- Root schema snapshot snap-lucky-recipe-bi3jn4r3 restored non-finalizing into br-odd-bonus-bis1p61k. Restored inventory matched: 19 tables, 1 view, 2 functions, 0 accounts, 2 disabled logins. Original root remained unchanged; no finalize, no staging data transfer. This proves schema snapshot restoration and synthetic branch-copy recovery, not real customer migration or independent off-provider disaster backup.

## New backend source

production_grants.py checks exact table/column privilege inventory, ownership, sequence and function grants. production_transactions.py gates connection configuration, session identity, startup grants and every transaction, with the shared advisory lock. production_stores.py composes these into unmounted account/business storage candidates.
18/18 local Python tests executed: 11 grant-policy cases (including every individual permission-bit mutation), 7 mocked transaction lifecycle cases. The transaction tests patch the imported production-target/session verifiers; local interface stubs were used only for those already-committed dependencies. No real psycopg login test and no full backend API or Android integration run. Store candidate syntax compiled only. Service roles remain NOLOGIN; do not mount any production endpoint until credentials, complete protocol/factory integration, hardware and legal gates pass.

## Remaining external gates

Clerk production instance, verified domain/DNS, production JWT template, owner MFA, secure secrets and independent trust anchors are not provisioned. Do not copy staging credentials. For hardware attestation use the Android-maintained server verifier https://github.com/android/keyattestation with current Google trust anchors, fresh revocation status, verified challenge/key/application identity/boot properties and atomic one-use enrollment. No replacement of existing keys before authenticated transition. Actual Android SDK build, signed release and physical device acceptance remain unexecuted. Provider permissions, operator/legal review and corresponding source for exact distributable revision remain outstanding. Existing staging services and private build 1309 were not changed.
