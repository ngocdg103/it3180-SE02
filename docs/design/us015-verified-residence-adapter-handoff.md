# US-015 verified residence adapter — Dev-1 to Dev-2 / Dev-3

2026-12-14. WBS 2.4.1.2.1; extends PR #69 original HEAD
`6468bc6cef7ee1d5630636bf67fc34bb5a7aabff`. Main dependency `8b983fd`
includes US-003 #49 (`5d0e618`) and US-004 #48 (`2fac2aa`) / #44 (`0c669f1`).
This document supersedes the unresolved-adapter sections of
`us015-statistics-dao-handoff.md`; its public filter/result/error contract remains.

## Implementation and source rules

`new ResidentStatisticsDAO(connections)` now uses
`CurrentVerifiedResidenceSource`; no Service/UI changes are required by the DAO API.
The injectable constructor remains for isolated tests. The adapter uses only the
caller's read-only repeatable-read connection, without writes, locks, commits,
rollback, connection replacement or connection close.

Source tables: `residents.ma_nhan_khau/ma_ho`, `residence_changes` and
`residence_baseline_evidence`. Existing household/apartment joins still provide
current apartment/floor. US-004 `ResidenceTimeline.current(c,id,false)` performs
verification and full effective replay. No duplicated lifecycle rules or schema.

- Legacy BASELINE requires existing valid evidence reference/hash/verifier/kind
  and prior-present status rules. UNVERIFIED fails closed. Existing US-004
  SYNTHETIC_TEST_ONLY recognition remains restricted to its explicit environment
  flag and `_test` catalog; it is never production BQT evidence.
- SINH/TAM_TRU/CHUYEN_DEN initial events establish new-resident history under
  US-004 rules; no fabricated baseline or inferred THUONG_TRU.
- Corrections replace superseded leaves during replay. Only the final derived
  state counts, once per identity. Raw historical/original correction rows are
  never joined into the statistics list or counted separately.
- Final projected household must equal current `residents.ma_ho` in that same
  snapshot. Missing history/evidence, invalid replay/enums/mandatory fields or
  membership mismatch becomes `IncompleteResidenceDataException`, before filters.
  SQL failures remain `SQLException` (safe Service mapping required).

## Contract for Dev-2 and Dev-3

One `summarize(Filter)` per refresh returns immutable `Snapshot`; `count()` is
derived from its exact `residents()` list. Default statuses THUONG_TRU/TAM_TRU;
TAM_VANG/DA_CHUYEN_DI/DA_MAT require explicit status selection. Only household,
floor, status and gender filters. No age, historical cutoff or export metrics.

Empty verified matches (including empty population) return zero/list empty.
Incomplete data must display insufficient-data state, never zero. Invalid filter
or unknown household/floor throws `IllegalArgumentException`. Dev-3 retains
session and ADMIN/ACCOUNTANT guard before DAO access, validation and safe error
mapping. Dev-2 retains filter/list/count/empty/error UI ownership.

## Validation and remaining dependencies

Tests use MySQL 8.4.13, freshly recreated `bluemoon_us015_dao_test` and separate
`bluemoon_us015_regression_test`, JDK 17. No application database is used.
PASS: 3 aggregation unit + 12 MySQL adapter tests, zero failures/errors/skips.
PASS: 186 related regression assertions, zero failures/errors/skips: candidates
33, completion 40, head reconciliation 25, core residence 13, resident eligibility
16, integrated resident update 13, update Service unit 40, synthetic boundary 3,
aggregation unit 3. Inherited cases run in each integration fixture deliberately.
Adapter tests cover five statuses, approved filters, missing/invalid evidence,
NULL prior-status/CCCD/gender, empty data, membership mismatch, valid household
move, correction supersession, source immutability and two-connection snapshot
consistency. Baseline fixture evidence is synthetic test data, not BQT signoff.
Logs outside git: `C:/SE-web/.tools/us015-adapter-mysql.log` and
`C:/SE-web/.tools/us015-adapter-regression.log`. The isolated server needed
`log_bin_trust_function_creators=1` for migration triggers under the test user.
Initial helper compile, trigger privilege and duplicate-person fixture failures
were corrected before these final passing runs; no production rule was relaxed.
Reproduction uses the original handoff's environment/config plus
`ResidentStatisticsDAOTest,ResidentStatisticsMySqlIT`; related regression covers
ResidenceMySqlIT, ResidenceCompletionMySqlIT, ResidenceHeadReconciliationMySqlIT,
ResidenceCandidatesMySqlIT, ResidentUpdateIntegratedMySqlIT,
ResidentEligibilityMySqlIT, ResidentUpdateServiceTest, ResidenceSyntheticBoundaryTest.

Removed technical blockers: missing production adapter and PR-only lifecycle /
membership dependencies. Remaining: real deployment BQT evidence for legacy rows,
Service/UI integration and role denial tests, QA and PO acceptance. Whole-population
verification remains O(N) and uses per-identity queries; no scalability claim.
No WBS edit, automatic PR merge or US-015 DONE claim.
