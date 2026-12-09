# PR #48 regression / AC14..18 evidence

2026-12-09, Asia/Saigon. Main `98660ae`; old #48 `cf883b1`; implementation `a006812`. Keep #48 Draft pending Lead/QA; no production residence navigation enabled.

## Root cause, exact reproduction

Two fresh disposable `_test` schemas on the same MySQL 8.4.0 instance, credentials and JDBC flags; Java 17.0.17, Maven 3.9.9. Unchanged ResidentUpdateMySqlIT and identical fixture migrations: main 9/9 PASS; #48 7/9 PASS.

- `headTransferAndRedactedAudit`: expected Updated, got Rejected. #48 introduced history-based eligibility, while the old fixture created no US-004 history/evidence. Under PR #50 the unknown member is ineligible.
- `secondAuditFailureRollsBackBothVersionsAndFirstAudit`: expected injected second-audit SQLException, but eligibility rejected before either audit. This is not a failed rollback.

Classification: approved eligibility / fixture-contract mismatch, not a broken version migration. Keep the business guard; install US-004 fixture migrations and explicit typed SYNTHETIC_TEST_ONLY baselines through the test verifier. Original assertions remain unchanged.

A separate first attempt using an already-populated US-004 test DB hit FK errors before assertions. That fixture isolation problem is distinct from the exact two failures. Disposable fixture cleanup now clears child evidence/request/history before parent residents; FKs remain enabled and production append-only rules remain intact.

## Final results

| Suite | PASS | Fail / error / skip |
| --- | ---: | --- |
| ResidentUpdateMySqlIT | 9 | 0 / 0 / 0 |
| ResidenceCompletionMySqlIT | 40 | 0 / 0 / 0 |
| ResidenceHeadReconciliationMySqlIT (13 inherited core + 12 new) | 25 | 0 / 0 / 0 |
| ResidenceMySqlIT | 13 | 0 / 0 / 0 |
| Boundary, audit, resident Service/search and production navigation | 72 | 0 / 0 / 0 |
| Backend total | 159 | 0 / 0 / 0 |
| Upstream US-003 real Service integration (13 unchanged AC01..06 assertions + AC07) | 14 | 0 / 0 / 0 |
| Upstream ResidentUpdateServiceTest | 36 | 0 / 0 / 0 |

US-003 Service is not on main/#48. A detached composition merged #48 with `origin/integration/s2-us003-prep` at `769f6a6` (merge `81b0a42`). Only the adapter fixture gained typed synthetic baselines/cleanup; upstream acceptance assertions stayed unchanged. AC07 additionally tests absent rejection, verified return acceptance and unverified evidence rejection through the real Service. No upstream branch changed.

## Reproduce

Use external private DB properties, explicit `BLUEMOON_MYSQL_TEST=1`, isolated `_test` catalogs, Java 17 and MySQL 8. Never point fixtures at shared/real data.

```powershell
mvn '-Dtest=ResidentUpdateMySqlIT,ResidenceCompletionMySqlIT,ResidenceHeadReconciliationMySqlIT,ResidenceMySqlIT,ResidenceSyntheticBoundaryTest,SessionAuditTrailTest,ResidentServiceTest,ResidentSearchServiceTest,ProductionNavigationTest' test
```

For Service proof, merge `a006812` into a detached checkout of `769f6a6`, apply [fixture patch](probes/pr48-us003-synthetic-fixture.patch), use a separate empty `_test` DB and set `BLUEMOON_US003_IT_ISOLATED=1`:

```powershell
mvn '-Dtest=ResidentEligibilityIntegratedMySqlIT,ResidentUpdateServiceTest' test
```

Raw logs and [structured counts](evidence/pr48-head-reconciliation/results.json) are tracked beside this report.

## Handoff and gates

[Final Service/DTO contract for Dev-3 #44](../design/us004-pr48-head-reconciliation-contract.md) maps US-003 AC07 and US-004 AC14..18. It covers server preview, explicit per-household confirmation, all-member version checks and atomic head/event/audit rollback. The old single-head correction input cannot authorize partial reconciliation.

AuditTrail transaction ownership is unchanged. SessionAuditTrail is unchanged from old #48 (its existing correction-link allowlist remains). ProductionModules equals main; published invoices and cutoff semantics are preserved. QA must integrate #44 on the new head and exercise the multi-household flow. Real BQT evidence for AC12 is NOT PROVEN: all test evidence is SYNTHETIC_TEST_ONLY. Lead/QA review and real-data acceptance remain blockers; neither US is marked DONE.
