-- Additive, production-only migration. Execute as the schema owner.
CREATE TABLE guardian_v2_prod.owner_request_budget_v2 (
    singleton INTEGER PRIMARY KEY CHECK(singleton=1),
    window_start BIGINT NOT NULL CHECK(window_start>0),
    used INTEGER NOT NULL CHECK(used BETWEEN 1 AND 60)
);
REVOKE ALL ON guardian_v2_prod.owner_request_budget_v2 FROM PUBLIC, guardian_v2_prod_runtime, guardian_v2_prod_business;
GRANT SELECT, INSERT, UPDATE ON guardian_v2_prod.owner_request_budget_v2 TO guardian_v2_prod_business;
