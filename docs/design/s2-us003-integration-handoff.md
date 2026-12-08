# US-003 integration — Dev-1, 2026-12-08

Branch: `integration/s2-us003-prep`. Engineering verification is separate from
independent QA acceptance. **US-003 is not DONE; do not auto-merge.**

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

1. #42 is already merged. Merge **#39 UI → #46 DAO → this integration PR**.
   #39/#46 remain open dependencies, although their exact commits are composed here.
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
