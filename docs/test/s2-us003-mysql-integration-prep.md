# US-003 integration preparation — Dev-1

> Historical preparation at e5606e0. The 13 assertions now have the delivered DAO
> adapter; see [current integration handoff](../design/s2-us003-integration-handoff.md)
> for actual execution results and current dependency/QA status.

WBS 2.1.1.2.2 / 2.1.1.2.3. Requirements: main `f1a9ec2`, six CONFIRMED AC.
Branch **integration/s2-us003-prep** combines existing Service `8943bd2`, UI
`5723c60`, and Dev-3 audit `5eaf3a0` for preparation. Those merges are local branch
composition, not PR merges into main. No Service/UI history is removed. #39 and
the original Service branch are not auto-merged; #40/#41 are unchanged.

## Ready artifacts and boundaries

- `AbstractResidentUpdateMySqlIT` contains **13 prepared test cases** using actual
  JDBC state reads and the existing Service interface. It is abstract, has no
  concrete DAO adapter and is **not a runnable/passing MySQL suite** yet. Its
  compilation is not E2E evidence; no skipped tests are counted as PASS.
- `ProductionModules.createWithResidentUpdates(connections, updates)` prepares
  UI -> ResidentUpdateServiceImpl -> injected ResidentUpdateRepository. Existing
  `create(connections)` keeps US-002 behavior until a real repository is supplied.
  The app entry point is unchanged, so this seam is not activated in production.
- The creation path retains #42's `ResidentDAO(connections, SessionAuditTrail)`.
  The **supplied update DAO must also be constructed with SessionAuditTrail**;
  the factory cannot prove this from its Repository interface. Its constructor
  remains Dev-2's handoff item. No fake DAO or SQL update is implemented here.
- `ResidentUpdateWiringTest` uses the real module/navigator/Service with a scripted
  Repository and unreachable JDBC. It checks the composition path, permission
  boundary, version payload, and default US-002 behavior. It is a mock contract
  test, not UI -> MySQL acceptance.

## MySQL cases (prepared, NOT RUN)

| AC | Case / independent expected DB result |
|---|---|
| AC01 | Update personal fields and read them via fresh JDBC and Service; immutable resident ID/household/move-in date/status and nonempty existing invoice/lines unchanged; version increases |
| AC02 | Missing name/adult CCCD, duplicate CCCD, bad birth and null gender; complete resident/head/version/household/invoice/audit snapshots unchanged |
| AC03 | ACCOUNTANT, RESIDENT, no session direct update denied; no DB/audit mutation; ACCOUNTANT can still read |
| AC04 | Sequential same-version requests: first succeeds, second CONFLICT, first commit retained |
| AC04 | Concurrent requests using same version: exactly one success and one CONFLICT; committed row matches winner |
| AC05 | Missing confirmation, self replacement, foreign-household replacement: no mutation |
| AC05 | Replacement's version became stale: no personal/head/version partial write |
| AC05 | Confirmed same-household transfer: old head KHAC, new head CHU_HO, both versions advance, exactly one head |
| AC05 / US-002 | Add a new head using existing US-002 confirmed replacement; former head's version advances and an open US-003 editor becomes stale |
| AC06 | Real audit has session actor, UTC time, SUCCESS, correct actions/object IDs, before/after and head map keys; no full PII in log; resident keeps full values |
| AC06 | First audit throws: personal change/version/audit state all roll back |
| AC06 | Second audit throws after first log inserted: two resident relations/versions/personal fields and first log all roll back |
| AC06 | Session disappears at audit boundary: SessionAuditTrail rejects and whole business write rolls back |

The snapshot assertions intentionally include **all columns** of residents, so
Dev-2's version column is checked without guessing its final name. If US-004
later adds a status column with a name other than trang_thai/residence_status,
add that name to AC01's explicit immutable-status assertion when integrating.
The rejection/rollback comparisons already include every status/version column.
Raw JDBC queries use only fixed allowlisted table names and perform no DDL/DML.

## Adapter activation when DAO arrives

Dev-1 creates a concrete `ResidentUpdateMySqlIT extends AbstractResidentUpdateMySqlIT`.
Implement the three **test-only** hooks; do not create an alternative production
Repository API:

1. `installAndSeed`: apply existing migrations through US-008 plus the exact
   Dev-2 US-003 migration and #42 `us019_audit_log.sql`; seed two populated
   households with adult head/member and a foreign member, unique CCCDs, and a
   committed invoice with lines. Construct real Service/DAO with SessionAuditTrail
   and the fixed clock provided by the base. Return real IDs, not hard-coded IDs.
2. `serviceWithAudit`: construct that same delivered DAO with the supplied
   AuditTrail for fault injection, never a mock Repository. The first/second
   audit-failure cases verify `connection.getAutoCommit()==false` where applicable.
3. `releaseFixture`: clean up only fixture-owned rows/objects in FK order; account
   for US-002's added head. Restore/close resources on failed setup too. Audit is
   append-only: use a disposable database lifecycle, not disabling triggers/FKs.

Use an exclusively owned disposable DB ending `_test`; base requires both
BLUEMOON_MYSQL_TEST=1 and BLUEMOON_US003_IT_ISOLATED=1 and checks MySQL 8 before
fixture writes. Set credentials through external environment/config, never commit
them. Run serially so whole-database before/after assertions are meaningful.

```powershell
# Set BLUEMOON_DB_URL/USERNAME/PASSWORD externally for an isolated *_test database.
$env:BLUEMOON_MYSQL_TEST='1'
$env:BLUEMOON_US003_IT_ISOLATED='1'
mvn -Pmysql-it test "-Dtest=ResidentUpdateMySqlIT" "-Dsurefire.useManifestOnlyJar=false"
```

That command currently has **no concrete test class** and must not be reported
as an execution result. Once adapter is installed, failIfNoTests remains enabled;
require all 13 cases run with zero skips. Then run relevant US-002 DAO/UI and
real JavaFX update acceptance tests, adjusting only fixture migration/lifecycle
for the delivered schema. Record DAO/Audit/UI/Service/base SHAs, schema versions,
SQL fixture, command and actual Surefire totals; QA approves the exact result SHA.

## Contract status and blockers

#37 is still `5d0ab57` (documentation only). It proposes Optional<Resident> and
update(expected,replacement), while Dev-1's existing proposal carries real DB
versions and an optional replacement head in `apply(UpdateRequest)`. Names/outcome
mapping, migration/backfill and US-002/004 version participation require Dev-2 ACK.
The differences were [reported directly](https://github.com/ngocdg103/it3180-SE02/pull/37#issuecomment-7512834880).
Do not implement a new competing contract while waiting.

Dev-3 ACK at [#42](https://github.com/ngocdg103/it3180-SE02/pull/42#issuecomment-7512365460)
confirms AuditTrail and head map keys. Audit head `5eaf3a0` adds tests only;
signature remains unchanged. #42 still awaits QA/merge. No requirements blocker
remains; integration waits on Dev-2 DAO/migration and agreed composition baseline.
No US-010/015 business changes, no PR marked DONE or Ready for E2E QA acceptance.

## Current validation (preparation only)

JDK 17.0.21, Maven 3.10.2, Enforcer enabled. On the composed preparation branch:

```powershell
mvn -o test "-Dmaven.repo.local=C:\Users\NITRO\.m2\repository" "-Dsurefire.useManifestOnlyJar=false" "-Dtest=ResidentUpdateWiringTest,ResidentUpdateServiceTest,ResidentServiceTest,ResidentEditUiTest,ResidentPanelUiTest,SessionAuditTrailTest"
```

**115 tests PASS, 0 failures/errors/skips**: wiring mock contract 3, update Service
mock contract 36, existing US-002 Service 57, JavaFX 15, AuditTrail unit 4.
Abstract MySQL cases are compiled, not executed, and are not included in 115.
Earlier 190 Service/RBAC and 15 JavaFX results remain historical results on their
original branches. No MySQL end-to-end result is claimed for this preparation.
