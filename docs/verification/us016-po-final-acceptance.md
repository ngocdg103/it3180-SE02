# US-016 final PO acceptance — WBS 2.4.2.4.1

## Formal decision: BLOCKED (not REJECT; no product defect identified)

PO Đỗ Gia Ngọc performed targeted acceptance on merged main `92e8d17662d380c1c511fd61d79dec94983ee7a4`, tree `48c574235afc6bc738036647739a683a2cc7b3b2`. This entire tree is byte-identical to Lead/QA candidate `08f506b4c95548b1d113f29ccc67dd97a3fad6a0` (`git diff --quiet` exit 0). Baseline #99 merge `4ed896fd`, DAO #102 merge `d12ada2a`, UI #103 merge `22492aa`, and #101 candidate are verified ancestors (all `merge-base --is-ancestor` exit 0). GitHub confirms all four PRs MERGED; final #101 merge is `92e8d17`.

The remaining blocker is **PO's independent MySQL 8 TEST execution required by AC04**. This host has no configured isolated MySQL 8 endpoint/runtime available to this run (Windows mysql/mysqld not found among inspected runtimes; Ubuntu 22.04/24.04 command probes found no mysql/mysqld). No Developer DB was accessed; no database credentials were assumed. This is an infrastructure/evidence blocker, not a failure of the merged implementation. Existing QA MySQL evidence is reviewed, but is not represented as a new PO database run. No MySQL test was invoked, so no database SKIP or failed-run count is invented.

## Requirements and independent evidence

Reviewed [SRS US-016 AC01–04](../srs/SPRINT2_RequirementsBaseline.md), [12 approved F16 cases](../design/sprint2-next-us-handoff.md), [WBS ownership](../design/sprint2-wbs-ownership.md), shared canonical DAO snapshot, Service, thin adapter and JavaFX controller/tests. Workbook `SE_02_Implementation_WBS.xlsx`, Sprint Backlog row149 / 2.4.2.4.1, requires demo/AC verdict/evidence and says close only when AC pass and no blocker. No production-navigation prerequisite is stated there. A separately named overarching DoD document was not located; no undocumented requirement is waived.

[Lead independent APPROVE](https://github.com/ngocdg103/it3180-SE02/pull/101#issuecomment-7841461180) records 38 non-DB +4 real MySQL tests, zero failures/errors/skips. [Lead final merge/QA handoff](https://github.com/ngocdg103/it3180-SE02/pull/101#issuecomment-7870693993) records independent QA ACCEPT, 238/238 executions PASS, 4/4 AC and12/12 scenarios, zero defects/FAIL/ERROR/SKIP, on the exact candidate/tree. The requesting Lead confirms the same QA results. These are attributed independent results, not PO executions; standalone QA raw logs were not attached to this PO run.

## PO executions and business review

Windows, JDK17.0.14+7, Maven3.9.9, isolated worktree at exact merged candidate; no production configuration/navigation edits. Command:

```powershell
$env:JAVA_HOME='C:\Users\ThinkPad\Desktop\SE02-bluemoon\tools\jdk-17.0.14+7'
$env:PATH="$env:JAVA_HOME\bin;$env:PATH"
& 'C:\Users\ThinkPad\Desktop\SE02-bluemoon\tools\apache-maven-3.9.9\bin\mvn.cmd' -o '-Dtest=FinanceReportServiceTest,FinanceReportContractTest,FinanceReportGatewayAdapterTest,FinancialReportUiTest' test
```

**30 PASS /0 FAIL /0 ERROR /0 SKIP**: Service16, contract6, adapter3, actual JavaFX UI5. [Machine-readable cases](evidence/us016-po-final/po-targeted-results.json), [build/result log](evidence/us016-po-final/po-targeted-log.txt). These selected tests use canonical snapshots/stub repository/gateway, not live MySQL; the full QA matrix was not repeated. Reading existing tests and independently running them is PO evidence; no developer log is relabelled.

| AC | PO targeted result | Final AC verdict / outstanding evidence |
|---|---|---|
| AC01 | PASS for exact arithmetic, seven KPIs, twelve detail fields, ordering, same snapshot, overpayment and later-period payment semantics | PASS within independently executed snapshot/Service/UI scope; live DAO source evidence remains attributed to Lead/QA |
| AC02 | PASS for strict period validation, missing/incomplete/null source, no partial/false0, zero-receivable convention, arbitrary precision | PASS within executed scope; no source mutation or seed/assertion modification |
| AC03 | PASS for ADMIN/ACCOUNTANT same read scope, RESIDENT/no-session denied, stale role/principal/login generation discarded, safe errors/no write/export controls | PASS within executed scope; database immutability remains Lead/QA evidence until PO live run |
| AC04 | PASS for actual JavaFX loading/empty/error, off-FX work and stale-result cleanup | **BLOCKED** for required PO MySQL8 TEST integration verification; no overall 4/4 PO PASS claim |

Business checks: F16-T01 B=3000,P=1700,D=1500,S=200,rate=56.67%,count3,settled1; D-S=B-P=1300, but debt remains1500 (no cross-invoice surplus netting). F16-T02 supports120.00% on1000 billed/1200 paid, later-month receipt belongs to invoice period. F16-T03 excludes contributions/credit; F16-T04 canonical snapshot preserves invoice area/resident count and stable totals, no second aggregation formula. These latter DAO/concurrency/source claims rely on code review and existing independent MySQL evidence, not a new PO SQL run. F16-T05/06 reject invalid/missing/inconsistent data with null report. F16-T07/11 distinguish verified issued-empty0/list-empty from NOT_FOUND/INCOMPLETE_DATA, labelled0.00% no receivable. F16-T08 preserves BigDecimal beyond19digits. F16-T09/10/12 enforce staff-only access, session fencing, off-FX and clear stale UI. The JSON lists concrete PO test methods; it is not a claim of12 new live-DB scenario executions.

Twelve detail fields: invoiceId, householdCode, apartmentCode, snapshotArea, snapshotResidentCount, billed, paid, signedRemaining, debt, surplus, storedStatus, lastPaidOn. Seven KPIs: billed, paid, debt, surplus, collectionRate, invoiceCount, settledInvoiceCount. Staff explicitly select one issued YYYY-MM; no automatic latest fallback. Scope remains one-period read-only report: no export, tax, vehicle, contribution aggregation, refund/cancel/payment writing or navigation registry changes. No defect requiring code changes identified.

## Production navigation and DONE determination

**Production navigation activation is not itself an approved US-016 AC or the recorded WBS acceptance prerequisite.** It is a separate release action after QA/PO authorization. This review does not borrow US-013/US-021 RG gates or block US-016 on those stories. Nevertheless the final Lead release approval mentioned in the handoff must be recorded before declaring DONE; neither a dormant module nor a merge is acceptance by itself.

Because AC04's PO evidence remains open, **US-016 is NOT DONE; production activation is not yet authorized**. PO authorizes Lead to prepare the bounded activation change for review; runtime activation remains conditional on this PO hold being closed and Lead's final release approval. No production code is edited here.

Remaining tasks:
1. Lead/operator supplies or provisions an isolated MySQL8 `_test` schema and schema-limited PO credentials through local secure configuration. Preserve existing schema safety guards; the unmodified `FinanceReportServiceMySqlIT` requires prefix `bluemoon_dev1_us016_`, so a fresh PO-owned suffix such as `bluemoon_dev1_us016_po_final_test` satisfies the existing guard without using Dev-1's DB.
2. PO independently executes targeted `FinanceReportServiceMySqlIT` on exact accepted source, with `BLUEMOON_MYSQL_TEST=1`, `BLUEMOON_US016_SERVICE_IT_ISOLATED=1`, isolated DB URL/user/password, selector `-Dtest=FinanceReportServiceMySqlIT`. Do not use nonexistent `-Pmysql-it`; no full QA rerun. Record actual engine/version, sanitized command, four real DAO→Service→adapter→JavaFX cases, before/after DB invariance, F16-T01/invalid-source/RBAC results. If failure, report exact owner/test; no silent assertion/seed changes.
3. After successful evidence, PO updates AC04 and publishes final ACCEPT; Lead records final release approval. Only then update story DONE, preserving any deployment limitations.
4. Lead prepares/reviews the existing DEBT_REPORT_VIEW navigation entry to `FinancialReportModule` for ADMIN/ACCOUNTANT only, RESIDENT/no-session denied; no backend/auth/export changes. Validate one issued-period screen, safe empty/error, logout/relogin/role change and navigation lifecycle, and rollback by disabling the entry. Owner implementation remains Dev-3 UI, Dev-1 integration under Lead coordination; no WBS reassignment or automatic merge. Exact wiring diff and protection gates still apply before activation.

## Status ledger / handoff

This ledger updates actual WBS/backlog gate status without altering ownership, AC or workbook baseline definitions. Historical workbook Not Started values are not treated as current completion evidence.

| WBS | Owner | Actual state |
|---|---|---|
|2.4.2.1.1|PO|COMPLETE: #99 merged baseline|
|2.4.2.2.1|Dev-2|COMPLETE: DAO #102 merged|
|2.4.2.2.2|Dev-3|COMPLETE: UI #103 merged|
|2.4.2.2.3|Dev-1|COMPLETE: Service/integration #101 merged|
|2.4.2.3.1|QA|ACCEPT per independent QA result recorded in Lead handoff|
|2.4.2.3.2|Dev-3|No open defect reported; no invented fix work|
|2.4.2.4.1|PO|BLOCKED: final live MySQL8 PO evidence outstanding; targeted30/30 PASS|
|US-016 overall|PO/Lead|MERGED / QA ACCEPT / PO BLOCKED / NOT DONE / navigation disabled|

The workbook is preserved byte-identical; this linked current-state ledger and RTM supersede stale descriptive status, not the approved task definitions. Final workbook synchronization can use these exact states without changing task/owner/formula fields.

US-013/US-021 six-gate decision was already delivered in [PR #104](https://github.com/ngocdg103/it3180-SE02/pull/104) and [formal #98 comment](https://github.com/ngocdg103/it3180-SE02/pull/98#issuecomment-7845930673); no duplicate decision is created. It is independent of this US-016 verdict.
## Follow-up: Dev-2 environment handoff checked by PO

Dev-2 subsequently published [environment READY handoff](https://github.com/ngocdg103/it3180-SE02/pull/105#issuecomment-7889829883), offering MySQL8.4.0 at127.0.0.1:33326, PO-only schema `bluemoon_dev1_us016_po_20261220_test`, and private local configuration. Dev-2 explicitly did not execute the four PO cases. PO rechecked GitHub: main92e8d17/tree48c5742 and #105 head77f108f remained unchanged before this addendum.

**PO's actual environment probes:** `V:\it3180-SE02` is absent; `$env:LOCALAPPDATA\BlueMoon\us016-po\po-db.properties` is absent; a bounded TCP connection to127.0.0.1:33326 is unavailable. No configuration contents/credentials were printed or retrieved, and no database test was invoked. Thus the handoff's same-host assumption does not hold for the current agent environment. Provisioning readiness on another session/host is not evidence that PO can execute here.

**Verdict remains BLOCKED solely at the outstanding independent PO MySQL8 evidence gate.** Operator/Lead must arrange the runtime and private PO config on the actual PO execution host, or provide an authorized reachable TEST endpoint with private credential delivery. Do not post credentials to GitHub or open production access. Then PO runs only the four existing integration cases and updates this same evidence PR; no duplicate baseline/report, full QA rerun, production-code change or scope expansion is required. Existing30/30 PO non-DB PASS remains valid; no new PASS/FAIL/SKIP is claimed for AC04.
## FINAL PO SIGN-OFF — ACCEPT / DONE according to approved AC

This final decision supersedes the historical BLOCKED verdicts above. PO independently provisioned a TEST-only MySQL8.4.0 instance on the actual execution host and ran the four missing cases successfully. **AC01 PASS; AC02 PASS; AC03 PASS; AC04 PASS. US-016 DONE according to approved AC/WBS acceptance gates.** Baseline/DAO/UI/integration are merged; engineering APPROVE, independent QA ACCEPT and this PO ACCEPT complete the recorded acceptance gates. This is not production deployment or navigation authorization; no additional Lead production approval is fabricated. No navigation activation is needed to satisfy the approved report AC, and navigation remains disabled pending separate release/wiring review.

Actual environment: Windows NT10.0.26300 x64 on host DGN, locally executed Windows processes through the agent command runner (not Dev-2's V: host; no remote DB). About565GB disk free at discovery. No Docker/Podman/mysql command on PATH; no administrator token. An existing portable MySQL8.4.0 binary was discovered in the old US012 worktree and reused read-only, without downloads/installation/service registration. This proved portable process provisioning is permitted without Administrator; no system installation permission is assumed.

Fresh private data directory, loopback-only127.0.0.1:33416, MySQL X disabled, require_secure_transport=ON; schema `bluemoon_dev1_us016_po_self_test`; PO account restricted to this schema, REQUIRE SSL. Config/operator credentials randomized and held only in ignored ACL-restricted local runtime files (current user and SYSTEM). Startup used a fresh initialize-insecure data directory, then immediately set the operator password and schema-scoped account before tests; no old instance/data/credential reused. No public port/firewall/remote access configured. Existing TLS requirement preserved with sslMode=REQUIRED; this TEST result is not a production hostname/CA qualification claim.

Exact application source/pom/database equals merged92e8d17 despite documentation commits on this evidence branch (`git diff --quiet92e8d17 --src pom.xml database`, exit0). Ran only:

```powershell
$env:BLUEMOON_DB_CONFIG='<private local PO properties>'
# Remove stale individual BLUEMOON_DB_URL/USERNAME/PASSWORD overrides without printing values.
$env:BLUEMOON_MYSQL_TEST='1'
$env:BLUEMOON_US016_SERVICE_IT_ISOLATED='1'
# Same JDK17.0.14+7 and Maven3.9.9 used in the prior targeted run.
mvn -o '-Dtest=FinanceReportServiceMySqlIT' test
```

Actual **4 executed /4 PASS /0 FAIL /0 ERROR /0 SKIP**, Maven exit0; test run finished2026-12-21T17:17:54+07:00. [Case-level results](evidence/us016-po-final/po-mysql-results.json), [sanitized log](evidence/us016-po-final/po-mysql-log.txt), [actual runtime/grants](evidence/us016-po-final/mysql-runtime.txt). Raw Surefire properties and config were not published. The prior30/30 PO tests and238/238 QA were not rerun or added together as one new suite.

Four actual cases: `realF16T01ServiceDaoFixtureOffFxAndDatabaseUnchanged`, `corruptionAndMissingPeriodReturnNullReportWithNoWrites`, `staffSameScopeAndDeniedCallsKeepEveryTableUnchanged`, `realUiModuleLoadsFixtureAndClearsRowsAndTotalsAfterInvalidPeriodAndLogout`. These independently prove the previously outstanding live DAO/Service/UI source invariance, exact7KPIs/12fields, F16-T01 B3000/P1700/D1500/S200/rate56.67/count3/settled1, later receipt retained in invoice period, safe invalid/incomplete source and staff/denied behavior. Prior accepted evidence supplies the other approved boundary/concurrency scenarios; no full QA repetition or scope extension.

Current WBS/backlog ledger:2.4.2.1.1 baseline COMPLETE;2.4.2.2.1 DAO COMPLETE;2.4.2.2.2 UI COMPLETE;2.4.2.2.3 integration COMPLETE;2.4.2.3.1 QA ACCEPT;2.4.2.3.2 no open defect/fix required;2.4.2.4.1 PO ACCEPT/COMPLETE. Overall **US-016 DONE (approved report scope)**. WBS owners and definitions unchanged; workbook historical statuses remain preserved, current ledger/RTM governs this sign-off.

Owned local TEST server shut down cleanly after runtime evidence capture; data/logs retained, no destructive cleanup. Dev-2's separate runtime was never accessed or used: PO no longer needs it for US-016; its operator may retire it after checking no other consumer. PO did not stop any unrelated process.

Lead activation handoff: a separate reviewed staff-only DEBT_REPORT_VIEW entry to FinancialReportModule, ADMIN/ACCOUNTANT guard, RESIDENT/no-session deny, lifecycle/logout/relogin/empty/error checks and entry-disable rollback. This document authorizes acceptance of the report scope, **not automatic merge or runtime navigation activation**. US-013/021 gates remain independent and untouched.