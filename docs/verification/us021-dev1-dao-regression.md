# US-021 Dev-1 DAO regression handoff

Dependency: Draft test-only branch `test/us021-dao-regression`, based on PR #75
`d4f7e0d421c8863e0cd3d5116979555a4a96451f` (`feature/us021-dev2-catalog`).
Fetched main: `d9250c9be59294663a77ba9c1b493d7ef1c27da1`.
Confirmed baseline #73 head: `cc6562e6445ed619db57695a9e62e5f16ececad0`.
PR #78 is a sibling Service/export dependency on #75; this branch does not include it.

Only tests and this evidence document change. No production Java, schema,
UI, Service, WBS, AC or production activation changes.

## Cases and expected behavior

All new cases call the actual FeeCatalogDAO against MySQL, reusing the #75
fresh-schema fixture and its before/after database checks.

| New test method | AC / expected behavior |
|---|---|
| versionCutoverReturnsMatchingDateAndNeverDuplicatesCategory | AC01: exactly one row per category; matching price AND effective date immediately before/on the next version |
| futureOnlyRateIsMissingUntilItsExactStart | AC01: CHUA_CO_GIA with NULL amount/date before first price, exact 0.01 on start; no default fallback |
| repeatedReadsAndRevalidationAreValueStable | AC01/02: repeated snapshots equal; selection sorted/deduplicated; all tables unchanged |
| newBackdatedVersionInvalidatesPreview | AC02: new latest version at historical cutoff causes StaleCatalogException |
| deletingEffectiveVersionInvalidatesPreviewAndExposesPriorVersion | AC01/02: stale rejection, new preview returns predecessor |
| unselectedProjectedChangeStillInvalidatesWholeSnapshot | AC02: method change in unselected row still invalidates complete snapshot |
| selectedCategoryLeavingCurrentStatusFilterIsNotFound | AC01/02: current status excludes selected category; whole selection NOT_FOUND |
| irrelevantFutureRateAndFreeNoteDoNotInvalidateCutoff | AC01/02: future price, notes and default amount outside projection leave selection unchanged |
| invalidOrOutOfFilterSelectionNeverReturnsPartialRows | AC02: NULL/empty/malformed/21-character/NULL member rejected; voluntary/inactive/missing selection NOT_FOUND |
| mysqlRejectsNullAndDuplicateRateKeysWithoutChangingQuery | AC01/02: MySQL rejects duplicate category/date, NULL required rate fields, orphan category, zero/negative price; original data/query unchanged |
| mysqlRejectsNullDuplicateAndInconsistentCategories | AC02: MySQL rejects duplicate code, required NULL metadata, invalid kind/method; data unchanged |

Existing six MySQL cases additionally cover current status versus historical date,
missing prices, voluntary legacy rates, exact large decimal, date bounds,
concurrent committed changes, stale amount/name and deleted selected category.

There is no expiration column/rule in the confirmed contract: latest start date
<= cutoff remains effective until superseded. No invented expiry assertion.
Required SQL NULLs are rejected by schema; absent LEFT JOIN prices remain NULL.
No CHECK/FK is disabled and no malformed-schema production behavior is invented.

## Reproduce

Create a NEW EMPTY disposable schema matching `bm_us021_[a-z0-9_]+_test`.
The fixture refuses nonempty schemas and checks MySQL major version 8.
Use test-only credentials and JDK 17:

```powershell
$env:BLUEMOON_MYSQL_TEST='1'
$env:BLUEMOON_CATALOG_TEST_DB='bm_us021_<unique_run>_test'
$env:BLUEMOON_DB_URL='jdbc:mysql://127.0.0.1:<port>/bm_us021_<unique_run>_test?useSSL=false&allowPublicKeyRetrieval=true'
$env:BLUEMOON_DB_USERNAME='<test-account>'
$env:BLUEMOON_DB_PASSWORD='<test-password>'
mvn '-Dtest=FeeCatalogMySqlIT,FeeCatalogTest,FeeRateDAOTest,FeeTypeDAOTest' test
```

Do not reuse a populated schema for another run. The fixture cleans only its
owned catalog codes; synthetic sentinel tables remain. No real BQT data is used;
these fixtures provide no US-004 AC12 acceptance evidence.

## Integration boundary

Lead/Dev-2: review/cherry-pick this test-only commit after #75, or rebase after
#75 merges; do not copy DAO/UI/Service code from this branch. Keep #78 separate.
These DAO tests provide partial AC01/02 evidence. AC03 Service authorization,
CSV/file/audit and AC04 UI behavior remain with their responsible integration
lanes. No end-to-end acceptance, DONE claim or merge is performed here.

## Actual execution results

Final run: 2026-12-15 23:17 Asia/Bangkok, JDK 17.0.21, Maven 3.10.2,
MySQL Community 8.4.13 on loopback 33321. Fresh empty schema
`bm_us021_dev1_final_20261215_test`, separate test-only account. Fixture checks
actual JDBC product/version/catalog and emptiness before migration.

| Suite | PASS | FAIL | ERROR | SKIP |
|---|---:|---:|---:|---:|
| FeeCatalogMySqlIT (6 existing + 11 new) | 17 | 0 | 0 | 0 |
| FeeCatalogTest | 5 | 0 | 0 | 0 |
| FeeRateDAOTest | 8 | 0 | 0 | 0 |
| FeeTypeDAOTest | 6 | 0 | 0 | 0 |
| Total | 36 | 0 | 0 | 0 |

BUILD SUCCESS; `git diff --check` PASS. Initial run on a separate fresh
`bm_us021_dev1_20261215_test` also passed 36/0/0/0; final run verifies stricter
selection exception assertions. Local raw log: `C:/SE-web/.tools/us021-final-regression.log`;
Surefire XML in worktree `target/surefire-reports` (not committed because XML
includes environment properties). Initial offline/cache-lock setup errors occurred
before tests; using installed cache with permitted lock access resolved them.

Production defects discovered: none in exercised cases. No production fix or
reproduction ticket is needed. These results do not establish untested guarantees
such as edit-then-revert detection or full Service/export acceptance.
