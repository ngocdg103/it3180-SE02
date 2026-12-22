# US-023 JavaFX UI Design & Implementation Preparation (Design-Only)

- **Status**: **DESIGN-ONLY PREPARATION — UNCOMMITTED & BLOCKED FOR CODING**
- **Verified Baseline**:
  - **PR #111**: `MERGED` into `main` at `977dac188b5daac0011fff4a91ec26fdc8f64dbe` (`docs/design/us023-requirements-draft.md`: U23-01..08, C01..09, AC01..04, U01..U20).
  - **PR #114** (PO package): `OPEN` on `codex/po-parallel-acceptance-fixtures` at HEAD `756a2dc786c768ff0c1e6c3404be5c1d73b7b0f2` (`mergeCommit: null`; currently covers US-017/US-022/US-013/US-021, no US-023 entries yet).
- **Scope Restrictions**:
  - Manual single-invoice entry and separate full-payment confirmation only.
  - **Excluded**: partial payment, overpayment, refund, cancellation, batch/file import, bank integration, external settlement, or mixing with residential fee billing (`BillingController`), internal receipts (`ReceiptModule` / `phieu_thu`), or US-016 reporting (`FinancialReportController`).
  - No production code, no executable migration, no `ProductionModules` activation, no unauthorized merge, no `DONE` claim.

---

## 1. Reusable JavaFX Infrastructure & Controller Patterns

1. **Module Shell (`DashboardModule` & `ModuleRegistration`)**:
   - `UtilityModule implements DashboardModule` exposing `Parent view()`, `ReadOnlyBooleanProperty busyProperty()`, `void close()`.
   - `ProductionModules.create(...)` is **not** edited; registration (`Permission.UTILITY_VIEW`) remains deferred until Service/DAO/UI integration and Lead approval.
2. **Thread Confinement, Off-FX Execution & Generation Fencing**:
   - Assert `Platform.isFxApplicationThread()` at construction (pattern: `AgencyReportController`).
   - Run all service calls off-FX via `javafx.concurrent.Task` on a daemon worker; bind `busyProperty()` (`ReadOnlyBooleanWrapper`) to `ProgressIndicator` and control disablement.
   - Increment `viewGeneration` on filter change, reset, session invalidation, and `close()`; discard stale read callbacks.
3. **Session Isolation (`SessionContext`) & Modal Busy Propagation**:
   - Capture `boundAccount` and `boundSessionId = SessionContext.sessionIdFor(live)` at construction; subscribe via `SessionContext.addListener(...)` and verify `SessionContext.currentAccountForSession(boundSessionId)` on every callback.
   - Modal confirmation dialogs keep `busyProperty()` true while open/saving (pattern: `FeeCategoryController`).

---

## 2. Utility Obligation List, Details & Filtering

- **Filter Bar**:
  - `providerFilterBox` (`ComboBox`): `Tất cả`, `PWR_DEMO` (Điện), `WATER_DEMO` (Nước), `NET_DEMO` (Internet).
  - `periodFilterField` (`TextField`, optional `YYYY-MM`).
  - `householdFilterField` (`TextField`, optional `maHo <= 20`).
  - `statusFilterBox` (`ComboBox`): `Tất cả`, `UNPAID` (`Chưa xác nhận thu`), `PAID` (`Đã xác nhận thu đủ`).
  - `refreshButton`, `clearFilterButton`, `progressIndicator`.
- **Obligation Table (`TableView<UtilityObligationRow>`)**:
  - Columns: `Mã nghĩa vụ` (`obligationId`), `Nhà cung cấp` (`providerCode`), `Số hóa đơn` (`externalInvoiceNumber`), `Mã hộ` (`maHo`), `Căn hộ tại thời điểm ghi nhận` (`entryApartmentCode` — immutable snapshot preserved after relocation), `Kỳ` (`period`), `Số tiền (VNĐ)` (`amount` scale 2), `Trạng thái` (`UNPAID` / `PAID`), `Phiên bản` (`version`).
  - Empty verified query shows `"Không có nghĩa vụ thu hộ phù hợp."`; missing/unavailable source shows error state (never fake `0` rows).
- **Detail & Attestation Panel** (below table, strictly separating obligation from receipt):
  - **Nghĩa vụ thu hộ**: `obligationId`, `providerCode`, `externalInvoiceNumber`, `maHo`, `entryApartmentCode`, `period`, `amount`, `status`, `createdAt`, `createdBy`.
  - **Xác nhận thu đủ (tách biệt)**:
    - When `UNPAID`: `"Chưa có xác nhận thu (nghĩa vụ chưa thu)."`
    - When `PAID`: `confirmationId`, `fullAmount`, `confirmedAt`, `confirmedBy`, `requestUUID` (labelled *"Thời điểm xác nhận trên ứng dụng — không phải chứng từ thanh toán ngân hàng"*).

---

## 3. Manual Obligation Registration & Full-Payment Confirmation Workflows

### 3.1 Manual Obligation Registration (`ACCOUNTANT` only)
- **Inputs**:
  - `providerBox` (`ComboBox`, non-editable): exact synthetic allowlist `PWR_DEMO`, `WATER_DEMO`, `NET_DEMO` (no aliases, no lowercase coercion, no free-text).
  - `externalInvoiceField` (`TextField`): deterministic trim of surrounding Unicode whitespace/space separators (`Character.isWhitespace` / `Character.isSpaceChar`); reject internal control characters; validate `1..50` Unicode code points; **preserve case, internal whitespace, and leading zeros** (`" 000Ab-01 "` → `"000Ab-01"`, distinct from `"000ab-01"` and `"Ab-01"`).
  - `householdField` (`TextField` / household selector): non-blank `maHo <= 20` (Service derives immutable `entryApartmentCode` snapshot; UI never sends an arbitrary apartment).
  - `periodField` (`TextField`): strict `YYYY-MM` (4-digit year, `01..12`).
  - `amountField` (`TextField`): exact decimal text parsed via `BigDecimal` (never `double`), must be mathematically whole (`stripTrailingZeros().scale() <= 0`), range `1..99999999999999999` (max 17 integer digits, `DECIMAL(19,2)`), canonicalized via `setScale(2, RoundingMode.UNNECESSARY)` (`250000` & `250000.00` → `250000.00`; rejects `0`, `-1`, `250000.01`, `100000000000000000`, scientific notation).
- **Confirmation & Dispatch**: Modal summarizes `(providerCode, trimmedInvoice, maHo, period, amount.toPlainString())`, mints one `UUID requestId`, and invokes `recordObligation(...)` off-FX.

### 3.2 Full-Payment Confirmation (`ACCOUNTANT` only, Separate Action)
- Triggered only by explicit `"Xác nhận thu đủ"` button when an `UNPAID` obligation is selected and not busy.
- Modal displays `obligationId`, `providerCode`, `externalInvoiceNumber`, `maHo`, `entryApartmentCode`, `period`, and **read-only immutable `fullAmount`** (no editable amount field; no partial/excess input).
- Includes explicit notice: *"Xác nhận ghi nhận thu đủ một lần (demo nội bộ) — không hỗ trợ thu từng phần, hoàn tiền hay hủy."*
- Mints one `UUID requestId`, passes `(requestId, obligationId, expectedVersion, fullAmount)`, and transitions `UNPAID → PAID` on success.

---

## 4. RBAC (`ACCOUNTANT` vs `ADMIN` vs Denied)

| Role | `UTILITY_VIEW` | `UTILITY_OBLIGATION_CREATE` & `UTILITY_FULL_CONFIRM` | UI Behavior |
|---|---|---|---|
| `ACCOUNTANT` | Allowed | Allowed | Full list/detail/filter + Register & Confirm Full buttons enabled |
| `ADMIN` | Allowed | Denied | Read-only mode: list/detail/filter enabled; Register & Confirm Full buttons disabled & hidden; 0 write calls |
| `RESIDENT` / Unauthenticated / Other | Denied | Denied | Controls disabled at construction; 0 service calls; safe denial message |

---

## 5. Idempotency, Duplicate/Conflict Handling, `UNKNOWN` Recovery & Session Invalidation

- **Duplicate Business Key `(providerCode, trimmedInvoiceBinaryKey)`**:
  - Equal normalized `(maHo, period, amount)`: resolves existing obligation & current status (`UNPAID` or `PAID`; never resets `PAID` to `UNPAID`, preserves original `entryApartmentCode` after relocation).
  - Different `(maHo, period, amount)`: `CONFLICT / PAYLOAD_MISMATCH` → safe message, no overwrite.
- **Confirmed / Stale / Incomplete Errors**:
  - `ALREADY_CONFIRMED` → display safe message with permitted reference; reload obligation state.
  - `STALE_VERSION` → clear stale selection, prompt refresh.
  - `INCOMPLETE_DATA` → display missing/inconsistent household-apartment linkage error (never guess `0` rows or apartment).
  - `AUDIT_ERROR` / `SYSTEM_ERROR` → safe generic message; never expose raw SQL, stack traces, or external invoice/PII text.
- **`UNKNOWN` Recovery (`PendingUtilityMutation`)**:
  - Retain the **exact original immutable request DTO and `UUID requestId`**.
  - Lock payload editing and UUID regeneration; expose **"Thử lại / Đối soát cùng mã yêu cầu"** resubmitting the identical DTO + `requestId`.
  - Clear `PendingUtilityMutation` only on terminal outcome, explicit user cancel-of-retry, `close()`, or `SessionContext` invalidation.
- **Loading, Off-FX & Session Invalidation**:
  - Read `Task`s cancel on filter change/`close()` via `viewGeneration++`; in-flight mutations lock filters/actions (`busy = true`).
  - `SessionContext` change (logout, role switch, same-user relogin) clears `PendingUtilityMutation`, table, and form inputs, disables controls, and discards late callbacks.

---

## 6. Mock Fixtures & `U01..U20` Acceptance Mapping (`UI-U01..UI-U12`)

### 6.1 Synthetic Mock Fixtures (Matching PR #111)
- Providers: `PWR_DEMO`, `WATER_DEMO`, `NET_DEMO`.
- Household: `H-DEMO` initially at `A-DEMO-01` (relocates to `A-DEMO-02` in relocation test).
- Base invoice: `providerCode = "PWR_DEMO"`, `externalInvoiceNumber = "000Ab-01"`, `period = "2027-01"`, `amount = 250000.00` (plus max 17-digit boundary `99999999999999999.00`).

### 6.2 Proposed UI Test Cases (`UtilityUiTest`)
| UI Test | Scenario | Maps to AC / U-Case |
|---|---|---|
| `UI-U01` | `ACCOUNTANT` registers `PWR_DEMO` + `" 000Ab-01 "` → trimmed `"000Ab-01"`, `UNPAID`, `entryApartmentCode = A-DEMO-01`, off-FX | AC01, U01/U13 |
| `UI-U02` | `ACCOUNTANT` explicitly confirms full `250000.00` via separate action → `PAID`, distinct obligation vs confirmation UI | AC01, U02 |
| `UI-U03` | Same key + equal payload replays original status (`UNPAID`/`PAID`); different payload → `CONFLICT / PAYLOAD_MISMATCH` | AC02, U03/U04 |
| `UI-U04` | Preserves case/leading zeros (`000ab-01` vs `000Ab-01`); rejects unknown/alias provider (`"power"`, `"pwr_demo"`), blank/`>50` invoice, internal control chars, bad `YYYY-MM` | AC02, U05/U14 |
| `UI-U05` | `BigDecimal` money validation: `250000` & `250000.00` accepted, `99999999999999999.00` accepted; `0`, `-1`, `250000.01`, `100000000000000000` rejected client-side (0 calls); no partial/excess UI | AC02, U06/U16 |
| `UI-U06` | `ALREADY_CONFIRMED`, `STALE_VERSION`, `INCOMPLETE_DATA`, `AUDIT_ERROR` map to safe messages without leaking SQL/PII | AC02/AC03, U07/U10/U18 |
| `UI-U07` | `UNKNOWN` retains exact DTO + `UUID requestId` for retry; `IDEMPOTENCY_PAYLOAD_MISMATCH` handled safely | AC03, U08/U17/U18 |
| `UI-U08` | `ACCOUNTANT` writes vs `ADMIN` read-only (Register/Confirm disabled & hidden, 0 write calls) vs `RESIDENT`/unauthenticated denied | AC03, U09 |
| `UI-U09` | Session logout / role change / same-user relogin clears `PendingUtilityMutation`, table, form; discards late callbacks | AC03, U09 |
| `UI-U10` | Household relocation (`A-DEMO-01` → `A-DEMO-02`): old obligation/replay keeps `A-DEMO-01`, new obligation captures `A-DEMO-02` | AC01/AC04, U15/U19 |
| `UI-U11` | Verified empty list (`[]`) vs missing-source error; stale read (`viewGeneration` mismatch) discarded off-FX | AC04, U11 |
| `UI-U12` | `close()` cancels pending read `Task`, clears `PendingUtilityMutation`, unsubscribes `SessionContext`, disables controls | AC04, U11/U12 |

---

## 7. Provisional Service/DAO Questions, File Boundaries & Implementation Sequence

### 7.1 Interface Questions Requiring Dev-2 (Service) & Dev-1 (DAO) Contract ACK
1. **Service Method Names (`Q1`)**: Confirm exact manual-entry method name (`recordObligation` vs `importBill`) and read/confirm signatures (`listByProviderPeriodHousehold`, `getObligation`, `confirmFullReceipt`) on `UtilityService`.
2. **Provider Catalog Representation (`Q2`)**: Will `PWR_DEMO`/`WATER_DEMO`/`NET_DEMO` be a closed `UtilityProvider` enum in `com.bluemoon.models` or queried from `UtilityService.listProviders()`?
3. **Typed Result & Error Enums (`Q3`)**: Confirm `UtilityResult<T>` status/conflict/field enum shapes (`PAYLOAD_MISMATCH`, `ALREADY_CONFIRMED`, `STALE_VERSION`, `INCOMPLETE_DATA`, `AUDIT_ERROR`, `UNKNOWN`) for deterministic inline field highlighting.
4. **DTO Shapes (`Q4`)**: Confirm `UtilityObligationView` (including `entryApartmentCode`, `version`, `status`, and nested/nullable `UtilityFullConfirmation` with `confirmationId`, `confirmedAt`, `confirmedBy`, `requestUUID`).
5. **`UNKNOWN` Reconciliation (`Q5`)**: Confirm that resubmitting the exact original `(UUID requestId, immutable request DTO)` suffices without client-side payload hashing.
6. **Bounded List/Filter (`Q6`)**: Confirm `listByProviderPeriodHousehold(UtilityFilter)` bounds/pagination (if any) and whether blank filter fields are allowed for `ACCOUNTANT`/`ADMIN`.

### 7.2 File Boundaries & Minimal Implementation Sequence (Blocked Pending Coding Authorization)
| Order | File | Purpose |
|---|---|---|
| 1 | `src/main/java/com/bluemoon/controllers/UtilityController.java` | List/filter/detail UI, `BigDecimal`/invoice validation, `PendingUtilityMutation` (`UNKNOWN` retry), off-FX `Task`s, session/generation fencing, RBAC |
| 2 | `src/main/java/com/bluemoon/controllers/UtilityDialogs.java` | Package-private Register Obligation & Confirm Full Receipt modal dialogs |
| 3 | `src/main/java/com/bluemoon/controllers/UtilityModule.java` | `DashboardModule` wrapper (`view()`, `busyProperty()`, `close()`) |
| 4 | `src/test/java/com/bluemoon/controllers/UtilityUiTest.java` | Mockable `UtilityService` JavaFX unit tests (`UI-U01..UI-U12`) |
| 5 | *(Deferred integration only)* `src/main/java/com/bluemoon/views/ProductionModules.java` | Wire `UtilityModule` only after PR #111 contract ACK, DAO/Service completion, and Lead integration approval |
