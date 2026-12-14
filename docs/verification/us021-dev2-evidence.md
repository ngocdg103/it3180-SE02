# US-021 Dev-2 evidence — 2026-12-14

## Baseline merge gate

Fetched main `1016442c5f04fa01bac8baa03c04a29fb9fcedb2`, fetched #73 head
`cc6562e6445ed619db57695a9e62e5f16ececad0` (matches PO report cc6562e).
Base main, open Draft, GitHub mergeable=true/clean. Diff: five Markdown files,
128 insertions/24 deletions; no Java, SQL, WBS or production configuration.

- SRS has exactly four unique US-021-S2-AC01..04 CONFIRMED PO criteria.
  RTM and Decision Log D-NEXT-021 agree; US-016 PENDING and US-017 BLOCKED.
- Internal relative links and `git diff --check`: PASS.
- Workbook SHA256 unchanged:
  `d8441de1c811a272146d5662a769260dd937bf7f48972aef16cc41c544629b7d`.
- Dry merge tree `24e6ad82ed3e1694b049340339b07170d1e98f1e`: no conflicts.
- Review API: zero reviews; zero check runs/status contexts. Combined status
  pending represents zero contexts, not a failed required check. Branch protected
  false; main ruleset 26542988 enforcement disabled; effective branch rules empty.
  No protection was disabled/bypassed by this task and no approval was fabricated.
- Ready-for-review mutation succeeded. Merge method explicitly `merge`, exact
  expected head guarded by GitHub API.
- Merge SHA and main immediately after merge:
  `8b983fdc8c54edefe6c43279bd8b6798655294cc`.

No Maven run for the documentation-only baseline. Implementation below starts
from the merged main, not an unmerged baseline branch.

## Runtime and scope

JDK Zulu 17.0.21, Maven 3.9.9, MySQL Community 8.4.11 on loopback 3372. Dedicated
new empty `bm_us021_catalog_run2_test`, utf8mb4, no real BQT data. Fixture refuses
nonempty schemas and requires exact environment catalog/prefix; no DROP DATABASE,
disabled FK checks or shared-table rebuild. Only test-owned CAT021 codes are
cleaned between tests. SQL fixture uses synthetic non-login actor and billing,
receipt/credit sentinel records; never production credentials/data.

Logs and optional UI render are outside git at `V:/bluemoon-tools/`:
`us021-final.log`, `us021-final-unit-ui.log`, `us021-preview.png`.
Final JavaFX preview rendered and visually inspected at 1350x700: filters,
nine-column table, empty price cells, explicit selection count and metadata
controls are legible; no production route was opened.

## Test results

| Suite | PASS | FAIL / ERROR / SKIP | Evidence |
|---|---:|---|---|
| FeeCatalogTest | 5 | 0 / 0 / 0 | strict enum/date/default timezone, code20/21, selection dedup/not-found/no-JDBC, Unicode metadata100/101/255/256/blank, exact money/markers, immutable payload |
| FeeCatalogMySqlIT | 6 | 0 / 0 / 0 | exact/before/after/DATE bounds, latest price, current status versus query date, kind/status conjunction, empty, missing/voluntary no fallback, Unicode/formula-looking name preserved, DECIMAL(19,2), all-table immutability, concurrent source commit and stale/deleted selection |
| FeeCatalogUiTest | 9 | 0 / 0 / 0 | default/filter invalidate, explicit selection/token, metadata validation, cancelled chooser/confirmation, empty/error/exception, worker/double submit, ADMIN/ACCOUNTANT, deny RESIDENT/no session, same-account relogin, dispose |
| FeeRateDAOTest | 8 | 0 / 0 / 0 | existing price DAO regressions |
| FeeTypeDAOTest | 6 | 0 / 0 / 0 | existing category DAO regressions |

Total: 34 PASS. The MySQL+unit/UI run passed all 34; after the small Unicode-blank
validation and filter display-label changes, the affected 28 unit/UI/related
tests were rerun. No DAO/query changes after the six MySQL tests passed.
JavaFX emits an existing unnamed-module warning; Maven BUILD SUCCESS and JUnit
reports have zero failures/errors/skips.

Reproduction, on a new empty disposable schema matching `bm_us021_*_test`:

```powershell
$env:BLUEMOON_MYSQL_TEST='1'
$env:BLUEMOON_CATALOG_TEST_DB='bm_us021_<unique_run>_test'
$env:BLUEMOON_DB_URL='jdbc:mysql://127.0.0.1:3372/bm_us021_<unique_run>_test?allowPublicKeyRetrieval=true&useSSL=false'
$env:BLUEMOON_DB_USERNAME='<test-only-account>'
$env:BLUEMOON_DB_PASSWORD='<test-only-password>'
mvn '-Dtest=FeeCatalogTest,FeeCatalogMySqlIT,FeeCatalogUiTest,FeeTypeDAOTest,FeeRateDAOTest' test
```

## Acceptance limits / tests deliberately deferred

CSV serialization/round-trip header, CRLF/BOM, actual formula neutralization,
file failures, initial/final audit failures, direct Service RBAC deny-before-JDBC
and session recheck at atomic publication: NOT RUN / deferred until Lead ACK and
Dev-2 Service/export integration `.2.3`. There is no serializer or file/audit
implementation in this increment to validate. The contract supplies concrete
vectors and lifecycle proposals; Unicode/injection-looking text is tested at the
DAO/UI layers only, not falsely claimed as safe emitted CSV.

The UI calls a fixture gateway in tests and is not registered in production.
No mock data is used for production reports. AC01..04 are partially covered by
the responsible layers; no end-to-end AC acceptance or US-021 DONE declaration.

Contract/remaining owner gates: [handoff](../design/us021-catalog-contract.md).
