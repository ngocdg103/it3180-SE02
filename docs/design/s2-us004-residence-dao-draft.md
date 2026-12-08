# US-004 ResidenceChange DAO — DRAFT for Dev-3 / PO review

Status: proposal only; Sprint 2 SRS/AC are not approved. No production implementation, schema migration, or business-rule decision is included.
Owner: Dev-2, WBS `2.1.2.2.1`; Dev-3 owns UI. Service/integration `2.1.2.2.3` waits for agreed DAO/UI and US-003 dependencies.
Baseline: `origin/main` at `86d8451`. Repository WBS is accepted as equivalent to the supplied `(1)` copy.

## Existing source

- `Resident` and household relationships are available through `ResidentRepository` / `ResidentDAO`.
- Resident identity is `maNhanKhau` (SQL `ma_nhan_khau`); household identity is `maHo`.
- Resident writes use household-before-resident locking and transaction-scoped head/uniqueness checks.
- There is no `ResidenceChange` model, history repository, residence service, or resident lifecycle field to reuse. Current counts treat every resident row as present; changing that behavior affects US-007.
- WBS mentions moving in/out, birth/death, temporary residence/absence. This list does not define allowed transitions or billing behavior.

## Proposed additions (require agreement)

Separate append-only history persistence from current-state projection. Candidate DTO fields: history ID, resident ID, event type, effective date, recorded timestamp, optional note, optional actor identity and request ID. Event values, required fields, lengths, time zone, and actor provenance remain open.

Candidate persistence boundary:

```java
RecordedChange append(NewResidenceChange change) throws SQLException;
List<ResidenceChange> findByResidentId(long residentId) throws SQLException;
```

These are draft signatures; DTOs do not exist yet. Agree field names/types with Dev-3 before UI implementation. History should have deterministic ordering by effective date and history primary key; whether display is ascending or descending requires agreement.

Do not expose delete/update-history methods. A state update must not overwrite or remove prior events. If recording a change also updates current residency state, both writes need a shared transaction; do not chain two independently committing DAO methods. Define a transaction boundary with US-003 after the lifecycle is approved.

## PO / Dev-3 decisions required

1. Confirm event types, allowed transitions, required fields and AC for each event.
2. Define effective versus recorded dates, future/backdated events, conflicting events, and corrections/reversals.
3. Define household transfer/head-replacement rules and the treatment of death or departure of a head.
4. Define current-state representation and its effect on sanitation billing/search/counts; do not infer these from Sprint 1.
5. Define duplicate submission/idempotency, actor auditing, permissions and history visibility.
6. Approve history FK retention rules and migration/backfill strategy before touching existing data.
7. Dev-3 confirms DTO names and UI needs; Dev-1 confirms interaction with US-003.

## Planned validation after agreement

MySQL test database: valid event append and ordered history; unknown resident FK rejection; invalid values; multiple retained events; failed state projection rolls back history; retry/idempotency if required; historical records survive state changes; concurrency. No tests or DAO implementation are claimed for this document. Service/integration remains dependent on approved AC, DAO and Dev-3 UI readiness.
