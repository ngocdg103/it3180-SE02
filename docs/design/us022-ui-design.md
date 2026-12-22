# US-022 JavaFX UI Design & Implementation Preparation (Design-Only)

- **Status**: **DESIGN-ONLY PREPARATION** — no production controllers, no FXML, no `ProductionModules` edits, no self-merge, no `DONE` claim.
- **Base `main` SHA**: `977dac188b5daac0011fff4a91ec26fdc8f64dbe`
- **Requirements Authority**: Merged [PR #108](https://github.com/ngocdg103/it3180-SE02/pull/108) (`docs/design/us022-review-resolution.md`, BR22-01..08, C22-01..07, M22-01..06, AC01..04, V01..V20).
- **Provisional Shared Contract Reference**: [PR #112](https://github.com/ngocdg103/it3180-SE02/pull/112) (`docs/design/us022-api-ddl-contract.md`, currently `CHANGES_REQUESTED`). All `Vehicle*` interfaces/DTOs below are **provisional** until Dev-1 resolves PR #112 and receives Lead + Dev-3 ACK.
- **Governance**: Preserves PR #98, US-017, and US-023 boundaries. Available for any concrete US-017 QA findings.

---

## 1. Reusable JavaFX Modules & Controller Patterns

Inspection of `src/main/java/com/bluemoon/{views,controllers}` establishes the exact patterns US-022 UI will reuse:

1. **Module Shell Integration (`DashboardModule` & `ModuleRegistration`)**:
   - `VehicleModule implements DashboardModule` exposing `Parent view()`, `ReadOnlyBooleanProperty busyProperty()`, and `void close()`.
   - `ProductionModules.create(...)` is **not** edited in this phase; registration (`Permission.VEHICLE_VIEW` or `VehicleModule.registration(connections)`) stays deferred until Service/DAO/UI integration and acceptance pass.
2. **Thread Confinement & Off-FX Execution**:
   - Constructor/initialization asserts `Platform.isFxApplicationThread()` (pattern: `AgencyReportController`).
   - All `VehicleService` calls run off the FX thread via `javafx.concurrent.Task` on a daemon worker / single-thread executor; `busyProperty()` (`ReadOnlyBooleanWrapper`) binds to `ProgressIndicator` and disables conflicting controls.
3. **Stale-Result Fencing & Disposal**:
   - `viewGeneration` counter increments on filter/scope change, reset, session invalidation, and `close()`.
   - `Task.setOnSucceeded` / `setOnFailed` / `setOnCancelled` discard stale results when `closed || capturedGen != viewGeneration || !isLiveAuthorizedSession()` (pattern: `AgencyReportController`, `FeeRateController`).
4. **Session Isolation (`SessionContext`)**:
   - Capture `boundAccount` and `boundSessionId = SessionContext.sessionIdFor(live)` at construction.
   - Subscribe via `SessionContext.addListener(...)` and verify `SessionContext.currentAccountForSession(boundSessionId)` on every callback; logout, role change, or same-user relogin clears table/form state, disables controls, and unsubscribes.
5. **Confirmation & Busy Propagation**:
   - Destructive/mutating actions (`Register`, `End`, `Transfer`, `Correct`) use an explicit confirmation dialog while keeping `busyProperty()` synchronized with the App Shell (pattern: `FeeCategoryController` / US-005).

---

## 2. Screen Layout, Vehicle Registry List, Search & Filtering

### 2.1 Layout Structure
- **Header & Capability Banner**: Module title (`"Quản lý phương tiện cư dân"`), role badge (`ADMIN` / `Chế độ chỉ xem - ACCOUNTANT`), and gate/error status banner (`messageLabel`).
- **Filter & Search Bar**:
  - `householdFilterField` (`TextField`): filter by household code `maHo` (exact or blank for all, subject to Dev-1 query contract Q1).
  - `plateSearchField` (`TextField`): client/server filter by raw or canonicalized plate substring (normalizes ASCII space/dot/hyphen to match `canonicalPlate`).
  - `typeFilterBox` (`ComboBox`): `Tất cả`, `MOTO` (`Xe máy`), `CAR` (`Ô tô`).
  - `statusFilterBox` (`ComboBox`): `Tất cả`, `Đang hiệu lực` (`validTo == null || now < validTo`), `Đã kết thúc` (`validTo <= now`), `Chưa hiệu lực` (`now < validFrom`).
  - `refreshButton` (`Button`), `clearFilterButton` (`Button`), `progressIndicator` (`ProgressIndicator`).
- **Registry Table (`TableView<VehicleRowItem>`)**:
  - Columns: `Mã phương tiện` (`vehicleId`), `Biển số hiển thị` (`rawPlate`), `Biển số chuẩn` (`canonicalPlate`), `Loại xe` (`type`), `Mã hộ` (`maHo`), `Hiệu lực từ` (`validFrom` formatted in `Asia/Bangkok` `yyyy-MM-dd HH:mm`), `Hiệu lực đến` (`validTo` or `"Không giới hạn"`), `Phiên bản` (`version`).
  - Placeholder labels distinguish initial state, loading, empty verified result (`"Không có phương tiện phù hợp."`), and load failure.
- **Action Toolbar** (below/above table):
  - `registerButton` (`"Đăng ký xe"`) — enabled only for `ADMIN` when not busy.
  - `endButton` (`"Kết thúc hiệu lực"`) — enabled only for `ADMIN` when a row is selected and not busy.
  - `transferButton` (`"Chuyển hộ"`) — enabled only for `ADMIN` when a row is selected and not busy.
  - `correctButton` (`"Điều chỉnh thông tin"`) — enabled only for `ADMIN` when a row is selected and not busy.

---

## 3. Mutation Workflows (Register, End, Transfer, Correct)

All four workflows share these invariants:
- **Request ID (`UUID`) lifecycle**: Mint one `UUID requestId` when the user confirms a new mutation. If the service returns `UNKNOWN` (ambiguous commit), display a retry action that **reuses the exact same `requestId`** and payload (BR22-05); never mint a new `UUID` automatically.
- **Confirmation dialog**: Every mutation shows a modal summary (action, `rawPlate` + previewed `canonicalPlate`, `type`, `maHo` / `targetMaHo`, `effectiveAt` / `[validFrom, validTo)`, and `reason` key for `Correct`) before spawning the background `Task`.
- **Post-mutation refresh**: On `SUCCESS`, close dialog, display safe confirmation message, and reload the registry list using the active filter.

| Workflow | Inputs | Client Pre-Validation | Service Call & Expected Outcome |
|---|---|---|---|
| **Register** | `rawPlate`, `type` (`MOTO`/`CAR`), `maHo`, `validFrom`, optional `validTo` | `rawPlate` nonblank `<= 20` chars; canonical `^[A-Z0-9]{2,20}$`; `type != null`; `maHo` nonblank; `validTo == null || validFrom.isBefore(validTo)` | `register(VehicleRegisterRequest)` → creates vehicle/membership; rejects overlap globally or at issued cutoff |
| **End** | Selected row (`vehicleId`, `expectedVersion`, `membershipId`*), `endAt` | Row selected; `endAt != null` and `endAt.isAfter(row.validFrom)` | `endMembership(VehicleEndRequest)` → closes interval `[validFrom, endAt)`; rejects `STALE_VERSION` / `FROZEN_ISSUED_CUTOFF` |
| **Transfer** | Selected row (`vehicleId`, `expectedVersion`, `membershipId`*), `targetMaHo`, `effectiveAt` | `targetMaHo` nonblank and `!targetMaHo.equals(row.maHo)`; `effectiveAt != null` | `transfer(VehicleTransferRequest)` → closes source and opens destination at `effectiveAt` atomically |
| **Correct** | Selected row (`vehicleId`, `expectedVersion`, `membershipId`*), editable `rawPlate`, `type`, `maHo`, `validFrom`, `validTo`, **bounded `reason` key** | Same plate/interval checks + `reason != null` (selected from predefined `ComboBox`, **no free text**) | `correct(VehicleCorrectRequest)` → explicit versioned correction retaining trace; locks old/new canonical keys |

*\*Note: `membershipId` / `revisionId` targeting is flagged in §8 Question 2 pending PR #112 revision.*

---

## 4. Form Validation, Confirmation Dialogs & Safe Error Presentation

- **Client-Side Validation** (before any service call):
  - `rawPlate`: trimmed nonblank, length `<= 20`, ASCII-only after stripping `' '`, `'.'`, `'-'` must match `^[A-Z0-9]{2,20}$`. Live preview label shows normalized `canonicalPlate` or inline validation error.
  - `maHo` / `targetMaHo`: nonblank, valid household code format.
  - `validFrom` / `validTo` / `endAt` / `effectiveAt`: parsed in `ZoneId.of("Asia/Bangkok")`; `validFrom < validTo` when bounded.
  - `reason` (on `Correct`): required selection from bounded safe reason keys (no arbitrary user text).
- **Safe Error Mapping (`VehicleResult<T>`)**:
  - Format: `<Vietnamese safe message> [vehicle.<Status>(.<ConflictReason>) (<field>)]`.
  - `VALIDATION_ERROR` → highlight offending field + safe message.
  - `NOT_FOUND` → `"Không tìm thấy hộ gia đình hoặc phương tiện."`
  - `CONFLICT` sub-reasons:
    - `DUPLICATE_PLATE_INTERVAL` / `OVERLAPPING_INTERVAL` → `"Biển số trùng khoảng thời gian hiệu lực với bản ghi khác."`
    - `STALE_VERSION` → `"Dữ liệu phương tiện đã thay đổi bởi phiên khác. Vui lòng tải lại danh sách."`
    - `FROZEN_ISSUED_CUTOFF` → `"Không thể thay đổi dữ liệu tại kỳ thu phí đã phát hành hóa đơn."`
    - `IDEMPOTENCY_PAYLOAD_MISMATCH` → `"Mã yêu cầu đã tồn tại với nội dung khác; vui lòng tạo thao tác mới."`
    - `MUTATION_CAPABILITY_DISABLED` → `"Chức năng cập nhật phương tiện hiện đang khóa theo cấu hình hệ thống."`
  - `INCOMPLETE_DATA` → `"Dữ liệu hoặc cấu hình nguồn chưa đầy đủ; thao tác bị từ chối."`
  - `AUDIT_ERROR` → `"Không thể ghi nhật ký kiểm toán; thay đổi đã được hoàn tác."`
  - `UNKNOWN` → `"Không xác định được kết quả lưu. Có thể thử lại với cùng mã yêu cầu."` (enables explicit retry button with same `requestId`).
  - `SYSTEM_ERROR` → `"Lỗi hệ thống nội bộ."` (never displays raw SQL, stack trace, or unredacted PII).

---

## 5. RBAC Behavior: `ADMIN` vs `ACCOUNTANT` vs Unauthorized

| Role | `VEHICLE_VIEW` | Mutations (`Register` / `End` / `Transfer` / `Correct`) | UI Behavior |
|---|---|---|---|
| `ADMIN` | Allowed | Allowed | Full list/search/filter + all 4 mutation buttons enabled per row selection & busy state |
| `ACCOUNTANT` | Allowed | Denied | Read-only mode: list, search, filter, refresh enabled; mutation buttons disabled & hidden; zero mutation service calls |
| Other / Unauthenticated | Denied | Denied | Controls disabled immediately at construction; zero service calls; safe access-denied message |

---

## 6. Loading, Cancellation & Session-Invalidation Behavior

- **Read/List Calls**:
  - Changing filters or clicking `refreshButton` increments `viewGeneration`, cancels any in-flight **read** `Task`, sets `busy = true`, and runs off-FX.
  - Late read callbacks with `capturedGen != viewGeneration` or `closed` are discarded before touching `TableView`.
- **In-Flight Mutation Guard**:
  - While a mutation `Task` is running, filter inputs, refresh, and all mutation buttons are disabled (`busy = true`) so user actions cannot race with an active write.
  - If `close()` or `invalidateOnUnauthorizedSession()` occurs while a mutation is in flight: mark `closed = true`, increment `viewGeneration`, clear UI state, unsubscribe `SessionContext`, and discard late UI updates on the FX thread without modifying unrelated sessions.

---

## 7. Mock Fixtures & UI Acceptance Scenario Mapping

### 7.1 Synthetic Mock Fixtures (No Real Resident/Plate Data)
- **Households**: `HO-SYN-01` (apartment `P0001`), `HO-SYN-02` (apartment `P0002`).
- **Vehicles** (eligible at `2027-01-01T00:00:00+07:00` `Asia/Bangkok`):
  - `v1`: `rawPlate = "29A-123.45"`, `canonicalPlate = "29A12345"`, `MOTO`, `HO-SYN-01`, `[2026-12-01T00:00+07:00, null)`
  - `v2`: `rawPlate = "29B 67890"`, `canonicalPlate = "29B67890"`, `MOTO`, `HO-SYN-01`, `[2026-12-15T00:00+07:00, null)`
  - `v3`: `rawPlate = "30C-999.99"`, `canonicalPlate = "30C99999"`, `CAR`, `HO-SYN-02`, `[2027-01-01T00:00+07:00, null)`
  - `v4` (ended): `rawPlate = "29D-111.11"`, `canonicalPlate = "29D11111"`, `MOTO`, `HO-SYN-02`, `[2026-01-01T00:00+07:00, 2026-11-01T00:00+07:00)`

### 7.2 Proposed UI Test Cases (`VehicleUiTest`) & Traceability

| UI Test ID | Scenario | Maps to AC / V-Case |
|---|---|---|
| `UI-V01` | `ADMIN` loads list, filters by household/plate/type/status, registers valid vehicle off-FX | AC01, V01/V05 |
| `UI-V02` | `ADMIN` ends membership and transfers vehicle between `HO-SYN-01` and `HO-SYN-02` | AC01, V03/V04 |
| `UI-V03` | `ADMIN` performs versioned `Correct` with bounded `reason` key; raw-only vs canonical change | AC01/AC02, V13/V14 |
| `UI-V04` | Client validation rejects invalid/non-ASCII plate, `raw > 20`, `validTo <= validFrom`, missing `reason` with 0 service calls | AC02, V05/V06 |
| `UI-V05` | Service `CONFLICT` (`OVERLAPPING_INTERVAL`, `STALE_VERSION`, `FROZEN_ISSUED_CUTOFF`, `MUTATION_CAPABILITY_DISABLED`) & `INCOMPLETE_DATA` / `AUDIT_ERROR` display safe messages | AC02, V07/V08/V09 |
| `UI-V06` | `UNKNOWN` outcome preserves exact `requestId` for explicit retry; `IDEMPOTENCY_PAYLOAD_MISMATCH` handled safely | AC02/AC03, V15 |
| `UI-V07` | `ACCOUNTANT` opens view in read-only mode (can filter/refresh; all mutation buttons disabled/hidden; 0 write calls) | AC03, V10 |
| `UI-V08` | Unauthorized role denied at construction with 0 service calls | AC03, V10 |
| `UI-V09` | Session logout / role change / same-user relogin invalidates view, clears table/form, discards late callbacks | AC03, V10 |
| `UI-V10` | Stale read response after filter change (`viewGeneration` mismatch) is discarded off-FX | AC04, V12 |
| `UI-V11` | Verified empty registry displays empty-state message cleanly vs `INCOMPLETE_DATA` error state | AC04, V12 |
| `UI-V12` | `close()` cancels pending read `Task`, unsubscribes `SessionContext`, and disables controls | AC04 |

---

## 8. API/DTO Dependencies & Questions Requiring Dev-1 Contract ACK

The UI depends on `VehicleService`, `VehicleViewRow`, `VehicleRecord`, `VehicleMembership`, `VehicleRegisterRequest`, `VehicleEndRequest`, `VehicleTransferRequest`, `VehicleCorrectRequest`, `VehicleResult<T>`, `VehicleType`, and `VehiclePlate` (provisional in PR #112). Before UI coding starts, Dev-1 must confirm:

1. **List/Search Query Scope (`Q1`)**: PR #112 only declares `listByHousehold(String maHo)`. Does UI also get a `listAll()` / `search(VehicleFilter)` method for viewing across households, or must `maHo` always be required?
2. **Membership/Revision Targeting (`Q2`)**: Per PR #112 Lead review #1 & #4, when a vehicle has multiple historical/future intervals, should `VehicleEndRequest`, `VehicleTransferRequest`, and `VehicleCorrectRequest` carry `membershipId` (and/or `revisionId`) in addition to `vehicleId` + `expectedVersion`?
3. **Bounded Correction Reason (`Q3`)**: PR #112 has `String reason` on `VehicleCorrectRequest`, whereas Lead review #2 requires bounded safe reason keys (no free text in audit). Will Dev-1 replace `String reason` with a `VehicleCorrectionReason` enum (or fixed key set) so UI renders a `ComboBox`?
4. **Typed `field` & Capability State (`Q4`)**: Will `VehicleResult.field` be a fixed enum/constant set (like `AgencyReportResult.Field`) for deterministic inline field highlighting? Also, should `VehicleService` expose a read-only `isMutationEnabled()` / `VehicleViewSnapshot` flag so `ADMIN` sees `MUTATION_CAPABILITY_DISABLED` proactively in the banner?
5. **`UNKNOWN` Retry & Canonical Digest (`Q5`)**: Confirm that reusing the caller's `UUID requestId` + identical DTO fields on `UNKNOWN` retry is sufficient for server-side canonical payload digest matching without requiring a client-computed hash.
6. **Temporal Input Granularity (`Q6`)**: Confirm whether `validFrom`, `validTo`, `endAt`, and `effectiveAt` accept `Instant` converted from `LocalDate` at `00:00:00` `Asia/Bangkok` or full date+time (`LocalDateTime` in `Asia/Bangkok`).

---

## 9. Concrete File-Level Implementation Plan (Blocked Pending PR #112 ACK)

| Order | File | Purpose |
|---|---|---|
| 1 | `src/main/java/com/bluemoon/controllers/VehicleController.java` | Main US-022 JavaFX controller (table, filters, off-FX `Task`s, session/generation fencing, RBAC, safe error mapping) |
| 2 | `src/main/java/com/bluemoon/controllers/VehicleMutationDialogs.java` | Package-private helper for Register / End / Transfer / Correct modal forms, client validation, and confirmation prompts |
| 3 | `src/main/java/com/bluemoon/controllers/VehicleModule.java` | `DashboardModule` wrapper (`view()`, `busyProperty()`, `close()`) + deferred `registration(...)` factory |
| 4 | `src/test/java/com/bluemoon/controllers/VehicleUiTest.java` | Mockable `VehicleService` JavaFX unit tests covering `UI-V01..UI-V12` |
| 5 | *(Deferred integration)* `src/main/java/com/bluemoon/views/ProductionModules.java` | Register `VehicleModule` only after PR #112 ACK, DAO/Service completion, and Lead integration approval |
