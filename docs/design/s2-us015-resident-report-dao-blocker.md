# US-015 DAO — dependency blocker / query proposal

Owner Nguyễn Quang Minh (Dev-1), WBS **2.4.1.2.1**, sheet 01 row 137.
Exact dependencies: **2.4.1.1.1** (PO rules), **2.1.1.2.1** (US-003 DAO),
**2.1.2.2.1** (US-004 DAO). Main baseline `86d8451`, 08/12/2026.
The supplied workbook matches repository cell values on all five sheets.

**BLOCKED; no statistics query, migration, or report Service/UI implemented.**

## Evidence

- `us002_residents.sql` has resident identity/household/personal fields and a unique
  head, but no lifecycle status/history. Current `countByMaHo` counts all records
  for Sprint 1; changing it here would silently alter US-007 billing.
- Dev-2 [PR #37](https://github.com/ngocdg103/it3180-SE02/pull/37) head `5d0ab57`
  and [PR #38](https://github.com/ngocdg103/it3180-SE02/pull/38) head `d0d84ca`
  are draft documentation only; no stable update or ResidenceChange schema.
- Requirements [PR #35](https://github.com/ngocdg103/it3180-SE02/pull/35) head
  `e56c0d4` gives PO-confirmed US-004 lifecycle and billing cutoff, but D-US-015
  itself is PENDING. The US-004 billing cutoff is not automatically the report
  cutoff or an approved definition of US-015 filters.

## Decisions / handoff needed

PO: approve filter allowlist, age boundaries and age reference date, gender groups,
residence statuses counted, current versus as-of date behavior, role permissions,
and whether household filters refer to current or historical membership.
Dev-2: provide stable Resident/ResidenceChange tables, version/migration/backfill,
effective-time and correction ordering, transfer identity and correction semantics.
Dev-3: confirm count/list DTOs and identical filter/time semantics; Dev-2 UI confirms
display fields. WBS `ResidentReportService: countByFilter / listByFilter` is still
a proposal, not a confirmed Java API or an approved permission change.

## Query approach for review

Anchor each row on residents.ma_nhan_khau; avoid one output row per history event.
For an approved current-state filter, use an indexed projection or EXISTS where
appropriate. For approved as-of behavior, resolve exactly one effective state per
resident using the agreed history/correction order before filtering. A naïve
COUNT(*) over a one-to-many history join duplicates people; COUNT(DISTINCT) alone
does not fix selecting a person's wrong historical status/household. Count and
list must use the same resolved population and predicates. Prepared parameters
only; whitelist filter fields. No SQL against invented history column names.

## MySQL verification after dependencies merge

Fixture: several events for the same resident, equal effective dates with a stable
tie-break, temporary absence/return, departure/death, internal household transfer,
correction, no history/backfilled resident and empty result. Assert unique resident
IDs, count equals full list size for identical filters, correct age/date boundaries,
and no duplicated transfers. Validate indexes/query plans on representative data.
Do not change historical billing snapshots or US-007 counts in this task.

Current verification: source/schema inspection and `git diff --check` only.
MySQL tests **NOT RUN / BLOCKED**, no fabricated totals. Begin implementation when
approved report semantics and both Dev-2 schemas/contracts are available. Dev-2
owns UI, Dev-3 Service; this blocker does not reassign either task.
