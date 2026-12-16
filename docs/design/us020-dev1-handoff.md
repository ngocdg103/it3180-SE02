# US-020 Dev-1 Service handoff — partial implementation, integration pending

Branch: `feature/us020-service-integration`.
Stacked dependency: `codex/us020-us022-baseline` / PR #84 at
`32bf174099ed1907310c067875302330a9f716e1`. Baseline remains unmerged;
no merge or production navigation enabled here. Commit SHA is recorded in the PR.

## Implemented and verified

Service-only WBS 2.4.4.2.3 foundation: ADMIN/ACCOUNTANT via existing
CONTRIBUTION_VIEW; RESIDENT/no session denied before repository. Exact campaign code,
paired MySQL-range dates, Bangkok today and household syntax validated. No SQL or
independent count/reference queries; one injected snapshot call per valid request.
Missing references, invalid campaign date bounds and incomplete reconciliation map
to distinct outcomes. All refusals carry null report. Trusted empty is SUCCESS/0.
Totals/groups/count derive from the immutable detail list using exact BigDecimal;
20-digit aggregate tested. Session id/identity/role/permission rechecked before
returning success or failure; same-account logout/relogin drops the old response.

The repository is a proposed Service-owned port, not a real DAO or reconciliation
implementation. Audit existence/whole-campaign verification remain DAO obligations.
No US010 source, RBAC matrix, AC, WBS, migrations or production navigation changed.
No export, write, cancellation, amendment or refund added.

## Contract status and deferred work

[Proposal posted on #84](https://github.com/ngocdg103/it3180-SE02/pull/84#issuecomment-7758705627).
AC01–AC04 read; **bilateral ACK pending**, because Dev-3 DAO/UI contract and branch
were absent from the remote/open PR inventory when checked on 2026-12-16.
See [exact proposal](us020-service-contract-proposal.md).

User instructed on 2026-12-16 to leave missing Dev-3 work pending and resume after
a later prompt. Do not implement DAO/UI in their place. Next Dev-1 steps:

1. Review/ACK Dev-3 signatures and adapt the Service port/DTO if required.
2. Wire actual UI gateway -> Service -> real DAO, add production factory and
   session-bound module lifecycle using the agreed controller API; keep navigation gated.
3. Run US020 MySQL8 tests R20-T01..13, including full-campaign missing audit despite
   unmatched filters, reference case sensitivity, audit duplicate, concurrent commit
   snapshot, read-only database comparison, UI stale/dispose and session changes.
4. Hand off exact integrated SHA to QA/PO. Handle 2.4.4.3.2 when QA issues exist.

No integrated acceptance or US020 DONE claimed. Current handoff supports Service
review; final QA/PO acceptance awaits integration and Lead baseline gate.

## Verification (JDK 17 / MySQL 8.4.13, 2026-12-16)

| Run | PASS | FAIL | ERROR | SKIP |
|---|---:|---:|---:|---:|
| Service/RBAC/Auth/session-audit targeted unit regression | 157 | 0 | 0 | 0 |
| MySQL regression + selected unit/UI regression, final run | 57 | 0 | 0 | 0 |
| US020 UI -> Service -> DAO -> MySQL | — | — | — | Deferred: missing Dev-3 dependencies |

The first row includes 10 new US020 Service tests, 10 US010 Service, 121 RBAC,
12 Auth and 4 session-audit tests. The second includes 25 real MySQL tests
(US010 Service 7, US010 UI 3, Auth 6, Audit 9) and 32 unit/UI tests;
10 US020 unit tests overlap the first run. Do not sum these as unique test counts.

Commands (existing local Maven cache; no enforcer skip):

```text
mvn -o test -Dmaven.repo.local=C:\Users\NITRO\.m2\repository -Dsurefire.useManifestOnlyJar=false -Dtest=ContributionReportServiceTest,ContributionServiceTest,RoleBasedAuthorizationServiceTest,AuthServiceTest,SessionContextTest,SessionAuditTrailTest
mvn -o -Pmysql-it test -Dmaven.repo.local=C:\Users\NITRO\.m2\repository -Dsurefire.useManifestOnlyJar=false -Dtest=ContributionServiceMySqlIT,ContributionUiMySqlIT,AuthMySqlIT,AuditLogMySqlIT,AuditServiceImplTest,ContributionDAOTest,ContributionUiTest,ContributionReportServiceTest
```

`SessionContextTest` does not exist in the baseline; no separate class execution
claimed. Session concurrency is covered by the new Service tests.
MySQL run uses BLUEMOON_MYSQL_TEST=1, config outside source and a new isolated
local instance on port33325, schema `bluemoon_us020_regression_test`, account with
privileges only on that schema. No shared database used. Initial bootstrap had
3 setup errors because trigger creation was blocked by binary logging; configured
log_bin_trust_function_creators on this dedicated TEST instance and reran PASS.
No SUPER privilege granted to the test account. Initial Maven sandbox lock error
was resolved by running Maven with cache access; no build configuration changed.

Logs retained outside git: `C:\SE-web\.tools\us020-targeted.log`,
`us020-mysql-regression.log`, `us020-mysql-bootstrap-error.log`.
`git diff --check` passed. Full project suite and US020 E2E not run; the existing
US010 UI MySQL result is regression evidence, not US020 integration evidence.
