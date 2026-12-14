# US-015 Dev-2 verification — 2026-12-14

Base: `1016442c5f04fa01bac8baa03c04a29fb9fcedb2` (main, fetched again unchanged).
Scope: WBS 2.4.1.2.2 UI only. No production statistics source is fabricated.

Runtime: Zulu JDK 17.0.21, Maven 3.9.9, fresh isolated MySQL Community 8.4.11,
loopback port 3372. Server datadir and test logs are outside the repository at
`V:/bluemoon-tools/`. No existing application/demo DB was used.

## Checks

- `ResidentStatisticsUiTest`: final expanded suite 6 PASS, zero
  failures/errors/skips, including all five explicit statuses and floor
  boundaries. Log `us015-ui-complete.log`.
- Existing `ResidentMySqlIT`: 21 PASS, zero failures/errors/skips.
- Existing `ResidenceCompletionMySqlIT`: 40 PASS, zero failures/errors/skips.
- Final combined run before the additional UI edge case: 66 PASS (5 UI + 61
  MySQL), zero failures/errors/skips; log `us015-final-regression.log`.
- MySQL suites used the same newly created `bm_dev2_final_test` schema, in
  sequence within one Maven process. These are related backend regressions,
  not acceptance of the pending US-015 verified adapter or production UI route.
- `git diff --check`: PASS. Dry merge against current main: no conflicts.

Reproduce with JDK 17 and a fresh disposable MySQL 8.x server:

```powershell
$env:BLUEMOON_MYSQL_TEST='1'
$env:BLUEMOON_DB_URL='jdbc:mysql://127.0.0.1:3372/<dedicated_clean_schema>_test?allowPublicKeyRetrieval=true&useSSL=false'
$env:BLUEMOON_DB_USERNAME='<test-only-admin>'
$env:BLUEMOON_DB_PASSWORD='<test-only-password>'
mvn '-Dtest=ResidentStatisticsUiTest,ResidentMySqlIT,ResidenceCompletionMySqlIT' test
```

Do not run Maven compiles concurrently within the same worktree. An earlier
attempt did this and produced 10 ClassNotFound errors in residence tests;
it was discarded and the clean-schema sequential run above passed all 61.

UI gateway implementations in tests are explicit fixture doubles. They do not
establish BQT verification, RBAC, real aggregation, or end-to-end AC acceptance.
Production wiring is withheld pending Dev-1/Dev-3 contracts in the handoff.
