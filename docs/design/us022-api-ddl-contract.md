# US-022 Shared API, Billing Integration & DDL Contract (Design-Only — Rev 4, F2-Only Correction)

- **Base `main` SHA**: `d63471b33543ae4f71b3efbc0a99fbd6d081f69b` (merged PR #108)
- **Authority**: Approved US-022 baseline ([PR #108](https://github.com/ngocdg103/it3180-SE02/pull/108)), [PO readiness package](https://github.com/ngocdg103/it3180-SE02/pull/108#issuecomment-7920043091), Lead review ([PR #112 review 6458648622](https://github.com/ngocdg103/it3180-SE02/pull/112#pullrequestreview-6458648622)).
- **Status**: **DESIGN-ONLY F2-ONLY CONTRACT CORRECTION** — no production code, no executable production migration, no navigation activation, no self-merge, no `DONE` claim.
- **Preserved**: Approved R1/R2/R3, C22/M22, accepted **F1, F3, F4, F5** (CLOSED at design level per review `6458648622`), legacy billing arithmetic, immutable issued snapshots, synthetic tariff restrictions, V01–V20 (`NOT RUN`), and governance boundaries (Dev-2 DAO conditional/inactive; US-017, US-023, PR #98 untouched).

---

## 0. Round-2 Finding-to-Resolution Matrix (`6457954930`)

*(F3 is CLOSED per Lead review `6457954930` and preserved verbatim in §2.3 & §5. Findings F1, F2, F4, F5 are addressed below for focused Lead re-review; none are marked CLOSED on Lead's behalf.)*

| Finding | Severity | Exact Lead Finding | Updated Sections | Concrete Resolution & Counterexample Prevention |
|---|---|---|---|---|
| **F1** | **P1** | `vehicles` mutates canonical/raw plate without retained identity revision; revision supersession/retirement/acyclicity undefined; separate source FKs allow cross-vehicle revisions | §1.1, §1.3, §2.1, §4, §6 | Added immutable `vehicle_identity_revisions` (`UNIQUE (vehicle_id, vehicle_version)`). Enforced `UNIQUE (supersedes_revision_id)` + self-cycle CHECK + retirement-only `superseded_at` update across all three revision tables. Added composite `UNIQUE (<rev_id>, vehicle_id)` and composite FKs on `invoice_vehicle_line_sources` so Vehicle A can never reference Vehicle B's revisions. Historical billing reads follow retained revision IDs, never `vehicles` current row. |
| **F2** | **P1** | Holding `SessionContext.class` across `connection.commit()` can block FX session invalidation (`AuthenticationNavigator.setOnHidden → AuthService.logout → SessionContext.clear`) and session getters | §1.3, §5, §6 | Replaced monitor-held JDBC commit with a **Nonblocking Atomic Commit-Admission Protocol**: O(1) in-memory `SessionContext.admitCommit(capturedSessionId, capturedActor)` linearizes authorization and immediately releases `SessionContext.class`; `connection.commit()`/`rollback()`/DB waits/listeners run completely outside all session locks; stale post-invalidation UI callbacks are suppressed on FX; bounded I/O + `UNKNOWN` fresh-connection UUID reconciliation preserved. |
| **F4** | **P1** | `VehicleViewRow` cannot be reconstructed after later display/plate correction (`AB-12.34/v0` -> `AB12.34/v1`); incomplete canonical payload encoding & PENDING/COMPLETED concurrency lifecycle | §1.1–1.3, §4, §6 | Replaced mutable `VehicleRecord` in `VehicleViewRow` with immutable `VehicleIdentityRevision`. `vehicle_mutation_requests` stores `(result_identity_revision_id, result_type_revision_id, result_membership_revision_id)` with composite FKs -> replays exact original `AB-12.34/v0` even after later `v1` correction. Specified deterministic `payload_version=1` encoding of all operation fields (including `rawPlate`, expected versions/revisions). Defined single-tx atomic `PENDING`→`COMPLETED` lifecycle, concurrent PK-wait/reread, and fresh-connection `UNKNOWN` recovery. |
| **F5** | **P2** | `ck_fee_kind` used nonexistent `loai_phi` and dropped `DONG_GOP => so_tien_mac_dinh=0`; omitted `NoticeFormatter.describe` switch & named nonexistent DAOs; reassigned V18/V19 | §3, §4, §6 | Fixed exact column `loai_thu` and preserved `(loai_thu = 'DONG_GOP' AND phuong_thuc_tinh = 'TU_NGUYEN' AND so_tien_mac_dinh = 0)` from `database/migrations/us005_fee_types.sql#L13`. Replaced placeholder DAOs with actual repo classes (`NoticeFormatter`, `DebtDAO`, `FinanceReportDAO`, `ContributionReportDAO`, `FeeTypeDAO`, `FeeTypeServiceImpl`, `FeeCategoryController`, `BillingDAO`, `BillingCalculator`, `ChargeLine`). Restored exact approved V17–V20 oracles with supplemental `Eng-S1..S6` separate. |

---

## 1. Shared Service Interfaces, DTOs, Repository Signatures & Error Semantics

All types live in `com.bluemoon.{models,dao,services}` with zero JavaFX or JDBC imports in `models` / `services` interfaces.

### 1.1 Models & DTOs (`com.bluemoon.models`)

| Type | Exact Proposed Shape & Invariants |
|---|---|
| `VehicleType` | `enum { MOTO, CAR }` |
| `VehicleCorrectionReason` | `enum { PLATE_TYPO, TYPE_MISCLASSIFIED, HOUSEHOLD_CORRECTION, INTERVAL_CORRECTION }` — closed enum; no free text. |
| `VehicleField` | `enum { NONE, REQUEST_ID, PLATE, TYPE, HOUSEHOLD, INTERVAL, VERSION, REVISION, PERIOD, FENCE, AUDIT, SESSION }` — fixed safe keys. |
| `VehiclePlate` | `raw` nonblank `<= 20` chars; `canonical` = ASCII uppercase after stripping ASCII space (`' '`), dot (`'.'`), hyphen (`'-'`); matches `^[A-Z0-9]{2,20}$`. |
| `VehicleIdentityRevision` | `record(long identityRevisionId, long vehicleId, String canonicalPlate, String rawPlate, long vehicleVersion, Long supersedesRevisionId, VehicleCorrectionReason reason, Instant createdAt)` — **100% immutable** once inserted. |
| `VehicleTypeRevision` | `record(long typeRevisionId, long vehicleId, VehicleType type, Instant validFrom, Instant validTo, Long supersedesRevisionId, VehicleCorrectionReason reason, Instant createdAt)` — immutable; half-open `[validFrom, validTo)`. |
| `VehicleMembershipRevision` | `record(long membershipRevisionId, long vehicleId, String maHo, Instant validFrom, Instant validTo, Long supersedesRevisionId, VehicleCorrectionReason reason, Instant createdAt)` — immutable; half-open `[validFrom, validTo)`, `validTo == null` unbounded, `validFrom < validTo`. |
| `VehicleViewRow` | `record(VehicleIdentityRevision identity, VehicleTypeRevision typeRevision, VehicleMembershipRevision membershipRevision)` — **fully immutable projection**; every field is reconstructable from stored revision IDs. |
| `VehicleRegisterRequest` | `record(UUID requestId, String rawPlate, VehicleType type, String maHo, Instant validFrom, Instant validTo)` |
| `VehicleEndRequest` | `record(UUID requestId, long vehicleId, long expectedVersion, long expectedIdentityRevisionId, long expectedMembershipRevisionId, Instant endAt)` |
| `VehicleTransferRequest` | `record(UUID requestId, long vehicleId, long expectedVersion, long expectedIdentityRevisionId, long expectedMembershipRevisionId, String targetMaHo, Instant effectiveAt)` |
| `VehicleCorrectRequest` | `record(UUID requestId, long vehicleId, long expectedVersion, long expectedIdentityRevisionId, long expectedTypeRevisionId, long expectedMembershipRevisionId, String rawPlate, VehicleType type, String maHo, Instant validFrom, Instant validTo, VehicleCorrectionReason reason)` |
| `VehicleResult<T>` | `record(Status status, T payload, ConflictReason conflictReason, VehicleField field)` — `SUCCESS` iff `payload != null && field == NONE`; all failures have `payload == null`. |

### 1.2 Error, Conflict & Exact Idempotent Replay Semantics (F4)

- **`VehicleResult.Status`**: `SUCCESS`, `VALIDATION_ERROR`, `NOT_FOUND`, `CONFLICT`, `INCOMPLETE_DATA`, `AUDIT_ERROR`, `UNKNOWN`, `SYSTEM_ERROR`.
- **`VehicleResult.ConflictReason`**: `NONE`, `DUPLICATE_PLATE_INTERVAL`, `OVERLAPPING_INTERVAL`, `STALE_VERSION`, `STALE_REVISION`, `FROZEN_ISSUED_CUTOFF`, `IDEMPOTENCY_PAYLOAD_MISMATCH`, `MUTATION_CAPABILITY_DISABLED`.
- **Canonical Versioned Payload Encoding (`payload_version = 1`)**:
  - Server computes `payload_sha256` over a deterministic length-prefixed UTF-8 encoding of: `payload_version`, `action_kind`, `actor_user_id`, and **all** operation fields:
    - `REGISTER`: `rawPlate` (trimmed, case/punctuation preserved), `canonicalPlate`, `type.name()`, `maHo`, `validFrom` (UTC epoch nanos), `validTo` (or `NULL`).
    - `END`: `vehicleId`, `expectedVersion`, `expectedIdentityRevisionId`, `expectedMembershipRevisionId`, `endAt`.
    - `TRANSFER`: `vehicleId`, `expectedVersion`, `expectedIdentityRevisionId`, `expectedMembershipRevisionId`, `targetMaHo`, `effectiveAt`.
    - `CORRECT`: `vehicleId`, `expectedVersion`, `expectedIdentityRevisionId`, `expectedTypeRevisionId`, `expectedMembershipRevisionId`, `rawPlate` (trimmed, case/punctuation preserved), `canonicalPlate`, `type.name()`, `maHo`, `validFrom`, `validTo`, `reason.name()`.
  - Because `rawPlate` and expected version/revision IDs are included, a same-canonical display change (`AB-12.34` vs `AB12.34`) or different expected version produces a distinct `payload_sha256`.
- **Atomic `PENDING` → `COMPLETED` Lifecycle & Concurrency**:
  - Claim (`INSERT ... state='PENDING', vehicle_id=NULL`) and completion (`UPDATE ... state='COMPLETED', vehicle_id=?, result_identity_revision_id=?, result_type_revision_id=?, result_membership_revision_id=?`) execute in **one atomic transaction**; an incomplete `PENDING` claim can never commit as `SUCCESS`.
  - Resolved **before** stale-version/revision checks:
    - Concurrent claimant with same `requestId` blocks on `request_id` PK lock until the first transaction commits or rolls back, then rereads the committed row.
    - If `COMPLETED` and `(action_kind, actor_user_id, payload_version, payload_sha256)` matches -> reconstruct exact original `VehicleViewRow` from immutable `(result_identity_revision_id, result_type_revision_id, result_membership_revision_id)` (unaffected by later mutations).
    - If tuple mismatches -> `tx.rollbackOnly()` + `CONFLICT / IDEMPOTENCY_PAYLOAD_MISMATCH`.
    - If commit fails ambiguously -> return `UNKNOWN`; caller reconciles on a **fresh connection** by resubmitting the exact same `(requestId, original request DTO)`.
  - Returning **any** non-`SUCCESS` typed `VehicleResult` MUST invoke `tx.rollbackOnly()`.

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
    void completeRequest(UUID requestId, long vehicleId, long identityRevisionId,
                         long typeRevisionId, long membershipRevisionId) throws SQLException;
    List<YearMonth> listIssuedPeriodsLocking() throws SQLException;
    void lockPlateKeysOrdered(List<String> canonicalPlates) throws SQLException;
    void lockHouseholdsOrdered(List<String> maHoList) throws SQLException;
    Optional<VehicleIdentityRevision> findCurrentIdentityForUpdate(long vehicleId) throws SQLException;
    List<VehicleTypeRevision> findActiveTypeRevisionsForUpdate(long vehicleId) throws SQLException;
    List<VehicleMembershipRevision> findActiveMembershipsByPlateForUpdate(String canonicalPlate) throws SQLException;
    VehicleViewRow loadImmutableResult(MutationReceipt receipt) throws SQLException;
    VehicleIdentityRevision appendIdentityRevision(VehicleIdentityRevision rev, Long supersedeId) throws SQLException;
    VehicleTypeRevision appendTypeRevision(VehicleTypeRevision rev, Long supersedeId) throws SQLException;
    VehicleMembershipRevision appendMembershipRevision(VehicleMembershipRevision rev, Long supersedeId) throws SQLException;
    Connection connection();
    void rollbackOnly();
}

@FunctionalInterface public interface TxWork<T> { T execute(VehicleTx tx) throws SQLException; }

public record MutationReceipt(UUID requestId, String actionKind, long actorUserId, int payloadVersion,
                              String payloadSha256, String state, Long vehicleId, Long resultIdentityRevisionId,
                              Long resultTypeRevisionId, Long resultMembershipRevisionId) { }

public record VehicleSourceRef(long vehicleId, long identityRevisionId, long typeRevisionId, long membershipRevisionId) { }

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
    /**
     * Executes {@code work} in a REPEATABLE_READ transaction. Immediately before {@code connection.commit()},
     * invokes O(1) nonblocking {@code admitCommit} (no JDBC inside session lock); if false, rolls back
     * without committing and throws AccessDeniedException. JDBC commit/rollback execute outside session locks.
     */
    <T> T inTransaction(TxWork<T> work, BooleanSupplier admitCommit) throws SQLException;
    List<VehicleViewRow> listByHousehold(String maHo) throws SQLException;
    Map<String, VehicleBillingSource> loadVerifiedSources(Connection c, Instant cutoffUtc, String configVersion) throws SQLException;
}
```

---

## 2. Lifecycle, Revision Invariants, Cutoff & Coexistence Gate (F1, F3 Preserved)

1. **Revision Chain & Retirement Invariants (F1)**:
   - **Immutability**: Once inserted, payload columns on `vehicle_identity_revisions`, `vehicle_type_revisions`, and `vehicle_membership_revisions` are **never updated**. The **only** permitted update on a revision row is setting `superseded_at = NOW(6)` inside the same transaction that inserts its replacement row with `supersedes_revision_id = old_id`.
   - **Same-vehicle, acyclic, unbranched chains**: Enforced by `UNIQUE (supersedes_revision_id)` (prevents branching), `CHECK (supersedes_revision_id IS NULL OR supersedes_revision_id <> <rev_id>)` (prevents self-cycle), composite `UNIQUE (<rev_id>, vehicle_id)` + self-FK `(supersedes_revision_id, vehicle_id)` (prevents cross-vehicle supersession), and DAO check that the superseded row has `superseded_at IS NULL` before retirement.
   - **Atomic operation rules**:
     - `register`: inserts `vehicles` (unique `canonical_plate`) + initial `identity`/`type`/`membership` revisions (`vehicle_version = 0`).
     - `end`: retires active membership revision (`superseded_at = now`) and appends replacement revision with `[validFrom, endAt)`, plus identity revision (`vehicle_version + 1`).
     - `transfer`: retires source membership revision and appends closed source `[validFrom, effectiveAt)` + new destination `[effectiveAt, null)` in one transaction, plus identity revision (`vehicle_version + 1`).
     - `correct`: retires targeted identity/type/membership revision(s) and appends linked replacement(s) with `reason_code`; canonical plate change updates `vehicles.canonical_plate` while old `vehicle_identity_revisions` retains the original canonical/raw plate permanently.
   - **Same-transaction billing source verification**: Before writing `invoice_vehicle_line_snapshots` and `invoice_vehicle_line_sources`, DAO verifies every `VehicleSourceRef` belongs to the billed `(ma_ho, vehicle_type, cutoff_utc)`, all three revisions belong to `vehicle_id` and are non-superseded at `cutoff_utc`, and `refs.size() == snapshot.vehicle_count == invoice_lines.so_luong`. Historical reads follow retained revision IDs, never `vehicles` current mutable row.
2. **Monthly Cutoff & Synthetic Tariff (BR22-03..08, TEST/DEMO only)**:
   - `Asia/Bangkok` 1st-day `00:00:00` -> UTC `Instant`; `validFrom <= cutoff < validTo`; full-month, no prorate.
   - Synthetic activation `2027-01`; `GUI_XE_MOTO = 100,000 VND`, `GUI_XE_CAR = 1,000,000 VND` effective `2027-01-01`; legacy replacement `[PHI_GUI_XE]`.
   - Issued-cutoff freeze: any mutation altering canonical/type/household membership at **any** issued cutoff -> `CONFLICT / FROZEN_ISSUED_CUTOFF`.
3. **Authoritative Coexistence Admission Gate & All-Publication Serialization (F3 — Preserved)**:
   - Real path: `BillingController → BillingServiceImpl.generatePeriod → BillingRepository.inTransaction → BillingDAO.Tx.{acquireFence, insertPeriod, loadInputs, insertInvoices, finalizePeriod}`.
   - Dual-layer enforcement: DB write-grant revocation on unfenced legacy accounts + `billing_vehicle_fence(id=1, mutations_enabled=0)` acquired via `SELECT ... FOR UPDATE` before first `REPEATABLE READ` read across all publication modes. Missing fence fails closed (`INCOMPLETE_DATA`); disabled mutations preserve unchanged legacy billing arithmetic.

---

## 3. Existing `BillingTx` / `BillingCalculator` Integration & Consumer Inventory (F5)

- **Additive enum & mapping**: Add `THEO_XE_MAY("Theo xe máy")` and `THEO_O_TO("Theo ô tô")` to `ChargeMethod` and `ChargeMethod.forKind(FeeKind.BAT_BUOC)`.
  - Mechanical mapping: `THEO_XE_MAY` -> `GUI_XE_MOTO` -> `VehicleType.MOTO` -> `Verified.motoRefs()` (`soLuong = motoCount()`); `THEO_O_TO` -> `GUI_XE_CAR` -> `VehicleType.CAR` -> `Verified.carRefs()` (`soLuong = carCount()`). Cardinality MUST equal `ChargeLine.soLuong` and fit `DECIMAL(10,2)`.
- **Compatible `BillingInputs.HouseholdInput`**: Add `VehicleBillingSource vehicleSource` + backwards-compatible 5-arg constructor defaulting to `new VehicleBillingSource.Inactive()`.
- **Verified actual repository consumer inventory** (deploy compatible readers/validators before storing new enum values):
  - Direct `ChargeMethod` consumers: `src/main/java/com/bluemoon/models/{ChargeMethod,ChargeLine,FeeType,FeeTypeForm}.java`, `src/main/java/com/bluemoon/dao/{FeeTypeDAO,BillingInputs,BillingDAO}.java`, `src/main/java/com/bluemoon/services/{FeeTypeServiceImpl,BillingCalculator,NoticeFormatter}.java` (explicitly including the exhaustive `NoticeFormatter.describe(...)` switch at line 55!), `src/main/java/com/bluemoon/controllers/FeeCategoryController.java`.
  - Downstream invoice/receipt/debt/report readers (preserve compatibility & legacy output): `src/main/java/com/bluemoon/dao/{DebtDAO,FinanceReportDAO,ContributionReportDAO}.java`, `src/main/java/com/bluemoon/services/NoticeServiceImpl.java`, `src/main/java/com/bluemoon/controllers/BillingController.java`.

---

## 4. Proposed Additive DDL & M22 Migration / Restricted Rollback (F1, F4, F5 — Design-Only)

Proposed standalone additive migration `database/migrations/us022_vehicles.sql` (NOT executable in this PR):

```sql
CREATE TABLE IF NOT EXISTS billing_vehicle_fence (
    id                 TINYINT NOT NULL PRIMARY KEY,
    mutations_enabled  TINYINT(1) NOT NULL DEFAULT 0,
    updated_at         DATETIME(6) NOT NULL,
    CONSTRAINT ck_bvf_singleton CHECK (id = 1),
    CONSTRAINT ck_bvf_flag CHECK (mutations_enabled IN (0, 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS vehicle_plate_keys (
    canonical_plate    VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    CONSTRAINT ck_vpk_format CHECK (REGEXP_LIKE(canonical_plate, '^[A-Z0-9]{2,20}$', 'c'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS vehicles (
    vehicle_id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    canonical_plate    VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    version            BIGINT NOT NULL DEFAULT 0,
    created_at         DATETIME(6) NOT NULL,
    updated_at         DATETIME(6) NOT NULL,
    CONSTRAINT uq_veh_canonical_plate UNIQUE (canonical_plate),
    CONSTRAINT fk_veh_plate_key FOREIGN KEY (canonical_plate) REFERENCES vehicle_plate_keys (canonical_plate) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS vehicle_identity_revisions (
    identity_revision_id   BIGINT AUTO_INCREMENT PRIMARY KEY,
    vehicle_id             BIGINT NOT NULL,
    canonical_plate        VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    raw_plate              VARCHAR(20) NOT NULL,
    vehicle_version        BIGINT NOT NULL,
    supersedes_revision_id BIGINT NULL,
    superseded_at          DATETIME(6) NULL,
    reason_code            ENUM('PLATE_TYPO','TYPE_MISCLASSIFIED','HOUSEHOLD_CORRECTION','INTERVAL_CORRECTION') NULL,
    created_at             DATETIME(6) NOT NULL,
    CONSTRAINT uq_vir_veh_ver UNIQUE (vehicle_id, vehicle_version),
    CONSTRAINT uq_vir_id_veh UNIQUE (identity_revision_id, vehicle_id),
    CONSTRAINT uq_vir_supersedes UNIQUE (supersedes_revision_id),
    CONSTRAINT ck_vir_no_self CHECK (supersedes_revision_id IS NULL OR supersedes_revision_id <> identity_revision_id),
    CONSTRAINT fk_vir_vehicle FOREIGN KEY (vehicle_id) REFERENCES vehicles (vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_vir_supersedes FOREIGN KEY (supersedes_revision_id, vehicle_id)
        REFERENCES vehicle_identity_revisions (identity_revision_id, vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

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
    CONSTRAINT uq_vtr_id_veh UNIQUE (type_revision_id, vehicle_id),
    CONSTRAINT uq_vtr_supersedes UNIQUE (supersedes_revision_id),
    CONSTRAINT ck_vtr_no_self CHECK (supersedes_revision_id IS NULL OR supersedes_revision_id <> type_revision_id),
    CONSTRAINT ck_vtr_interval CHECK (valid_to IS NULL OR valid_from < valid_to),
    CONSTRAINT fk_vtr_vehicle FOREIGN KEY (vehicle_id) REFERENCES vehicles (vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_vtr_supersedes FOREIGN KEY (supersedes_revision_id, vehicle_id)
        REFERENCES vehicle_type_revisions (type_revision_id, vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    INDEX idx_vtr_vehicle_active (vehicle_id, superseded_at, valid_from, valid_to)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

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
    CONSTRAINT uq_vmr_id_veh UNIQUE (membership_revision_id, vehicle_id),
    CONSTRAINT uq_vmr_supersedes UNIQUE (supersedes_revision_id),
    CONSTRAINT ck_vmr_no_self CHECK (supersedes_revision_id IS NULL OR supersedes_revision_id <> membership_revision_id),
    CONSTRAINT ck_vmr_interval CHECK (valid_to IS NULL OR valid_from < valid_to),
    CONSTRAINT fk_vmr_vehicle FOREIGN KEY (vehicle_id) REFERENCES vehicles (vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_vmr_household FOREIGN KEY (ma_ho) REFERENCES households (ma_ho) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_vmr_supersedes FOREIGN KEY (supersedes_revision_id, vehicle_id)
        REFERENCES vehicle_membership_revisions (membership_revision_id, vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    INDEX idx_vmr_vehicle_active (vehicle_id, superseded_at, valid_from, valid_to),
    INDEX idx_vmr_household_active (ma_ho, superseded_at, valid_from, valid_to)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS vehicle_mutation_requests (
    request_id                    CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    action_kind                   ENUM('REGISTER','END','TRANSFER','CORRECT') NOT NULL,
    actor_user_id                 BIGINT NOT NULL,
    payload_version               INT NOT NULL DEFAULT 1,
    payload_sha256                CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    state                         ENUM('PENDING','COMPLETED') NOT NULL,
    vehicle_id                    BIGINT NULL,
    result_identity_revision_id   BIGINT NULL,
    result_type_revision_id       BIGINT NULL,
    result_membership_revision_id BIGINT NULL,
    created_at                    DATETIME(6) NOT NULL,
    completed_at                  DATETIME(6) NULL,
    CONSTRAINT fk_vmreq_ident FOREIGN KEY (result_identity_revision_id, vehicle_id)
        REFERENCES vehicle_identity_revisions (identity_revision_id, vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_vmreq_type FOREIGN KEY (result_type_revision_id, vehicle_id)
        REFERENCES vehicle_type_revisions (type_revision_id, vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_vmreq_mem FOREIGN KEY (result_membership_revision_id, vehicle_id)
        REFERENCES vehicle_membership_revisions (membership_revision_id, vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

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
    identity_revision_id   BIGINT NOT NULL,
    type_revision_id       BIGINT NOT NULL,
    membership_revision_id BIGINT NOT NULL,
    PRIMARY KEY (ma_hoa_don, ma_loai_thu, vehicle_id),
    CONSTRAINT fk_ivlsrc_snap FOREIGN KEY (ma_hoa_don, ma_loai_thu)
        REFERENCES invoice_vehicle_line_snapshots (ma_hoa_don, ma_loai_thu) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_ivlsrc_ident FOREIGN KEY (identity_revision_id, vehicle_id)
        REFERENCES vehicle_identity_revisions (identity_revision_id, vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_ivlsrc_type FOREIGN KEY (type_revision_id, vehicle_id)
        REFERENCES vehicle_type_revisions (type_revision_id, vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_ivlsrc_mem FOREIGN KEY (membership_revision_id, vehicle_id)
        REFERENCES vehicle_membership_revisions (membership_revision_id, vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Exact additive CHECK & ENUM update matching database/migrations/us005_fee_types.sql#L13 (column loai_thu):
-- ALTER TABLE fee_types
--   DROP CHECK ck_fee_kind,
--   MODIFY COLUMN phuong_thuc_tinh ENUM('THEO_DIEN_TICH','THEO_NHAN_KHAU','THEO_CAN_HO','TU_NGUYEN','THEO_XE_MAY','THEO_O_TO') NOT NULL,
--   ADD CONSTRAINT ck_fee_kind CHECK (
--     (loai_thu = 'DONG_GOP' AND phuong_thuc_tinh = 'TU_NGUYEN' AND so_tien_mac_dinh = 0)
--     OR (loai_thu = 'BAT_BUOC' AND phuong_thuc_tinh IN ('THEO_DIEN_TICH','THEO_NHAN_KHAU','THEO_CAN_HO','THEO_XE_MAY','THEO_O_TO'))
--   );
-- ALTER TABLE invoice_lines
--   MODIFY COLUMN phuong_thuc_tinh ENUM('THEO_DIEN_TICH','THEO_NHAN_KHAU','THEO_CAN_HO','THEO_XE_MAY','THEO_O_TO') NOT NULL;
```

- **M22 Rollout (M22-04)**: (1) Deploy compatible readers/validators (including `NoticeFormatter.describe`); (2) Apply additive schema + `loai_thu` `ck_fee_kind` + seed `billing_vehicle_fence(id=1, mutations_enabled=0)`; (3) Deploy fenced `BillingTx` to all publishers & revoke unfenced DB write grants; (4) Enable `mutations_enabled=1` under fence; (5) Activate `2027-01` synthetic tariff separately.
- **Restricted Rollback (M22-06)**: Disable `mutations_enabled=0` under fence before admitting any unfenced legacy publisher; retain compatible schema, `ENUM`/`CHECK`, readers, revision tables, idempotency ledger, and `invoice_vehicle_line_*` snapshots/sources.

---

## 5. Transaction Ownership, Lock Order, Final Session/Commit Boundary & Audit (F2, F3 Preserved)

- **Lock Order (F3 Preserved)**: `billing_vehicle_fence` (`id=1`) -> `vehicle_mutation_requests` (`request_id`) -> `billing_periods` (issued cutoffs) -> `vehicle_plate_keys` (ASC) -> `households` (ASC) -> `vehicles` / revision tables. No "deadlock-free" claim; deadlock (`1213`) / timeout (`1205`) rolls back cleanly; ambiguous commit returns `UNKNOWN` for `requestId` reconciliation.
- **Nonblocking Atomic Commit-Admission Protocol (F2 — Rev 4)**:
  - **Participants**: `SessionContext` (`clear`, `setCurrentUser`, `refreshCurrentUser`, `sessionIdFor`, `currentAccountForSession`, new O(1) `admitCommit`), `AuthService` (`AUTH_LOCK`, `login`, `logout`, password-change sign-out), `AuthenticationNavigator.setOnHidden`, `VehicleService` worker thread, `VehicleRepository.inTransaction`.
  - **State Machine & Linearization Point**:
    - Per login generation `g`: `ACTIVE(g)` —(`admitCommit` succeeds)—▶ `COMMIT_ADMITTED(g, opId)`; any `clear()`/`setCurrentUser()`/password-change sign-out transitions `SessionContext` to `INVALIDATED(g)` (`currentSessionId != g`).
    - The **sole authorization linearization point** is the O(1) in-memory `SessionContext.admitCommit(capturedSessionId, capturedActor)` call inside `synchronized (SessionContext.class)`: it verifies `currentSessionId == capturedSessionId && currentUser != null && userId/username/role match capturedActor && role == ADMIN`, records admission, and **immediately releases `SessionContext.class`** before any JDBC I/O.
  - **Lock-Order Diagram (Zero Cycle, Zero JDBC Under Session Lock)**:
    ```text
    FX / Auth path:   AuthService.AUTH_LOCK ──▶ SessionContext.class (O(1) state update) ──▶ release ──▶ notifyListeners()
    Worker DB path:   DB locks (fence → req → periods → keys → households → veh/rev → AuditLogDAO.insert)
                         ──▶ SessionContext.class (O(1) admitCommit ONLY) ──▶ release
                         ──▶ JDBC connection.commit() / rollback() (OUTSIDE all session locks, bounded <= 5s)
                         ──▶ FX callback check: currentAccountForSession(capturedSessionId) (suppress if stale)
    ```
    - **Strict invariant**: `connection.commit()`, `connection.rollback()`, DB lock waits, `Connection.abort`, and listener callbacks **never** hold `SessionContext.class` or `AuthService.AUTH_LOCK`. `SessionContext` getters and FX invalidation (`AuthenticationNavigator.setOnHidden → AuthService.logout → SessionContext.clear`) are strictly nonblocking with respect to JDBC.
  - **Bounded I/O, Cleanup & Limitations**:
    - Worker JDBC commit uses bounded socket timeout (`<= 5s`). On timeout or dropped reply, worker closes/aborts the connection outside session locks and returns `UNKNOWN` — never assuming `Future.cancel` or JDBC interrupt proves rollback. Caller reconciles on a fresh connection with the exact same `(UUID requestId, original DTO)`.
    - **Explicit single-JVM scope**: Linearizes against local desktop `SessionContext` invalidation in the same JVM; not a distributed multi-JVM session lock. An in-flight JDBC commit already admitted at `admitCommit` cannot be retroactively undone by a subsequent logout, but UI access is revoked immediately and stale completion callbacks are suppressed on FX.
  - **Deterministic Counterexample Matrix (F2)**:
    | # | Event Sequence | Linearization Winner | Expected Outcome |
    |---|---|---|---|
    | 1 | Logout before `admitCommit` | Logout (`clear`) | `admitCommit` returns `false` → JDBC `rollback()` outside lock → `AccessDeniedException`; 0 domain/revision/ledger/audit rows committed. |
    | 2 | Logout after `admitCommit`, before `connection.commit()` | Admission (`ADMITTED`) | `clear()` completes immediately (nonblocking); commit proceeds with captured original actor/audit; stale UI callback suppressed on FX. |
    | 3 | Logout while `connection.commit()` is blocked on DB | Admission (`ADMITTED`) | `SessionContext.class` not held → `AuthenticationNavigator.setOnHidden → AuthService.logout → clear()` completes immediately; UI revoked; stale worker completion suppressed. |
    | 4 | Relogin same user (`g → g+1`) | Before: Relogin; After: Admission | Before admission: `admitCommit(g)` returns `false` → rollback. After admission: stale UI callback (`g != g+1`) suppressed on FX. |
    | 5 | Role or principal change | Before: Change; After: Admission | Before admission: `admitCommit` returns `false` → rollback. After admission: stale UI callback suppressed. |
    | 6 | Commit timeout / ambiguous reply | Unknown until reconciled | Worker aborts/closes connection outside session locks, returns `UNKNOWN`; fresh-connection retry with same `requestId` + original DTO reconciles `COMPLETED` or re-executes if rolled back. |
    | 7 | Successful commit, lost response | Commit (`COMPLETED`) | Fresh-connection retry with same `requestId` + original DTO replays exact immutable `VehicleViewRow` from `vehicle_mutation_requests`. |
    | 8 | Concurrent same-UUID recovery | First claimant on PK lock | Second claimant waits on `request_id` PK lock (outside `SessionContext.class`), rereads committed `COMPLETED` row, replays exact immutable `VehicleViewRow`. |
    | 9 | FX session getter & invalidation during delayed commit | Nonblocking FX | `getCurrentUser()`, `clear()`, `setCurrentUser()` never wait on JDBC; FX heartbeat stays responsive. |
- **Audit Metadata**: Fixed safe IDs/enums only (`request_id`, `action_kind`, `vehicle_id`, `identity_revision_id`, `type_revision_id`, `membership_revision_id`, `reason_code`); no plates or free text; global `SessionAuditTrail` redaction unchanged; `AuditTrail.NONE` prohibited for writers; audit failure rolls back atomically.

---

## 6. Synthetic Fixtures & V01–V20 Traceability (F5 Restored — All `NOT RUN`)

Isolated MySQL 8 `*_test` schema only; `P0001`/`P0002`; `ZoneId.of("Asia/Bangkok")`; 2 MOTO + 1 CAR eligible at `2027-01-01T00:00:00+07:00`; `GUI_XE_MOTO=100,000`, `GUI_XE_CAR=1,000,000`, legacy replacement `[PHI_GUI_XE]`, parking subtotal `1,200,000 VND`.

| Case(s) | AC | Normative Oracle |
|---|---|---|
| V01–V04 | AC01 | Multi-vehicle subtotal (`1,200,000`), effective-rate config + unchanged issued snapshot, cutoff `±1s`, atomic transfer |
| V05–V08 | AC02 | Canonical plate `AB1234`, invalid inputs, missing/ambiguous map/rate/source -> `INCOMPLETE_DATA` rollback, issued-cutoff freeze |
| V09–V11 | AC03 | Two-connection duplicate/stale version, RBAC/session/`BILLING_PERIOD_CREATE`, in-tx audit rollback |
| V12 | AC04 | Verified 0 vehicles vs `INCOMPLETE_DATA`, off-FX execution |
| V13–V15 | AC01–03 | Plate reuse/adjacency/future overlap (V13); versioned correction + two-key lock (V14); UUID same/changed retry after later version advance & display correction (V15) |
| V16 | AC01/03/04 | Publication-vs-registry race (both orders) across pre-activation/enabled/feature-disabled/empty-issued + unsafe-writer rejection |
| **V17** | AC01/02 | Exact activation (`2027-01`) & old-new replacement map (`[PHI_GUI_XE]`) |
| **V18** | AC02 | Conflicting/missing configuration -> `INCOMPLETE_DATA` whole-period rollback |
| **V19** | AC01/04 | Additive upgrade (`loai_thu` `ck_fee_kind`, `NoticeFormatter`, `DebtDAO`, `FinanceReportDAO`) & legacy read/arithmetic compatibility |
| **V20** | AC01/04 | Immutable invoice source snapshots & restricted M22-06 downgrade retaining compatible schema/readers/revisions/ledger/sources |
| *Eng-S1..S6* *(supplemental, all `NOT RUN`)* | *Eng* | *S1: audit redaction + deterministic F2 nonblocking commit-admission suite (held/delayed commit with FX heartbeat & `clear()` responsiveness, logout before vs after `admitCommit`, same-user relogin `g→g+1`, role/principal change, rollback on `DENIED`, and ambiguous-reply `UNKNOWN` fresh-connection recovery); S2: immutable `VehicleViewRow` replay (`AB-12.34/v0` after `AB12.34/v1`); S3: acyclic/unbranched/same-vehicle revision chain & cross-vehicle FK rejection; S4: dual-layer DB-privilege unsafe-writer negative test; S5: concurrent same-UUID `PENDING` wait/reread & fresh-connection `UNKNOWN` recovery; S6: `NoticeFormatter.describe` exhaustive switch compatibility.* |

---

## 7. Ownership Boundaries, Required ACKs & Remaining Blockers

- **Dev-1**: Shared API/Service; effective workbook DAO (`F107/G107`). Conditional Dev-2 DAO reassignment remains **inactive** pending explicit Lead capacity activation.
- **Dev-3**: Mock UI consuming `VehicleService` / `VehicleViewRow` / `VehicleIdentityRevision` / `VehicleTypeRevision` / `VehicleMembershipRevision` / `VehicleCorrectionReason` / `VehicleField`.
- **Required ACKs**: Focused Lead re-review of F1, F2, F4, F5 on this HEAD/tree; Lead/PO capacity & DAO ownership decision; Dev-3 UI port ACK; QA/PO V01–V20 + `Eng-S1..S6` ACK. Coding remains **BLOCKED**.
