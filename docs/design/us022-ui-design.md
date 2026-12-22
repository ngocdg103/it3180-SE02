# US-022 JavaFX UI Design & Implementation Preparation (Aligned — Design-Only)

- **Status**: **DESIGN-ONLY ALIGNMENT** — no production controllers, no FXML, no `ProductionModules` edits, no self-merge, no `DONE` claim.
- **Base `main` SHA**: `977dac188b5daac0011fff4a91ec26fdc8f64dbe`
- **Requirements Authority**: Merged [PR #108](https://github.com/ngocdg103/it3180-SE02/pull/108) (`docs/design/us022-review-resolution.md`, BR22-01..08, C22-01..07, M22-01..06, AC01..04, V01..V20).
- **Referenced Contract**: [PR #112](https://github.com/ngocdg103/it3180-SE02/pull/112) (`docs/design/us022-api-ddl-contract.md`) at exact HEAD `43a8fdc747a125f14cf93024133c2a59c664af27` (tree `8de0153061f6e6da9c61902b314bb6452029dff4`), aligned with Dev-1 Q1–Q6 response ([PR #113 comment](https://github.com/ngocdg103/it3180-SE02/pull/113#issuecomment-7947416509)). PR #112 remains under targeted correction for **F1, F2, F4, and F5**.
- **Governance**: Preserves PR #98, US-017, and US-023 boundaries. Available for concrete US-017 QA fixes.

---

## 1. Q1–Q6 Alignment Matrix (vs Contract HEAD `43a8fdc`)

| Question | Dev-1 Resolution (`43a8fdc`) | UI Design Alignment |
|---|---|---|
| **Q1** List/Search Scope | `listByHousehold(String maHo)` only (`maHo` required, non-blank). No `listAll()` or unapproved search API. | Require non-blank `maHo` via household selector/input before loading; filter returned `List<VehicleViewRow>` client-side by plate, `VehicleType`, and interval status. |
| **Q2** Revision Targeting | `VehicleViewRow(vehicle, typeRevision, membershipRevision)`. `End`/`Transfer` take `expectedMembershipRevisionId`; `Correct` takes both `expectedTypeRevisionId` and `expectedMembershipRevisionId`. | Bind `TableView` directly to `VehicleViewRow`, display revision IDs in row/confirmation dialog, and pass exact `expectedVersion` + revision IDs verbatim. |
| **Q3** Correction Reason | Closed enum `VehicleCorrectionReason { PLATE_TYPO, TYPE_MISCLASSIFIED, HOUSEHOLD_CORRECTION, INTERVAL_CORRECTION }`. | Render non-editable `ComboBox<VehicleCorrectionReason>` with localized labels; require non-null selection; zero free-text reason input. |
| **Q4** Typed Field & Gate Visibility | Closed enum `VehicleField { NONE, REQUEST_ID, PLATE, TYPE, HOUSEHOLD, INTERVAL, VERSION, REVISION, PERIOD, FENCE, AUDIT, SESSION }`. No public `isMutationEnabled()` API; disabled gate returns `CONFLICT / MUTATION_CAPABILITY_DISABLED` (`field = FENCE`). | Map `VehicleField` deterministically to inline field highlights; surface disabled-capability banner reactively on `MUTATION_CAPABILITY_DISABLED` without adding a capability API. |
| **Q5** `UNKNOWN` Recovery | Client never computes SHA-256; UI retains and resubmits exact original `(UUID requestId, immutable request DTO)`. | Store exact pending DTO + `requestId` in `PendingMutation` on `UNKNOWN`; lock payload/UUID during retry; clear on terminal outcome or session invalidation. *(Backend immutable result reconstruction pending F4.)* |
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
  - `Mã xe` (`vehicle.vehicleId()`), `Biển số` (`vehicle.rawPlate()`), `Biển chuẩn` (`vehicle.canonicalPlate()`), `Loại xe` (`typeRevision.type()`), `Mã hộ` (`membershipRevision.maHo()`), `Hiệu lực từ` (`membershipRevision.validFrom()` in `Asia/Bangkok`), `Hiệu lực đến` (`membershipRevision.validTo()` or `"Không giới hạn"`), `Phiên bản` (`vehicle.version()` + tooltip with `typeRevisionId` / `membershipRevisionId`).

---

## 4. Revision Targeting & Mutation Workflows

### 4.1 Historical & Multi-Interval Revision Targeting
- Each row in `TableView` holds an immutable `VehicleViewRow(VehicleRecord vehicle, VehicleTypeRevision typeRevision, VehicleMembershipRevision membershipRevision)`.
- Selecting a row binds the exact `vehicleId`, `vehicle.version()`, `typeRevision.typeRevisionId()`, and `membershipRevision.membershipRevisionId()` into the action context.
- Confirmation dialogs for `End`, `Transfer`, and `Correct` **explicitly display** the target `vehicleId`, `rawPlate`, `maHo`, interval `[validFrom, validTo)`, `version`, and `membershipRevisionId` (plus `typeRevisionId` for `Correct`) so an admin cannot accidentally target the wrong historical/future interval.
- On `CONFLICT / STALE_VERSION` or `CONFLICT / STALE_REVISION`, clear the stale row selection, keep the error banner visible, and require a fresh `listByHousehold(maHo)` reload before retrying.

### 4.2 Workflows
| Workflow | Immutable Request DTO | Key Validations & Behavior |
|---|---|---|
| **Register** | `VehicleRegisterRequest(requestId, rawPlate, type, maHo, validFrom, validTo)` | `rawPlate` nonblank `<= 20`, canonical `^[A-Z0-9]{2,20}$`; `type != null`; `maHo` nonblank; `validFrom < validTo` (if `validTo != null`). |
| **End** | `VehicleEndRequest(requestId, vehicleId, expectedVersion, expectedMembershipRevisionId, endAt)` | Row selected; `endAt != null` and `endAt.isAfter(membershipRevision.validFrom())`. |
| **Transfer** | `VehicleTransferRequest(requestId, vehicleId, expectedVersion, expectedMembershipRevisionId, targetMaHo, effectiveAt)` | Row selected; `targetMaHo` nonblank and `!targetMaHo.equals(membershipRevision.maHo())`; `effectiveAt != null`. |
| **Correct** | `VehicleCorrectRequest(requestId, vehicleId, expectedVersion, expectedTypeRevisionId, expectedMembershipRevisionId, rawPlate, type, maHo, validFrom, validTo, reason)` | Row selected; plate/interval checks + non-null `VehicleCorrectionReason` from non-editable `ComboBox`. |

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
- On `SessionContext` invalidation (logout, role change, same-user relogin) or `close()`: set `closed = true`, increment `viewGeneration`, clear `PendingMutation` and table/form data, disable controls, and discard any late callback without touching other sessions.
- *Note*: Backend immutable result reconstruction on `UNKNOWN` replay (for same-canonical display edits) remains pending PR #112 **F4** correction.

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
  - `v1`: `VehicleRecord(101, "29A12345", "29A-123.45", 1, ...)`, `VehicleTypeRevision(1001, 101, MOTO, 2026-12-01+07:00, null, null, null, ...)`, `VehicleMembershipRevision(2001, 101, "HO-SYN-01", 2026-12-01+07:00, null, null, null, ...)`
  - `v2`: `VehicleRecord(102, "29B67890", "29B 67890", 0, ...)`, `VehicleTypeRevision(1002, 102, MOTO, ...)`, `VehicleMembershipRevision(2002, 102, "HO-SYN-01", 2026-12-15+07:00, null, null, null, ...)`
- Rows for `HO-SYN-02`:
  - `v3`: `VehicleRecord(103, "30C99999", "30C-999.99", 0, ...)`, `VehicleTypeRevision(1003, 103, CAR, ...)`, `VehicleMembershipRevision(2003, 103, "HO-SYN-02", 2027-01-01+07:00, null, null, null, ...)`
  - `v4` (ended): `VehicleRecord(104, "29D11111", "29D-111.11", 1, ...)`, `VehicleTypeRevision(1004, 104, MOTO, ...)`, `VehicleMembershipRevision(2004, 104, "HO-SYN-02", 2026-01-01+07:00, 2026-11-01+07:00, null, null, ...)`

### 8.2 `UI-V01..UI-V12` Expected Results
| ID | Scenario & Expected Result | AC / V-Case |
|---|---|---|
| `UI-V01` | Blank `maHo` blocked client-side (0 calls); `ADMIN` loads `HO-SYN-01` via `listByHousehold("HO-SYN-01")`, filters client-side, registers vehicle off-FX with `Asia/Bangkok` `Instant` | AC01, V01/V05 |
| `UI-V02` | `ADMIN` selects `v1` (`membershipRevisionId=2001`), ends or transfers with exact `±1s` `LocalDateTime` `Asia/Bangkok` precision; passes `(vehicleId, version, expectedMembershipRevisionId)` | AC01, V03/V04 |
| `UI-V03` | `ADMIN` runs `Correct` with `VehicleCorrectionReason` enum (`PLATE_TYPO`, etc.) passing `(expectedTypeRevisionId, expectedMembershipRevisionId)` | AC01/AC02, V13/V14 |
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

## 9. Provisional UI Port ACK, F1/F2/F4/F5 Dependencies & Final Delta Checklist

### 9.1 Provisional UI Port ACK
- **Provisional ACK** of the UI-facing `VehicleService` / `Vehicle*` DTO surface in PR #112 at HEAD `43a8fdc747a125f14cf93024133c2a59c664af27` (`listByHousehold`, `register`, `endMembership`, `transfer`, `correct`, `VehicleViewRow`, `VehicleRecord`, `VehicleTypeRevision`, `VehicleMembershipRevision`, `VehicleCorrectionReason`, `VehicleField`, `VehicleResult`, `VehicleType`, `VehiclePlate`).
- **Not final**: Final UI port ACK will be issued only after PR #112's remaining **F1, F2, F4, F5** findings are corrected and approved by Lead, referencing the exact approved contract HEAD.

### 9.2 Explicit Dependencies on Remaining PR #112 Corrections (F1, F2, F4, F5)
- **F1 (Retained canonical history & revision/source invariants)**: UI relies on `VehicleViewRow` returning consistent `(vehicle, typeRevision, membershipRevision)` after historical/canonical corrections without stale or cross-vehicle revision references.
- **F2 (Commit-time session/principal/generation check)**: UI session-invalidation fencing assumes backend refuses/rolls back commits if `SessionContext` is invalidated right before commit.
- **F4 (Immutable original result reconstruction & `PENDING`/`COMPLETED` lifecycle)**: UI `UNKNOWN` recovery (`PendingMutation` resubmitting exact `(requestId, DTO)`) relies on F4 storing/reconstructing an immutable original result (or ACKed immutable receipt DTO) even if a later same-canonical `rawPlate` correction occurs.
- **F5 (Schema CHECK & reader compatibility)**: No direct `VehicleService` UI signature change expected, but required before integrated billing+vehicle E2E.

### 9.3 Minimal Delta Checklist for Final ACK (Post-PR #112 Approval)
1. Verify `VehicleService` / `VehicleViewRow` / `VehicleResult` signatures in approved contract HEAD (especially any F4 immutable receipt DTO adjustment if `VehicleViewRow` changes).
2. Confirm `VehicleCorrectionReason` and `VehicleField` enum constants match `us022-ui-design.md` §1.
3. Issue final Dev-3 UI port ACK referencing the approved PR #112 contract HEAD.

---

## 10. File Boundaries & Concrete Implementation Sequence (Deferred Pending Coding Authorization)

1. `src/main/java/com/bluemoon/controllers/VehicleController.java` — Household-scoped list, client filters, off-FX `Task`s, `PendingMutation` (`UNKNOWN` recovery), session/generation fencing, RBAC, `VehicleField`/`ConflictReason` error mapping.
2. `src/main/java/com/bluemoon/controllers/VehicleMutationDialogs.java` — Package-private Register / End / Transfer / Correct modal forms, `Asia/Bangkok` → `Instant` conversion, revision confirmation summaries, `VehicleCorrectionReason` `ComboBox`.
3. `src/main/java/com/bluemoon/controllers/VehicleModule.java` — `DashboardModule` wrapper (`view()`, `busyProperty()`, `close()`).
4. `src/test/java/com/bluemoon/controllers/VehicleUiTest.java` — Mockable `VehicleService` JavaFX unit tests (`UI-V01..UI-V12`).
5. *(Deferred integration only)* `src/main/java/com/bluemoon/views/ProductionModules.java` — Wire `VehicleModule` only after Service/DAO completion and Lead integration approval.
