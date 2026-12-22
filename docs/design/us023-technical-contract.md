# US-023 Technical Contract & Implementation Baseline (Design-Only — Rev 2)

- **Base `main` SHA**: `d59d353`
- **Referenced Proposal**: [PR #115](https://github.com/ngocdg103/it3180-SE02/pull/115) (`02accaed59338f7d9123f3af47b7255b8984caf3` / tree `e5169c13722398cad3331486ced84466ef721d97`, `docs/design/us023-api-contract-proposal.md`)
- **Approved Business Baseline**: `docs/design/us023-requirements-draft.md` (merged PR #111)
- **Status**: **DESIGN-ONLY TECHNICAL CONTRACT (CORRECTIVE DELTA)** — resolves Dev-3 (`@bbnahihi`) review findings F1–F3 on PR #124; no production code, no executable production migration, no navigation activation, no unauthorized merge, no `DONE` claim.

## 0. Dev-3 Review Finding-to-Resolution Matrix (`9ec401d`)

| Finding | Severity | Summary | Updated Sections | Concrete Resolution |
|---|---|---|---|---|
| **F1** | **P1** | §4 rows 3 & 5 returned `CONFLICT` instead of `SUCCESS` for different `requestId` + identical business key + identical canonical payload | §4, §5 | Aligned with PR #111 (`U03`, `U13`, `U15`, `C04`): different `requestId` + identical business key + identical canonical payload (`provider`, `externalInvoiceKey`, `maHo`, `period`, `amount`) returns `SUCCESS` with existing committed `UtilityObligationView` (preserving `UNPAID`/`PAID` state and original immutable `entryApartmentCode`, zero duplicate obligation/confirmation/audit); same business key + different payload returns `CONFLICT / PAYLOAD_MISMATCH`; concurrent identical `recordObligation` re-reads on `1062` and returns `SUCCESS` if payload matches. |
| **F2** | **P2** | Inconsistent `VARCHAR(64)` / `1–64` invoice key length & `utf8mb4_bin` (`PAD SPACE`) collation | §1, §3, §5 | Aligned all layers (Java `codePointCount`, DTO, DDL, CHECK, DAO, UI, tests) to **1–50 Unicode code points** (explicitly distinct from UTF-16 code units). Upgraded DDL to `VARCHAR(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin` (`NO PAD`) + `CHECK (CHAR_LENGTH(external_invoice_key) BETWEEN 1 AND 50)`. Added deterministic boundary/Unicode/case/leading-zero/space test oracles (`NOT RUN`). |
| **F3** | **P2** | Single-column `fk_umr_confirmation` allowed cross-obligation confirmation references and unchecked nullable `PENDING`/`COMPLETED` states | §3, §5 | Added `UNIQUE (confirmation_id, obligation_id)` on `utility_full_confirmations`, composite FK `(confirmation_id, obligation_id)` on `utility_mutation_requests`, and state-dependent `CHECK` (`ck_umr_state_invariants`) enforcing exact nullability for `PENDING` vs `COMPLETED` (`RECORD_OBLIGATION` vs `CONFIRM_FULL`). Added negative test oracles (`NOT RUN`). |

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
    void completeRequest(UUID requestId, long obligationId, Long confirmationId) throws SQLException;
    Optional<String> lockHouseholdApartmentSnapshot(String maHo) throws SQLException;
    Optional<UtilityObligationView> findByBusinessKeyForUpdate(UtilityProvider provider, String externalInvoiceKey) throws SQLException;
    Optional<UtilityObligationView> findByIdForUpdate(long obligationId) throws SQLException;
    UtilityObligationView insertObligation(UtilityProvider provider, String externalInvoiceKey, String maHo,
                                           String entryApartmentCode, String period, BigDecimal amount,
                                           long createdBy, Instant createdAt) throws SQLException;
    UtilityObligationView insertFullConfirmation(long obligationId, long expectedVersion, BigDecimal confirmedAmount,
                                                 long confirmedBy, Instant confirmedAt) throws SQLException;
    UtilityObligationView loadImmutableResult(UtilityMutationReceipt receipt) throws SQLException;
    Connection connection();
    void rollbackOnly();
}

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
    created_at           DATETIME(6) NOT NULL,
    completed_at         DATETIME(6) NULL,
    CONSTRAINT ck_umr_state_invariants CHECK (
        (state = 'PENDING' AND obligation_id IS NULL AND confirmation_id IS NULL AND completed_at IS NULL)
        OR (state = 'COMPLETED' AND completed_at IS NOT NULL AND obligation_id IS NOT NULL
            AND ((action_kind = 'RECORD_OBLIGATION' AND confirmation_id IS NULL)
                 OR (action_kind = 'CONFIRM_FULL' AND confirmation_id IS NOT NULL)))
    ),
    CONSTRAINT fk_umr_obligation FOREIGN KEY (obligation_id)
        REFERENCES utility_obligations (obligation_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_umr_conf_obl FOREIGN KEY (confirmation_id, obligation_id)
        REFERENCES utility_full_confirmations (confirmation_id, obligation_id) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

- **Protective Database Controls**:
  - Byte-exact (`CAST(NEW.col AS BINARY) <=> CAST(OLD.col AS BINARY)`) `BEFORE UPDATE` triggers:
    - `trg_uo_immutable_entry`: forbids mutating `provider_code`, `external_invoice_key`, `ma_ho`, `entry_apartment_code`, `period`, `amount`, `created_by`, `created_at`; allows ONLY `UNPAID -> PAID` with `version = OLD.version + 1`.
    - `trg_ufc_immutable_update`: forbids ALL `UPDATE` on `utility_full_confirmations`.
    - `trg_umr_immutable_completed`: forbids mutating `action_kind`, `actor_user_id`, `payload_version`, `payload_sha256`, or any `COMPLETED` row.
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
| 1 | Same `requestId` + identical payload (`COMPLETED`) | **Definitive** | `SUCCESS`: replay exact committed `UtilityObligationView` (checked before stale-version checks; preserves current `UNPAID`/`PAID` & original `entryApartmentCode`). |
| 2 | Same `requestId` + different payload / action | **Definitive** | `CONFLICT / IDEMPOTENCY_PAYLOAD_MISMATCH` (`rollbackOnly`). |
| 3 | Different `requestId` + identical business key + identical canonical payload (`recordObligation`) | **Definitive** | **`SUCCESS`**: return existing committed `UtilityObligationView` (preserving `UNPAID` or `PAID` state and original immutable `entryApartmentCode`; zero new obligation/confirmation/financial tx; zero duplicate `UTILITY_OBLIGATION_CREATE` audit row; marks this `requestId` `COMPLETED` pointing to existing `obligation_id`). |
| 4 | Same business key + different canonical payload (`amount`, `maHo`, `period`) | **Definitive** | `CONFLICT / PAYLOAD_MISMATCH` (`rollbackOnly`). |
| 5 | Concurrent `recordObligation` on same business key | **Definitive** | First commits `SUCCESS` (writes obligation + audit); second hits `uq_uo_provider_invoice` (`1062`), re-reads committed row: returns **`SUCCESS`** with existing committed view if canonical payload matches (zero duplicate obligation/audit), or **`CONFLICT / PAYLOAD_MISMATCH`** if payload differs. |
| 6 | Concurrent `confirmFullReceipt` on same obligation | **Definitive** | First commits `SUCCESS` (`UNPAID -> PAID` + `uq_ufc_obligation`); second sees `PAID` / `STALE_VERSION` -> `CONFLICT / ALREADY_CONFIRMED` (zero duplicate confirmations possible). |
| 7 | Commit `UNKNOWN` (timeout/dropped reply) or `SYSTEM_ERROR` while pending | **Ambiguous** | Retain exact `(UUID requestId, DTO)` and reconcile on fresh connection; non-`UNKNOWN` `SYSTEM_ERROR` does NOT prove rollback. |
| 8 | Audit insertion failure (`SQLException`) | **Definitive** | `AUDIT_ERROR` + `rollbackOnly()` — obligation, confirmation, and idempotency ledger roll back atomically. |

---

## 5. Session Safety, Integration Boundaries & Implementation Milestones

- **Session & Authorization**: `ACCOUNTANT` read/write; `ADMIN` read-only; `RESIDENT`/unauthenticated denied before DB/audit I/O. Captures coherent `(actor, sessionId)` in `SessionContext`; linearizes commit via O(1) `SessionContext.admitCommit(sessionId, actor, Role.ACCOUNTANT)` with zero JDBC/network/listener I/O under `SessionContext.class` or `AuthService.AUTH_LOCK`.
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
