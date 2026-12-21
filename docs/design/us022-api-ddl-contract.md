# US-022 Shared API, Billing Integration & DDL Contract (Design-Only)

- **Base `main` SHA**: `d63471b33543ae4f71b3efbc0a99fbd6d081f69b` (merged PR #108)
- **Authority**: Approved US-022 baseline ([PR #108](https://github.com/ngocdg103/it3180-SE02/pull/108)), [PO implementation-readiness package](https://github.com/ngocdg103/it3180-SE02/pull/108#issuecomment-7920043091), `docs/design/us022-review-resolution.md` (R1/R2/R3 closed; C22/M22 ACK).
- **Status**: **DESIGN-ONLY CONTRACT PROPOSAL** — no executable production migration, no production Java code, no navigation activation, no self-merge, no `DONE` claim.
- **Governance boundaries**: US-017, US-023, and PR #98 are untouched. Effective workbook DAO owner remains Dev-1 (`F107/G107`); preferred Dev-2 DAO ownership is **conditional** on explicit Lead capacity confirmation and is not activated by this document.

---

## 1. Shared Service Interfaces, DTOs, Repository Signatures & Error Semantics

All types live in `com.bluemoon.{models,dao,services}` with zero JavaFX or JDBC leakage in `models` / `services` interfaces.

### 1.1 Models & DTOs (`com.bluemoon.models`)

| Type | Exact Proposed Shape & Invariants |
|---|---|
| `VehicleType` | `enum { MOTO, CAR }` |
| `VehiclePlate` | Value object / static helper: `raw` nonblank `<= 20` chars; `canonical` = ASCII uppercase after stripping ASCII space (`' '`), dot (`'.'`), hyphen (`'-'`); must match `^[A-Z0-9]{2,20}$`. Rejects non-ASCII/invalid chars with `VALIDATION_ERROR`. |
| `VehicleRecord` | `record(long vehicleId, String canonicalPlate, String rawPlate, VehicleType type, long version, Instant createdAt, Instant updatedAt)` — `vehicleId` immutable. |
| `VehicleMembership` | `record(long membershipId, long vehicleId, String maHo, Instant validFrom, Instant validTo, long version)` — half-open `[validFrom, validTo)`, `validTo == null` unbounded, `validFrom < validTo` when non-null; `membershipId` immutable. |
| `VehicleViewRow` | `record(VehicleRecord vehicle, VehicleMembership activeOrLatestMembership)` — read projection for list/preview. |
| `VehicleRegisterRequest` | `record(UUID requestId, String rawPlate, VehicleType type, String maHo, Instant validFrom, Instant validTo)` |
| `VehicleEndRequest` | `record(UUID requestId, long vehicleId, long expectedVersion, Instant endAt)` |
| `VehicleTransferRequest` | `record(UUID requestId, long vehicleId, long expectedVersion, String targetMaHo, Instant effectiveAt)` |
| `VehicleCorrectRequest` | `record(UUID requestId, long vehicleId, long expectedVersion, String rawPlate, VehicleType type, String maHo, Instant validFrom, Instant validTo, String reason)` |
| `VehicleResult<T>` | `record(Status status, T payload, ConflictReason conflictReason, String field)` — `SUCCESS` iff `payload != null`; all failures have `payload == null`. |

### 1.2 Error & Conflict Semantics

- **`VehicleResult.Status`**: `SUCCESS`, `VALIDATION_ERROR`, `NOT_FOUND`, `CONFLICT`, `INCOMPLETE_DATA`, `AUDIT_ERROR`, `UNKNOWN`, `SYSTEM_ERROR`.
- **`VehicleResult.ConflictReason`**: `NONE`, `DUPLICATE_PLATE_INTERVAL`, `OVERLAPPING_INTERVAL`, `STALE_VERSION`, `FROZEN_ISSUED_CUTOFF`, `IDEMPOTENCY_PAYLOAD_MISMATCH`, `MUTATION_CAPABILITY_DISABLED`.
- **Idempotency (V15)**: Every mutation carries caller `UUID requestId` + canonical SHA-256 payload digest stored in `vehicle_mutation_requests`.
  - Same `requestId` + identical payload digest -> replay original `SUCCESS` metadata/record (no duplicate write).
  - Same `requestId` + different payload digest -> `CONFLICT / IDEMPOTENCY_PAYLOAD_MISMATCH`.
  - Ambiguous commit -> `UNKNOWN` (no silent retry).
- **Auth**: Unauthorized callers throw existing `AccessDeniedException` before any DB/audit I/O.

### 1.3 Service & Repository Ports

```java
public interface VehicleService {
    VehicleResult<List<VehicleViewRow>> listByHousehold(String maHo);
    VehicleResult<VehicleViewRow> register(VehicleRegisterRequest request);
    VehicleResult<VehicleViewRow> endMembership(VehicleEndRequest request);
    VehicleResult<VehicleViewRow> transfer(VehicleTransferRequest request);
    VehicleResult<VehicleViewRow> correct(VehicleCorrectRequest request);
}

public interface VehicleRepository {
    /** Single-connection REPEATABLE_READ transaction owned by Service/DAO boundary. */
    <T> T inTransaction(TxWork<T> work) throws SQLException;
    void acquirePublicationFence(Connection c) throws SQLException;
    boolean isMutationCapabilityEnabled(Connection c) throws SQLException;
    void lockPlateKeysOrdered(Connection c, List<String> canonicalPlates) throws SQLException;
    void lockHouseholdsOrdered(Connection c, List<String> maHoList) throws SQLException;
    List<YearMonth> listIssuedPeriodsLocking(Connection c) throws SQLException;
    Optional<VehicleRecord> findVehicleForUpdate(Connection c, long vehicleId) throws SQLException;
    List<VehicleMembership> findMembershipsByPlateForUpdate(Connection c, String canonicalPlate) throws SQLException;
    Optional<MutationReceipt> findMutationRequest(Connection c, UUID requestId) throws SQLException;
    void insertMutationRequest(Connection c, UUID requestId, String payloadHash, long vehicleId) throws SQLException;
    VehicleRecord upsertVehicle(Connection c, VehicleRecord record) throws SQLException;
    VehicleMembership insertMembership(Connection c, VehicleMembership membership) throws SQLException;
    void updateMembershipEnd(Connection c, long membershipId, Instant endAt, long expectedVersion) throws SQLException;
    Map<String, HouseholdVehicleCounts> countEligibleByHousehold(Connection c, Instant cutoffUtc) throws SQLException;
}
```

---

## 2. Lifecycle, Cutoff, Synthetic Tariff & Serialization Rules

1. **Lifecycle & Canonical Uniqueness (BR22-01..02)**:
   - Canonical plate is a stable registry identity; ended records are retained (no hard delete).
   - Reuse after an ended interval is permitted (`prev.validTo <= next.validFrom`; adjacent `end == start` allowed).
   - Global non-overlap across **all** past, current, and future intervals for the same canonical plate.
   - `transfer` closes source membership and opens destination membership at one `effectiveAt` instant in a single transaction, validating both households and adjacent intervals.
   - `correct` is an explicit versioned correction; changing canonical plate locks both old and new keys in ascending canonical order (materializing absent keys in `vehicle_plate_keys` before locking).
2. **Monthly Cutoff & Synthetic Tariff (BR22-03..08, TEST/DEMO only)**:
   - Eligibility cutoff: 1st day of `YearMonth` at `00:00:00` in `ZoneId.of("Asia/Bangkok")` converted to UTC `Instant`: `validFrom <= cutoff && (validTo == null || cutoff < validTo)`. Full-month, no prorate.
   - Synthetic activation period: `2027-01`.
   - Synthetic configured fee codes & rates effective `2027-01-01`: `GUI_XE_MOTO = 100,000 VND`, `GUI_XE_CAR = 1,000,000 VND`.
   - Exact legacy replacement suppression list when active: `[PHI_GUI_XE]`.
   - Missing or ambiguous mapping/rate for active period -> `INCOMPLETE_DATA` with whole-period rollback (no partial invoice, no guessed zero).
   - Any mutation altering canonical/type/household membership at **any** issued cutoff (including adding a vehicle effective on/before an issued cutoff) -> `CONFLICT / FROZEN_ISSUED_CUTOFF`.
3. **All-Publication Serialization & Coexistence Gate (C22-03, R3)**:
   - Every billing publication entry point (`BillingServiceImpl.createPeriod` and any batch/CLI publisher) MUST acquire the durable fence (`billing_vehicle_fence` row `id = 1`, `SELECT ... FOR UPDATE`) **before** its first consistent `REPEATABLE READ` read (`loadInputs`), regardless of pre-activation (`< 2027-01`), enabled (`>= 2027-01`), feature-disabled, zero-vehicle, zero-invoice, or skipped-household mode.
   - Registry mutation capability starts **disabled** at both Service and DB write-gate (`billing_vehicle_fence.mutations_enabled = 0`). Enabling/disabling serializes on the same fence and requires Lead verification that no unfenced legacy publisher holds write access. If fence row/schema is missing or disabled -> fail closed (`CONFLICT / MUTATION_CAPABILITY_DISABLED` or `INCOMPLETE_DATA`).

---

## 3. Existing `BillingTx` / `BillingCalculator` Integration (No Duplicate Pipeline)

- **Enum extension (`ChargeMethod`)**: Add `THEO_XE_MAY("Theo xe máy")` and `THEO_O_TO("Theo ô tô")` to `ChargeMethod` and `ChargeMethod.forKind(FeeKind.BAT_BUOC)`.
  - Consumer inventory to update in implementation commit: `ChargeMethod`, `ChargeLine` (require whole-number `soLuong >= 0` for `THEO_XE_MAY`/`THEO_O_TO`), `BillingCalculator.quantity(...)`, `BillingDAO`, `FeeTypeServiceImpl` / `FeeRateServiceImpl` validators, and `invoice_lines` / `fee_types` SQL `ENUM`.
- **`BillingInputs.HouseholdInput`**: Extend with `int soXeMay, int soOTo` (default `0` when pre-activation or feature-disabled).
- **`BillingTx`**: Add `void acquireFence() throws SQLException;` called **first** inside the `REPEATABLE READ` transaction before `insertPeriod` and `loadInputs(period)`.
- **Legacy arithmetic & immutability**: `THEO_DIEN_TICH`, `THEO_NHAN_KHAU`, `THEO_CAN_HO` formulas and `HALF_UP` 1-VND rounding are **100% unchanged**. Issued `invoices` and `invoice_lines` remain immutable snapshots; subsequent rate or vehicle changes never mutate issued rows.

---

## 4. Proposed Additive DDL & M22 Migration / Rollback (Design-Only)

Proposed standalone additive migration `database/migrations/us022_vehicles.sql` (NOT executable in this PR):

```sql
-- 1. Durable serialization fence & coexistence capability gate
CREATE TABLE IF NOT EXISTS billing_vehicle_fence (
    id                 TINYINT NOT NULL PRIMARY KEY,
    mutations_enabled  TINYINT(1) NOT NULL DEFAULT 0,
    updated_at         DATETIME(6) NOT NULL,
    CONSTRAINT ck_bvf_singleton CHECK (id = 1),
    CONSTRAINT ck_bvf_flag CHECK (mutations_enabled IN (0, 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 2. Canonical plate lock anchor (materialized before locking absent keys)
CREATE TABLE IF NOT EXISTS vehicle_plate_keys (
    canonical_plate    VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    CONSTRAINT ck_vpk_format CHECK (REGEXP_LIKE(canonical_plate, '^[A-Z0-9]{2,20}$', 'c'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 3. Stable vehicle identity (no hard delete)
CREATE TABLE IF NOT EXISTS vehicles (
    vehicle_id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    canonical_plate    VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    raw_plate          VARCHAR(20) NOT NULL,
    vehicle_type       ENUM('MOTO', 'CAR') NOT NULL,
    version            BIGINT NOT NULL DEFAULT 0,
    created_at         DATETIME(6) NOT NULL,
    updated_at         DATETIME(6) NOT NULL,
    CONSTRAINT fk_veh_plate_key FOREIGN KEY (canonical_plate) REFERENCES vehicle_plate_keys (canonical_plate)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    INDEX idx_veh_canonical (canonical_plate)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 4. Half-open household membership intervals [valid_from, valid_to)
CREATE TABLE IF NOT EXISTS vehicle_memberships (
    membership_id      BIGINT AUTO_INCREMENT PRIMARY KEY,
    vehicle_id         BIGINT NOT NULL,
    ma_ho              VARCHAR(20) NOT NULL,
    valid_from         DATETIME(6) NOT NULL,
    valid_to           DATETIME(6) NULL,
    version            BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT ck_vm_interval CHECK (valid_to IS NULL OR valid_from < valid_to),
    CONSTRAINT fk_vm_vehicle FOREIGN KEY (vehicle_id) REFERENCES vehicles (vehicle_id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_vm_household FOREIGN KEY (ma_ho) REFERENCES households (ma_ho)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    INDEX idx_vm_vehicle_range (vehicle_id, valid_from, valid_to),
    INDEX idx_vm_household_range (ma_ho, valid_from, valid_to)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 5. Mutation idempotency ledger (UUID + payload digest)
CREATE TABLE IF NOT EXISTS vehicle_mutation_requests (
    request_id         CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    payload_sha256     CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    vehicle_id         BIGINT NOT NULL,
    created_at         DATETIME(6) NOT NULL,
    CONSTRAINT fk_vmr_vehicle FOREIGN KEY (vehicle_id) REFERENCES vehicles (vehicle_id)
        ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 6. Additive ENUM extension on fee_types & invoice_lines
-- ALTER TABLE fee_types MODIFY COLUMN phuong_thuc_tinh
--   ENUM('THEO_DIEN_TICH','THEO_NHAN_KHAU','THEO_CAN_HO','TU_NGUYEN','THEO_XE_MAY','THEO_O_TO') NOT NULL;
-- ALTER TABLE invoice_lines MODIFY COLUMN phuong_thuc_tinh
--   ENUM('THEO_DIEN_TICH','THEO_NHAN_KHAU','THEO_CAN_HO','THEO_XE_MAY','THEO_O_TO') NOT NULL;
```

- **M22 Rollout Order (M22-04)**: (1) Apply additive schema + seed singleton `billing_vehicle_fence(id=1, mutations_enabled=0)`; (2) Deploy fenced `BillingTx` to **all** live publishers (legacy arithmetic unchanged); (3) Verify no unfenced legacy publisher holds write access; (4) Enable `mutations_enabled=1` under fence; (5) Activate `2027-01` synthetic tariff configuration separately.
- **Restricted Rollback (M22-06)**: Disable/revoke `mutations_enabled=0` under fence **before** admitting any unfenced legacy publisher; preserve issued-cutoff history and audit rows; never drop/downgrade ENUM once vehicle invoice lines exist.

---

## 5. Transaction Ownership, Lock Ordering, RBAC & Audit

- **Transaction Ownership**: Service owns transaction lifecycle (`REPEATABLE READ`), authorization, validation, and in-transaction `SessionAuditTrail` append (audit failure rolls back entire mutation — V11). DAO executes pure SQL on the supplied `Connection`.
- **Deterministic Lock Order (deadlock-free)**:
  1. `billing_vehicle_fence` (`id = 1`, `FOR UPDATE`)
  2. `vehicle_plate_keys` (ascending `canonical_plate`, `INSERT IGNORE` then `FOR UPDATE` — V14)
  3. `households` (ascending `ma_ho`, `FOR UPDATE`)
  4. `vehicles` (`vehicle_id`, `FOR UPDATE` + optimistic `version` check — V09)
  5. `vehicle_memberships` (`FOR UPDATE`)
  6. `billing_periods` (locking read of issued cutoffs — V08/V16)
- **RBAC**:
  - `ADMIN` only: `VEHICLE_REGISTER`, `VEHICLE_END`, `VEHICLE_TRANSFER`, `VEHICLE_CORRECT`.
  - `ADMIN` & `ACCOUNTANT`: `VEHICLE_VIEW` (list/preview).
  - Existing `BILLING_PERIOD_CREATE` preserved unchanged (V10).
- **Audit**: `AuditAction` additions `VEHICLE_REGISTER`, `VEHICLE_END`, `VEHICLE_TRANSFER`, `VEHICLE_CORRECT` (object type `VEHICLE`, `object_id = String.valueOf(vehicleId)`), metadata includes `request_id`, `canonical_plate`, `vehicle_type`, `ma_ho`, `effective_at`, `reason` (no raw SQL/stack traces).

---

## 6. Synthetic Fixtures & V01–V20 Traceability (All `NOT RUN`)

Isolated MySQL 8 `*_test` schema only; apartments `P0001` / `P0002` (existing `P+4digits` CHECK); `ZoneId.of("Asia/Bangkok")`; base 2 MOTO + 1 CAR eligible at `2027-01-01T00:00:00+07:00`; `GUI_XE_MOTO=100,000`, `GUI_XE_CAR=1,000,000`, legacy replacement `[PHI_GUI_XE]`, parking subtotal `1,200,000 VND`.

| Case(s) | AC | Coverage Target |
|---|---|---|
| V01, V02 | AC01 | Multi-vehicle subtotal (`1,200,000`), effective-rate config, unchanged issued snapshot (`R_new` test parameter only) |
| V03, V04 | AC01 | Exact cutoff `start/end ± 1s`; atomic transfer across one household interval |
| V05, V06, V07, V08 | AC02 | Canonical plate `AB-12.34` vs `ab 1234` -> `AB1234`; invalid inputs; missing/ambiguous map/rate -> `INCOMPLETE_DATA` rollback; issued-cutoff freeze |
| V09, V10, V11 | AC03 | Two-connection duplicate/stale version; RBAC/session/original `BILLING_PERIOD_CREATE`; in-tx audit rollback |
| V12 | AC04 | Verified 0 vehicles vs `INCOMPLETE_DATA`; off-FX execution |
| V13, V14, V15 | AC01–03 | Plate reuse/adjacency/future overlap; versioned correction + two-key lock order; UUID same/changed payload retry |
| V16 | AC01/03/04 | Publication-vs-registry race (both orders) across pre-activation, enabled, feature-disabled, empty-issued modes + unsafe-writer rejection |
| V17–V20 | AC01–04 | Exact activation/old-new map (`PHI_GUI_XE`), additive upgrade/read compatibility, immutable source, restricted M22-06 rollback |

---

## 7. Ownership Boundaries, Owner ACKs & Remaining Blockers

| Component | Owner & Boundary |
|---|---|
| Shared API (`Vehicle*`, `BillingInputs`/`BillingTx`/`ChargeMethod`/`ChargeLine`, `BillingCalculator`, RBAC/Audit) | **Dev-1** (sole serializer of shared billing/security contract) |
| DAO (`VehicleDAO`, `BillingDAO` fence/counts, `us022_vehicles.sql`, M22 scripts) | **Effective workbook: Dev-1** (`F107/G107`). **Preferred conditional: Dev-2** only after explicit Lead capacity activation. |
| UI (`VehicleController`/mock view consuming `VehicleService` directly, off-FX, no navigation activation) | **Dev-3** |
| Verification (V01–V20 on isolated `_test` schema) | **QA / PO** |

### Requested ACKs & Remaining Blockers
1. **Lead ACK**: Approve shared API/DTOs, `ChargeMethod`/`BillingTx` fence extension, lock order, DDL/M22 rollout/rollback, and coexistence gate.
2. **Capacity / DAO Ownership Activation**: Confirm actual capacity and whether conditional Dev-2 DAO reassignment is activated (otherwise Dev-1 retains DAO).
3. **Dev-3 ACK**: Confirm `VehicleService` / `VehicleViewRow` / `VehicleResult` mock UI boundary.
4. **QA / PO ACK**: Confirm V01–V20 fixture manifest alignment before any implementation begins.
5. **Implementation remains BLOCKED** pending the above ACKs and explicit coding authorization.
