# US-003 integration — Dev-1

> Current AC07 implementation and scoped contract/test evidence supersede the
> earlier AC07-not-implemented statements below: [AC07 handoff](s2-us003-ac07-handoff.md).
> The branch now composes Dev-2 #48 and adds US-003 Service preflight plus the
> transaction recheck. #39/#48 and Dev-2 preflight ACK/QA remain delivery gates;
> historical test totals and baseline discussions below are retained as history.

Branch: `integration/s2-us003-prep`. Engineering verification is separate from
independent QA acceptance. **US-003 is not DONE; do not auto-merge.**

## Final main reconciliation — 2026-12-09

**Latest baseline: `98660ae81895d2e213e56f156649dd5a1370e075`.** During final
fetch, #50 merged a documentation-only addition: US-003 **AC07** (S2-HEAD-01),
requiring verified residence history for replacement-head eligibility.
Both branches now include this main; #39 final QA head is
`32fdef30a1063c2a880032cfefdbe9d6383a025e`.

Current Service/DAO only check same household and versions. Main has no US-004
history/projection API or migration with which to prove THUONG_TRU/TAM_TRU,
verified baseline/history, or rejection of TAM_VANG/ended residence. Thus
**AC07 is BLOCKED / not implemented or tested**, and whole-US acceptance must
not be inferred from the six original PASS results. A reviewed Dev-1/2/3
history/eligibility transaction contract and corresponding implementation,
migration/fixtures and tests are needed; no competing contract or synthetic
verification proof was invented in this sync.

The requested **AC01..06 remain engineering PASS** on real integration.
Source, test bodies and migrations at the tested head `faf038a` are byte-identical
to the final delivery; subsequent commits only merge/update documentation.
No additional test rerun is justified by #50's documentation-only merge, but
AC07 requires new tests when its implementation is delivered. Two open gates:
independent QA/PO merge of #39, and the new AC07 integration/QA evidence.

Fetched and merged `origin/main ef524f611603f23f2f879d6680f32651134bdad8`.
Main contains #46 (`a0d653b`, DAO head `f1537c5`), #47 (`064ad94`, AuditLog UI)
and #36 (`ef524f6`, household/resident-search pagination). ProductionModules
retains the AuditLog registration while enabling the US-003 Service/DAO.

#39 is still a separate UI dependency. Its branch was merged with this exact
main baseline, and that branch was merged into #49 without dropping `a1d760f`
or any preparation commits. Main still lacks the editor/UI contract and update
Service/production enablement. #46 contributed `dd678a2` and `f1537c5`, including
byte-identical ResidentSnapshot/ResidentUpdateRepository; it did not merge the
UI commits from #39 or ResidentUpdateServiceImpl.

`git diff origin/main -- database` is empty. ResidentUpdateDAO,
ResidentUpdateRepository, ResidentSnapshot, AuditLog UI and Pagination also have
no source diff against main. There is one version migration, inherited from
#46, with no duplicate DDL or alternative DAO/API. After #39 merges, only the
Service/composition/integration tests and handoff remain for #49 review.

The December 8 results below are historical evidence. Final-baseline reruns
are recorded separately; independent QA acceptance is still required.

Final-baseline real MySQL rerun (JDK 17.0.21, MySQL 8.4.13, schema
`bluemoon_dev1_us003_integrated_test`, task-owned port 33319):

```powershell
mvn -o -Pmysql-it test "-Dmaven.repo.local=C:\Users\NITRO\.m2\repository" "-Dsurefire.useManifestOnlyJar=false" "-Dtest=ResidentUpdateIntegratedMySqlIT,ResidentUpdateUiMySqlIT,AuditLogUiMySqlIT"
```

**17 tests PASS, zero failures/errors/skips**: original thirteen AC assertions,
two real default-production UI/Service/DAO updates and two AuditLog UI/MySQL cases.
Local log: `C:\SE-web\.tools\us003-final49-mysql.log`.
AC01..06 in the table below are therefore reverified on the actual final-main
composition, including sequential/concurrent stale requests, confirmed two-row
head transfer and first/second audit failure or session-loss rollback.

#39 UI tests ran at `f848311f8b450977bf896867a20b18d29fdb635b`; final head is
listed above and changes documentation only. Ready for independent review
(not merged/accepted). Its exact UI source
and updated handoff are inherited by this branch. Only the documentation merged
with a conflict: the new baseline handoff replaces the obsolete preparation
banner; no source conflict or UI reimplementation occurred.

Further final-baseline verification:

- #39: **20 UI/Pagination tests PASS**, log `us003-final39-ui-serial.log`.
- #49: **248 targeted tests PASS**, zero failures/errors/skips, log
  `us003-final49-targeted.log`. Selection: ResidentUpdateWiringTest,
  ResidentUpdateServiceTest, ResidentServiceTest, RoleBasedAuthorizationServiceTest,
  ResidentEditUiTest, ResidentPanelUiTest, SessionAuditTrailTest, TablePagerTest,
  PaginationScreenTest, AuditLogControllerTest, AppShellTest, ProductionNavigationTest.
- #49: **32 MySQL regression tests PASS**, zero failures/errors/skips,
  `ResidentMySqlIT` 21 + `ResidentPanelUiMySqlIT` 6 + `AuthMySqlIT` 5,
  log `us003-final49-us002-mysql.log`, separate regression `_test` schema.
  Command uses the same JDK/Maven/MySQL flags above with
  `-Dtest=ResidentMySqlIT,AuthMySqlIT,ResidentPanelUiMySqlIT`.
- Initial simultaneous desktop test workloads caused two timing errors in
  #39's unchanged PaginationScreenTest (JavaFX timeout and the fixed-200ms
  refresh assertion). The same full selection passed alone, and both pagination
  cases also passed on #49. Initial log `us003-final39-ui.log` is retained.
  No product code, assertions or migrations changed during this final sync.

QA should review #39 first. #49 is technically prepared with engineering AC01..06
PASS, but remains Draft until #39's independent QA/merge gate and the new AC07
eligibility gate above are resolved.
An engineering PASS is not QA acceptance. No PR is merged by Dev-1.

## Composition and preserved history

- Fetched `origin/main` at `34c4815` (#35 requirements, #42 AuditTrail and #45 decisions merged).
- Read [Dev-2 ACK on #37](https://github.com/ngocdg103/it3180-SE02/pull/37#issuecomment-7514253414).
  Actual `ResidentUpdateRepository` and `ResidentSnapshot` from #46 match the existing
  Service contract without changes: actor-free `apply(UpdateRequest)`, real DB
  versions and Updated/Missing/Stale/Rejected outcomes.
- Merged main and [DAO #46](https://github.com/ngocdg103/it3180-SE02/pull/46)
  head `f1537c5808635f8e64d250c7969390c656016271`, preserving preparation `e5606e0`,
  Service `8943bd2`, [UI #39](https://github.com/ngocdg103/it3180-SE02/pull/39)
  head `5723c605ec6a3125a80d2a4b0778206d944c4509`, and all preceding commits.
- Reused Dev-2's fixture adapter `4568fc7` as cherry-pick `55f679e`; the thirteen
  acceptance test bodies remain unchanged.
- `BlueMoonApplication` already calls `ProductionModules.create`. That default
  factory now supplies `ResidentUpdateServiceImpl` backed by `ResidentUpdateDAO`
  with `SessionAuditTrail`. Existing US-002 create/list delegate to their original
  Service/DAO with session audit. Constructors do not open JDBC connections.
- Audit #42 is inherited from main (merge `88fd0c6`, audit source `5eaf3a0`).
  DAO records both actions on its business connection before commit; Service
  does not write a separate audit or pass caller actor identity.

## Six confirmed AC — engineering PASS, QA acceptance pending

| AC | Status | Actual integration evidence |
|---|---|---|
| AC01 | PASS | Independent JDBC read-back, immutable identity/household/date/relation and committed invoice/lines unchanged; real JavaFX editor updates persisted values |
| AC02 | PASS | Invalid/missing name, adult CCCD, duplicate CCCD, invalid birth/gender retain complete resident/head/version/billing/audit snapshots |
| AC03 | PASS | ACCOUNTANT/RESIDENT/no session denied before writes; ACCOUNTANT get permitted; full DB/audit state unchanged |
| AC04 | PASS | Sequential and concurrent same-version requests: one success, one CONFLICT; committed winner retained |
| AC05 | PASS | Confirmation/self/foreign/stale replacement rejected; valid transfer advances both versions and retains one head; US-002 demotion invalidates open editor; real UI confirmation persists transfer |
| AC06 | PASS | Session actor and redacted before/after stored, business PII retained; first audit failure, second audit failure after first insert, and lost session roll back fields/relations/versions/audit |

There is no residence-status writer in US-003. Status is assigned to US-004;
the thirteen assertions preserve every existing resident column and explicitly
check status columns when present. This schema has no US-004 status migration.

## Reproduction and test environment

JDK 17.0.21, Maven 3.10.2, Java enforcer enabled. MySQL Community **8.4.13**,
fresh datadir owned by this task, bound only to `127.0.0.1:33319`.
Three separate databases end in `_test`:
`bluemoon_dev1_us003_integrated_test`, `bluemoon_dev1_us003_dao_test`,
`bluemoon_dev1_us003_regression_test`. Test user has grants only on these schemas.
Credentials/config/runtime are outside git. Tests execute serially.

Initial acceptance setup failed because binary logging blocked trigger creation
by the schema-scoped user. On this isolated server only, the runtime administrator
set `log_bin_trust_function_creators=1`; no SUPER grant was given to the test user.
The complete acceptance selection was then rerun successfully. The failed setup
is retained in local `us003-integrated.log`; final results use the final log below.

Set `BLUEMOON_DB_CONFIG` to the corresponding isolated database config. MySQL
selections require `BLUEMOON_MYSQL_TEST=1`; integration/UI also require
`BLUEMOON_US003_IT_ISOLATED=1`. Fixture cleanup empties the dedicated schema,
including TRUNCATE of audit logs; never point it at shared/production data.

```powershell
mvn -o test "-Dmaven.repo.local=C:\Users\NITRO\.m2\repository" "-Dsurefire.useManifestOnlyJar=false" "-Dtest=ResidentUpdateWiringTest,ResidentUpdateServiceTest,ResidentServiceTest,RoleBasedAuthorizationServiceTest,ResidentEditUiTest,ResidentPanelUiTest,SessionAuditTrailTest"
mvn -o -Pmysql-it test "-Dmaven.repo.local=C:\Users\NITRO\.m2\repository" "-Dsurefire.useManifestOnlyJar=false" "-Dtest=ResidentUpdateIntegratedMySqlIT,ResidentUpdateUiMySqlIT"
mvn -o -Pmysql-it test "-Dmaven.repo.local=C:\Users\NITRO\.m2\repository" "-Dsurefire.useManifestOnlyJar=false" "-Dtest=ResidentUpdateMySqlIT"
mvn -o -Pmysql-it test "-Dmaven.repo.local=C:\Users\NITRO\.m2\repository" "-Dsurefire.useManifestOnlyJar=false" "-Dtest=ResidentMySqlIT,AuthMySqlIT"
```

| Selection | Tests | Failures / errors / skips | Local log under `C:\SE-web\.tools` |
|---|---:|---|---|
| Targeted Service/UI/wiring/audit/RBAC | 224 | 0 / 0 / 0 | us003-targeted.log |
| Real Service/DAO thirteen acceptance assertions | 13 | 0 / 0 / 0 | us003-integrated-final.log |
| JavaFX through default production modules to MySQL | 2 | 0 / 0 / 0 | us003-integrated-final.log |
| DAO/version migration/audit | 9 | 0 / 0 / 0 | us003-dao-final.log |
| US-002 DAO / Auth MySQL regression | 26 (21 + 5) | 0 / 0 / 0 | us003-regression-mysql-corrected.log |

Targeted unit/UI breakdown: update Service 36, US-002 Service 57, RBAC 109,
update UI 9, US-002 UI 6, wiring 3, AuditTrail 4. These counts are distinct from
the thirteen real MySQL assertions. No full regression or CI result is claimed.

The first expanded US-002/Auth run had US-002 21 PASS and Auth 4 PASS / 1 FAIL:
`AuthMySqlIT` expected the historical admin display name `Admin`, but main's
`database/seed.sql` seeds `Ban Quản Trị Hệ Thống`. Both the stale assertion and
seed are unchanged on `origin/main 34c4815`. The test now asserts the exact
official seeded name; authentication behavior, seed data and production code
are unchanged. Initial evidence is retained in `us003-regression-mysql-final.log`;
the corrected selection is rerun in `us003-regression-mysql-corrected.log`.

## Deployment and merge gates

1. #42/#46/#47/#36 are already merged. Remaining order: **QA/PO merge #39 UI →
   fetch/resync #49 → QA review/acceptance of #49 → PO merge #49**.
   #49 stays Draft while #39's independent QA/merge gate or AC07 implementation/
   eligibility evidence remains open. Complete reviewed AC07 integration and affected
   tests before requesting whole-US acceptance on the resulting exact SHA.
   The original Service implementation is included here; it is not an extra merge gate.
2. Before enabling the integrated app, apply existing US-002 migration, then
   `database/migrations/us003_resident_version.sql`, and the merged
   `database/migrations/us019_audit_log.sql`. Use a DBA-approved maintenance window
   and trigger creation permissions: MySQL DDL is not transactional. Existing
   residents backfill version 0; repeated migration preserves current versions.
   All resident writers must keep the trigger enabled and never reset version.
3. After dependencies merge, fetch main, dry merge/reconcile the integration branch,
   rerun affected checks if code/baseline changes, and obtain independent QA acceptance
   on the exact final SHA. QA also reviews the manual business flow and deployment migrations.
4. Lead/PO controls merge and DONE status. This delivery neither merges PRs nor
   claims QA acceptance. Do not change main or Sprint 1 tags.
