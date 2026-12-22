# US-023 Technical Contract & Implementation Baseline (Design-Only — Rev 3)

- **Base `main` SHA**: `d59d353`
- **Referenced Proposal**: [PR #115](https://github.com/ngocdg103/it3180-SE02/pull/115) (`02accaed59338f7d9123f3af47b7255b8984caf3` / tree `e5169c13722398cad3331486ced84466ef721d97`, `docs/design/us023-api-contract-proposal.md`)
- **Approved Business Baseline**: `docs/design/us023-requirements-draft.md` (merged PR #111)
- **Status**: **DESIGN-ONLY TECHNICAL CONTRACT (REV 3)** — preserves design-level CLOSED F2 & F3 (`c490653`) and resolves remaining F1/replay/reconciliation/confirmation/pagination/cross-story items; no production code, no executable production migration, no navigation activation, no unauthorized merge, no `DONE` claim.

## 0. Rev-3 Finding-to-Resolution Matrix

*(F2 invoice length/collation and F3 composite FK/state invariants are design-level CLOSED and preserved verbatim.)*

| Item | Summary | Updated Sections | Concrete Resolution |
|---|---|---|---|
| **1 (F1 completion)** | `REPEATABLE READ` consistent read after `1062` cannot see newly committed winner | §4 | Explicitly requires current locking read `SELECT ... FROM utility_obligations WHERE provider_code = ? AND external_invoice_key = ? FOR UPDATE` after `1062` to retrieve the committed winner; added deterministic two-tx oracle (`NOT RUN`). |
| **2 (Immutable replay)** | UUID A replay after UUID B confirms full payment must return original `UNPAID` while new UUID C returns current `PAID` | §2, §3, §4 | Added `result_status` (`UNPAID`/`PAID`) and `result_version` (`0`/`1`) to `utility_mutation_requests` + `UtilityMutationReceipt` + `UtilityTxWork<T>`. Because `utility_obligations` entry fields are immutable, UUID A reconstructs its original `UNPAID/v0` result while UUID C returns current `PAID/v1` (minimal design, no event sourcing). |
| **3 (Pending reconciliation)** | Outcome table did not distinguish first-attempt rejection from pending-retry reconciliation | §4 | Separated first-attempt vs `pendingMutation != null` handling (aligned with US-022 PR #119 review `6464795836`): `UNKNOWN`, `SYSTEM_ERROR`, `AUDIT_ERROR`, `IDEMPOTENCY_PAYLOAD_MISMATCH` retain exact `(requestId, DTO)` with no Discard/new-mutation/household-change bypass. |
| **4 (Confirmation integrity)** | Cross-table `confirmed_amount == obligation.amount` and `PAID <=> 1 confirmation` under MySQL immediate constraints | §3, §4 | Enforced across DDL (`UNIQUE(obligation_id)`), triggers (`trg_ufc_match_obligation` on `BEFORE INSERT` + `EXISTS` check in `trg_uo_immutable_entry`), exact tx order (`lock obligation -> INSERT confirmation -> UPDATE PAID -> completeRequest -> audit -> admitCommit`), and fail-closed `INCOMPLETE_DATA` reads. |
| **5 (Pagination & Audit)** | Out-of-range empty page `totalCount` and exact audit metadata value types | §1, §5 | Single `REPEATABLE READ` snapshot returns actual `totalCount` on out-of-range empty pages (`totalCount > 0`, `items = []`, `hasNext = false`), distinct from verified empty (`totalCount = 0`) and `INCOMPLETE_DATA`. Enumerated exact 7 audit metadata keys & value types. |
| **6 (Cross-story)** | Household movement concurrency, US-015 PR #122 (`7c02f3f`), US-022 F1 (`045d1d3`) | §5 | Locks `households(ma_ho) FOR UPDATE` for immutable `entry_apartment_code` snapshot; preserves O(1) `SessionContext.admitCommit` + `lifecycleEpoch` (US-022 F1 Lead CLOSED) and US-015 PR #122 compatibility (engineering APPROVE + QA 22/22 PASS; PO acceptance pending). |

---

## 1. Resolution of `U-Q1` through `U-Q6` (Against PR #115 Proposal)

| Question | Disposition | Technical Reasoning & Required Refinement |
|---|---|---|
| **U-Q1** (`UtilityService`) | **ACCEPT WITH CHANGES** | Accept `listByProviderPeriodHousehold`, `getObligation`, `recordObligation`, `confirmFullReceipt`. Add explicit DAO ports (`UtilityRepository`, `UtilityTx`, `UtilityTxHooks`) with `BooleanSupplier admitCommit` (reusing US-022 F2 nonblocking commit-admission pattern) so Dev-1 (DAO/DDL) and Dev-2 (Service) have exact non-overlapping boundaries. |
| **U-Q2** (`UtilityProvider`) | **ACCEPT** | Closed synthetic enum `PWR_DEMO`, `WATER_DEMO`, `NET_DEMO` (exact ASCII code `<= 20`, no aliases, no case coercion, no auto-insert). Unknown/null/corrupted values fail closed (`VALIDATION_ERROR` / `INCOMPLETE_DATA`, `field = PROVIDER`). |
| **U-Q3** (`UtilityResult`) | **ACCEPT WITH CHANGES** | Accept `Status`, `ConflictReason`, `UtilityField`, and definitive vs ambiguous classification. Explicitly preserve that `SYSTEM_ERROR` while `pendingMutation != null` is **ambiguous** (never proof of rollback) and keep `PAYLOAD_MISMATCH` (same business key, different payload) distinct from `IDEMPOTENCY_PAYLOAD_MISMATCH` (same `requestId`, different payload). |
| **U-Q4** (Immutable DTOs) | **ACCEPT** | Accept `UtilityObligationView`, `UtilityFullConfirmation`, `UtilityRecordRequest`, `UtilityConfirmFullRequest`. `externalInvoiceNumber` trims surrounding Unicode whitespace only, validates **1–50 Unicode code points** (`codePointCount`, distinct from UTF-16 `length()`), preserves case/internal spaces/leading zeros (`utf8mb4_0900_bin` `NO PAD`); `amount` is positive whole-VND `DECIMAL(19,2)`; `entryApartmentCode` is an immutable entry-time snapshot. |
| **U-Q5** (Filter/Order/Page) | **ACCEPT** | Accept `UtilityFilter` (`page >= 0`, `pageSize 1..100`, default `50`) and `UtilityPage<T>`. Deterministic ordering: `period DESC, provider_code ASC, external_invoice_key ASC, obligation_id ASC`. Verified empty returns `SUCCESS` with `totalCount = 0`; missing schema/source returns `INCOMPLETE_DATA`. |
| **U-Q6** (RBAC/Audit/Session) | **ACCEPT WITH CHANGES** | Accept `Permission.UTILITY_VIEW` (`ACCOUNTANT`/`ADMIN`), `UTILITY_OBLIGATION_CREATE` & `UTILITY_FULL_CONFIRM` (`ACCOUNTANT` only), `AuditAction.UTILITY_{OBLIGATION_CREATE,FULL_CONFIRM}`, and 7 safe metadata keys (`request_id`, `obligation_id`, `confirmation_id`, `provider_code`, `period`, `amount_scale2`, `actor_user_id`). Add mandatory `append_desktop_audit` upgrade (`DROP PROCEDURE IF EXISTS`), `SessionAuditTrail.PLAIN` allowlist sync, and O(1) `SessionContext.admitCommit(sessionId, actor, Role.ACCOUNTANT)`. Do **not** treat the US-015 corrective candidate as independently approved until Lead publishes its disposition. |

---

## 2. Shared Java Interfaces & DAO Ports (Design-Only)

```java
// Service port (com.bluemoon.services) — zero JavaFX/JDBC imports
public interface UtilityService {
    UtilityResult<UtilityPage<UtilityObligationView>> listByProviderPeriodHousehold(UtilityFilter filter);
    UtilityResult<UtilityObligationView> getObligation(long obligationId);
    UtilityResult<UtilityObligationView> recordObligation(UtilityRecordRequest request);
    UtilityResult<UtilityObligationView> confirmFullReceipt(UtilityConfirmFullRequest request);
}

// DAO ports (com.bluemoon.dao)
public interface UtilityTx {
    Optional<UtilityMutationReceipt> claimOrLoadRequest(UUID requestId, String actionKind, long actorUserId,
                                                        int payloadVersion, String payloadSha256) throws SQLException;
    void completeRequest(UUID requestId, long obligationId, Long confirmationId,
                         UtilityStatus resultStatus, long resultVersion) throws SQLException;
    Optional<String> lockHouseholdApartmentSnapshot(String maHo) throws SQLException;
    Optional<UtilityObligationView> findByBusinessKeyForUpdate(UtilityProvider provider, String externalInvoiceKey) throws SQLException;
    Optional<UtilityObligationView> findByIdForUpdate(long obligationId) throws SQLException;
    UtilityObligationView insertObligation(UtilityProvider provider, String externalInvoiceKey, String maHo,
                                           String entryApartmentCode, String period, BigDecimal amount,
                                           long createdBy, Instant createdAt) throws SQLException;
    UtilityObligationView insertFullConfirmation(long obligationId, long expectedVersion, BigDecimal confirmedAmount,
                                                 long confirmedBy, Instant confirmedAt) throws SQLException;
    /** Reconstructs exact original result using immutable entry fields + receipt.resultStatus/resultVersion/confirmationId. */
    UtilityObligationView loadImmutableResult(UtilityMutationReceipt receipt) throws SQLException;
    Connection connection();
    void rollbackOnly();
}

@FunctionalInterface public interface UtilityTxWork<T> { T execute(UtilityTx tx) throws SQLException; }

public record UtilityMutationReceipt(
        UUID requestId, String actionKind, long actorUserId, int payloadVersion, String payloadSha256,
        String state, Long obligationId, Long confirmationId, UtilityStatus resultStatus, Long resultVersion) { }

public interface UtilityRepository {
    <T> T inTransaction(UtilityTxWork<T> work, BooleanSupplier admitCommit) throws SQLException;
    UtilityPage<UtilityObligationView> search(UtilityFilter filter) throws SQLException;
    Optional<UtilityObligationView> findById(long obligationId) throws SQLException;
}

public interface UtilityTxHooks {
    UtilityTxHooks NOOP = new UtilityTxHooks() { };
    default void afterPendingClaim() { }
    default void beforeAdmitCommit() { }
    default void afterAdmitCommitBeforeCommit() { }
}
```

---

## 3. Additive DDL & Restricted Desktop Grants (`database/migrations/us023_utilities.sql`, Design-Only)

```sql
CREATE TABLE IF NOT EXISTS utility_obligations (
    obligation_id        BIGINT AUTO_INCREMENT PRIMARY KEY,
    provider_code        ENUM('PWR_DEMO','WATER_DEMO','NET_DEMO') NOT NULL,
    external_invoice_key VARCHAR(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    ma_ho                VARCHAR(20) NOT NULL,
    entry_apartment_code VARCHAR(10) NOT NULL,
    period               CHAR(7) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    amount               DECIMAL(19,2) NOT NULL,
    status               ENUM('UNPAID','PAID') NOT NULL DEFAULT 'UNPAID',
    version              BIGINT NOT NULL DEFAULT 0,
    created_by           BIGINT NOT NULL,
    created_at           DATETIME(6) NOT NULL,
    CONSTRAINT uq_uo_provider_invoice UNIQUE (provider_code, external_invoice_key),
    CONSTRAINT ck_uo_period CHECK (REGEXP_LIKE(period, '^[0-9]{4}-(0[1-9]|1[0-2])$', 'c')),
    CONSTRAINT ck_uo_amount CHECK (amount > 0 AND amount = ROUND(amount, 0)),
    CONSTRAINT ck_uo_invoice_len CHECK (CHAR_LENGTH(external_invoice_key) BETWEEN 1 AND 50),
    CONSTRAINT fk_uo_household FOREIGN KEY (ma_ho) REFERENCES households (ma_ho) ON UPDATE RESTRICT ON DELETE RESTRICT,
    INDEX idx_uo_filter_order (period DESC, provider_code ASC, external_invoice_key ASC, obligation_id ASC),
    INDEX idx_uo_household_status (ma_ho, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS utility_full_confirmations (
    confirmation_id      BIGINT AUTO_INCREMENT PRIMARY KEY,
    obligation_id        BIGINT NOT NULL,
    confirmed_amount     DECIMAL(19,2) NOT NULL,
    confirmed_by         BIGINT NOT NULL,
    confirmed_at         DATETIME(6) NOT NULL,
    CONSTRAINT uq_ufc_obligation UNIQUE (obligation_id),
    CONSTRAINT uq_ufc_conf_obl UNIQUE (confirmation_id, obligation_id),
    CONSTRAINT ck_ufc_amount CHECK (confirmed_amount > 0 AND confirmed_amount = ROUND(confirmed_amount, 0)),
    CONSTRAINT fk_ufc_obligation FOREIGN KEY (obligation_id)
        REFERENCES utility_obligations (obligation_id) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS utility_mutation_requests (
    request_id           CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    action_kind          ENUM('RECORD_OBLIGATION','CONFIRM_FULL') NOT NULL,
    actor_user_id        BIGINT NOT NULL,
    payload_version      INT NOT NULL DEFAULT 1,
    payload_sha256       CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    state                ENUM('PENDING','COMPLETED') NOT NULL,
    obligation_id        BIGINT NULL,
    confirmation_id      BIGINT NULL,
    result_status        ENUM('UNPAID','PAID') NULL,
    result_version       BIGINT NULL,
    created_at           DATETIME(6) NOT NULL,
    completed_at         DATETIME(6) NULL,
    CONSTRAINT ck_umr_state_invariants CHECK (
        (state = 'PENDING' AND obligation_id IS NULL AND confirmation_id IS NULL AND result_status IS NULL AND result_version IS NULL AND completed_at IS NULL)
        OR (state = 'COMPLETED' AND completed_at IS NOT NULL AND obligation_id IS NOT NULL AND result_status IS NOT NULL AND result_version IS NOT NULL
            AND ((action_kind = 'RECORD_OBLIGATION' AND confirmation_id IS NULL AND result_status = 'UNPAID' AND result_version = 0)
                 OR (action_kind = 'CONFIRM_FULL' AND confirmation_id IS NOT NULL AND result_status = 'PAID' AND result_version >= 1)))
    ),
    CONSTRAINT fk_umr_obligation FOREIGN KEY (obligation_id)
        REFERENCES utility_obligations (obligation_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_umr_conf_obl FOREIGN KEY (confirmation_id, obligation_id)
        REFERENCES utility_full_confirmations (confirmation_id, obligation_id) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

- **Protective Database Controls & Full Confirmation Integrity (MySQL Immediate Enforcement)**:
  - Byte-exact (`CAST(NEW.col AS BINARY) <=> CAST(OLD.col AS BINARY)`) triggers:
    - `trg_ufc_match_obligation` (`BEFORE INSERT ON utility_full_confirmations`): verifies parent `utility_obligations` row has `status = 'UNPAID'` and `NEW.confirmed_amount = obligation.amount` (rejects mismatch or double-confirm via `SIGNAL SQLSTATE '45000'`).
    - `trg_uo_immutable_entry` (`BEFORE UPDATE ON utility_obligations`): forbids mutating `provider_code`, `external_invoice_key`, `ma_ho`, `entry_apartment_code`, `period`, `amount`, `created_by`, `created_at`; allows ONLY `UNPAID -> PAID` with `version = OLD.version + 1` **and** `EXISTS (SELECT 1 FROM utility_full_confirmations WHERE obligation_id = NEW.obligation_id)`.
    - `trg_ufc_immutable_update`: forbids ALL `UPDATE` on `utility_full_confirmations`.
    - `trg_umr_immutable_completed`: forbids mutating `action_kind`, `actor_user_id`, `payload_version`, `payload_sha256`, or any `COMPLETED` row.
  - **Transaction order for `confirmFullReceipt`**: lock `utility_obligations FOR UPDATE` -> `INSERT utility_full_confirmations` -> `UPDATE utility_obligations SET status='PAID', version=version+1` -> `completeRequest` -> `AuditLogDAO.insert` -> `admitCommit` -> `commit()`. Any read observing `PAID` without confirmation or `UNPAID` with confirmation fails closed with `INCOMPLETE_DATA`.
  - **Restricted Desktop Grants (`desktop-grants.json` & `provision.py`)**: Column-scoped `SELECT`/`INSERT` + minimal `UPDATE(status, version)` on `utility_obligations` and `UPDATE(state, obligation_id, confirmation_id, completed_at)` on `utility_mutation_requests`; zero `DELETE`; `append_desktop_audit` upgraded via `DROP PROCEDURE IF EXISTS` to allow `UTILITY_OBLIGATION_CREATE` & `UTILITY_FULL_CONFIRM`; all 3 triggers added to `provision.py` mandatory trigger inventory (preserving PR #98 invariants).

---

## 4. Idempotency, Concurrency & Definitive vs Ambiguous Outcome Matrix

- **Distinct keys**: `UUID requestId` identifies the caller's submission; `(provider_code, external_invoice_key)` is the business key (`utf8mb4_0900_bin` `NO PAD`, 1–50 Unicode code points, case-sensitive, leading zeros & internal spaces preserved).
- **Canonical payload comparison fields (`recordObligation`)**: `(provider, externalInvoiceKey, maHo, period, amount)` — does **not** compare `entryApartmentCode` against current household apartment (original immutable `entryApartmentCode` is always preserved).
- **Lock ordering**:
  - `recordObligation`: `utility_mutation_requests(request_id)` -> `utility_obligations(provider_code, external_invoice_key)` -> `households(ma_ho)` (capturing `entry_apartment_code` snapshot).
  - `confirmFullReceipt`: `utility_mutation_requests(request_id)` -> `utility_obligations(obligation_id, FOR UPDATE)`.

| # | Scenario | Classification | Exact Outcome (Aligned to PR #111 `U03`/`U13`/`U15`/`C04`) |
|---|---|---|---|
| 1 | Same `requestId` + identical payload (`COMPLETED`) | **Definitive** | `SUCCESS`: reconstruct exact original `UtilityObligationView` from immutable entry fields + `receipt.resultStatus/resultVersion/confirmationId` (UUID A replays original `UNPAID/v0` even after UUID B confirms `PAID/v1`). |
| 2 | Same `requestId` + different payload / action | **Definitive** *(first)* / **Retain pending** *(retry)* | `CONFLICT / IDEMPOTENCY_PAYLOAD_MISMATCH` (`rollbackOnly`). When `pendingMutation != null`, do NOT clear pending state. |
| 3 | Different `requestId` (UUID C) + identical business key + identical canonical payload (`recordObligation`) | **Definitive** | **`SUCCESS`**: return **current** committed `UtilityObligationView` (preserving `UNPAID` or `PAID` state and original immutable `entryApartmentCode`; zero new obligation/confirmation/financial tx; zero duplicate `UTILITY_OBLIGATION_CREATE` audit row; marks UUID C `COMPLETED`). |
| 4 | Same business key + different canonical payload (`amount`, `maHo`, `period`) | **Definitive** | `CONFLICT / PAYLOAD_MISMATCH` (`rollbackOnly`). |
| 5 | Concurrent `recordObligation` on same business key (`1062` under `REPEATABLE READ`) | **Definitive** | First commits `SUCCESS` (writes obligation + audit); second hits `uq_uo_provider_invoice` (`1062`) and **MUST execute current locking read `SELECT ... FOR UPDATE`** (never an ordinary consistent read) to retrieve the committed winner: returns **`SUCCESS`** if canonical payload matches (zero duplicate obligation/audit) or **`CONFLICT / PAYLOAD_MISMATCH`** if payload differs. |
| 6 | Concurrent `confirmFullReceipt` on same obligation | **Definitive** | First commits `SUCCESS` (`UNPAID -> PAID` + `uq_ufc_obligation`); second sees `PAID` / `STALE_VERSION` -> `CONFLICT / ALREADY_CONFIRMED` (zero duplicate confirmations possible). |
| 7 | Commit `UNKNOWN` (timeout/dropped reply) or `SYSTEM_ERROR` / `AUDIT_ERROR` while `pendingMutation != null` | **Ambiguous** | **Retain** exact `(UUID requestId, immutable DTO)`; lock filters/mutations/household-change; no Discard button. Reconcile on fresh connection (if original tx rolled back, retry executes and commits once). |
| 8 | Audit insertion failure (`SQLException`) on first attempt | **Definitive** *(first)* | `AUDIT_ERROR` + `rollbackOnly()` — obligation, confirmation, and idempotency ledger roll back atomically. |

---

## 5. Session Safety, Integration Boundaries & Implementation Milestones

- **Pagination & Audit Contract**:
  - Single `REPEATABLE READ` snapshot returns `totalCount` + page slice: verified empty (`totalCount == 0`, `items = []`), out-of-range empty (`totalCount > 0`, `items = []`, `hasNext = false`, preserving actual `totalCount`), and `INCOMPLETE_DATA` (missing schema/provider or inconsistent `PAID`/confirmation row).
  - Exact 7 permitted audit metadata keys & value types: `request_id` (UUID string), `obligation_id` (long), `confirmation_id` (long, nullable on create), `provider_code` (enum string), `period` (`YYYY-MM` string), `amount_scale2` (string `DECIMAL(19,2)`), `actor_user_id` (long). Any allowlist expansion requires explicit review/authorization; zero raw external invoice identifiers, PII, or free text.
- **Session, Authorization & Cross-Story Compatibility**:
  - `ACCOUNTANT` read/write; `ADMIN` read-only; `RESIDENT`/unauthenticated denied before DB/audit I/O.
  - Household movement vs `recordObligation`: locks `households(ma_ho) FOR UPDATE` to capture immutable `entry_apartment_code` snapshot; later moves never mutate `entry_apartment_code`.
  - Compatible with US-015 PR #122 (`7c02f3f`, engineering APPROVE + QA 22/22 PASS; final PO acceptance pending) and US-022 F1 lifecycle epoch (`045d1d3`, Lead CLOSED): O(1) `SessionContext.admitCommit(sessionId, actor, Role.ACCOUNTANT)`, zero JDBC/network/listener I/O under `SessionContext.class` or `AuthService.AUTH_LOCK`.
- **Integration Boundaries**:
  - Synthetic providers only (`PWR_DEMO`, `WATER_DEMO`, `NET_DEMO`); manual entry + separate full confirmation; no partial payment, overpayment, refund, cancellation, real provider API, or bank settlement.
  - Zero coupling to `billing_periods`/`invoices`/`invoice_lines`, `phieu_thu`, or US-016 `FinancialReportController` (no US-016 reporting changes).
  - *Isolated implementation dependencies*: merged PR #111 + approved technical contract + US-022 F2 `SessionContext.admitCommit` & `provision.py` delimiter-aware parser.
  - *Final integrated acceptance dependencies*: US-017 and US-022 completion on `main`.
- **Ownership & Milestones** *(all `U01–U20`, `UI-U01–UI-U12` & deterministic F2/F3 oracles remain `NOT RUN`)*:
  - **Deterministic F2/F3 Test Oracles (`NOT RUN`)**:
    - *F2*: 1, 50, and 51 Unicode code points; supplementary Unicode characters (2 UTF-16 code units = 1 code point); case-only (`000Ab-01` vs `000ab-01`); leading-zero (`0001` vs `01`); outer Unicode whitespace normalization; internal spaces; byte-exact immutability (live MySQL 8.0.46 / 8.4.0 compatibility NOT claimed until verified).
    - *F3*: Cross-obligation `(confirmation_id_B, obligation_id_A)` rejected by `fk_umr_conf_obl`; invalid `PENDING` with non-null IDs or `COMPLETED` `CONFIRM_FULL` with null `confirmation_id` rejected by `ck_umr_state_invariants`.
  - **Dev-1 (DAO / DDL / Shared Enums)**: M1 shared API/DTOs/enums (`Permission`/`AuditAction`), M2 `us023_utilities.sql` + `desktop-grants.json` + `provision.py` + `UtilityDAO` + MySQL 8 ITs.
  - **Dev-2 (Service)**: M3 `UtilityServiceImpl` + deterministic concurrency/rollback/session tests.
  - **Dev-3 (UI)**: M4 `UtilityController`/mock UI against `UtilityService` (no navigation activation).
- **Decisions Requiring Owner Approval**:
  1. **Lead**: Approve `UtilityRepository`/`UtilityTx` ports, DDL triggers, and 8-scenario idempotency matrix.
  2. **PO / QA**: Confirm `UtilityFilter` default/max `pageSize` (`50`/`100`) and synthetic fixtures (`PWR_DEMO`/`WATER_DEMO`/`NET_DEMO`, `000Ab-01`, `250000.00`).
  3. **Dev-3**: Confirm `U-Q1..U-Q6` dispositions match PR #115 UI design.
