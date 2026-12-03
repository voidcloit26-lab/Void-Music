# Production release execution handoff — 2026-12-03

Public distribution remains blocked. Optional hardware attestation remains deferred; private APK 1309 (version code 81) and staging are unchanged.

## Executed live PostgreSQL smoke

On isolated synthetic recovery branch br-restless-tooth-bisdxuec, project little-bonus-72704693, database void_guardian_v2_prod, executed a PostgreSQL DO block with rollback-only synthetic fixtures. The database owner temporarily received SET permission for both NOLOGIN service roles in a nested subtransaction, exercised actual restricted SQL operations with SET LOCAL ROLE, then rolled back the subtransaction deliberately.

18/18 assertions passed: business code issuance; denial of business library access, recovery reads and code redemption; runtime account/identity registration; first code claim and duplicate claim rejection; denial of runtime issuance and cancellation; claim history visibility; revisioned extended library write; denial of runtime release publication and maintenance execution; business suspension; audit append; denial of audit rewrite and business release publication; final rollback. Synthetic audit insertion used an explicit fixture ID to avoid identity sequence advancement. Final owner query: 4 synthetic accounts, 4 memberships, 2 history records, 0 releases, no retained SET permissions for either role. No customer data, no main database changes, no service role credentials. This is SQL-level single-session testing, not a running application API or concurrent authentication test.

## Production Android gate

The current private builder branch qa/void-consolidated-1309-20261202 (2f34d637f11850dc3ff567ece2a5b9a5dc3ce3e7) pins source 4218e042c2c476207737b8f7f7747051918dd605, staging origin and test Clerk key, private native RPC authorization, version code 81 and stable updates disabled. It is not a production workflow. Do not run it as final production release.

Production Gradle config now additionally requires version code greater than 81, the established permanent signer fingerprint, and no private-test-only Discord AAR. Private builds are not changed. The disabled native SDK is a deliberate distribution precaution; restoration requires separately documented redistribution rights and reviewed compatible build configuration. This does not establish permission to stream or download third-party music, nor does it remove any other provider or GPL obligations. Source change reviewed; full Android/Gradle compilation not executed.

## Single consolidated build prerequisites
- Production source revision pinned in a separate manually triggered builder branch; preserve existing 1309 workflow. Do not use automatic builds.
- Complete live Clerk instance, domain verification and owner MFA, JWT audience void-music-api, live publishable key and corresponding server credentials in secure configuration. No chat or repository secrets.
- Separate HTTPS production account and business origins; APK origin exactly matches account origin. Prepare independent release and lease P-256 public keys; keep signing keys separate. Build settings: VOID_STABLE_UPDATE_ENABLED=true, VOID_V2_PRODUCTION_ENABLED=true, VOID_CLERK_QA_ENABLED=true, VOID_GUARDIAN_V2_ENFORCED=true, VOID_STABLE_VERSION_CODE (>81), VOID_STABLE_VERSION_NAME (semantic version), VOID_RELEASE_POLICY_PUBLIC_KEY, VOID_RELEASE_APK_ORIGIN, VOID_V2_PRODUCTION_ORIGIN, VOID_V2_PRODUCTION_BUSINESS_ORIGIN, VOID_V2_PRODUCTION_LEASE_PUBLIC_KEY, VOID_V2_PRODUCTION_CLERK_PUBLISHABLE_KEY, OFFICIAL_SIGNING_CERT_SHA256 (permanent pin). Leave VOID_CLERK_QA_PUBLISHABLE_KEY, VOID_NATIVE_RPC_AAR, private native RPC opt-in and protected client integration secrets unset or disabled. Signing keystore via existing private build secret storage.
- Obtain provider rights or implement and test permitted catalog variant. Confirm operator legal/retention/refund/rights policies and complete corresponding source. Do not approve public release merely because configuration passes.
- Run complete regression/dependency/security gates and compile release once. Verify APK package/version, permanent certificate, SHA-256, no private SDK/secret artifacts and exact corresponding source. Publish approved APK privately to authenticated delivery storage; sign initial release policy with independent release key, record matching sequence/hash/size/expiry. Enable only production-specific credentials/services after verified setup, then device acceptance before any public distribution.

## Render
Workspace inspected: existing staging and unrelated services unchanged. No new idle services started. Render free instance hours are shared across the workspace, and exhaustion can suspend all free web services. Deploy dedicated account and business services once real configuration and release asset exist, with autodeploy disabled and reviewed pinned revision. Existing factories: guardian.production_factory:create_account_app() / create_business_app(). Separate DSNs and secure secrets; business one worker pending shared budget, both require verified upstream limits. Configure /healthz, verify actual customer/owner login and code lifecycle; do not set approval flags prematurely. No paid upgrade authorized.

## External dependencies
Clerk dashboard is not connected and requires owner authentication/domain verification. No production credentials obtained. Provider licensing and operator approval are unresolved. Android build environment, production inputs and real-device acceptance remain required. No Codemagic or Android build was started.
