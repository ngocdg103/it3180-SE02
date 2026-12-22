# US-022 JavaFX UI Design & Implementation Preparation (Aligned — Design-Only)

- **Status**: **DESIGN-ONLY ALIGNMENT** — no production controllers, no FXML, no `ProductionModules` edits, no self-merge, no `DONE` claim.
- **Base `main` SHA**: `977dac188b5daac0011fff4a91ec26fdc8f64dbe`
- **Requirements Authority**: Merged [PR #108](https://github.com/ngocdg103/it3180-SE02/pull/108) (`docs/design/us022-review-resolution.md`, BR22-01..08, C22-01..07, M22-01..06, AC01..04, V01..V20).
- **Referenced Contract (APPROVED)**: [PR #112](https://github.com/ngocdg103/it3180-SE02/pull/112) (`docs/design/us022-api-ddl-contract.md`) at exact approved HEAD `ff474514df29130b74a1b3193d97ce3c2d3abb87` (tree `c8c4688b04ed7ef41002abf469954e7114ecb330`, formal Lead APPROVE [#6460278119](https://github.com/ngocdg103/it3180-SE02/pull/112#pullrequestreview-6460278119)). All F1–F5 findings are CLOSED at design level.
- **Governance**: Preserves PR #98, US-017, and US-023 boundaries. Available for concrete US-017 QA fixes.

---

## 1. Q1–Q6 Alignment Matrix (vs Approved Contract HEAD `ff47451`)

| Question | Approved Contract (`ff47451`) | UI Design Alignment |
|---|---|---|
| **Q1** List/Search Scope | `listByHousehold(String maHo)` only (`maHo` required, non-blank). No `listAll()` or unapproved search API. | Require non-blank `maHo` via household selector/input before loading; filter returned `List<VehicleViewRow>` client-side by plate, `VehicleType`, and interval status. |
| **Q2** Revision Targeting | `VehicleViewRow(VehicleIdentityRevision identity, VehicleTypeRevision typeRevision, VehicleMembershipRevision membershipRevision)` — 100% immutable revisions. `End`/`Transfer` take `(vehicleId, expectedVersion, expectedIdentityRevisionId, expectedMembershipRevisionId)`; `Correct` also takes `expectedTypeRevisionId`. | Bind `TableView` directly to `VehicleViewRow`, display revision IDs in row/confirmation dialog, and pass exact `expectedVersion` + `expectedIdentityRevisionId` + `expectedMembershipRevisionId` (plus `expectedTypeRevisionId` for `Correct`) verbatim. |
| **Q3** Correction Reason | Closed enum `VehicleCorrectionReason { PLATE_TYPO, TYPE_MISCLASSIFIED, HOUSEHOLD_CORRECTION, INTERVAL_CORRECTION }`. | Render non-editable `ComboBox<VehicleCorrectionReason>` with localized labels; require non-null selection; zero free-text reason input. |
| **Q4** Typed Field & Gate Visibility | Closed enum `VehicleField { NONE, REQUEST_ID, PLATE, TYPE, HOUSEHOLD, INTERVAL, VERSION, REVISION, PERIOD, FENCE, AUDIT, SESSION }`. No public `isMutationEnabled()` API; disabled gate returns `CONFLICT / MUTATION_CAPABILITY_DISABLED` (`field = FENCE`). | Map `VehicleField` deterministically to inline field highlights; surface disabled-capability banner reactively on `MUTATION_CAPABILITY_DISABLED` without adding a capability API. |
| **Q5** `UNKNOWN` Recovery | Client never computes SHA-256; server `payload_version=1` hashes `rawPlate` + expected versions/revisions; `vehicle_mutation_requests` stores `(result_identity_revision_id, result_type_revision_id, result_membership_revision_id)` so replay reconstructs exact original `VehicleViewRow` even after later edits. | Store exact pending DTO + `requestId` in `PendingMutation` on `UNKNOWN`; lock payload/UUID during retry on fresh service call; clear on terminal outcome or session invalidation. |
| **Q6** Temporal Conversion | All DTO timestamps are UTC `Instant`; business timezone `Asia/Bangkok`; half-open `[validFrom, validTo)`, `validFrom < validTo`, adjacent `end == start` allowed. | Convert `LocalDate` (default `00:00:00`) or `LocalDateTime` (`HH:mm:ss` for `±1s` V03 cutoff precision) in `ZoneId.of("Asia/Bangkok")` to UTC `Instant`; format display in `Asia/Bangkok`. |

---

## 2. Reusable JavaFX Modules & Controller Patterns

1. **Module Shell Integration (`DashboardModule` & `ModuleRegistration`)**:
   - `VehicleModule implements DashboardModule` exposing `Parent view()`, `ReadOnlyBooleanProperty busyProperty()`, `void close()`.
   - `ProductionModules.create(...)` is **not** edited here; registration (`Permission.VEHICLE_VIEW`) remains deferred until approved integration.
2. **Household Selection Infrastructure**:
   - Reuse existing household selection/input patterns (`HouseholdController` / `AgencyReportController` scope input) so `maHo` is explicitly selected/entered and validated non-blank before calling `VehicleService.listByHousehold(maHo)`.
3. **Off-FX Execution, Generation Fencing & Session Isolation**:
   - Assert `Platform.isFxApplicationThread()` at construction.
   - Run all `VehicleService` calls off-FX via `Task<?>` on a daemon worker; bind `busyProperty()` to `ProgressIndicator` and control disablement.
   - Increment `viewGeneration` on household change, reset, session invalidation, and `close()`; discard stale read callbacks.
   - Capture `boundAccount` and `boundSessionId = SessionContext.sessionIdFor(live)` at construction; listen via `SessionContext.addListener(...)` and verify `SessionContext.currentAccountForSession(boundSessionId)` on every callback (pattern: `AgencyReportController`).

---

## 3. Household-Scoped Listing, Search & Filtering

- **Required Scope**: `maHo` (`TextField` / household picker) must be non-blank before `loadButton` / `refreshButton` dispatches `service.listByHousehold(maHo)`. Empty `maHo` shows a prompt (`"Vui lòng chọn hoặc nhập mã hộ để tải danh sách phương tiện."`) with zero service calls.
- **Client-Side Filtering** (over the returned household `List<VehicleViewRow>`):
  - `plateSearchField`: substring match against `rawPlate` or normalized `canonicalPlate` (strip ASCII `' '`, `'.'`, `'-'`, uppercase).
  - `typeFilterBox`: `Tất cả`, `MOTO`, `CAR`.
  - `statusFilterBox`: `Tất cả`, `Đang hiệu lực` (`validFrom <= now && (validTo == null || now < validTo)`), `Đã kết thúc` (`validTo != null && !now.isBefore(validTo)`), `Chưa hiệu lực` (`now.isBefore(validFrom)`).
- **TableView (`TableView<VehicleRowItem>`) Columns**:
  - `Mã xe` (`identity.vehicleId()`), `Biển số` (`identity.rawPlate()`), `Biển chuẩn` (`identity.canonicalPlate()`), `Loại xe` (`typeRevision.type()`), `Mã hộ` (`membershipRevision.maHo()`), `Hiệu lực từ` (`membershipRevision.validFrom()` in `Asia/Bangkok`), `Hiệu lực đến` (`membershipRevision.validTo()` or `"Không giới hạn"`), `Phiên bản` (`identity.vehicleVersion()` + tooltip with `identityRevisionId` / `typeRevisionId` / `membershipRevisionId`).

---

## 4. Revision Targeting & Mutation Workflows

### 4.1 Historical & Multi-Interval Revision Targeting
- Each row in `TableView` holds an immutable `VehicleViewRow(VehicleIdentityRevision identity, VehicleTypeRevision typeRevision, VehicleMembershipRevision membershipRevision)`.
- Selecting a row binds the exact `identity.vehicleId()`, `identity.vehicleVersion()`, `identity.identityRevisionId()`, `typeRevision.typeRevisionId()`, and `membershipRevision.membershipRevisionId()` into the action context.
- Confirmation dialogs for `End`, `Transfer`, and `Correct` **explicitly display** the target `vehicleId`, `rawPlate`, `maHo`, interval `[validFrom, validTo)`, `vehicleVersion`, `identityRevisionId`, and `membershipRevisionId` (plus `typeRevisionId` for `Correct`) so an admin cannot accidentally target the wrong historical/future interval.
- On `CONFLICT / STALE_VERSION` or `CONFLICT / STALE_REVISION`, clear the stale row selection, keep the error banner visible, and require a fresh `listByHousehold(maHo)` reload before retrying.

### 4.2 Workflows
| Workflow | Immutable Request DTO | Key Validations & Behavior |
|---|---|---|
| **Register** | `VehicleRegisterRequest(requestId, rawPlate, type, maHo, validFrom, validTo)` | `rawPlate` nonblank `<= 20`, canonical `^[A-Z0-9]{2,20}$`; `type != null`; `maHo` nonblank; `validFrom < validTo` (if `validTo != null`). |
| **End** | `VehicleEndRequest(requestId, vehicleId, expectedVersion, expectedIdentityRevisionId, expectedMembershipRevisionId, endAt)` | Row selected; `endAt != null` and `endAt.isAfter(membershipRevision.validFrom())`. |
| **Transfer** | `VehicleTransferRequest(requestId, vehicleId, expectedVersion, expectedIdentityRevisionId, expectedMembershipRevisionId, targetMaHo, effectiveAt)` | Row selected; `targetMaHo` nonblank and `!targetMaHo.equals(membershipRevision.maHo())`; `effectiveAt != null`. |
| **Correct** | `VehicleCorrectRequest(requestId, vehicleId, expectedVersion, expectedIdentityRevisionId, expectedTypeRevisionId, expectedMembershipRevisionId, rawPlate, type, maHo, validFrom, validTo, reason)` | Row selected; plate/interval checks + non-null `VehicleCorrectionReason` from non-editable `ComboBox`. |

---

## 5. Validation, Error Handling & `UNKNOWN` Recovery

### 5.1 Typed Error Mapping (`VehicleResult<T>`)
- `VehicleResult` is `(Status status, T payload, ConflictReason conflictReason, VehicleField field)`.
- **`VehicleField` Inline Highlighting**: Deterministically maps `PLATE`, `TYPE`, `HOUSEHOLD`, `INTERVAL`, `VERSION`, `REVISION`, `PERIOD`, `FENCE`, `AUDIT`, `SESSION`, `REQUEST_ID`, `NONE` to the corresponding control/banner.
- **`ConflictReason` Handling**:
  - `DUPLICATE_PLATE_INTERVAL` / `OVERLAPPING_INTERVAL` → safe overlap message (`INTERVAL`/`PLATE`).
  - `STALE_VERSION` / `STALE_REVISION` → prompt reload of `maHo` list (`VERSION`/`REVISION`).
  - `FROZEN_ISSUED_CUTOFF` → explain issued billing period freeze (`PERIOD`).
  - `IDEMPOTENCY_PAYLOAD_MISMATCH` → clear pending `UNKNOWN` slot and require a fresh request (`REQUEST_ID`).
  - `MUTATION_CAPABILITY_DISABLED` → surface reactive disabled-capability banner (`FENCE`); keep read-only listing usable without adding any capability-query API.

### 5.2 `UNKNOWN` Recovery & Session Invalidation
- On `Status.UNKNOWN`, store the **exact immutable request DTO** (which already holds the original `UUID requestId`) in `PendingMutation`.
- UI locks payload editing and UUID regeneration for that pending operation, exposing **"Thử lại / Đối soát cùng mã yêu cầu"** which resubmits the identical DTO instance.
- Only a terminal outcome (`SUCCESS` or non-`UNKNOWN` failure) or explicit user cancel-of-retry clears `PendingMutation`.
- On `SessionContext` invalidation (logout, role change, same-user relogin) or `close()`:
  - **Before commit admission**: backend `SessionContext.admitCommit` returns `false`, rolls back all writes, and throws `AccessDeniedException`; UI revokes access immediately and suppresses late callbacks.
  - **After commit admission**: an already-admitted transaction may finish committing outside `SessionContext.class`, while UI still **immediately** revokes access (`closed = true`, `viewGeneration++`, clears `PendingMutation`/table/form, disables all controls) and **suppresses** any stale post-invalidation callback on the FX thread (`closed || capturedGen != viewGeneration || !isLiveAuthorizedSession()`), never publishing into the old or replacement session.
  - **Nonblocking FX**: `SessionContext.admitCommit` is O(1) in-memory and releases the session monitor before JDBC commit/rollback, so FX invalidation and getters never block on a vehicle DB commit.

---

## 6. Time Handling (`Asia/Bangkok` → UTC `Instant`)

- Business-local inputs support `LocalDate` (converted via `date.atStartOfDay(ZoneId.of("Asia/Bangkok")).toInstant()`) and optional `HH:mm:ss` (`LocalDateTime.atZone(ZoneId.of("Asia/Bangkok")).toInstant()`) to support `±1s` cutoff boundary verification (V03).
- All displayed timestamps format `Instant` using `ZoneId.of("Asia/Bangkok")`.
- Client validation enforces half-open `[validFrom, validTo)`: `validTo == null || validFrom.isBefore(validTo)`. Adjacent intervals (`prev.validTo.equals(next.validFrom)`) are permitted.

---

## 7. RBAC (`ADMIN` vs `ACCOUNTANT`) & Loading/Cancellation

- **`ADMIN`**: Full access to household-scoped listing, client filters, and Register/End/Transfer/Correct actions.
- **`ACCOUNTANT`**: `VEHICLE_VIEW` read-only mode — household-scoped listing, client filters, and refresh enabled; Register/End/Transfer/Correct buttons disabled and hidden; zero mutation calls.
- **Unauthorized**: Controls disabled at construction, zero service calls.
- **Loading/Cancellation**: Read `Task`s are cancellable on `maHo` change or `close()` via `viewGeneration++` + `cancelActiveTask()`; while a mutation `Task` is in flight, `maHo` change and other actions are disabled (`busy = true`).

---

## 8. Updated Mock Fixtures & `UI-V01..UI-V12` Expected Results

### 8.1 Synthetic Fixtures (`VehicleViewRow` Shape)
- Households: `HO-SYN-01` (`P0001`), `HO-SYN-02` (`P0002`).
- Cutoff reference: `2027-01-01T00:00:00+07:00` (`2026-12-31T17:00:00Z`).
- Rows for `HO-SYN-01`:
  - `v1`: `VehicleIdentityRevision(501, 101, "29A12345", "29A-123.45", 1, null, null, ...)`, `VehicleTypeRevision(1001, 101, MOTO, 2026-12-01+07:00, null, null, null, ...)`, `VehicleMembershipRevision(2001, 101, "HO-SYN-01", 2026-12-01+07:00, null, null, null, ...)`
  - `v2`: `VehicleIdentityRevision(502, 102, "29B67890", "29B 67890", 0, null, null, ...)`, `VehicleTypeRevision(1002, 102, MOTO, ...)`, `VehicleMembershipRevision(2002, 102, "HO-SYN-01", 2026-12-15+07:00, null, null, null, ...)`
- Rows for `HO-SYN-02`:
  - `v3`: `VehicleIdentityRevision(503, 103, "30C99999", "30C-999.99", 0, null, null, ...)`, `VehicleTypeRevision(1003, 103, CAR, ...)`, `VehicleMembershipRevision(2003, 103, "HO-SYN-02", 2027-01-01+07:00, null, null, null, ...)`
  - `v4` (ended): `VehicleIdentityRevision(504, 104, "29D11111", "29D-111.11", 1, null, null, ...)`, `VehicleTypeRevision(1004, 104, MOTO, ...)`, `VehicleMembershipRevision(2004, 104, "HO-SYN-02", 2026-01-01+07:00, 2026-11-01+07:00, null, null, ...)`

### 8.2 `UI-V01..UI-V12` Expected Results
| ID | Scenario & Expected Result | AC / V-Case |
|---|---|---|
| `UI-V01` | Blank `maHo` blocked client-side (0 calls); `ADMIN` loads `HO-SYN-01` via `listByHousehold("HO-SYN-01")`, filters client-side, registers vehicle off-FX with `Asia/Bangkok` `Instant` | AC01, V01/V05 |
| `UI-V02` | `ADMIN` selects `v1` (`identityRevisionId=501`, `membershipRevisionId=2001`), ends or transfers with exact `±1s` `LocalDateTime` `Asia/Bangkok` precision; passes `(vehicleId, version, expectedIdentityRevisionId, expectedMembershipRevisionId)` | AC01, V03/V04 |
| `UI-V03` | `ADMIN` runs `Correct` with `VehicleCorrectionReason` enum (`PLATE_TYPO`, etc.) passing `(expectedIdentityRevisionId, expectedTypeRevisionId, expectedMembershipRevisionId)` | AC01/AC02, V13/V14 |
| `UI-V04` | Client validation rejects invalid/non-ASCII plate, `raw > 20`, `validTo <= validFrom`, missing `VehicleCorrectionReason` with 0 service calls | AC02, V05/V06 |
| `UI-V05` | Typed `VehicleField` + `ConflictReason` (`OVERLAPPING_INTERVAL`, `STALE_VERSION`, `STALE_REVISION`, `FROZEN_ISSUED_CUTOFF`, `MUTATION_CAPABILITY_DISABLED`) & `INCOMPLETE_DATA` / `AUDIT_ERROR` map deterministically; `MUTATION_CAPABILITY_DISABLED` shows banner without new capability API | AC02, V07/V08/V09 |
| `UI-V06` | `UNKNOWN` retains exact immutable DTO + `UUID requestId`; retry resubmits identical DTO; `IDEMPOTENCY_PAYLOAD_MISMATCH` clears pending retry safely | AC02/AC03, V15 |
| `UI-V07` | `ACCOUNTANT` loads `listByHousehold(maHo)` and filters client-side; all mutation buttons disabled/hidden; 0 write calls | AC03, V10 |
| `UI-V08` | Unauthorized role disabled at construction with 0 service calls | AC03, V10 |
| `UI-V09` | Logout / role change / same-user relogin clears `PendingMutation`, table, and form; discards late callbacks | AC03, V10 |
| `UI-V10` | Stale `listByHousehold` response after `maHo` change (`viewGeneration` mismatch) is discarded off-FX | AC04, V12 |
| `UI-V11` | Verified empty `listByHousehold` (`[]`) shows empty placeholder vs `INCOMPLETE_DATA` error state | AC04, V12 |
| `UI-V12` | `close()` cancels pending read `Task`, clears `PendingMutation`, unsubscribes `SessionContext`, disables controls | AC04 |

---

## 9. Formal Final UI Port ACK & Remaining Implementation Dependencies

### 9.1 Formal Final UI Port ACK
- **FINAL UI PORT ACK (Dev-3)** of the UI-facing `VehicleService` / `Vehicle*` DTO surface in approved PR #112 at exact HEAD `ff474514df29130b74a1b3193d97ce3c2d3abb87` (tree `c8c4688b04ed7ef41002abf469954e7114ecb330`):
  - `VehicleService` (`listByHousehold`, `register`, `endMembership`, `transfer`, `correct`)
  - `VehicleViewRow(VehicleIdentityRevision, VehicleTypeRevision, VehicleMembershipRevision)`
  - `VehicleIdentityRevision`, `VehicleTypeRevision`, `VehicleMembershipRevision`
  - `VehicleRegisterRequest`, `VehicleEndRequest`, `VehicleTransferRequest`, `VehicleCorrectRequest` (with `expectedIdentityRevisionId` / `expectedTypeRevisionId` / `expectedMembershipRevisionId`)
  - `VehicleCorrectionReason`, `VehicleField`, `VehicleResult<T>`, `VehicleType`, `VehiclePlate`
  - F2 nonblocking commit-admission & post-invalidation callback-suppression semantics (`§5.2`).

### 9.2 Remaining Implementation Dependencies (Before UI Coding Starts)
1. **PR #112 merge & coding authorization**: Lead merges approved PR #112 and issues explicit coding authorization + capacity confirmation.
2. **Dev-1 shared API/SessionContext/Auth coordination**: Dev-1 lands shared `com.bluemoon.{models,services}.Vehicle*` types and `SessionContext.admitCommit` / `AuthService` lock-ordering adaptation before integrated compilation (Dev-3 can develop against agreed mock `VehicleService` once authorized).
3. **PO fixture delta ACK**: PO confirms final revision/replay/session fixture delta (`Eng-S1..S6` / matrix rows 1–3).
4. **US-023**: Remains uncommitted and `BLOCKED FOR CODING`.

---

## 10. File Boundaries & Concrete Implementation Sequence (Deferred Pending Coding Authorization)

1. `src/main/java/com/bluemoon/controllers/VehicleController.java` — Household-scoped list, client filters, off-FX `Task`s, `PendingMutation` (`UNKNOWN` recovery), session/generation fencing, RBAC, `VehicleField`/`ConflictReason` error mapping.
2. `src/main/java/com/bluemoon/controllers/VehicleMutationDialogs.java` — Package-private Register / End / Transfer / Correct modal forms, `Asia/Bangkok` → `Instant` conversion, revision confirmation summaries, `VehicleCorrectionReason` `ComboBox`.
3. `src/main/java/com/bluemoon/controllers/VehicleModule.java` — `DashboardModule` wrapper (`view()`, `busyProperty()`, `close()`).
4. `src/test/java/com/bluemoon/controllers/VehicleUiTest.java` — Mockable `VehicleService` JavaFX unit tests (`UI-V01..UI-V12`).
5. *(Deferred integration only)* `src/main/java/com/bluemoon/views/ProductionModules.java` — Wire `VehicleModule` only after Service/DAO completion and Lead integration approval.
