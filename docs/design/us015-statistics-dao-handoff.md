# US-015 DAO implementation handoff — Dev-1

Update 2026-12-14: the adapter is now implemented against merged US-003/004.
See [current adapter contract](us015-verified-residence-adapter-handoff.md).
Dependency/blocker descriptions below record the original PR submission only;
the public filter/result/error API remains unchanged.

Date: 2026-12-13. WBS 2.4.1.2.1. Implementation branch:
`feature/us015-statistics-dao`, based directly on main
`d1d277b0e77b420ada401759262ed5274124de4c`.
Baseline #56 merge `b12f081d9831823a1bdecda6a2cdd13f1f4b11c8` is an ancestor.
This is an independent DAO increment, not US-015 acceptance or DONE.

## Requirements and actual dependency state

Read SRS `SPRINT2_RequirementsBaseline.md` US-015 AC01–04, RTM P1,
Decision Log D-US-015/P1, WBS rows 137–139 and
`us010-us015-contract-compatibility.md`. Confirmed rules supersede old
PROPOSED/PENDING wording retained elsewhere in those documents.

Compared #41 head `736b8a0ab8534d99c7da26b1eb1fe3e9fe125f70`:
that draft contains a query proposal and blockers, no agreed Java signatures.
Its age/as-of suggestions are excluded by #56. The Java API in this PR is
concrete for owner review; no cross-owner agreement is claimed.

Main has `residents` identity, gender and household FK; `households` maps one
apartment per household; `apartments.tang` is constrained to 1–30. These are
the only tables queried here. Main has no verified current residence state.
NULL CCCD is legal and never filters or merges identities. Personal names
are not identity keys. Existing billing/resident counts are untouched.

At the sync check, both dependencies were open/unmerged:

- #48 US-004 head `7d46d2b7e134de54f80678480304eb26dad19539`:
  `us004_residence_history.sql`, `us004_completion.sql`, ResidenceDAO,
  ResidenceTimeline correction replay and baseline evidence are PR-only.
- #49 US-003 head `19f58d2e16e5923fc95474b6ff7e0f5997f90e9e`:
  ResidentUpdateDAO/repository, verified head eligibility and integrated audit
  are PR-only. None are copied or merged by this increment.

## DAO API for Dev-3 Service / Dev-2 UI

`ResidentStatisticsRepository.summarize(Filter)` returns immutable
`Snapshot(residents)` with `count()` derived from that exact list.
Use one call for one screen refresh, not separate count/list requests.

- Filter: nullable household, floor, status, gender. All null means default.
  Status enum allows exactly THUONG_TRU, TAM_TRU, TAM_VANG, DA_CHUYEN_DI, DA_MAT;
  default includes only the first two. Gender uses existing NAM/NU enum.
- Row: residentId, name, gender, household, apartment, floor, status.
  No birth date, CCCD, age, historical cutoff or export API.
- `IllegalArgumentException`: invalid filter, unknown household or floor.
  Null filter itself is programmer error. Service must translate external
  strings to allowlisted enums and validate before calling the DAO.
- `IncompleteResidenceDataException`: missing/unverified status or membership,
  duplicate identities or malformed mandatory source data. Service must show
  insufficient data, never convert this to count zero.
- `SQLException`: database failure; Service maps to a safe system error.
- An existing household/floor combination with no matching people is valid
  and returns zero when the underlying population is verified.

Dev-3 (Bùi Bằng Nam, WBS 2.4.1.2.3) owns session/ADMIN/ACCOUNTANT guard before
DAO access, result/error mapping and integration. Dev-2 (Nguyễn Hữu Gia Vinh,
2.4.1.2.2) owns filter controls, list/count and empty/insufficient-data display.
No Service/UI implementation or independent authorization claim is included.

## Explicit unresolved adapter

`VerifiedResidenceSource.currentStatuses(Connection, Set<Long>)` is a dependency
port, not an implemented lifecycle backend. A future US-004 adapter must:

1. Use the supplied read-only repeatable-read connection, without commits,
   independent connections, writes or locking/current reads.
2. Resolve approved effective events and corrections to one current status
   per identity; verify registration or legacy BQT evidence without inventing
   pre-baseline history.
3. Verify that the current resolved household matches `residents.ma_ho` used
   in this same snapshot. A mismatch is insufficient data, not a stale-household
   report. Check the full supplied population before any report filter.
4. Return every verified identity; omit/throw for missing evidence. Never
   infer THUONG_TRU from existence in residents. Map the existing approved
   US-004 enum to this port only after dependency review/merge.

Default `new ResidentStatisticsDAO(connections)` fails closed for any nonempty
population. A truly empty residents table returns zero without inventing status.
Injected sources in tests are fixture stubs, not real BQT evidence. Production
nonempty statistics remain blocked until the adapter exists and is validated
against merged US-004. US-003 integration must preserve identity/membership
consistency. No new history schema or migration is introduced here.

DAO reads all current identities once, verifies all, then filters/aggregates in
memory. This conservatively prevents filters from hiding unverified people.
Count equals the immutable complete filtered list by construction. It is O(N)
memory and not paginated; no large-dataset performance claim is made. A future
SQL pushdown needs the verified projection contract first. Parameterized
household/floor reference checks and fixed SQL prevent user SQL interpolation.
Transaction is repeatable-read/read-only and always rolled back before close.

## AC coverage

| AC | DAO coverage | Remaining |
|---|---|---|
| AC01 | Current count/list snapshot, unique identities, combined filters, defaults and explicit status | Real verified lifecycle/membership adapter; Service/UI integration |
| AC02 | Empty vs missing verification distinguished; no false zero for filtered-out unverified people | Real legacy/new registration evidence |
| AC03 | Typed allowlist, bounds, known references, prepared values, read-only SQL and source immutability checks | Service request validation/error presentation |
| AC04 | Read-only DAO, no age/as-of/export surface | Service deny-before-access RBAC, owned by Dev-3 |

No AC is declared end-to-end accepted in this PR.

## Verification

JDK 17, Maven 3.10.2, MySQL Community 8.4.13. Disposable local server port
33325, only newly created `bluemoon_us015_dao_test` and
`bluemoon_us015_regression_test`; no application/source database touched.
Credentials and server files are outside git. Test SQL writes are fixture setup
or the explicit concurrent-writer test, never DAO business writes.

- Unit/related regression: 85 tests PASS, zero failures/errors/skips:
  ResidentStatisticsDAOTest, *DAOTest, ResidentServiceTest,
  ResidentSearchServiceTest.
- US-015 final targeted: 3 unit + 6 real MySQL tests. Fixtures cover all five
  statuses, same-name distinct people, default/explicit/combined filters,
  floor 1/30 and invalid bounds, empty population/results, NULL CCCD and
  deliberately damaged NULL gender, missing verification, duplicate identity,
  injection values, before/after full source rows, and concurrent snapshot reads.
- Related MySQL regression: 40 PASS, zero failures/errors/skips:
  ResidentMySqlIT (21), HouseholdMySqlIT (12), HouseholdQ17MySqlIT (7), run
  separately/serially in the regression schema.

Reproduce targeted run with JDK 17 and dedicated config:

```powershell
$env:BLUEMOON_US015_IT_ISOLATED='1'
$env:BLUEMOON_DB_CONFIG='<local config for bluemoon_us015_dao_test>'
mvn -Pmysql-it test '-Dtest=ResidentStatisticsDAOTest,ResidentStatisticsMySqlIT'
```

The integration test refuses any database name except `bluemoon_us015_dao_test`.
Related regressions require `BLUEMOON_MYSQL_TEST=1` and a separate disposable
`*_test` config. Do not point them at a source or shared database.

Evidence logs: `C:/SE-web/.tools/us015-unit.log`, `us015-mysql.log`,
`us015-regression.log` (local). Final diff-check and dry-merge outcome are also
recorded in the Draft PR body. Lead review, dependency completion, QA and PO
acceptance remain open; do not merge automatically.
