# Attestation API and PostgreSQL QA evidence — 2026-12-03

18 local HTTP adapter tests and 13 enrollment tests executed (31 total), using real P-256 keys, synthetic SQLite, mocked enrollment/auth/rate limit dependencies and a local reconstruction of the relevant device decoder and policy plus minimal exception stubs. No real Clerk session, Android certificate chain, Android client or production HTTP deployment was tested. Public launch remains NO-GO.

AttestationAPI is an unmounted adapter requiring injected authorization and request budget. Bounds request and certificate sizes, rejects duplicate/extra JSON fields, cookies, browser origins, query parameters, wrong methods, malformed keys and unauthorized requests, and returns sanitized errors. It never interprets client evidence as verified claims.

Live PostgreSQL QA: new child branch br-delicate-sea-bi1p478z of synthetic fixture branch br-bold-morning-bi62adj3 within isolated production-preflight project little-bonus-72704693. Seven candidate DDL statements applied successfully, 40/40 targeted table/column permission comparisons matched, four synthetic accounts remained, zero tickets and zero enrolled-device markers. Both service roles are NOLOGIN. Main production-preflight schema not modified. Existing catalog guard still expects original schema; adopting the candidate requires coordinated updated grant inventory and further integration tests. No actual rebind executed in PostgreSQL; transaction tests are SQLite only.

The official Android server-side verifier, atomic marker invalidation on recovery, lease issuance enforcement, first enrollment and response-loss recovery are outstanding. Do not mount routes until those dependencies, deployment security and licensing are verified.
