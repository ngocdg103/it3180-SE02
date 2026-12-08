# US-003 Resident DAO — DRAFT for Dev-1 / PO review

Status: proposal only; no approved Sprint 2 SRS/AC. No production implementation or migration is authorized yet.
Owner: Dev-2, WBS `2.1.1.2.1`. UI and Service remain Dev-1's scope.
Baseline: `origin/main` at `86d8451`. Lead confirms repository WBS equals the supplied `(1)` copy.

## Existing source

- `Resident` is a record with `maNhanKhau`, `maHo`, `hoTen`, `ngaySinh`, `gioiTinh`, `soCccd`, `quanHeChuHo`, `ngayChuyenDen`.
- `ResidentRepository` provides `insert(Resident, HeadPolicy, Long)`, `findByMaHo(String)`, `findHead(String)`, `countByMaHo(String)`.
- `ResidentDAO` implements JDBC persistence and resident search. Insert locks the household before resident rows, retries one deadlock, and preserves head-replacement confirmation and duplicate checks.
- No update/get-by-ID/status API exists. `ResidentService` currently serves US-002. There is no resident status field in the current record.
- US-002 format validation and authorization belong to Service; atomic household/head/uniqueness checks belong to DAO.

## Proposed additions (not an agreed interface)

Keep the existing US-002 interface compatible. A separate `ResidentUpdateRepository` could expose:

```java
Optional<Resident> findById(long residentId) throws SQLException;
UpdateOutcome update(Resident expected, Resident replacement)
    throws SQLException, ResidentDuplicateException;
```

`expected` is the snapshot read for editing; `replacement` retains the same primary key. Proposed outcomes: Updated, NotFound, Conflict, HouseholdMissing, RuleRejected. Names and outcome payloads require Dev-1 agreement. Do not return generic success if no row matched.

Field format validation and RBAC remain in Dev-1's Service. Transaction-level checks must remain consistent with US-002, use prepared statements and household-before-resident lock ordering, roll back on any failure, and preserve unrelated resident data. If household moves are allowed, define cross-household lock ordering before implementation.

Do not add `changeStatus` or a status enum until PO defines the lifecycle and its interaction with US-004 and sanitation billing. WBS method names are proposals, not confirmed business rules.

## PO / Dev-1 decisions required

1. Approved editable fields and AC, including whether household reassignment and move-in date edits are allowed.
2. Whether a head can be demoted/moved and what replacement/confirmation is required.
3. Status values and transitions, effective dates, historical corrections, and impact on US-007 resident counts.
4. Concurrency behavior: reject stale snapshots or use an approved version column; no schema change is included here.
5. Confirm method/outcome/DTO names with Dev-1 before implementation.

## Planned validation after agreement

MySQL test database only: create/read/update/read round trip using US-002 insertion; missing ID; invalid FK; duplicate CCCD; failed updates leave the original row unchanged; stale edit; unique-head invariants; concurrent insert/update; unchanged US-002 tests. Add lifecycle tests only after PO supplies AC. No tests have been run for this draft and no CRUD implementation is claimed.
