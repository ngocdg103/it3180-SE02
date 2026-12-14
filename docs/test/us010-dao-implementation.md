# US-010 DAO verification — 09/12/2026

Branch `feature/us010-dao-implementation`, base PR #56 `b12f081d9831823a1bdecda6a2cdd13f1f4b11c8`.
Dev-1 evidence, not PO independent acceptance. [Contract and AC mapping](../design/us010-dao-implementation-handoff.md).

Environment: Eclipse Temurin JDK 17.0.21.1+2 (Enforcer enabled), Maven 3.10.2,
MySQL Community 8.4.13.1. Local instance bound to 127.0.0.1:33326 with separate workspace datadir;
no installed service/production/demo database was used. Runtime and credentials are outside the repo.

| Verification | Tests | Failures/errors/skipped | Result |
|---|---:|---|---|
| ContributionDAOTest | 4 | 0/0/0 | PASS |
| ContributionMySqlIT | 8 | 0/0/0 | PASS |
| FeeTypeDAOTest, FeeRateDAOTest, HouseholdQ17DAOTest | 21 | 0/0/0 | PASS |
| RoleBasedAuthorizationServiceTest, SessionAuditTrailTest | 113 | 0/0/0 | PASS (existing shared behavior) |
| FeeTypeMySqlIT, FeeRateMySqlIT, HouseholdMySqlIT, ReceiptMySqlIT | 35 | 0/0/0 | PASS |

Total unique selected tests: 181. Shared RBAC regression does **not** prove the new US-010 Service matrix:
the Service implementation remains Dev-3's dependency. Missing-session real audit failure is tested,
but ADMIN-write denial, RESIDENT-list denial, stale/session coordination and UI messages await that owner.

Unit/DAO regression command:

```powershell
mvn -q '-Dtest=ContributionDAOTest,ContributionMySqlIT,FeeTypeDAOTest,FeeRateDAOTest,HouseholdQ17DAOTest,RoleBasedAuthorizationServiceTest,SessionAuditTrailTest' test
```

New MySQL tests require `US010_MYSQL_URL` and optionally US010_MYSQL_USER/US010_MYSQL_PASSWORD.
They reject any catalog except **bluemoon_us010_dao_test**. Prepare an exclusive disposable schema with
schema.sql, US-001, US-005/006/007/008 and US-019 before running; ContributionMySqlIT applies US-010 twice.
Use a fresh schema per independent run/process. They create synthetic households/campaigns and retain
append-only audit rows. Never point this fixture at shared databases. No FK checks are disabled.

Existing MySQL regression runs separately with `BLUEMOON_MYSQL_TEST=1` and BLUEMOON_DB_* targeting
**bluemoon_us010_regression_test**, using an account restricted to that schema:

```powershell
mvn -q '-Dtest=FeeTypeMySqlIT,FeeRateMySqlIT,HouseholdMySqlIT,ReceiptMySqlIT' test
```

Final new-test boundary run:

```powershell
mvn -q '-Dtest=ContributionDAOTest,ContributionMySqlIT' test
```

Coverage includes exact whole money and DECIMAL capacity, 20/100/255 field boundaries, inclusive date
endpoints/future/outside range, missing references, repeat contributions, same-key retry/conflict,
8 concurrent identical requests, concurrent conflicting payloads and distinct keys, duplicate campaign,
audit failure/caller rollback and real audit redaction. Readback confirms invoices/receipts/credit stay empty.
No campaign mutation APIs or tests were added.

Initial environment attempts failed before tests (network-restricted dependency download; JDK 21 rejected
by Enforcer). Dependencies were downloaded and JDK 17 used without disabling Enforcer. First MySQL run
failed because a synthetic apartment code violated the existing Pxxxx constraint; fixture corrected to
P0130 and INSERT IGNORE removed to expose future constraint failures. Final results above supersede
that fixture failure; no production rule was relaxed.

Diff check and dry merge results are recorded on the implementation PR against its exact code SHA.
Contract acknowledgment from Dev-2/Dev-3, integrated Service/UI tests and PO independent acceptance
remain pending; these tests do not declare US-010 DONE.
