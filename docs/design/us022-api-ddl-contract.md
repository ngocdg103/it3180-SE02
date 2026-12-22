# US-022 Shared API, Billing Integration & DDL Contract (Design-Only — Rev 2)

- **Base `main` SHA**: `d63471b33543ae4f71b3efbc0a99fbd6d081f69b` (merged PR #108)
- **Authority**: Approved US-022 baseline ([PR #108](https://github.com/ngocdg103/it3180-SE02/pull/108)), [PO implementation-readiness package](https://github.com/ngocdg103/it3180-SE02/pull/108#issuecomment-7920043091), Lead review ([PR #112 review 6457699885](https://github.com/ngocdg103/it3180-SE02/pull/112#pullrequestreview-6457699885)).
- **Status**: **DESIGN-ONLY CONTRACT CORRECTION** — no production code, no executable production migration, no navigation activation, no self-merge, no `DONE` claim.
- **Governance boundaries**: Approved R1/R2/R3 and C22/M22 baseline preserved without alteration. US-017, US-023, and PR #98 are untouched. Effective workbook DAO owner remains Dev-1 (`F107/G107`); conditional Dev-2 DAO ownership remains inactive pending explicit Lead capacity activation.

---

## 0. Lead Review Finding-to-Resolution Matrix (`6457699885`)

| # | Severity | Finding Summary | Contract Sections Updated | Concrete Resolution |
|---|---|---|---|---|
| 1 | **P1** | Missing retained source revisions, non-unique canonical index, raw counts in `BillingInputs`, missing invoice-line snapshot/source tables | §1.1, §1.3, §3, §4 | Enforced unique `vehicles.canonical_plate`; added immutable `vehicle_type_revisions` & `vehicle_membership_revisions` with `supersedes_revision_id`; replaced raw counts with sealed `VehicleBillingSource` (`INACTIVE`/`VERIFIED`/`INCOMPLETE_DATA`) carrying `VehicleSourceRef`s; added `invoice_vehicle_line_snapshots` & `invoice_vehicle_line_sources` keyed by `invoice_lines(ma_hoa_don, ma_loai_thu)`. |
| 2 | **P1** | Free-text `reason`, unreviewed `canonical_plate` in audit, `SessionAuditTrail` drops fields & samples live session | §1.1, §5 | Replaced free-text `reason` with closed enum `VehicleCorrectionReason`; excluded plates/free text from audit metadata (IDs/revisions/reason-code only); bound audit to captured original login generation (`SessionContext.sessionIdFor`) and executed `AuditLogDAO.insert` on the mutation's transaction `Connection` so audit failure rolls back domain/revisions/ledger atomically. |
| 3 | **P1** | Non-authoritative `mutations_enabled=0`, missing UUID claim & wrong issued-period order, "deadlock-free" claim, nonexistent `createPeriod` | §2.3, §3, §5 | Added dual-layer DB-privilege + fence coexistence gate; enumerated real path `BillingController → BillingServiceImpl.generatePeriod → BillingRepository.inTransaction → BillingDAO.Tx.{acquireFence,insertPeriod,loadInputs,insertInvoices,finalizePeriod}`; reconciled C22-03 lock order (`fence → request → issued periods → plate keys → households → vehicles/revisions`); removed "deadlock-free" claim and defined deadlock/timeout/UNKNOWN rollback & reconciliation. |
| 4 | **P1** | Idempotency ledger cannot recover original result, non-null `vehicle_id` blocks register-first claim, missing revision targeting & helper shapes | §1.1–1.3, §4, §5, §6 | Made `vehicle_mutation_requests.vehicle_id` nullable on `PENDING` claim; stored `(action_kind, actor_user_id, payload_version, payload_sha256, state, vehicle_id, result_vehicle_version, result_type_revision_id, result_membership_revision_id)` so retries reconstruct the exact original immutable revisions before stale-version checks; added `expectedMembershipRevisionId`/`expectedTypeRevisionId`; defined `TxWork`, `MutationReceipt`, `VehicleField`, and mandatory `rollbackOnly()` on typed failures; extended V15. |
| 5 | **P2** | Omitted `fee_types.ck_fee_kind` CHECK, incomplete consumer/compatibility & restricted rollback inventory | §3, §4, §6 | Added additive `fee_types.ck_fee_kind` CHECK update; enumerated all enum/switch/`valueOf`/reader consumers and compatible `HouseholdInput` constructor; mapped `THEO_XE_MAY`/`THEO_O_TO` to C22 types/counts/sources; specified reader-first rollout and full retention of compatible schema/readers/revisions/ledger/source refs on M22-06 rollback. |

---

## 1. Shared Service Interfaces, DTOs, Repository Signatures & Error Semantics

All types live in `com.bluemoon.{models,dao,services}` with zero JavaFX or JDBC imports in `models` / `services` interfaces.

### 1.1 Models & DTOs (`com.bluemoon.models`)

| Type | Exact Proposed Shape & Invariants |
|---|---|
| `VehicleType` | `enum { MOTO, CAR }` |
| `VehicleCorrectionReason` | `enum { PLATE_TYPO, TYPE_MISCLASSIFIED, HOUSEHOLD_CORRECTION, INTERVAL_CORRECTION }` — closed enum; no free-text reason. |
| `VehicleField` | `enum { NONE, REQUEST_ID, PLATE, TYPE, HOUSEHOLD, INTERVAL, VERSION, REVISION, PERIOD, FENCE, AUDIT, SESSION }` — fixed safe field keys; no free-text error/SQL/path strings. |
| `VehiclePlate` | `raw` nonblank `<= 20` chars; `canonical` = ASCII uppercase after stripping ASCII space (`' '`), dot (`'.'`), hyphen (`'-'`); matches `^[A-Z0-9]{2,20}$`. |
| `VehicleRecord` | `record(long vehicleId, String canonicalPlate, String rawPlate, long version, Instant createdAt, Instant updatedAt)` — `vehicleId` and `canonicalPlate` (except explicit versioned correction) stable. |
| `VehicleTypeRevision` | `record(long typeRevisionId, long vehicleId, VehicleType type, Instant validFrom, Instant validTo, Long supersedesRevisionId, VehicleCorrectionReason reason, Instant createdAt)` — immutable append-only revision; half-open `[validFrom, validTo)`. |
| `VehicleMembershipRevision` | `record(long membershipRevisionId, long vehicleId, String maHo, Instant validFrom, Instant validTo, Long supersedesRevisionId, VehicleCorrectionReason reason, Instant createdAt)` — immutable append-only revision; half-open `[validFrom, validTo)`, `validTo == null` unbounded, `validFrom < validTo`. |
| `VehicleViewRow` | `record(VehicleRecord vehicle, VehicleTypeRevision typeRevision, VehicleMembershipRevision membershipRevision)` |
| `VehicleRegisterRequest` | `record(UUID requestId, String rawPlate, VehicleType type, String maHo, Instant validFrom, Instant validTo)` |
| `VehicleEndRequest` | `record(UUID requestId, long vehicleId, long expectedVersion, long expectedMembershipRevisionId, Instant endAt)` |
| `VehicleTransferRequest` | `record(UUID requestId, long vehicleId, long expectedVersion, long expectedMembershipRevisionId, String targetMaHo, Instant effectiveAt)` |
| `VehicleCorrectRequest` | `record(UUID requestId, long vehicleId, long expectedVersion, long expectedTypeRevisionId, long expectedMembershipRevisionId, String rawPlate, VehicleType type, String maHo, Instant validFrom, Instant validTo, VehicleCorrectionReason reason)` |
| `VehicleResult<T>` | `record(Status status, T payload, ConflictReason conflictReason, VehicleField field)` — `SUCCESS` iff `payload != null && field == NONE`; all failures have `payload == null`. |

### 1.2 Error, Conflict & Idempotency Semantics

- **`VehicleResult.Status`**: `SUCCESS`, `VALIDATION_ERROR`, `NOT_FOUND`, `CONFLICT`, `INCOMPLETE_DATA`, `AUDIT_ERROR`, `UNKNOWN`, `SYSTEM_ERROR`.
- **`VehicleResult.ConflictReason`**: `NONE`, `DUPLICATE_PLATE_INTERVAL`, `OVERLAPPING_INTERVAL`, `STALE_VERSION`, `STALE_REVISION`, `FROZEN_ISSUED_CUTOFF`, `IDEMPOTENCY_PAYLOAD_MISMATCH`, `MUTATION_CAPABILITY_DISABLED`.
- **Staged Idempotency & Result Recovery (V15)**:
  - Every mutation carries caller `UUID requestId`, `action_kind`, `actor_user_id` (from captured session), `payload_version = 1`, and canonical SHA-256 `payload_sha256` over the normalized request fields.
  - Resolved **before** stale-version / stale-revision checks inside the fenced transaction:
    1. If absent -> `INSERT` `PENDING` claim with `vehicle_id = NULL` (allows `register` to claim before `vehicle_id` exists).
    2. If present with mismatched `(action_kind, actor_user_id, payload_version, payload_sha256)` -> `rollbackOnly()` + `CONFLICT / IDEMPOTENCY_PAYLOAD_MISMATCH`.
    3. If present with matching tuple and `state = COMPLETED` -> reconstruct original `VehicleViewRow` directly from the immutable `(vehicle_id, result_vehicle_version, result_type_revision_id, result_membership_revision_id)` rows (immune to later version advances or subsequent transfers/corrections).
    4. If present with matching tuple and `state = PENDING` -> `rollbackOnly()` + `UNKNOWN` (no silent retry).
  - On commit failure or ambiguous JDBC error -> `UNKNOWN` (caller reconciles by `requestId`).
  - Returning **any** non-`SUCCESS` typed `VehicleResult` MUST invoke `tx.rollbackOnly()` so no partial domain, revision, ledger, or audit row can ever commit.
- **Auth**: Unauthorized callers throw existing `AccessDeniedException` before any DB/audit I/O.

### 1.3 Service, Repository & Billing Source Ports

```java
public interface VehicleService {
    VehicleResult<List<VehicleViewRow>> listByHousehold(String maHo);
    VehicleResult<VehicleViewRow> register(VehicleRegisterRequest request);
    VehicleResult<VehicleViewRow> endMembership(VehicleEndRequest request);
    VehicleResult<VehicleViewRow> transfer(VehicleTransferRequest request);
    VehicleResult<VehicleViewRow> correct(VehicleCorrectRequest request);
}

public interface VehicleTx {
    void acquirePublicationFence() throws SQLException;
    boolean isMutationCapabilityEnabled() throws SQLException;
    Optional<MutationReceipt> claimOrLoadRequest(UUID requestId, String actionKind, long actorUserId,
                                                 int payloadVersion, String payloadSha256) throws SQLException;
    void completeRequest(UUID requestId, long vehicleId, long vehicleVersion,
                         long typeRevisionId, long membershipRevisionId) throws SQLException;
    List<YearMonth> listIssuedPeriodsLocking() throws SQLException;
    void lockPlateKeysOrdered(List<String> canonicalPlates) throws SQLException;
    void lockHouseholdsOrdered(List<String> maHoList) throws SQLException;
    Optional<VehicleRecord> findVehicleForUpdate(long vehicleId) throws SQLException;
    List<VehicleTypeRevision> findActiveTypeRevisionsForUpdate(long vehicleId) throws SQLException;
    List<VehicleMembershipRevision> findActiveMembershipsByPlateForUpdate(String canonicalPlate) throws SQLException;
    VehicleViewRow loadImmutableResult(MutationReceipt receipt) throws SQLException;
    VehicleRecord insertOrUpdateVehicle(VehicleRecord record, long expectedVersion) throws SQLException;
    VehicleTypeRevision appendTypeRevision(VehicleTypeRevision rev, Long supersedeId) throws SQLException;
    VehicleMembershipRevision appendMembershipRevision(VehicleMembershipRevision rev, Long supersedeId) throws SQLException;
    Connection connection(); // For in-transaction AuditLogDAO.insert(tx.connection(), entry)
    void rollbackOnly();
}

@FunctionalInterface
public interface TxWork<T> {
    T execute(VehicleTx tx) throws SQLException;
}

public record MutationReceipt(UUID requestId, String actionKind, long actorUserId, int payloadVersion,
                              String payloadSha256, String state, Long vehicleId, Long resultVehicleVersion,
                              Long resultTypeRevisionId, Long resultMembershipRevisionId) { }

public record VehicleSourceRef(long vehicleId, long typeRevisionId, long membershipRevisionId) { }

public sealed interface VehicleBillingSource {
    record Inactive() implements VehicleBillingSource { }
    record IncompleteData() implements VehicleBillingSource { }
    record Verified(List<VehicleSourceRef> motoRefs, List<VehicleSourceRef> carRefs,
                    Instant cutoffUtc, String configVersion) implements VehicleBillingSource {
        public int motoCount() { return motoRefs.size(); }
        public int carCount() { return carRefs.size(); }
    }
}

public interface VehicleRepository {
    <T> T inTransaction(TxWork<T> work) throws SQLException;
    List<VehicleViewRow> listByHousehold(String maHo) throws SQLException;
    Map<String, VehicleBillingSource> loadVerifiedSources(Connection c, Instant cutoffUtc, String configVersion) throws SQLException;
}
```

---

## 2. Lifecycle, Cutoff, Synthetic Tariff & Coexistence Gate

1. **Lifecycle & Canonical Uniqueness (BR22-01..02)**:
   - `vehicles.canonical_plate` is **UNIQUE** (`uq_veh_canonical_plate`), backed by `vehicle_plate_keys` for absent-key locking.
   - Reuse after an ended interval attaches a new `vehicle_membership_revisions` row to the existing `vehicle_id`; ended revisions are never hard-deleted.
   - Global non-overlap across all non-superseded past/current/future intervals for the same `canonical_plate`; adjacent `validTo == next.validFrom` allowed.
   - `transfer` appends a closed source revision and new destination revision at one `effectiveAt` instant in one transaction.
   - `correct` requires `expectedTypeRevisionId` and `expectedMembershipRevisionId`, appends new linked revision(s) (`supersedes_revision_id`), and locks old/new `vehicle_plate_keys` in ascending canonical order.
2. **Monthly Cutoff & Synthetic Tariff (BR22-03..08, TEST/DEMO only)**:
   - Cutoff: 1st day of `YearMonth` at `00:00:00` in `ZoneId.of("Asia/Bangkok")` -> UTC `Instant`; eligible iff non-superseded `validFrom <= cutoff < validTo` (or `validTo == null`). Full-month, no prorate.
   - Synthetic activation `2027-01`; `GUI_XE_MOTO = 100,000 VND`, `GUI_XE_CAR = 1,000,000 VND` effective `2027-01-01`; exact legacy suppression list `[PHI_GUI_XE]`.
   - Missing/ambiguous mapping, rate, or active vehicle source (`VehicleBillingSource.IncompleteData`) -> `INCOMPLETE_DATA` with whole-period rollback (never guessed zero).
   - Any mutation changing canonical/type/household membership at **any** issued cutoff -> `CONFLICT / FROZEN_ISSUED_CUTOFF`.
3. **Authoritative Coexistence Admission Gate & All-Publication Serialization (C22-03, R3)**:
   - **Real publication path**: `BillingController → BillingServiceImpl.generatePeriod → BillingRepository.inTransaction → BillingDAO.Tx.{acquireFence, insertPeriod, loadInputs, insertInvoices, finalizePeriod}`. Every approved publisher delegates to this single fenced `BillingTx` pipeline.
   - **Dual-layer enforcement**:
     1. *Database privilege boundary*: Before enabling registry mutations, Lead verifies all legacy/unfenced DB accounts have `INSERT`/`UPDATE` revoked on `billing_periods`, `invoices`, and `invoice_lines`; only the upgraded fenced publisher DB account retains billing write grants.
     2. *Durable fence & capability gate*: `billing_vehicle_fence(id = 1)` starts with `mutations_enabled = 0`. Every publication calls `acquireFence()` (`SELECT ... FOR UPDATE`) **before** its first consistent `REPEATABLE READ` read across pre-activation, enabled, feature-disabled, zero-vehicle, and empty-issued modes. Gate enable/disable transitions serialize on the same fence. Missing fence row/schema fails closed (`INCOMPLETE_DATA`); `mutations_enabled = 0` rejects registry writes with `CONFLICT / MUTATION_CAPABILITY_DISABLED` while preserving unchanged legacy billing arithmetic.

---

## 3. Existing `BillingTx` / `BillingCalculator` Integration & Compatibility

- **No duplicate billing pipeline**: Extend existing `ChargeMethod`, `ChargeLine`, `BillingInputs`, `BillingTx`, and `BillingCalculator` additively:
  - `ChargeMethod`: add `THEO_XE_MAY("Theo xe máy")` and `THEO_O_TO("Theo ô tô")` to `forKind(FeeKind.BAT_BUOC)`.
  - Mechanical mapping: `THEO_XE_MAY` -> `GUI_XE_MOTO` -> `VehicleType.MOTO` -> `Verified.motoRefs()` (`soLuong = motoCount()`); `THEO_O_TO` -> `GUI_XE_CAR` -> `VehicleType.CAR` -> `Verified.carRefs()` (`soLuong = carCount()`). Cardinality MUST equal `ChargeLine.soLuong` and fit `DECIMAL(10,2)` (`0 <= count <= 99,999,999`).
  - `BillingInputs.HouseholdInput`: add `VehicleBillingSource vehicleSource` field + backwards-compatible 5-arg constructor defaulting to `new VehicleBillingSource.Inactive()` (never silently converting missing active source into `0`).
  - `BillingTx`: add `void acquireFence() throws SQLException;` called first before `insertPeriod` and `loadInputs`.
  - `BillingCalculator.compute`: if `vehicleSource instanceof IncompleteData` -> abort whole period (`INCOMPLETE_DATA`); legacy `THEO_DIEN_TICH`, `THEO_NHAN_KHAU`, `THEO_CAN_HO` formulas and `HALF_UP` 1-VND rounding are **100% unchanged**.
  - **Enum & consumer inventory** (deploy compatible readers/validators before storing new values): `ChargeMethod`, `ChargeLine`, `BillingCalculator`, `BillingDAO`, `FeeTypeDAO`, `FeeTypeServiceImpl`, `FeeRateServiceImpl`, `FeeCategoryController`, `BillingController`, and existing invoice/receipt/debt/US-016 readers (`InvoiceDAO`, `PaymentDAO`, `DebtReportDAO`, `StatisticsDAO`).

---

## 4. Proposed Additive DDL & M22 Migration / Restricted Rollback (Design-Only)

Proposed standalone additive migration `database/migrations/us022_vehicles.sql` (NOT executable in this PR):

```sql
-- 1. Durable serialization fence & capability gate
CREATE TABLE IF NOT EXISTS billing_vehicle_fence (
    id                 TINYINT NOT NULL PRIMARY KEY,
    mutations_enabled  TINYINT(1) NOT NULL DEFAULT 0,
    updated_at         DATETIME(6) NOT NULL,
    CONSTRAINT ck_bvf_singleton CHECK (id = 1),
    CONSTRAINT ck_bvf_flag CHECK (mutations_enabled IN (0, 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 2. Canonical plate lock anchor (materialized via INSERT IGNORE before locking absent keys)
CREATE TABLE IF NOT EXISTS vehicle_plate_keys (
    canonical_plate    VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    CONSTRAINT ck_vpk_format CHECK (REGEXP_LIKE(canonical_plate, '^[A-Z0-9]{2,20}$', 'c'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 3. Unique stable vehicle identity (no hard delete; mutable type/membership moved to revision tables)
CREATE TABLE IF NOT EXISTS vehicles (
    vehicle_id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    canonical_plate    VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    raw_plate          VARCHAR(20) NOT NULL,
    version            BIGINT NOT NULL DEFAULT 0,
    created_at         DATETIME(6) NOT NULL,
    updated_at         DATETIME(6) NOT NULL,
    CONSTRAINT uq_veh_canonical_plate UNIQUE (canonical_plate),
    CONSTRAINT fk_veh_plate_key FOREIGN KEY (canonical_plate) REFERENCES vehicle_plate_keys (canonical_plate)
        ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 4. Retained immutable vehicle type revisions
CREATE TABLE IF NOT EXISTS vehicle_type_revisions (
    type_revision_id       BIGINT AUTO_INCREMENT PRIMARY KEY,
    vehicle_id             BIGINT NOT NULL,
    vehicle_type           ENUM('MOTO', 'CAR') NOT NULL,
    valid_from             DATETIME(6) NOT NULL,
    valid_to               DATETIME(6) NULL,
    supersedes_revision_id BIGINT NULL,
    superseded_at          DATETIME(6) NULL,
    reason_code            ENUM('PLATE_TYPO','TYPE_MISCLASSIFIED','HOUSEHOLD_CORRECTION','INTERVAL_CORRECTION') NULL,
    created_at             DATETIME(6) NOT NULL,
    CONSTRAINT ck_vtr_interval CHECK (valid_to IS NULL OR valid_from < valid_to),
    CONSTRAINT fk_vtr_vehicle FOREIGN KEY (vehicle_id) REFERENCES vehicles (vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_vtr_supersedes FOREIGN KEY (supersedes_revision_id) REFERENCES vehicle_type_revisions (type_revision_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    INDEX idx_vtr_vehicle_active (vehicle_id, superseded_at, valid_from, valid_to)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 5. Retained immutable household membership revisions [valid_from, valid_to)
CREATE TABLE IF NOT EXISTS vehicle_membership_revisions (
    membership_revision_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    vehicle_id             BIGINT NOT NULL,
    ma_ho                  VARCHAR(20) NOT NULL,
    valid_from             DATETIME(6) NOT NULL,
    valid_to               DATETIME(6) NULL,
    supersedes_revision_id BIGINT NULL,
    superseded_at          DATETIME(6) NULL,
    reason_code            ENUM('PLATE_TYPO','TYPE_MISCLASSIFIED','HOUSEHOLD_CORRECTION','INTERVAL_CORRECTION') NULL,
    created_at             DATETIME(6) NOT NULL,
    CONSTRAINT ck_vmr_interval CHECK (valid_to IS NULL OR valid_from < valid_to),
    CONSTRAINT fk_vmr_vehicle FOREIGN KEY (vehicle_id) REFERENCES vehicles (vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_vmr_household FOREIGN KEY (ma_ho) REFERENCES households (ma_ho) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_vmr_supersedes FOREIGN KEY (supersedes_revision_id) REFERENCES vehicle_membership_revisions (membership_revision_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    INDEX idx_vmr_vehicle_active (vehicle_id, superseded_at, valid_from, valid_to),
    INDEX idx_vmr_household_active (ma_ho, superseded_at, valid_from, valid_to)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 6. Staged idempotency ledger (recoverable immutable result without copied PII)
CREATE TABLE IF NOT EXISTS vehicle_mutation_requests (
    request_id                    CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    action_kind                   ENUM('REGISTER','END','TRANSFER','CORRECT') NOT NULL,
    actor_user_id                 BIGINT NOT NULL,
    payload_version               INT NOT NULL DEFAULT 1,
    payload_sha256                CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    state                         ENUM('PENDING','COMPLETED') NOT NULL,
    vehicle_id                    BIGINT NULL,
    result_vehicle_version        BIGINT NULL,
    result_type_revision_id       BIGINT NULL,
    result_membership_revision_id BIGINT NULL,
    created_at                    DATETIME(6) NOT NULL,
    completed_at                  DATETIME(6) NULL,
    CONSTRAINT fk_vmreq_vehicle FOREIGN KEY (vehicle_id) REFERENCES vehicles (vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_vmreq_type_rev FOREIGN KEY (result_type_revision_id) REFERENCES vehicle_type_revisions (type_revision_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_vmreq_mem_rev FOREIGN KEY (result_membership_revision_id) REFERENCES vehicle_membership_revisions (membership_revision_id) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 7. Immutable invoice-line vehicle snapshots & source children (keyed by invoice_lines composite PK)
CREATE TABLE IF NOT EXISTS invoice_vehicle_line_snapshots (
    ma_hoa_don         VARCHAR(30) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    ma_loai_thu        VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    vehicle_type       ENUM('MOTO', 'CAR') NOT NULL,
    cutoff_utc         DATETIME(6) NOT NULL,
    config_version     VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    vehicle_count      INT NOT NULL,
    PRIMARY KEY (ma_hoa_don, ma_loai_thu),
    CONSTRAINT ck_ivls_count CHECK (vehicle_count >= 0),
    CONSTRAINT fk_ivls_line FOREIGN KEY (ma_hoa_don, ma_loai_thu)
        REFERENCES invoice_lines (ma_hoa_don, ma_loai_thu) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS invoice_vehicle_line_sources (
    ma_hoa_don             VARCHAR(30) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    ma_loai_thu            VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    vehicle_id             BIGINT NOT NULL,
    type_revision_id       BIGINT NOT NULL,
    membership_revision_id BIGINT NOT NULL,
    PRIMARY KEY (ma_hoa_don, ma_loai_thu, vehicle_id),
    CONSTRAINT fk_ivlsrc_snap FOREIGN KEY (ma_hoa_don, ma_loai_thu)
        REFERENCES invoice_vehicle_line_snapshots (ma_hoa_don, ma_loai_thu) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_ivlsrc_vehicle FOREIGN KEY (vehicle_id) REFERENCES vehicles (vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_ivlsrc_type_rev FOREIGN KEY (type_revision_id) REFERENCES vehicle_type_revisions (type_revision_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_ivlsrc_mem_rev FOREIGN KEY (membership_revision_id) REFERENCES vehicle_membership_revisions (membership_revision_id) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 8. Additive ENUM + CHECK update on fee_types (preserving ck_fee_kind) and invoice_lines
-- ALTER TABLE fee_types
--   DROP CHECK ck_fee_kind,
--   MODIFY COLUMN phuong_thuc_tinh ENUM('THEO_DIEN_TICH','THEO_NHAN_KHAU','THEO_CAN_HO','TU_NGUYEN','THEO_XE_MAY','THEO_O_TO') NOT NULL,
--   ADD CONSTRAINT ck_fee_kind CHECK (
--     (loai_phi = 'BAT_BUOC' AND phuong_thuc_tinh IN ('THEO_DIEN_TICH','THEO_NHAN_KHAU','THEO_CAN_HO','THEO_XE_MAY','THEO_O_TO'))
--     OR (loai_phi = 'DONG_GOP' AND phuong_thuc_tinh = 'TU_NGUYEN')
--   );
-- ALTER TABLE invoice_lines
--   MODIFY COLUMN phuong_thuc_tinh ENUM('THEO_DIEN_TICH','THEO_NHAN_KHAU','THEO_CAN_HO','THEO_XE_MAY','THEO_O_TO') NOT NULL;
```

- **M22 Rollout Order (M22-04)**: (1) Deploy compatible readers/validators for new `ChargeMethod` values; (2) Apply additive schema + `ck_fee_kind` update + seed `billing_vehicle_fence(id=1, mutations_enabled=0)`; (3) Deploy fenced `BillingTx` to all live publishers and revoke billing write grants from any unfenced legacy DB account; (4) Enable `mutations_enabled=1` under fence; (5) Activate `2027-01` synthetic tariff separately.
- **Restricted Rollback (M22-06)**: Disable/revoke `mutations_enabled=0` under fence **before** admitting any unfenced legacy publisher. Retain compatible schema, `ENUM`/`CHECK`, readers, `vehicle_*_revisions`, `vehicle_mutation_requests`, and `invoice_vehicle_line_*` snapshots/sources so existing invoices, receipts, debt, and US-016 outputs remain readable and auditable.

---

## 5. Transaction Ownership, Lock Ordering, Concurrency, RBAC & Audit

- **Transaction Ownership**: Service owns `REPEATABLE READ` transaction boundary, session/RBAC checks, validation, and in-transaction audit. Any typed failure calls `tx.rollbackOnly()`.
- **Reconciled Lock Order (C22-03, before first consistent read)**:
  1. `billing_vehicle_fence` (`id = 1`, `FOR UPDATE`)
  2. `vehicle_mutation_requests` (`request_id`, claim/lookup `FOR UPDATE` — resolved before version checks)
  3. `billing_periods` (locking read of issued cutoffs)
  4. `vehicle_plate_keys` (ascending `canonical_plate`, `INSERT IGNORE` then `FOR UPDATE`)
  5. `households` (ascending `ma_ho`, `FOR UPDATE`)
  6. `vehicles` -> `vehicle_type_revisions` -> `vehicle_membership_revisions` (`FOR UPDATE`)
- **Concurrency & Failure Recovery**: No "deadlock-free" claim is made. On MySQL deadlock (`1213`) or lock-wait timeout (`1205`), the transaction rolls back cleanly and returns `CONFLICT` / `SYSTEM_ERROR` (or `UNKNOWN` if commit outcome is ambiguous); callers reconcile via `requestId`, never silently retrying with a new UUID.
- **RBAC**: `ADMIN` only: `VEHICLE_REGISTER`, `VEHICLE_END`, `VEHICLE_TRANSFER`, `VEHICLE_CORRECT`; `ADMIN`/`ACCOUNTANT`: `VEHICLE_VIEW`; `BILLING_PERIOD_CREATE` unchanged.
- **Session-Bound In-Transaction Audit (BR22-05 / C22-06)**:
  - Capture `(actor, loginGeneration)` at entry via `SessionContext.sessionIdFor` + `currentAccountForSession`; recheck identity/role/generation before DB write and inside the transaction before `AuditLogDAO.insert(tx.connection(), entry)`.
  - Audit metadata contains **only** fixed safe IDs/enums: `request_id`, `action_kind`, `vehicle_id`, `type_revision_id`, `membership_revision_id`, `reason_code` (when correction). **No** `canonical_plate`, raw plate, or free-text `reason`. Global `SessionAuditTrail` redaction policy is not widened; `AuditTrail.NONE` is prohibited for writers. Audit failure throws `SQLException` and rolls back domain, revisions, and idempotency ledger atomically.

---

## 6. Synthetic Fixtures & V01–V20 Traceability (All `NOT RUN`)

Isolated MySQL 8 `*_test` schema only; apartments `P0001`/`P0002`; `ZoneId.of("Asia/Bangkok")`; base 2 MOTO + 1 CAR eligible at `2027-01-01T00:00:00+07:00`; `GUI_XE_MOTO=100,000`, `GUI_XE_CAR=1,000,000`, legacy replacement `[PHI_GUI_XE]`, parking subtotal `1,200,000 VND`.

| Case(s) | AC | Coverage Target |
|---|---|---|
| V01–V04 | AC01 | Multi-vehicle subtotal (`1,200,000`), effective-rate config + immutable snapshot, cutoff `±1s`, atomic transfer |
| V05–V08 | AC02 | Canonical plate `AB1234`, invalid inputs, missing/ambiguous map/rate/source -> `INCOMPLETE_DATA` rollback, issued-cutoff freeze |
| V09–V11 | AC03 | Two-connection duplicate/stale version, RBAC/session/`BILLING_PERIOD_CREATE`, in-tx audit rollback |
| V12 | AC04 | Verified 0 vehicles vs `INCOMPLETE_DATA`, off-FX execution |
| V13–V15 | AC01–03 | Plate reuse/adjacency/future overlap; versioned correction + two-key lock; **V15 extended**: UUID retry after later version advance & changed action/payload |
| V16 | AC01/03/04 | Publication-vs-registry race (both orders) across pre-activation/enabled/feature-disabled/empty-issued + unsafe-writer rejection |
| V17–V20 | AC01–04 | Exact activation/`PHI_GUI_XE` map (V17), additive upgrade + `ck_fee_kind`/reader compatibility (V18), immutable invoice source snapshots (V19), restricted M22-06 rollback retaining revisions/ledger/sources (V20) |
| *Eng-S1..S4* *(supplemental)* | *Eng* | *Audit redaction/original-session generation (S1), immutable result replay after later mutation (S2), revision chain integrity (S3), dual-layer DB-privilege unsafe-writer negative test (S4)* |

---

## 7. Ownership Boundaries, Required ACKs & Remaining Blockers

| Component | Owner & Boundary |
|---|---|
| Shared API (`Vehicle*`, `BillingInputs`/`BillingTx`/`ChargeMethod`/`ChargeLine`, `BillingCalculator`, RBAC/Audit) | **Dev-1** |
| DAO (`VehicleDAO`, `BillingDAO` fence/sources, `us022_vehicles.sql`, M22 scripts) | **Effective workbook: Dev-1** (`F107/G107`). **Conditional: Dev-2** only after explicit Lead capacity activation. |
| UI (`VehicleController`/mock view consuming `VehicleService` directly, off-FX, no navigation activation) | **Dev-3** |
| Verification (V01–V20 + Eng-S1..S4 on isolated `_test` schema) | **QA / PO** |

### Remaining Blockers & Requested ACKs
1. **Focused Lead Re-Review & ACK**: Verify resolution of Findings 1–5 (`6457699885`) on this revised HEAD/tree.
2. **Capacity / DAO Ownership Activation**: Confirm actual allocations and whether conditional Dev-2 DAO ownership is activated.
3. **Dev-3 ACK**: Confirm exact `VehicleService` / `VehicleViewRow` / `VehicleResult` / revision-targeting request signatures.
4. **QA / PO ACK**: Confirm V01–V20 + supplemental Eng-S1..S4 fixture/traceability alignment.
5. **Implementation remains BLOCKED** pending all ACKs and explicit coding authorization.
