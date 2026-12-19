# US-016 Dev-1 Service / aggregation / integration handoff

Branch `feature/us016-service-aggregation`, [Draft PR #101](https://github.com/ngocdg103/it3180-SE02/pull/101). Required baseline `4ed896fd6e8ed79076ffcb177cf2ad098d08e209` verified as the merged SHA of #99 and an ancestor of origin/main. WBS `2.4.2.2.3`. SRS/AC/WBS unchanged. This is engineering evidence for review, **not US-016 DONE or QA/PO acceptance**.

Contract/ACK links, method signatures, ownership and financial boundary are in [the contract](us016-service-contract-proposal.md). Lead has merged DAO #102 (head `63d86fff6eb73822131a3a67325986ed047c651a`, merge `d12ada2a84ee2e25b23bc1db628687df16598b81`) and UI #103 (head `a0e661892faee161c722e788eaaeba155486f646`, merge `22492aa0faf49e60cb2baac0858d9414b11b4db4`). Required final origin/main is `22492aa0faf49e60cb2baac0858d9414b11b4db4`; baseline/dependency head and merge ancestry verified. The existing branch was synchronized by a normal merge, no force-push. No owner implementation is edited; #101 remains Draft and production navigation stays unregistered.

Lead's aggregation finding is resolved: `FinanceReportServiceImpl.aggregate(...)` is removed. DAO owns consistent snapshots/raw reconciliation; shared immutable PeriodSnapshot/DetailRow constructors own financial invariants. Service checks null/requested period and returns the canonical snapshot unchanged, with permission/session/strict-input/error guards preserved. The one-read contract test now asserts snapshot object identity, so rebuilding DTOs or recomputing totals is a regression.

## Dev-1 files

| File | Purpose |
|---|---|
| `src/main/java/com/bluemoon/services/FinanceReportService.java` | Safe typed results, report/issued-period endpoints |
| `src/main/java/com/bluemoon/services/FinanceReportServiceImpl.java` | Permission/session fences, strict period, canonical DAO snapshot passthrough, safe errors |
| `src/main/java/com/bluemoon/services/FinanceReportGatewayAdapter.java` | Field-for-field mapping to unchanged Dev-3 gateway |
| `src/main/java/com/bluemoon/controllers/FinancialReportModule.java` | Real DAO/Service/UI composition for an explicit host; no registry change |
| `src/test/java/com/bluemoon/services/FinanceReportServiceTest.java` | 16 fake-repository Service and financial/session regression tests |
| `src/test/java/com/bluemoon/services/FinanceReportContractTest.java` | 6 shared DTO/period/result/fake-port contract tests |
| `src/test/java/com/bluemoon/services/FinanceReportGatewayAdapterTest.java` | 3 mapping/outcome/no-billing adapter tests |
| `src/test/java/com/bluemoon/services/FinanceReportServiceMySqlIT.java` | 4 real MySQL Service/UI integration and full-table before/after checks |
| `docs/design/us016-service-contract-proposal.md` | Final owner ACK and integration contract |
| `docs/design/us016-service-integration-handoff.md` | Coverage, results and review handoff |

The table above is the complete final changed-file list against new main (10 Dev-1 files). The nine previously stacked DAO/UI files are already on main and excluded from the PR diff; their commits/ownership are preserved. No SQL/migration, SRS/AC/WBS, Auth/Export, vehicle or US-023 edits.

## AC / twelve-case engineering evidence

| Case / AC | Evidence on the integrated code |
|---|---|
| F16-T01 / AC01 | Service exact fixture and real DAO/Service/UI: B=3000, P=1700, D=1500, S=200, rate56.67%, count3, settled1; no cross-invoice netting |
| F16-T02 / AC01 | Service/DAO test: paid1200 on billed1000 =>120.00%, surplus200; later-month receipt stays in invoice period; real fixture includes next-month receipt |
| F16-T03 / AC01 | Repeated Service reads unchanged; owner MySQL fixture checks request idempotency and unrelated contributions/credit exclusion |
| F16-T04 / AC01 | Exactly one Service read, exact same canonical immutable snapshot instance/asOf/area/people; owner MySQL SnapshotHook tests concurrent committed ReceiptDAO payment/master-data changes without mixed totals/details |
| F16-T05 / AC02 | Null/blank/spaces/Unicode/wrong month/year/injection rejected before I/O;1000-01 and9999-12 accepted syntax; real missing period =>NOT_FOUND/null |
| F16-T06 / AC02 | Typed incomplete errors/null/wrong-period projection refuse whole report; real corrupt header via Service; owner DAO MySQL covers header/line/receipt/UUID/FK/unsupported schema/source inconsistencies |
| F16-T07 / AC02 | Zero invoice status preserved; CHUA_DONG not reclassified; B=P=0 =>0.00/no-billing; B0/Ppositive rejected; owner zero-period MySQL and UI no-billing tests |
| F16-T08 / AC02 | Canonical shared snapshot total100099999999999998999 from1001 rows preserved unchanged by Service, no float/storage cap; HALF_UP3.125=>3.13; owner DAO large-value tests |
| F16-T09 / AC03 | ADMIN/ACCOUNTANT same scope; RESIDENT/no session denied before fake repository; DEBT_REPORT_VIEW checked/rechecked; SQL1205/1213 BUSY, other SQL/runtime/exact errors safe null reports, no retry; real full-table immutability |
| F16-T10 / AC03 | Latch-controlled same-user logout/relogin plus role/principal changes discard success and error responses; permission revoked after read denied; real Service/UI full-table before/after unchanged |
| F16-T11 / AC04 | Verified issued empty SUCCESS0 differs from NOT_FOUND/incomplete; DAO real empty/corrupt header tests, guarded period choices, immutable results |
| F16-T12 / AC04 | New real UI module loads without selecting latest, clears old rows/KPIs on invalid period/logout; owner UI tests exercise off-FX loading/error/close/stale callbacks; Service SQL failure never reuses prior success |

UI slow/dispose behavior has component tests and real factory loading/logout coverage, not a claim of production shell navigation acceptance. QA/PO must independently assess all twelve cases at the final integration SHA on MySQL8.

## Verification

JDK17.0.21.1, Maven3.10.2, local MySQL8.4. Separate schema-restricted accounts/configs outside Git; catalogs end `_test`. Service test additionally requires `BLUEMOON_US016_SERVICE_IT_ISOLATED=1` and catalog prefix `bluemoon_dev1_us016_`. DAO corruption fixtures run separately from Service/UI fixtures, never on Auth/Export/shared data. No credentials committed.

| Run | PASS | FAIL | ERROR | SKIP |
|---|---:|---:|---:|---:|
| Prior integration before Lead cleanup (historical evidence) |277|0|0|0|
| Prior separate DAO/US009 MySQL regression (historical evidence) |14|0|0|0|
| Final targeted clean Service/shared-contract/adapter/DAO unit/UI/US008/009/RBAC regression on new main |208|0|0|0|
| Final real Service/DAO/UI MySQL integration on isolated TEST schema |4|0|0|0|
| Final unchanged DAO/US009 MySQL integrity/concurrency regression on separate TEST schema |14|0|0|0|

The prior277-test clean run included all29 Dev-1 tests (16 Service +6 contract +3 adapter +4 real integration),8 DAO unit tests,5 owner UI tests and235 unchanged financial/RBAC regressions. The final208-test targeted run includes25 Dev-1 unit/contract/adapter tests,8 DAO unit,5 UI,21 US009,28 US008 and121 RBAC tests;4 real integration cases and14 DAO/US009 MySQL cases run separately,226 final executions total. F16-T01's Service unit uses the exact2026-12 fixture; its real integration uses an isolated2016-01 period with the same monetary values and an attached next-month receipt, avoiding another fixture's period ownership. Final fixture results remain B3000/P1700/D1500/S200/rate56.67%/count3/settled1.

One development integration attempt had4 fixture setup errors because the newly written apartment IDs violated the existing `P`+4digits CHECK. Corrected only Dev-1 fixture IDs to P1601..P1603 and reran from clean:277 PASS. Original log retained as `C:\SE-web\.tools\us016-service-fixture-before-fix.log`. The extra DAO run initially had5 PASS/9 setup errors because binary logging prevented schema-only users creating existing audit triggers; restarted only the task's isolated runtime with `--skip-log-bin`, retaining schema-only grants and unchanged migrations/tests. One immediate restart attempt encountered a data-file shutdown lock and2 connection/setup errors; after the old process released its files, confirmed `mysqladmin ping` and reran:14 PASS. These attempts remain in `us016-service-dao-mysql-before-runtime-fix.log` and `us016-service-dao-mysql-startup-failure.log` and are not counted as PASS. Initial independent-port259 PASS and pre-adapter265 PASS are intermediate evidence, not counted as final integration results. No full repository-suite claim.

Prior verified source/integration commit was `fa8e2e7f45ee16278a8124c2fda1d25deffabad7`; its277+14 results above are historical evidence, not relabelled as post-cleanup tests. Final verified source commit is `34be68f77aa83dcae6d43db0383dadc4d86dca42` (commit tree `24c0fe13a5f12d38cfaabef056bedf52c68c1682`). The final handoff commit changes only these two Dev-1 documents; its production/test sources are identical. Each final selector ran once on required main plus the cleanup, with0 failures/errors/skips. No whole repository-suite repetition and no #97 regression rerun. Exact final HEAD/tree are published in the PR handoff after the documentation commit; `git diff --check` and old-HEAD/main/dependency ancestry pass.

Final logs: `C:\SE-web\.tools\us016-final-targeted.log`, `us016-final-service-mysql.log`, `us016-final-dao-mysql.log`; JUnit XML in `target/surefire-reports`. Prior logs remain `us016-service-real-integration.log` and `us016-service-dao-mysql-regression.log`. Local configs remain outside Git. Reproduction:

```powershell
$env:BLUEMOON_MYSQL_TEST='1'
$env:BLUEMOON_US016_SERVICE_IT_ISOLATED='1'
$env:BLUEMOON_DB_CONFIG='<dedicated bluemoon_dev1_us016_*_test config>'
mvn -o '-Dmaven.repo.local=C:\Users\NITRO\.m2\repository' '-Dsurefire.useManifestOnlyJar=false' '-Dtest=FinanceReportServiceTest,FinanceReportContractTest,FinanceReportGatewayAdapterTest,FinanceReportDAOTest,FinancialReportUiTest,DebtServiceTest,ReceiptServiceTest,RoleBasedAuthorizationServiceTest' clean test
mvn -o -Pmysql-it '-Dmaven.repo.local=C:\Users\NITRO\.m2\repository' '-Dsurefire.useManifestOnlyJar=false' '-Dtest=FinanceReportServiceMySqlIT' test
# Switch BLUEMOON_DB_CONFIG to a SECOND dedicated disposable *_test schema:
mvn -o -Pmysql-it '-Dmaven.repo.local=C:\Users\NITRO\.m2\repository' '-Dsurefire.useManifestOnlyJar=false' '-Dtest=FinanceReportMySqlIT,DebtMySqlIT' test
```

## Remaining gates / handoff

DAO/UI dependency PRs are merged by Lead; no missing-code or dependency-merge blocker remains. #101 requires Lead review and QA/PO independent verification on the final candidate SHA. Production navigation remains deliberately unregistered. Do not merge #101 automatically or mark the story DONE based on developer results.
