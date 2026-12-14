# Dev-2 final tasks: #48 and #49 preflight

Date: 2026-12-09 (Asia/Saigon). Main `98660ae81895d2e213e56f156649dd5a1370e075`; starting #48 `0ab5a44`; reviewed #49 `06a9d2f6e160798e92afb69ab9516fac22091325`.

## Changes and root cause

Normal recording had no server candidate-list API although correction preview already computed candidates. It also updated resident relationships without version predicates. The new API reuses verified history eligibility; recording now compares snapshots after locking, checks optional caller versions and performs guarded writes. No status repair, fabricated history or new module is introduced. The original constructor remains compatible.

Reconciliation and eligibility refusals contained literal English messages. They now return Vietnamese messages under the existing field keys; `ResidenceErrors` exposes stable keys and shared eligibility/stale text. SQL/internal exceptions still become generic SYSTEM_ERROR. Existing reconciliation stale errors keep the `reconciliation` key; new normal-record version refusals use `version`.

See [Dev-3 API/DTO ACK](../design/us004-pr48-head-reconciliation-contract.md#final-task-ack-for-dev-3-2026-12-09).

## Targeted verification

Java 17.0.17, Maven 3.9.9, real local MySQL 8.4.0; isolated `_test` catalogs and explicit synthetic opt-in. All residence evidence is SYNTHETIC_TEST_ONLY.

Backend selection: ResidenceCandidatesMySqlIT (33, including 25 inherited residence/reconciliation cases and 8 new cases), ResidenceCompletionMySqlIT (40), ResidentUpdateMySqlIT (9), ResidenceSyntheticBoundaryTest (3), SessionAuditTrailTest (4): **89 PASS, 0 failures/errors/skips**. Do not count reruns as new coverage.

Final candidate-suite confirmation after preserving the missing-replacement validation semantics: **33 PASS, 0 failures/errors/skips**. This includes a nonexistent replacement-ID assertion and is a rerun of the same 33 cases.

New cases cover read-only sorted same-household candidates, permanent/temporary eligibility, registration effective date, absence at effective time, terminal final state, missing verification, stale list, stale personal versions, simultaneous departure/absence with exactly one winner, Vietnamese reconciliation/errors, sanitized injected SQL error, full rollback, input validation and RBAC. Existing correction/audit failure tests verify all-household rollback and versions.

Reproduce using private external DB config and `BLUEMOON_MYSQL_TEST=1`:

```powershell
mvn '-Dtest=ResidenceCandidatesMySqlIT,ResidenceCompletionMySqlIT,ResidentUpdateMySqlIT,ResidenceSyntheticBoundaryTest,SessionAuditTrailTest' test
```

Initial attempts failed before business assertions: stopped local MySQL, then test trigger creation needed the local test instance's `log_bin_trust_function_creators` setting. The instance was started and its test setting restored. No application migration or production permission was changed.

## US-003 AC07 review

Preflight `ResidentUpdateDAO.headEligibility(expected)` locks household then resident, compares full snapshot/version, calls `ResidenceHeadEligibility.blocked(c,id,household,instant)` and rolls back its read transaction. Service maps STALE to existing CONFLICT and INELIGIBLE to VALIDATION_ERROR/eligibility. Commit independently locks household then residents in ID order, checks both snapshots/versions and the same helper, then uses version predicates; event/head/audit failures roll back together.

There is no Service-to-Service eligibility dependency. Shared DAO helper/timeline and US-004 history/completion migrations from #48 must reach main before #49. #49 already contains old #48. Final #48 composition has one adjacent-line merge conflict in ResidentUpdateDAO: retain #49's explicit household argument and #48's localized ResidenceErrors.INELIGIBLE. Reviewed in detached composition `5d85b33`; no Dev-1 branch/code was rewritten.

**ACK for the scoped preflight contract.** Detached composition regression: ResidentEligibilityMySqlIT **16 PASS**, ResidentUpdateIntegratedMySqlIT **13 PASS**, ResidentUpdateServiceTest **40 PASS**; total **69 PASS, 0 failures/errors/skips**. This verifies AC07 status/version races, bypassed-preflight rejection and original US-003 rollback/permission/version behavior on the new #48 implementation. UI was not rerun by Dev-2 in this final-task review.

```powershell
# Separate isolated US-003 test catalog, plus BLUEMOON_US003_IT_ISOLATED=1
mvn '-Dtest=ResidentEligibilityMySqlIT,ResidentUpdateIntegratedMySqlIT,ResidentUpdateServiceTest' test
```

Raw [backend log](evidence/pr48-final-tasks/backend.txt), [final candidate log](evidence/pr48-final-tasks/candidates.txt), [preflight composition log](evidence/pr48-final-tasks/preflight.txt) and [structured results](evidence/pr48-final-tasks/results.json) are included for QA.

## Open gates

Engineering review readiness does not close UI/QA/PO acceptance. Dev-3 must integrate the final API/DTO and rerun UI reconciliation/recording QA. #49 must synchronize with final #48, resolve the documented guard conflict and follow the #48-before-#49 dependency. AC12 real BQT evidence remains **PARTIAL/BLOCKED**. No merge, deployment or production enablement is authorized or performed.
