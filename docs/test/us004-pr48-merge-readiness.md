# PR #48 backend merge readiness — 2026-12-09

Base: `main` at `396b648e9e84ae270233e7038d84b8e86a3d0696`. Prior QA head: `0ce5f749949b9f28398dae8a931b7eb80da1ad3e`.
Tested merge commit: `b33920c5fe32f9671d7f1138e0a8367ddac7063a`. The final documentation commit only normalizes existing evidence whitespace and adds this report/log/results. No US-004 source, migration or test assertions changed after the QA head. All original commits are preserved; no rebase or force-push.

## Scope and dependencies

WBS Dev-2: 2.1.2.2.1 (DAO) and 2.1.2.2.3 (Service/backend integration). US-004 AC01–18 apply; AC12 real BQT acceptance remains **PARTIAL/BLOCKED**. No ownership change, story DONE claim or production residence navigation enablement.

Main already contains #35/#45/#50 requirement decisions, #46 resident versioned DAO, #42/#47 audit backend/viewer, #39 resident UI and #43 backup/restore. Retargeting from the obsolete `feature/s2-us003-dao-implementation` base to main introduces no extra feature into the PR diff. Main's US-003/019 updates were incorporated unchanged in the merge commit.

Shared integration edits are required by US-004: BillingDAO/BillingServiceImpl use verified historical cutoff (AC06/12); ResidentDAO supplies caller-owned transaction composition (AC11); ResidentUpdateDAO shares approved head eligibility (AC14 / US-003 AC07); SessionAuditTrail allowlists only correction linkage (AC10). No controllers, FXML, ProductionModules or US-019 backup implementation differ from main.

## Validation

- Git merge-tree and actual merge with main: clean, no conflict.
- `git diff --check origin/main`: PASS after evidence whitespace normalization. The historical fixture patch remains parseable with `git apply --numstat`.
- ProductionModules equals main; US-004 source/migrations/tests equal the previous QA head.
- New isolated MySQL schema, JDK 17.0.17 / Maven 3.9.9 / MySQL 8.4.0. Explicit BLUEMOON_MYSQL_TEST=1 and BLUEMOON_US003_IT_ISOLATED=1; private config outside git. All residence evidence is synthetic.
- **257 run / 257 PASS / 0 failures / 0 errors / 0 skips** on the tested merge commit. These are fresh results, not reuse of the reported 123/123 QA result. Inherited suite cases overlap; this count is executions, not unique AC coverage.
- GitHub reports no check runs or commit statuses and the repo has no Actions workflow. No CI PASS is claimed. Required reviews and Lead's merge decision remain in force.

```powershell
$env:BLUEMOON_MYSQL_TEST='1'
$env:BLUEMOON_US003_IT_ISOLATED='1'
# BLUEMOON_DB_CONFIG must point to a private, fresh isolated *_test schema.
mvn '-Dtest=ResidenceCandidatesMySqlIT,ResidenceCompletionMySqlIT,ResidenceHeadReconciliationMySqlIT,ResidenceMySqlIT,ResidentUpdateMySqlIT,ResidenceSyntheticBoundaryTest,SessionAuditTrailTest,ResidentServiceTest,ResidentSearchServiceTest,BillingServiceTest,BillingCalculatorTest,ProductionNavigationTest' test
```

[Fresh test log](evidence/pr48-merge-readiness/targeted.txt) and [suite counts](evidence/pr48-merge-readiness/results.json).

## Remaining acceptance and handoff

AC12 stays **PARTIAL/BLOCKED** because real BQT evidence is absent; synthetic results do not establish real-data acceptance. #44 UI and #49 US-003 additions retain their own review/acceptance gates. This PR does not merge them. Lead must review the resulting head and decide merge; this report grants no bypass of protection or review requirements.

## Existing backend commits plus main synchronization

```text
b33920c Merge remote-tracking branch 'origin/main' into feature/s2-us004-residence-backend
0ce5f74 docs(us004): deliver final candidate and US003 preflight QA evidence
d2dbc0d fix(us004): expose head candidates and guard record versions with localized errors
0ab5a44 docs(us004): preserve portable regression evidence line endings
0edaaff test(us004): record exact regression and seven-AC US003 service evidence
a006812 fix(us004): reconcile verified household heads atomically after corrections
84b9dbc Merge remote-tracking branch 'origin/main' into feature/s2-us004-residence-backend
cf883b1 feat(us004): complete correction replay atomic registration and typed baseline evidence
4f1cec1 feat(us004): draft transactional residence backend and verified billing cutoff
```

## Backend diff inventory against main (before this evidence addition)

```text
database/migrations/us004_completion.sql
database/migrations/us004_residence_history.sql
docs/design/s2-us004-backend-handoff.md
docs/design/s2-us004-completion-contract.md
docs/design/us004-pr48-head-reconciliation-contract.md
docs/test/evidence/pr48-final-tasks/backend.txt
docs/test/evidence/pr48-final-tasks/candidates.txt
docs/test/evidence/pr48-final-tasks/preflight.txt
docs/test/evidence/pr48-final-tasks/results.json
docs/test/evidence/pr48-head-reconciliation/backend-regression.txt
docs/test/evidence/pr48-head-reconciliation/head-before.txt
docs/test/evidence/pr48-head-reconciliation/main-before.txt
docs/test/evidence/pr48-head-reconciliation/results.json
docs/test/evidence/pr48-head-reconciliation/us003-service-integration.txt
docs/test/probes/pr48-us003-synthetic-fixture.patch
docs/test/us004-final-tasks-qa.md
docs/test/us004-pr48-regression.md
src/main/java/com/bluemoon/dao/BaselineUnavailableException.java
src/main/java/com/bluemoon/dao/BillingDAO.java
src/main/java/com/bluemoon/dao/ResidenceCompletionDAO.java
src/main/java/com/bluemoon/dao/ResidenceDAO.java
src/main/java/com/bluemoon/dao/ResidenceHeadEligibility.java
src/main/java/com/bluemoon/dao/ResidenceReconciliation.java
src/main/java/com/bluemoon/dao/ResidenceTimeline.java
src/main/java/com/bluemoon/dao/ResidentDAO.java
src/main/java/com/bluemoon/dao/ResidentUpdateDAO.java
src/main/java/com/bluemoon/models/ResidenceBaselineForm.java
src/main/java/com/bluemoon/models/ResidenceChange.java
src/main/java/com/bluemoon/models/ResidenceChangeForm.java
src/main/java/com/bluemoon/models/ResidenceCorrectionForm.java
src/main/java/com/bluemoon/models/ResidenceCorrectionPreview.java
src/main/java/com/bluemoon/models/ResidenceEventType.java
src/main/java/com/bluemoon/models/ResidenceHeadConfirmation.java
src/main/java/com/bluemoon/models/ResidenceHistory.java
src/main/java/com/bluemoon/models/ResidenceNewResidentForm.java
src/main/java/com/bluemoon/models/ResidenceStatus.java
src/main/java/com/bluemoon/models/ResidenceVerification.java
src/main/java/com/bluemoon/models/ResidenceVerificationStatus.java
src/main/java/com/bluemoon/services/BaselineEvidenceVerifier.java
src/main/java/com/bluemoon/services/BillingServiceImpl.java
src/main/java/com/bluemoon/services/ResidenceErrors.java
src/main/java/com/bluemoon/services/ResidenceService.java
src/main/java/com/bluemoon/services/ResidenceServiceImpl.java
src/main/java/com/bluemoon/services/SessionAuditTrail.java
src/test/java/com/bluemoon/dao/ResidenceSyntheticBoundaryTest.java
src/test/java/com/bluemoon/dao/ResidentUpdateMySqlIT.java
src/test/java/com/bluemoon/services/ResidenceCandidatesMySqlIT.java
src/test/java/com/bluemoon/services/ResidenceCompletionMySqlIT.java
src/test/java/com/bluemoon/services/ResidenceHeadReconciliationMySqlIT.java
src/test/java/com/bluemoon/services/ResidenceMySqlIT.java
```

Finalization additionally adds `docs/test/us004-pr48-merge-readiness.md` and the two files in `docs/test/evidence/pr48-merge-readiness/`. Eight existing evidence text/patch files have only trailing whitespace/line-ending normalization; recorded outcomes and historical failures are preserved.
