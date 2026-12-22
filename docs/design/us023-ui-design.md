# US-023 JavaFX UI Design & Implementation Readiness (Design-Only)

- **Status**: **DESIGN & TEST-READINESS COMPLETE — UNCOMMITTED & BLOCKED FOR CODING**
- **Verified Baseline**:
  - **PR #111**: `MERGED` into `main` at `977dac188b5daac0011fff4a91ec26fdc8f64dbe` (`docs/design/us023-requirements-draft.md` unchanged on `origin/main` `d59d35354ab067314205401abb5818b947eb3fd2`; covers U23-01..08, C01..09, AC01..04, U01..U20).
  - **PR #114** (PO package): `OPEN` on `codex/po-parallel-acceptance-fixtures` at HEAD `756a2dc786c768ff0c1e6c3404be5c1d73b7b0f2` (`mergeCommit: null`; covers US-017/US-022/US-013/US-021 only, no US-023 entries yet).
- **Scope Restrictions**:
  - Manual single-invoice entry and separate full-payment confirmation only.
  - **Excluded**: partial payment, overpayment, refund, cancellation, batch/file import, bank integration, external settlement, or mixing with residential fee billing (`BillingController`), internal receipts (`ReceiptModule` / `phieu_thu`), or US-016 reporting (`FinancialReportController`).
  - No production code, no executable migration, no `ProductionModules` activation, no unauthorized merge, no `DONE` claim.

---

## 1. Reusable JavaFX Infrastructure & Engineering Guardrails

1. **Module Shell (`DashboardModule` & `ModuleRegistration`)**:
   - `UtilityModule implements DashboardModule` exposing `Parent view()`, `ObservableBooleanValue busyProperty()`, `void close()`.
   - `ProductionModules.create(...)` is **not** edited; registration (`Permission.UTILITY_VIEW`) remains deferred until integrated acceptance and Lead approval.
2. **Off-FX Execution & Task Accounting**:
   - Assert `Platform.isFxApplicationThread()` at construction (`AgencyReportController` / `VehicleController` pattern).
   - Run all service calls off-FX via `javafx.concurrent.Task` on a daemon worker; bind `busyProperty()` (`ReadOnlyBooleanWrapper`) to `ProgressIndicator` and control disablement.
   - Only call `setBusy(false)` in read-task callbacks when `activeReadTask == task` (prevents a cancelled older read task from prematurely clearing `busy` while a newer read task is running).
3. **Original-Session Binding & Stale Callback Suppression**:
   - Capture `boundAccount` and positive `boundSessionId = SessionContext.sessionIdFor(live)` at construction; reject `null` principal or `boundSessionId <= 0L` with **zero** service calls (no null-principal bypass).
   - Subscribe via `SessionContext.addListener(...)` and verify `SessionContext.currentAccountForSession(boundSessionId)` matches `userId`, `username`, and `role` on every callback.
   - Increment `viewGeneration` on filter change, reset, session invalidation, and `close()`. On logout, role change, or same-user relogin: set `closed = true`, clear `PendingUtilityMutation`, table, and form inputs, disable controls, unsubscribe, and suppress any late callback.

---

## 2. Field Validation, List/Detail Separation & UI State Transitions

### 2.1 Field-by-Field Client Validation (Before Service Dispatch)

| Field | Control | Client Validation Rule | Canonical Form / Behavior |
|---|---|---|---|
| `providerCode` | Non-editable `ComboBox` | Required; exact synthetic allowlist `PWR_DEMO`, `WATER_DEMO`, `NET_DEMO` | No aliases, no lowercase coercion, no free text |
| `externalInvoiceNumber` | `TextField` | Deterministic trim of surrounding Unicode whitespace/space separators (`Character.isWhitespace` / `Character.isSpaceChar`); reject internal control chars; `1..50` Unicode code points | Preserves case, internal whitespace, and leading zeros (`" 000Ab-01 "` → `"000Ab-01"`, distinct from `"000ab-01"` and `"Ab-01"`) |
| `maHo` | `TextField` / selector | Required non-blank, `<= 20` chars | Service derives immutable `entryApartmentCode`; UI never supplies apartment |
| `period` | `TextField` | Strict `YYYY-MM` (4-digit year, month `01..12`) | No silent fallback or payment-date inference |
| `amount` (Register) | `TextField` | Exact decimal text parsed via `BigDecimal` (never `double`); mathematically whole (`stripTrailingZeros().scale() <= 0`); range `1..99999999999999999` (max 17 integer digits, `DECIMAL(19,2)`); reject scientific notation, `0`, negatives, nonzero fractions | Canonicalized via `setScale(2, RoundingMode.UNNECESSARY)` (`250000` & `250000.00` → `250000.00`) |
| `fullAmount` (Confirm) | Read-only `Label` | Non-editable; bound verbatim to selected `UNPAID` obligation's immutable `amount` | Eliminates partial/excess input at UI; Service independently rejects mismatch |

### 2.2 Obligation List & Separate Attestation Detail Panel
- **Filter Bar**: `providerFilterBox` (`Tất cả`, `PWR_DEMO`, `WATER_DEMO`, `NET_DEMO`), `periodFilterField` (optional `YYYY-MM`), `householdFilterField` (optional `maHo <= 20`), `statusFilterBox` (`Tất cả`, `UNPAID`, `PAID`), `refreshButton`, `clearFilterButton`, `progressIndicator`.
- **TableView (`TableView<UtilityObligationView>`)**: `obligationId`, `providerCode`, `externalInvoiceNumber`, `maHo`, `entryApartmentCode` (immutable snapshot), `period`, `amount` (scale 2), `status` (`UNPAID` = `"Chưa xác nhận thu"`, `PAID` = `"Đã xác nhận thu đủ"`), `version`.
- **Detail Panel** (strictly separating obligation from receipt):
  - *Nghĩa vụ thu hộ*: obligation fields + `createdAt`, `createdBy`.
  - *Xác nhận thu đủ (tách biệt)*: when `UNPAID`, `"Chưa có xác nhận thu (nghĩa vụ chưa thu)."`; when `PAID`, `confirmationId`, `fullAmount`, `confirmedAt`, `confirmedBy`, `requestUUID` (*"Thời điểm xác nhận trên ứng dụng — không phải chứng từ thanh toán ngân hàng"*).

### 2.3 UI State Transitions

| State | Trigger | Next State / Effect |
|---|---|---|
| `UNAUTHORIZED` | `live == null`, `sessionId <= 0`, or role not in `{ACCOUNTANT, ADMIN}` | Controls disabled at construction; 0 service calls |
| `IDLE` | Authorized construction | Filters enabled; `Register` enabled (`ACCOUNTANT` only); `Confirm Full` disabled |
| `LOADING_LIST` | `refreshButton` clicked | `busy = true`; `viewGeneration++`; cancels prior read `Task` |
| `READY` / `EMPTY_VERIFIED` | List returns `SUCCESS` (`rows` non-empty / empty) | Renders rows (or `"Không có nghĩa vụ thu hộ phù hợp."`); clears selection on reload |
| `LOAD_ERROR` | List returns `INCOMPLETE_DATA` / `VALIDATION_ERROR` / `SYSTEM_ERROR` | Clears table (never shows fake `0`); safe error message |
| `MUTATING` | Confirmed `Register` / `Confirm Full` / `Retry Pending` | `busy = true`; filters & action buttons disabled |
| `POST_MUTATION_REFRESH` | Authoritative, well-formed mutation `SUCCESS` matching pending target/key | Clears `PendingUtilityMutation` & selection; **always** reloads active list filter so `UNPAID → PAID` and `entryApartmentCode` reflect authoritative server state |
| `TERMINAL_ERROR` | **First-attempt only** (`pendingMutation == null`) with **authoritatively guaranteed non-commit or rollback** (pre-admission `VALIDATION_ERROR`, `NOT_FOUND`, `CONFLICT`, `INCOMPLETE_DATA`; or `AUDIT_ERROR`/`SYSTEM_ERROR` **only** when the backend contract explicitly guarantees rollback/non-commit) | Keeps `PendingUtilityMutation` empty; clears selection on `STALE_VERSION` / `ALREADY_CONFIRMED`; displays safe error message |
| `UNKNOWN_PENDING` | Any **ambiguous** outcome on the **first attempt** (incl. `UNKNOWN`, `SYSTEM_ERROR`/`AUDIT_ERROR` **without** proven rollback/non-commit guarantee, missing/`null`/malformed/unrelated `SUCCESS`, or unexpected non-`AccessDeniedException`) **or** any unresolved retry while `pendingMutation != null` (`UNKNOWN`, `SYSTEM_ERROR`, `AUDIT_ERROR`, `IDEMPOTENCY_PAYLOAD_MISMATCH`, non-authoritative `CONFLICT`, malformed or unrelated `SUCCESS`) | Retains exact immutable `(UUID requestId, DTO)` minted **before** the first service call in `PendingUtilityMutation`; **no Discard/Abandon button**; locks all filters, household selection, and new mutations until **`Thử lại cùng mã yêu cầu`** receives an authoritative reconciliation outcome or session invalidates/`close()` |
| `INVALIDATED` / `CLOSED` | `SessionContext` change or `close()` | `closed = true`; `viewGeneration++`; cancels active read `Task`; clears `PendingUtilityMutation`, table, form; disables root |

---

## 3. RBAC Matrix: `ACCOUNTANT` Write vs `ADMIN` Read-Only

| Role | `UTILITY_VIEW` | `UTILITY_OBLIGATION_CREATE` & `UTILITY_FULL_CONFIRM` | UI Behavior |
|---|---|---|---|
| `ACCOUNTANT` | Allowed | Allowed | Full list/detail/filter + `Register`, `Confirm Full`, and conditional `Retry Pending` enabled |
| `ADMIN` | Allowed | Denied | Read-only: list/detail/filter enabled; `Register`, `Confirm Full`, and `Retry Pending` disabled, hidden, unmanaged (`setVisible(false)`, `setManaged(false)`); 0 write calls |
| `RESIDENT` / No session / Invalid session | Denied | Denied | Disabled at construction; 0 service calls; safe denial message |

---

## 4. Immutable `UUID`/DTO `UNKNOWN` Reconciliation

- Every confirmed `Register` or `Confirm Full` action mints **one valid `UUID requestId` in its immutable request DTO before the first service invocation**.
- **Three-way first-attempt classification (PO `B23-01` final correction)**:
  1. **Authoritative, well-formed `SUCCESS`** matching the target/key: refresh active list; clear selection.
  2. **Definitive rejection with guaranteed non-commit or rollback**: pre-admission `VALIDATION_ERROR`, `NOT_FOUND`, `CONFLICT` (other than pending ambiguity), `INCOMPLETE_DATA`, or `SYSTEM_ERROR`/`AUDIT_ERROR` **only** when the backend contract authoritatively guarantees non-commit/rollback. Pending remains empty.
  3. **Ambiguous transaction outcome**: `UNKNOWN`, `SYSTEM_ERROR` or `AUDIT_ERROR` **without** proven rollback/non-commit, missing/`null`/malformed/unrelated `SUCCESS` or insufficient outcome information, or unexpected non-`AccessDeniedException`. **Default to `UNKNOWN_PENDING`** and retain the exact original immutable `(UUID requestId, DTO)`. Never infer rollback solely from a generic error status.
- **Strict pending-state retention on retry (PO `B23-01` accepted & PR #119 lesson)**: While `PendingUtilityMutation` exists, `UNKNOWN`, `SYSTEM_ERROR`, `AUDIT_ERROR`, `IDEMPOTENCY_PAYLOAD_MISMATCH`, other non-authoritative rejection/conflict outcomes, and malformed or unrelated `SUCCESS` (`payload == null`, invalid `conflictReason`/`field`, mismatched `obligationId` on confirm or mismatched `(provider, externalInvoiceNumber, maHo, period, amount)` on record) **must NOT clear `PendingUtilityMutation`** or unlock filters, household selection, or new mutations. Only an authoritative, well-formed reconciliation result for the original request (or session invalidation / `close()`, which clears local UI state **without implying transaction rollback**) clears it.
- **No Discard/Abandon bypass**: matching the PR #119 P1 rule, the UI does **not** expose a Discard button that drops an unresolved `UNKNOWN` request to start a different write. The operator may only retry **`#utilityRetryPendingButton`** (`"Thử lại cùng mã yêu cầu"`) with the exact same DTO and `UUID requestId`.
- **Ambiguous rollback safety**: Neither `SYSTEM_ERROR` nor `AUDIT_ERROR` proves that a commit rolled back unless the backend contract explicitly guarantees rollback/non-commit; safe recovery requires retrying the exact original `(UUID, DTO)` until the backend authoritatively returns its committed receipt or confirms rollback/non-commit.
- **Immutable versioned replay (PR #124 Rev 4 alignment — `D1`, `D2`, `B23-02` CLOSED design-only)**:
  - `UUID A` creating `UNPAID/v0` followed by `UUID B` confirming `PAID/v1`: replaying `UUID A` returns the exact original `UNPAID/v0` snapshot (`resultStatus`/`resultVersion`); a new `UUID C` with the same business key and canonical payload returns the current `PAID/v1` obligation (never resets `PAID` to `UNPAID`, preserves original `entryApartmentCode` after relocation).
  - PR #124 Rev 4 (`1f3092028b72d73da082067af562727184edccf9` / tree `56b7f7a40b8bd0ac4d6c2007972890e911a330b8`) has Dev-3 formal design `APPROVE` ([review `#6465382107`](https://github.com/ngocdg103/it3180-SE02/pull/124#pullrequestreview-6465382107)); `D1`, `D2`, and `B23-02` (existing C07 allowlist preserved) are **CLOSED at design level**.
  - *Pre-coding coordination note*: Confirm with Dev-1 (`@nqminhh-1711`) and Lead (`@NHGVinh`) that `UtilityService` documents the exact rollback/non-commit guarantee (or explicit outcome-certainty indicator) for first-attempt `SYSTEM_ERROR` and `AUDIT_ERROR` before coding activation.

---

## 5. Deterministic Fixtures & `UI-U01..UI-U12` Acceptance Oracles (`U01..U20`, `AC01..AC04`)

### 5.1 Synthetic Mock Fixtures (Aligned with PR #111)
- **Providers**: `PWR_DEMO`, `WATER_DEMO`, `NET_DEMO`.
- **Household & Relocation**: `H-DEMO` initially at `A-DEMO-01`, relocated to `A-DEMO-02` in `UI-U10`.
- **Base Invoice**: `providerCode = "PWR_DEMO"`, `externalInvoiceNumber = "000Ab-01"`, `period = "2027-01"`, `amount = 250000.00`.
- **Boundary Values**: `" 000Ab-01 "` (trims to `"000Ab-01"`), `"000ab-01"` (case-distinct), `"250000"` vs `"250000.00"`, max 17-digit `"99999999999999999.00"`, rejected `"0"`, `"-1"`, `"250000.01"`, `"100000000000000000"`, `"1e5"`.
- **Synchronization**: `CountDownLatch`, `ChangeListener` on `busyProperty()`, and FX-thread barriers (`Platform.runLater`). Zero `Thread.sleep`.

### 5.2 `UI-U01..UI-U12` Matrix & `U01..U20` / `AC01..AC04` Mapping

| UI Test | Deterministic Setup & Action | Exact Expected Oracle | Maps to AC / U-Case |
|---|---|---|---|
| `UI-U01` | `ACCOUNTANT` enters `PWR_DEMO`, `" 000Ab-01 "`, `H-DEMO`, `2027-01`, `250000`; confirms modal | Off-FX call sends trimmed `"000Ab-01"` & `250000.00`; row renders `UNPAID`, `entryApartmentCode = A-DEMO-01`, detail shows *"Chưa có xác nhận thu"* | AC01, U01, U13 |
| `UI-U02` | `ACCOUNTANT` selects `UNPAID` row, clicks separate `Confirm Full`, confirms modal | Modal amount is read-only `250000.00`; dispatches `(requestId, obligationId, expectedVersion, 250000.00)`; post-mutation refresh renders `PAID` + `confirmationId`, `confirmedAt`, `confirmedBy`, `requestUUID` | AC01, U02 |
| `UI-U03` | Duplicate `(PWR_DEMO, 000Ab-01)` equal payload via new `UUID C` (while `UNPAID` & `PAID`), then changed `amount`/`period`/`maHo`; replay original `UUID A` after `UUID B` confirms | `UUID C` resolves existing ID & current status (`PAID/v1`, never resets `PAID` to `UNPAID`); replaying `UUID A` returns original immutable `UNPAID/v0` receipt; changed payload surfaces `CONFLICT / PAYLOAD_MISMATCH` with safe message | AC02, U03, U04 |
| `UI-U04` | Distinct case `"000ab-01"` vs `"000Ab-01"`; alias `"power"`/`"pwr_demo"`, blank/`>50` code points, internal control char, bad `YYYY-MM` | Case-distinct accepted; invalid provider/invoice/period rejected client-side with 0 service calls | AC02, U05, U14 |
| `UI-U05` | Amounts `250000`, `250000.00`, `99999999999999999.00` vs `0`, `-1`, `250000.01`, `100000000000000000`, `1e5` | Only valid positive whole-VND max 17 digits accepted as scale-2 `BigDecimal`; invalid rejected client-side (0 calls); no partial/excess/refund/cancel controls exist | AC02, U06, U12, U16 |
| `UI-U06` | **First-attempt** (`pendingMutation == null`) with **authoritatively guaranteed non-commit or rollback** returns `VALIDATION_ERROR`, `NOT_FOUND`, `ALREADY_CONFIRMED`, `STALE_VERSION`, `INCOMPLETE_DATA`, or explicitly rollback-proven `AUDIT_ERROR`/`SYSTEM_ERROR` | Safe Vietnamese message + typed code; `PendingUtilityMutation` stays empty; selection cleared on `STALE_VERSION`/`ALREADY_CONFIRMED`; zero raw SQL/stack trace/PII leakage. Never infers rollback from a generic error status without contract guarantee | AC02/AC03, U07, U10, U18 |
| `UI-U07` | (a) **First-attempt** returns `SYSTEM_ERROR` (unknown commit outcome), `AUDIT_ERROR` (unknown commit outcome), `UNKNOWN`, or missing/malformed/unrelated `SUCCESS`; (b) sequential **retries** return `SYSTEM_ERROR`, `AUDIT_ERROR`, `IDEMPOTENCY_PAYLOAD_MISMATCH`, non-authoritative `CONFLICT`, malformed/unrelated `SUCCESS` (`payload == null` or wrong `obligationId`), and finally authoritative matching `SUCCESS` (covering **both** retry-after-ambiguous-commit and retry-after-actual-rollback sub-cases) | Valid `UUID` exists before the first invocation; ambiguous first-attempt `SYSTEM_ERROR`/`AUDIT_ERROR`/malformed `SUCCESS` enters `UNKNOWN_PENDING` and retains **exact original DTO instance & `UUID`**; no `#utilityDiscardPendingButton` exists; filters, household selector, and new mutations remain locked on every unresolved/non-authoritative/malformed response; only authoritative matching `SUCCESS` (or proven non-commit/rollback per approved contract) clears pending & refreshes list. Session invalidation/`close()` (`UI-U09`) clears local UI without implying rollback | AC03, U08, U17, U18 |
| `UI-U08` | `ACCOUNTANT` vs `ADMIN` vs `RESIDENT` / no session | `ACCOUNTANT` sees write buttons; `ADMIN` sees list/detail only (`Register`/`Confirm Full` invisible, unmanaged, disabled, 0 write calls); `RESIDENT`/no session disabled at construction (0 service calls) | AC03, U09 |
| `UI-U09` | Latch-held mutation/read; logout, role switch, and same-user relogin in flight; release callback | Immediate UI clear (`PendingUtilityMutation`, table, inputs), root disabled, late callback suppressed | AC03, U09 |
| `UI-U10` | `H-DEMO` relocated `A-DEMO-01` → `A-DEMO-02`; view/confirm/replay old invoice; register new invoice | Old obligation & replay still display `A-DEMO-01`; new obligation displays `A-DEMO-02` | AC01/AC04, U15, U19 |
| `UI-U11` | Verified empty `[]` vs `INCOMPLETE_DATA`; latch-held slow read superseded by new filter (`viewGeneration` mismatch) | Verified empty shows 0-row placeholder; `INCOMPLETE_DATA` shows error (never `0`); stale read discarded; cancelled older read does not clear `busy` of newer read | AC04, U11 |
| `UI-U12` | `UtilityModule.open(...)` + `close()` while read is in flight | Cancels read `Task`, clears `PendingUtilityMutation`, unsubscribes `SessionContext`, disables root, `busy == false` | AC04, U11, U12 |

*Backend-only coverage note*: Real DB uniqueness/deadlock races (`U07`, `U17`, `U18`, `U19`), internal billing/US-016 DB invariance (`U12`), and upgrade/rollback (`U20`) remain backend/MySQL IT + QA responsibilities; UI tests verify mock-port behavior and absence of internal billing/export/cancel/refund controls.

---

## 6. Resolved vs Unresolved Shared API Questions (No Invented Production API)

### 6.1 Resolved from Approved PR #111 Baseline
- **Provider Allowlist**: Fixed synthetic codes `PWR_DEMO`, `WATER_DEMO`, `NET_DEMO` (no aliases, no lowercase coercion, no auto-insert).
- **Invoice Identity Normalization**: Deterministic Unicode whitespace trim; reject internal control chars; `1..50` code points; binary case/leading-zero preserving.
- **Entry-Time Apartment Snapshot**: Derived by Service (`entryApartmentCode`), immutable across relocation and equal-payload replay.
- **Money Bounds**: Positive whole-VND `BigDecimal` scale 2, range `1..99999999999999999` (`DECIMAL(19,2)`).
- **`UNKNOWN` Retry Semantics**: Resubmit exact original `(UUID requestId, immutable DTO)`; server computes canonical digest (no client hashing).

### 6.2 Unresolved Shared API Decisions Requiring Lead / Dev-1 / Dev-2 ACK
1. **`U-Q1` (`UtilityService` Method Names)**: Finalize manual-entry method name (`recordObligation` vs `importBill`) and `listByProviderPeriodHousehold` / `getObligation` / `confirmFullReceipt` signatures.
2. **`U-Q2` (Provider Type)**: Closed `UtilityProvider` enum in `com.bluemoon.models` vs `String providerCode` / `listProviders()`.
3. **`U-Q3` (Typed Result & Error Enums)**: Exact `UtilityResult<T>` status/conflict/field enums (`PAYLOAD_MISMATCH`, `ALREADY_CONFIRMED`, `STALE_VERSION`, `INCOMPLETE_DATA`, `AUDIT_ERROR`, `UNKNOWN`, `SYSTEM_ERROR`).
4. **`U-Q4` (DTO Shapes)**: Exact `UtilityObligationView` and nullable `UtilityFullConfirmation` fields (including `requestUUID`, `entryApartmentCode`, `version`, `status`).
5. **`U-Q5` (List Filter Bounds)**: Whether `listByProviderPeriodHousehold(UtilityFilter)` allows all-blank filters and any page-size bound.
6. **`U-Q6` (`Permission` & `AuditAction` Constants)**: Confirm `UTILITY_VIEW`, `UTILITY_OBLIGATION_CREATE`, `UTILITY_FULL_CONFIRM` enum names on `com.bluemoon.models.Permission`.

---

## 7. Concrete UI Implementation Tasks (Ready Once Coding Is Authorized)

1. **Task 1 — `src/main/java/com/bluemoon/controllers/UtilityModule.java`**: `DashboardModule` wrapper (`open`, `view`, `busyProperty`, `close`).
2. **Task 2 — `src/main/java/com/bluemoon/controllers/UtilityDialogs.java`**: Package-private Register & Confirm Full dialogs with deterministic Unicode trim, `BigDecimal` validation, read-only immutable `fullAmount`, and `DialogPrompter` seam for non-blocking tests.
3. **Task 3 — `src/main/java/com/bluemoon/controllers/UtilityController.java`**: Filter bar, `TableView`, separate obligation/attestation panel, `ACCOUNTANT`/`ADMIN`/denied RBAC, off-FX `Task`s (`activeReadTask == task` busy guard), `PendingUtilityMutation` (no Discard button), post-mutation refresh, and `SessionContext` binding/invalidation.
4. **Task 4 — `src/test/java/com/bluemoon/controllers/UtilityUiTest.java`**: Deterministic `UI-U01..UI-U12` against mock `UtilityService` using latches/listeners (zero `Thread.sleep`).
5. *(Deferred integration only)* **`src/main/java/com/bluemoon/views/ProductionModules.java`**: Wire `UtilityModule` only after Service/DAO completion, integrated QA, and explicit Lead approval.
