# US-020 Dev-1 integration — QA/PO review evidence

WBS **2.4.4.2.3**, 2026-12-16. Integration review handoff only; no US-020 DONE or
PO acceptance claim. No merge, production registration, export, refund, cancellation,
amendment, AC or WBS change was performed.

## Revisions and ownership

| Reference | SHA |
|---|---|
| #84 baseline (now merged upstream) | `32bf174099ed1907310c067875302330a9f716e1` |
| #85 Service dependency | `324163f68c26700e3fb7de29b43af17a9f9b6c2c` |
| Fetched main | `645d695be62802da323564b2f9d83a6cbe21b7fc` |
| #86 latest DAO/UI dependency | `b86255f0dd1b0f9c33d27b01b15db4448e8f4eaf` |
| Local dependency merge | `4690c5be38cb5b932d6bc54ee2c14a9565a91eae` |
| Tested source commit | `a2f9ad4450763d59e730d28f435aa0b8048a8d0f` |
| Tested integration tree | `da373bb92f32820959f7bf2643c78e5b7399e619` |

Branch `integration/us020-e2e`, isolated worktree `C:/SE-web/us020-e2e-integration`.
Stacked on #85, also dependent on #86. The supplied #86 HEAD
`c052d14c8f0a941ddece32389dbff80dd5b83e4b` is an ancestor of the fetched latest;
the intervening changes add main ancestry and hardening tests, with identical DAO/UI
production files. Subsequent commit adds documentation/evidence only; final HEAD/tree
are recorded in the PR.

Dev-3's DAO, repository, exception, gateway interface and controller are unchanged,
as is `ProductionModules.java`. All production changes after the dependency merge
belong to Dev-1 Service/composition. The assignment supplies the bilateral ACK;
the original proposal's pending status is superseded.

## Real composition and contract

`ContributionReportModule.open(DatabaseConnection)` constructs the real controller,
`ContributionReportGatewayAdapter`, `ContributionReportServiceImpl.using(ContributionReportRepository)`
and `ContributionReportDAO`. Construction performs no database read. The module delegates
view, busy and close lifecycle to the session-bound controller. No mock/default fixture
exists in production wiring; the module remains absent from production navigation.

The Service adapter translates filters and typed DAO failures once and preserves
effectiveFrom/effectiveTo/householdFilter/asOf from the DAO. No additional count/reference
query or invented timestamp is introduced. Service totals/count derive from those same
immutable details. Details expose exactly five fields, excluding payer/note; household
groups use an immutable sorted map before gateway conversion. Detail order is paidOn/UUID.

DAO owns one read-only REPEATABLE_READ transaction for campaign, household, whole-campaign
source integrity and matching rows. UUID deduplication and audit EXISTS prevent multiplied
transactions. Missing evidence/unsupported source state return INCOMPLETE_DATA even when
the corrupt row is outside the requested filter; trusted empty returns SUCCESS/0.
US008 receipts/credits are excluded. ADMIN/ACCOUNTANT use existing CONTRIBUTION_VIEW;
RESIDENT/no session are denied before repository access. Service rechecks session identity
on success and failure; UI invalidates results on filter/session changes and disposal.

## Executed results

JDK **17.0.21**, enforcer enabled; MySQL **8.4.13**, localhost **33325**. Dedicated
disposable schemas: `bluemoon_us020_regression_test`, `bluemoon_us020_core_test`,
`bluemoon_us020_household_test`, `bluemoon_us020_navigation_test`. The test account is
restricted to these schemas; credentials/config remain outside git. Regression groups
use separate schemas to avoid conflicting fixture resets.

| Final disjoint suite | PASS | FAIL | ERROR | SKIP |
|---|---:|---:|---:|---:|
| US020: real E2E10, real DAO15, unit/UI26 | 51 | 0 | 0 | 0 |
| US010 + Auth/RBAC + audit | 196 | 0 | 0 | 0 |
| Household: real MySQL19, unit/UI108 | 127 | 0 | 0 | 0 |
| Navigation: real MySQL5, unit4 | 9 | 0 | 0 | 0 |
| **Unique cases** | **383** | **0** | **0** | **0** |

383 unique class/test-name pairs include **74 real MySQL tests**. Earlier runs are not
added. First E2E+DAO run: **16 PASS / 0 FAIL / 8 ERROR / 0 SKIP**, caused by new test
fixture mistakes: currency separator, READ_COMMITTED writer, audit append-only setup
and required timestamp. Those were corrected in test code; the final entire US020 group
reran successfully, with one additional lifecycle test. Initial Maven attempts failed
before tests due to local-cache sandbox restrictions; successful runs used approved
cache access and did not skip enforcer. The full unselected project suite was not run.

[Machine-readable evidence](../evidence/us020-integration-2026-12-16.json) records every
final test name/status, suite timestamps, log summaries and SHA-256 hashes. Raw console
logs remain under `C:/SE-web/.tools/`; Maven XML environment/property dumps are excluded.

## R20 coverage

`ContributionReportE2eMySqlIT` uses actual JavaFX controls and actual JDBC. Normal tests
use the public factory. Concurrency tests inject a real DAO with its test hook through
the same Service/gateway. An observation-only test wrapper records actual responses
and asserts off-FX execution; it supplies no canned reports. Existing Dev-3 mock UI
unit tests are reported separately from E2E.

| Baseline | Actual E2E method and supporting real DAO checks |
|---|---|
| T01/T02/T03/T12 | `r20T01T02T03T12_*`: factory, 400000/3 fixture, date/household filters, five detail columns, sorted groups, header, receipt990000/credit333000 exclusion, trusted empty/empty campaign, unchanged full business/audit table dump |
| T04 | `r20T04_*`: UUID replay, new UUID, pending writer rollback, FAILED audit-only attempt; DAO hardening additionally covers conflicting/corrupted UUIDs |
| T05 | `r20T05_*`: separate connection commits D after snapshot starts; UI gets old400000/3 then fresh425000/4, with matching details and DAO asOf |
| T06/T07 | `r20T06T07_*`: missing/wrong-case campaign, missing household, campaign date bounds, invalid leap/future/half-pair dates and malformed code; DAO tests add valid code20/leap boundaries |
| T08 | `r20T08_*`: missing SUCCESS audit and unsupported source status, including damaged rows excluded by filter; DAO hardening covers malformed rows, schema, references and audit variants |
| T09 | `r20T09_*`: duplicate SUCCESS audit counts UUID once; exact 10000000000000000000 H1 total |
| T10 | `r20T10_*`: no session/RESIDENT denied with zero repository calls; ADMIN/ACCOUNTANT traverse real UI/DAO with identical scope |
| T11 | `r20T11_*`: same-account logout/relogin while real snapshot is blocked; old response DENIED, UI cleared/disabled, DB unchanged; Service units cover changed roles/stale failures |
| T13 | `r20T13_realDatabaseFailure*`, `r20T13_filterChangeAndDispose*`: actual SQL read error after success, loading off-FX, filter change and disposal during JDBC, cleared rows and no fake zero |

Additional actual MySQL regression includes US010 Service/UI, Auth, audit, household/Q17
and production navigation/login/logout. No US020 production button was added.

## Reproduce

Use JDK17, set `BLUEMOON_MYSQL_TEST=1`, and point `BLUEMOON_DB_CONFIG` at the private
configuration for a dedicated `_test` schema for each group below. Tests check suffixes
before destructive fixture resets; do not share these schemas. Local command:

```powershell
mvn -o -Pmysql-it test '-Dmaven.repo.local=C:\Users\NITRO\.m2\repository' '-Dsurefire.useManifestOnlyJar=false' "-Dtest=$Tests"
```

Set `$Tests` to each group with its corresponding isolated configuration:

```text
ContributionReportE2eMySqlIT,ContributionReportMySqlIT,ContributionReportServiceTest,ContributionReportDAOTest,ContributionReportUiTest
ContributionServiceMySqlIT,ContributionUiMySqlIT,AuthMySqlIT,AuditLogMySqlIT,ContributionDAOTest,ContributionServiceTest,ContributionUiTest,RoleBasedAuthorizationServiceTest,AuthServiceTest,SessionAuditTrailTest,AuditServiceImplTest,AuthenticationContractTest
HouseholdMySqlIT,HouseholdQ17MySqlIT,HouseholdServiceTest,HouseholdQ17ServiceTest,HouseholdAuthorizationIntegrationTest,HouseholdUiTest
ProductionNavigationTest,ProductionNavigationMySqlIT
```

QA/PO may review and rerun this exact integration after dependency/Lead gates. This
handoff and its stacked PR do not authorize merge, production enablement or DONE.
