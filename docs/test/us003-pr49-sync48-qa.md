# US-003 PR #49 synchronization with final #48

Date: 2026-12-09 (Asia/Bangkok). Tested composition: `90c6acd83c7d7cb9a1017a526972607ae3809a37`.

Fetched origin/main: `98660ae81895d2e213e56f156649dd5a1370e075`.
Merged exact #48 head `0ce5f749949b9f28398dae8a931b7eb80da1ad3e` into
`integration/s2-us003-prep`, preserving #49's original `06a9d2f` and dependency
ancestry. No backend cherry-pick, duplicate implementation or force push.

## Contract review

[Dev-2 preflight ACK](https://github.com/ngocdg103/it3180-SE02/pull/49#issuecomment-7538595921)
is scoped to the US-003 extension at `06a9d2f`. The one adjacent-line conflict
was resolved exactly as instructed: retain
`ResidenceHeadEligibility.blocked(c, candidateId, before.maHo(), Instant.now())`
and return `ResidenceErrors.INELIGIBLE` under the existing `eligibility` key.

Service still validates permission, confirmation, household and expected versions
before preflight. STALE maps to CONFLICT and ineligibility to VALIDATION_ERROR.
Preflight locks household before resident, compares the complete snapshot and
rolls back its read transaction. Apply independently locks household then resident
IDs, rechecks both snapshots, versions and verified history, and uses version
predicates. Business/head/version/audit writes remain atomic. Preflight does not
authorize a later write. No validation or optimistic locking was removed.

ResidenceDAO, ResidenceReconciliation, ResidenceHeadEligibility, ResidenceTimeline
and database migrations are byte-identical to the new #48 dependency. Required
helpers, history/completion migrations and the transaction guard are still absent
from main through #48; they must be reviewed and merged before #49.

## Verification

JDK 17.0.21 / Maven 3.10.2, enforcer enabled, real MySQL 8.4.13 on
task-owned loopback port 33319. Separate isolated `bluemoon_dev1_us003_integrated_test`
and `bluemoon_dev1_us003_regression_test` catalogs; external private configuration,
`BLUEMOON_MYSQL_TEST=1` and `BLUEMOON_US003_IT_ISOLATED=1`.
Fixtures use explicit SYNTHETIC_TEST_ONLY evidence, never fabricated VERIFIED_BQT.

| Selection | PASS | Failures / errors / skips |
|---|---:|---|
| ResidentEligibilityMySqlIT | 16 | 0 / 0 / 0 |
| ResidentUpdateIntegratedMySqlIT | 13 | 0 / 0 / 0 |
| ResidentUpdateUiMySqlIT | 3 | 0 / 0 / 0 |
| Service/UI/wiring/US-002/RBAC/audit targeted | 229 | 0 / 0 / 0 |
| ResidenceCandidatesMySqlIT (includes 25 inherited reconciliation cases) | 33 | 0 / 0 / 0 |
| ResidenceCompletionMySqlIT | 40 | 0 / 0 / 0 |
| ResidenceSyntheticBoundaryTest | 3 | 0 / 0 / 0 |
| ResidentUpdateMySqlIT DAO regression | 9 | 0 / 0 / 0 |

[MySQL/UI raw log](evidence/pr49-sync48/mysql.txt),
[targeted raw log](evidence/pr49-sync48/targeted.txt),
[US-004/DAO regression raw log](evidence/pr49-sync48/regression.txt).
Final selections total **346 tests PASS**, zero failures/errors/skips; no full
suite or independent QA acceptance is claimed. US-004 regression covers candidate
eligibility, caller versions, concurrent departure/absence, multi-household
reconciliation and completion/audit rollback.
The initial sandboxed targeted attempt failed on Maven-cache lock permissions
before tests; the complete selection passed after rerun with cache access.
JavaFX emitted its existing unnamed-module warning; both UI selections completed
with BUILD SUCCESS. No business assertion or fixture was changed for this sync.

| AC | Engineering evidence on this composition |
|---|---|
| AC01 PASS | Personal read-back; immutable identity/household/date and invoice snapshots |
| AC02 PASS | Invalid/missing/duplicate inputs preserve full business/audit state |
| AC03 PASS | Unauthorized Service writes denied; ACCOUNTANT read retained |
| AC04 PASS | Stale versions and concurrent same-version writes preserve one winner |
| AC05 PASS | Explicit same-household transfer advances both versions; stale editor rejected |
| AC06 PASS | Masked session audit; first/second audit failure and lost session roll back all writes |
| AC07 PASS | Shared eligibility preflight + transaction recheck; present/absent/terminal/unverified/foreign candidates, new registration, status/version races, direct DAO bypass refusal and missing-schema fail-closed |

The three real UI cases verify personal save/audit, confirmed head transfer and
server eligibility refusal with draft retention and unchanged head/audit state.
Engineering 7/7 PASS is separate from independent QA acceptance.

Reproduce with the external config for each isolated catalog:

```powershell
mvn -o -Pmysql-it test '-Dsurefire.useManifestOnlyJar=false' '-Dtest=ResidentUpdateIntegratedMySqlIT,ResidentEligibilityMySqlIT,ResidentUpdateUiMySqlIT'
mvn -o -Pmysql-it test '-Dsurefire.useManifestOnlyJar=false' '-Dtest=ResidentUpdateServiceTest,ResidentUpdateWiringTest,ResidentEditUiTest,ResidentPanelUiTest,ResidentServiceTest,RoleBasedAuthorizationServiceTest,SessionAuditTrailTest'
mvn -o -Pmysql-it test '-Dsurefire.useManifestOnlyJar=false' '-Dtest=ResidenceCandidatesMySqlIT,ResidenceCompletionMySqlIT,ResidenceSyntheticBoundaryTest,ResidentUpdateMySqlIT'
```

Local runs also supplied `-Dmaven.repo.local=C:\Users\NITRO\.m2\repository`.
Inherited #48 raw evidence has CRCRLF whitespace warnings; it is preserved
unchanged. The changed source and new evidence pass scoped `git diff --check`.

## Delivery gates

GitHub inspection on this date: #39 remains Open/Ready at `32fdef3`, has no
submitted reviews and no independent QA verdict in its comments. It is not merged;
there is no merge SHA. #48 remains Open/Draft at `0ce5f74`. #49 must remain Draft.

Ready for QA requires QA/PO acceptance and merge of #39, review/merge of the #48
dependency, then fetch/resync against resulting main, affected-test rerun and
handoff of the exact final head. Independent QA/PO acceptance remains separate
from engineering test results. No PR merge, production enablement or US-003 DONE.
Real BQT AC12 evidence for US-004 remains PARTIAL/BLOCKED; synthetic fixtures do
not establish that acceptance.
