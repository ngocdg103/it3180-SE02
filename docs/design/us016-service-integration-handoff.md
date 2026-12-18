# US-016 Dev-1 Service / aggregation / integration handoff

Branch `feature/us016-service-aggregation`, [Draft PR #101](https://github.com/ngocdg103/it3180-SE02/pull/101). Required baseline `4ed896fd6e8ed79076ffcb177cf2ad098d08e209` verified as the merged SHA of #99 and an ancestor of origin/main. WBS `2.4.2.2.3`. SRS/AC/WBS unchanged. This is engineering evidence for review, **not US-016 DONE or QA/PO acceptance**.

Contract/ACK links, method signatures, ownership and financial boundary are in [the contract](us016-service-contract-proposal.md). Exact dependencies integrated locally: DAO #102 `63d86fff6eb73822131a3a67325986ed047c651a`; UI #103 `a0e661892faee161c722e788eaaeba155486f646`. Those dependency files are byte-identical to their owner commits. No owner branch was edited; no GitHub PR was merged and no production navigation enabled.

## Dev-1 files

| File | Purpose |
|---|---|
| `src/main/java/com/bluemoon/services/FinanceReportService.java` | Safe typed results, report/issued-period endpoints |
| `src/main/java/com/bluemoon/services/FinanceReportServiceImpl.java` | Permission/session fences, strict period, exact aggregation, one DAO snapshot, safe errors |
| `src/main/java/com/bluemoon/services/FinanceReportGatewayAdapter.java` | Field-for-field mapping to unchanged Dev-3 gateway |
| `src/main/java/com/bluemoon/controllers/FinancialReportModule.java` | Real DAO/Service/UI composition for an explicit host; no registry change |
| `src/test/java/com/bluemoon/services/FinanceReportServiceTest.java` | 16 fake-repository Service and financial/session regression tests |
| `src/test/java/com/bluemoon/services/FinanceReportContractTest.java` | 6 shared DTO/period/result/fake-port contract tests |
| `src/test/java/com/bluemoon/services/FinanceReportGatewayAdapterTest.java` | 3 mapping/outcome/no-billing adapter tests |
| `src/test/java/com/bluemoon/services/FinanceReportServiceMySqlIT.java` | 4 real MySQL Service/UI integration and full-table before/after checks |
| `docs/design/us016-service-contract-proposal.md` | Final owner ACK and integration contract |
| `docs/design/us016-service-integration-handoff.md` | Coverage, results and review handoff |

Dependency-only additions (unchanged): Dev-2 `FinanceReportDAO`, `FinanceReportRepository`, `FinanceReportException`, `FinanceReportDAOTest`, `FinanceReportMySqlIT`, `docs/design/us016-dao-contract-handoff.md`; Dev-3 `FinancialReportController`, `FinancialReportGateway`, `FinancialReportUiTest`. No SQL/migration, SRS/AC/WBS, Auth/Export, vehicle or US-023 edits.

## AC / twelve-case engineering evidence

| Case / AC | Evidence on the integrated code |
|---|---|
| F16-T01 / AC01 | Service exact fixture and real DAO/Service/UI: B=3000, P=1700, D=1500, S=200, rate56.67%, count3, settled1; no cross-invoice netting |
| F16-T02 / AC01 | Service/DAO test: paid1200 on billed1000 =>120.00%, surplus200; later-month receipt stays in invoice period; real fixture includes next-month receipt |
| F16-T03 / AC01 | Repeated Service reads unchanged; owner MySQL fixture checks request idempotency and unrelated contributions/credit exclusion |
| F16-T04 / AC01 | Exactly one Service read, immutable DTO/asOf/snapshot area/people; owner MySQL SnapshotHook tests concurrent committed ReceiptDAO payment/master-data changes without mixed totals/details |
| F16-T05 / AC02 | Null/blank/spaces/Unicode/wrong month/year/injection rejected before I/O;1000-01 and9999-12 accepted syntax; real missing period =>NOT_FOUND/null |
| F16-T06 / AC02 | Typed incomplete errors/null/wrong-period projection refuse whole report; real corrupt header via Service; owner DAO MySQL covers header/line/receipt/UUID/FK/unsupported schema/source inconsistencies |
| F16-T07 / AC02 | Zero invoice status preserved; CHUA_DONG not reclassified; B=P=0 =>0.00/no-billing; B0/Ppositive rejected; owner zero-period MySQL and UI no-billing tests |
| F16-T08 / AC02 | Exact Service aggregate100099999999999998999 from1001 rows, no float/storage cap; HALF_UP3.125=>3.13; owner DAO large-value tests |
| F16-T09 / AC03 | ADMIN/ACCOUNTANT same scope; RESIDENT/no session denied before fake repository; DEBT_REPORT_VIEW checked/rechecked; SQL1205/1213 BUSY, other SQL/runtime/exact errors safe null reports, no retry; real full-table immutability |
| F16-T10 / AC03 | Latch-controlled same-user logout/relogin plus role/principal changes discard success and error responses; permission revoked after read denied; real Service/UI full-table before/after unchanged |
| F16-T11 / AC04 | Verified issued empty SUCCESS0 differs from NOT_FOUND/incomplete; DAO real empty/corrupt header tests, guarded period choices, immutable results |
| F16-T12 / AC04 | New real UI module loads without selecting latest, clears old rows/KPIs on invalid period/logout; owner UI tests exercise off-FX loading/error/close/stale callbacks; Service SQL failure never reuses prior success |

UI slow/dispose behavior has component tests and real factory loading/logout coverage, not a claim of production shell navigation acceptance. QA/PO must independently assess all twelve cases at the final integration SHA on MySQL8.

## Verification

JDK17.0.21.1, Maven3.10.2, local MySQL8.4. Separate schema-restricted accounts/configs outside Git; catalogs end `_test`. Service test additionally requires `BLUEMOON_US016_SERVICE_IT_ISOLATED=1` and catalog prefix `bluemoon_dev1_us016_`. DAO corruption fixtures run separately from Service/UI fixtures, never on Auth/Export/shared data. No credentials committed.

| Run | PASS | FAIL | ERROR | SKIP |
|---|---:|---:|---:|---:|
| Clean integrated Service/contract/adapter/real MySQL UI + DAO unit/Dev-3 UI/US007/008/009/RBAC regression |277|0|0|0|
| Separate unchanged DAO/US009 MySQL regression |14|0|0|0|

The clean run includes all29 Dev-1 tests (16 Service +6 contract +3 adapter +4 real integration), 8 DAO unit tests,5 owner UI tests and235 unchanged financial/RBAC regressions. F16-T01's Service unit uses the exact2026-12 fixture; its real integration uses an isolated2016-01 period with the same monetary values and an attached next-month receipt, avoiding another fixture's period ownership.

One development integration attempt had4 fixture setup errors because the newly written apartment IDs violated the existing `P`+4digits CHECK. Corrected only Dev-1 fixture IDs to P1601..P1603 and reran from clean:277 PASS. Original log retained as `C:\SE-web\.tools\us016-service-fixture-before-fix.log`. The extra DAO run initially had5 PASS/9 setup errors because binary logging prevented schema-only users creating existing audit triggers; restarted only the task's isolated runtime with `--skip-log-bin`, retaining schema-only grants and unchanged migrations/tests. One immediate restart attempt encountered a data-file shutdown lock and2 connection/setup errors; after the old process released its files, confirmed `mysqladmin ping` and reran:14 PASS. These attempts remain in `us016-service-dao-mysql-before-runtime-fix.log` and `us016-service-dao-mysql-startup-failure.log` and are not counted as PASS. Initial independent-port259 PASS and pre-adapter265 PASS are intermediate evidence, not counted as final integration results. No full repository-suite claim.

Verified source/integration commit: `fa8e2e7f45ee16278a8124c2fda1d25deffabad7`. The final handoff commit adds this document only; production/test sources are identical to that tested commit. Final two successful commands cover291 test executions,0 failures/errors/skips. `git diff --check` passes; baseline and both dependency SHAs are ancestors of the Service branch.

Logs: `C:\SE-web\.tools\us016-service-real-integration.log`, `us016-service-dao-mysql-regression.log`; JUnit XML in `target/surefire-reports`. Local configs remain outside Git. Reproduction:

```powershell
$env:BLUEMOON_MYSQL_TEST='1'
$env:BLUEMOON_US016_SERVICE_IT_ISOLATED='1'
$env:BLUEMOON_DB_CONFIG='<dedicated bluemoon_dev1_us016_*_test config>'
mvn -o -Pmysql-it '-Dmaven.repo.local=C:\Users\NITRO\.m2\repository' '-Dsurefire.useManifestOnlyJar=false' '-Dtest=FinanceReportServiceTest,FinanceReportContractTest,FinanceReportGatewayAdapterTest,FinanceReportDAOTest,FinanceReportServiceMySqlIT,FinancialReportUiTest,DebtServiceTest,ReceiptServiceTest,BillingCalculatorTest,BillingServiceTest,RoleBasedAuthorizationServiceTest' clean test
# Switch BLUEMOON_DB_CONFIG to a SECOND dedicated disposable *_test schema:
mvn -o -Pmysql-it '-Dmaven.repo.local=C:\Users\NITRO\.m2\repository' '-Dsurefire.useManifestOnlyJar=false' '-Dtest=FinanceReportMySqlIT,DebtMySqlIT' test
```

## Remaining gates / handoff

DAO and UI implementations are available and locally integrated at the exact SHAs above; no missing-code blocker remains for this lane. Their PRs and this Service PR still require Lead review/merge coordination. Ask QA to rerun the mapped cases on the approved final integration SHA and PO to independently accept; production navigation remains deliberately unregistered. Do not merge these PRs automatically or mark the story DONE based on these developer results.
