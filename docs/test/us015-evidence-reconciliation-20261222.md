# BÁO CÁO QA — US-015 EVIDENCE PUBLICATION & US-022 ROLLING INDEPENDENT VERIFICATION

- **Ngày thực hiện:** `2026-12-22` (`Asia/Ho_Chi_Minh`, UTC+7)
- **Người thực hiện:** Independent QA — Phạm Gia Kiên (`kitnee`)
- **Repository:** `https://github.com/ngocdg103/it3180-SE02`
- **Snapshot `origin/main` đã fetch:** `d59d35354ab067314205401abb5818b947eb3fd2` (tree `5d4058728db33a88c141a8fe17d7bf8b784795c4`, Merge PR `#116`)
- **Tuân thủ nguyên tắc QA:** Không sửa production code, không tự push, không tự merge, không chạy lại suite US-015, không nhân đôi debug MySQL của Dev, không kích hoạt navigation, không bịa đặt bằng chứng BQT thật.

---

## TÓM TẮT KẾT LUẬN (EXECUTIVE VERDICT)

| Hạng mục | Verdict QA | Trạng thái & Hành động tiếp theo |
|---|---|---|
| **Priority 1 — US-015 Evidence Publication** (`#69`, `#74`, `#76`) | **ACCEPT (PASS) — READY FOR EVIDENCE-ONLY PR** | Báo cáo gốc `docs/test/us015-independent-qa-report.md` khớp **100% SHA-256** (`5AF29EFF1BEA20CF115D5140A27C8DB2233F53D88B96A88F2058C984621FD29B`). PR `#76` **đã CLOSED/MERGED** nên không thể push trực tiếp vào `#76`; cần user/Lead tạo **dedicated evidence-only PR** (QA không tự push theo quy tắc an toàn). Formal GitHub reviews trên `#69/#74/#76` vẫn rỗng (`0`) cho `DEC-12/13`. |
| **Priority 2 — US-022 Rolling Independent Verification** (`#118`, `#119`, `#120`) | **COMPONENT PASS (`27/27`) / INTEGRATION BLOCKED (DO NOT MERGE)** | Kiểm thử thành phần không phụ thuộc MySQL trên PR `#119` (`dd5cb6e0`, đồng bộ trên `#118` `84002b6a`) đạt **`27/27 PASS`** (`UI-V01..V12`, RBAC, session invalidation, stale callback, `UNKNOWN` immutable retry, contract, config, navigation disabled). **KHÔNG tuyên bố integration-ready** do các lỗi thực thi nghiêm trọng đã xác nhận độc lập trên mã nguồn `#118` và `#120`. |
| **US-004 AC12 (Authentic & Academic Scope)** (`#48`, `#49`) | **PARTIAL / AC12 BLOCKED** | Bảo toàn nguyên trạng `AC12` gốc (chưa thỏa mãn dữ liệu BQT thật). Ghi nhận ủy quyền phạm vi học thuật `AC12-R1` (PO đang chuẩn bị baseline dưới prompt `22087`); chưa chạy lại test mới, không bypass `BaselineEvidenceVerifier`, không migration production. |

---

## 1. PRIORITY 1 — US-015 EVIDENCE PUBLICATION & RECONCILIATION

### 1.1. Xác minh tệp báo cáo QA độc lập gốc

- **Đường dẫn gốc (local, đang ở trạng thái `untracked` trong workspace):** `D:\sv_it\kiencode\software\BTL\docs\test\us015-independent-qa-report.md`
- **SHA-256 kiểm tra thực tế:** `5AF29EFF1BEA20CF115D5140A27C8DB2233F53D88B96A88F2058C984621FD29B` (**EXACT MATCH** với expected hash)
- **Bảo toàn nguyên trạng:** Không chỉnh sửa nội dung, ngày lập (`15/12/2026`), tác giả (`Phạm Gia Kiên / kitnee`), hay các giới hạn lịch sử trong file gốc.

### 1.2. Định danh Candidate / Tree & Tính áp dụng đối với `origin/main`

| Thành phần | Commit / Tree SHA | Kết quả đối soát với `origin/main` (`d59d3535`) |
|---|---|---|
| **Tested candidate (`#76` gốc)** | `8d878b53aebb20f32f0fe6acc58fa9b539531e88` | Tree `3249f8de8a4691c152bcc2e1c63888ecf4d50acf` |
| **PR `#76` Final HEAD** | `09ab677ba41ef649a8fe5e8c8fe935cdf1ce44cd` | Tree `3249f8de8a4691c152bcc2e1c63888ecf4d50acf` (CLOSED / MERGED) |
| **Merge commit (`#76`)** | `d9250c9be59294663a77ba9c1b493d7ef1c27da1` | `git diff --stat 8d878b53..d9250c9b` = **rỗng (`0` file khác biệt)** |
| **Diff `8d878b53..origin/main` (US-015 paths)** | `d59d35354ab067314205401abb5818b947eb3fd2` | Chỉ đổi **1 file**: `src/main/java/com/bluemoon/dao/ResidenceTimeline.java` (`+2/-1`, đổi `FOR UPDATE` -> `FOR SHARE` ở nhánh `lock == true`). |

- **Tính áp dụng:** `CurrentVerifiedResidenceSource.java` gọi `ResidenceTimeline.current(connection, id, false)` (`lock = false`). Nhánh locking không được US-015 sử dụng → **bằng chứng QA trên `8d878b53` áp dụng đầy đủ cho `d9250c9b` và `origin/main` (`d59d3535`)**. **Không chạy lại test US-015.**
- **Navigation check:** `ProductionModules.java` không đăng ký US-015 → production navigation tiếp tục **DISABLED**.

### 1.3. Tổng hợp kết quả QA độc lập được bảo toàn (`8d878b53`, MySQL `8.0.46`)

- **Automated tests:** **`143/143 PASS`** (`0 FAIL / 0 ERROR / 0 SKIP`) — gồm `39` US-015 tests + `104` regression tests.
- **Independent probes (`QaUs015Probe`):** **`8/8 PASS`**.
- **Acceptance Criteria:** **`AC01–AC04 PASS`**.
- **Lịch sử & giới hạn được giữ nguyên:** Dữ liệu kiểm thử là `SYNTHETIC_TEST_ONLY` / new registrations trên DB `*_test` (không thay thế BQT thật của US-004 AC12). Lần chạy fixture ban đầu của PO (`po015`, PR `#77`) có 4 setup ERRORs được giữ nguyên trong hồ sơ PO. Formal GitHub reviews (`pulls/76/reviews`) hiện bằng **`0`**.

### 1.4. Hướng dẫn xuất bản lên GitHub (do quy tắc cấm tự push & PR `#76` đã merged)

Vì PR `#76` đã `closed/merged` và phiên QA bị cấm tự `git push` / tự `merge`, **chưa có URL commit/PR mới trên GitHub cho file báo cáo gốc**. Để xuất bản ngay cho Lead và PO theo đúng `DEC-12/13`, đề nghị user chạy:

```powershell
git fetch origin main
git checkout -b docs/us015-qa-evidence origin/main
git add docs/test/us015-independent-qa-report.md
Copy-Item D:\sv_it\kiencode\software\qa-beacon\reports\QA_US-015_20261222_222552.md docs/test/us015-evidence-reconciliation-20261222.md
git add docs/test/us015-evidence-reconciliation-20261222.md
git commit -m "docs(us015): publish original independent QA report and reconciliation"
git push -u origin docs/us015-qa-evidence
```

Sau đó mở **evidence-only PR** nhắm vào `main` và dẫn link PR đó vào PR `#76`, đồng thời Lead/Reviewer ghi nhận formal cross-review disposition cho exact merged content (`3249f8de8a4691c152bcc2e1c63888ecf4d50acf`) để PO đóng WBS `2.4.1.4.1`.

---

## 2. PRIORITY 2 — US-022 ROLLING INDEPENDENT VERIFICATION

> **Phân biệt rõ:** Phần dưới đây là **Component Verification PASS** trên các kiểm thử độc lập không phụ thuộc MySQL (theo PR `#112` contract & QA guardrails). **KHÔNG phải** final integrated QA ACCEPT — tích hợp bị **BLOCKED** bởi các lỗi DDL/Service/Grants đã xác nhận.

### 2.1. Định danh chính xác các Candidate đã kiểm tra

| PR | Branch | State | HEAD SHA | Tree SHA | Vai trò |
|---|---|---|---|---|---|
| **PR `#118`** | `feature/us022-api-service` | `OPEN` | `84002b6aa39b0384e9dffd42ece6b26bd0b17b77` | `7bb016a33472f6644967fe2def6e30c759021e0a` | API, Service, DDL, Billing, `desktop-grants.json`, `provision.py` |
| **PR `#119`** | `feature/us022-ui` | `OPEN` | `dd5cb6e0dea4ac7f314000f108b658ee11ea4983` | `49784a4764ab0c9157525c5494fa053d19d0d69a` | JavaFX UI (`VehicleController`, `VehicleModule`, `VehicleMutationDialogs`, `VehicleUiTest`), đã sync `#118` `84002b6a` |
| **PR `#120`** | `feature/us022-vehicle-dao` | `OPEN` | `864faf584f500bfab6d7adc363c5434648a056c5` | `49e6e1d79a27e8acd00777ed1ed8d31ea31b903b` | `VehicleDAO` (báo cáo lỗi trigger & scoped grants `1142`) |

### 2.2. Kết quả kiểm thử thành phần độc lập (worktree `.worktrees/pr119-qa` @ `dd5cb6e0`)

Lệnh thực thi: `mvn.cmd -o -B test "-Dtest=VehicleUiTest,VehicleContractTest,VehicleServiceTest,VehicleBillingConfigTest,SessionCommitAdmissionTest,ProductionNavigationTest" "-Dsurefire.useManifestOnlyJar=false"` (JDK `17.0.12`, Maven `3.9.9`, Windows 11).

**Tổng hợp: `27/27 PASS` (`0 FAIL / 0 ERROR / 0 SKIP`, `BUILD SUCCESS`, `02:10 min`).**

| Suite | Kết quả | Chi tiết testcase đã xác minh |
|---|---|---|
| **`VehicleUiTest` (`UI-V01..V12`)** | **`12/12 PASS`** | `uiV01HouseholdScopedListingClientFiltersAndOffFxRegister` (`0.06s`), `uiV02RevisionAwareEndAndTransferWithBangkokCutoffPrecision` (`0.504s`), `uiV03VersionedCorrectWithClosedReasonEnumAndExpectedRevisions` (`0.08s`), `uiV04ClientValidationRejectsInvalidInputsWithZeroServiceCalls` (`0.007s`), `uiV05TypedFieldAndConflictErrorMappingIncludingDisabledCapability` (`0.059s`), `uiV06UnknownRetainsExactImmutableDtoAndUuidForRetryAndHandlesMismatch` (`0.089s`), `uiV07AccountantReadOnlyModeHidesAndDisablesAllMutations` (`0.039s`), `uiV08UnauthorizedRoleDeniedAtConstructionWithZeroServiceCalls` (`0.005s`), `uiV09SessionInvalidationClearsPendingMutationAndSuppressesLateCallbacks` (`0.044s`), `uiV10StaleReadCallbackDiscardedOnHouseholdReload` (`0.025s`), `uiV11VerifiedEmptyDistinguishedFromIncompleteData` (`0.032s`), `uiV12CloseAndVehicleModuleLifecycleCancelReadTaskAndDisableControls` (`0.024s`). |
| **`ProductionNavigationTest`** | **`4/4 PASS`** | `registrationsUseRequiredPermissionsAndUniqueIds`, `residentCannotOpenEitherModuleEvenThroughDirectControllerCall`, `accountantCanOpenActualModulesAndRecoverFromUnavailableDatabase`, `adminCanOpenActualModulesAndRecoverFromUnavailableDatabase`. |
| **`VehicleContractTest`** | **`4/4 PASS`** | `plateCanonicalizationNormalizesAsciiAndRejectsInvalid`, `immutableRevisionsAndViewRowEnforceSameVehicleAndHalfOpenIntervals`, `resultInvariantsEnforceNullPayloadOnFailure`, `billingSourceStatesAndRequestsValidate`. |
| **`VehicleServiceTest`** | **`3/3 PASS`** | `rbacAllowsAccountantReadAndDeniesAccountantWrite`, `registerWritesOnlySevenApprovedAuditKeysAndRollsBackOnAuditFailure`, `mutationDisabledFailsClosedAndRollsBack`. |
| **`SessionCommitAdmissionTest`** | **`2/2 PASS`** | `admitCommitSucceedsForLiveGenerationAndFailsAfterLogoutOrReloginOrRoleChange`, `clearAndGettersRemainNonblockingWhileJdbcCommitIsDelayedOutsideSessionLock`. |
| **`VehicleBillingConfigTest`** | **`2/2 PASS`** | `activationPeriodAndFeatureFlagControlActiveState`, `missingOrDuplicateTypeToFeeMappingFailsCompletenessCheck`. |

### 2.3. Kiểm tra tĩnh RBAC, Session Invalidation, `UNKNOWN` Retry & Navigation Disabled

- **Navigation disabled:** Xác nhận trực tiếp trong `src/main/java/com/bluemoon/views/ProductionModules.java` trên `dd5cb6e0` — **không có** đăng ký `VehicleModule` (chỉ có `AuditLogModule` và `DebtModule`). Javadoc `VehicleModule.java` ghi rõ chưa đăng ký cho đến khi hoàn tất tích hợp.
- **RBAC & Session invalidation (`VehicleController.java`):** Kiểm tra `isAuthorizedViewer(live)` và `liveSessionId <= 0L` ngay khi khởi tạo; `ACCOUNTANT` chỉ xem (`canMutate = false`, ẩn/vô hiệu mọi nút ghi); mọi callback dùng `capturedGen != viewGeneration || !isLiveAuthorizedSession()`; khi session invalid hoặc `close()` thì tăng `viewGeneration++`, xóa `pendingMutation`, xóa bảng & form.
- **Immutable `UNKNOWN` retry (`VehicleController.java`):** Lưu `PendingMutation(actionName, request, executor)` nguyên bản với `request` bất biến và đúng `UUID` gốc; chỉ cho phép nhấn *Thử lại cùng mã yêu cầu* hoặc *Hủy bỏ*; khi còn pending thì khóa không tạo mutation mới.

### 2.4. Xác nhận độc lập các Blocker tích hợp đang mở (PR `#118` & `#120` — `BLOCKED`)

Không nhân đôi việc debug MySQL của Dev-2; QA đã **xác nhận trực tiếp trên mã nguồn** PR `#118` (`84002b6a`) các lỗi nghiêm trọng chặn tích hợp:

1. **`QA-DDL-01` — Lỗ hổng bất biến case-insensitive trên trigger retirement (`us022_vehicles.sql`):**
   - `raw_plate VARCHAR(20)` và `ma_ho VARCHAR(20)` dùng collation mặc định `utf8mb4_0900_ai_ci` (case-insensitive).
   - `trg_vir_immutable_update` kiểm tra `NEW.raw_plate <> OLD.raw_plate` và `trg_vmr_immutable_update` kiểm tra `NEW.ma_ho <> OLD.ma_ho` mà không so sánh byte-exact (`BINARY`/binary collation). Cho phép sửa đổi chữ hoa/thường (`PROBE-11 -> probe-11`, `H1 -> h1`) cùng lúc với `superseded_at`! *(Khớp với báo cáo thực nghiệm trên MySQL 8.0.46/8.4.0 của Dev-2 tại comment `#7956048976`.)*
2. **`VehicleServiceImpl.correct()` — Crash `IllegalArgumentException` khi sửa hiển thị cùng biển chuẩn:**
   - Mã nguồn `VehicleServiceImpl.java`: `List<String> keys = new ArrayList<>(Set.of(current.canonicalPlate(), newCanonical));`.
   - Khi `current.canonicalPlate().equals(newCanonical)` (sửa hiển thị `rawPlate` hợp lệ theo `BR22-03`), `Set.of(x, x)` ném ngay `IllegalArgumentException: duplicate element`.
3. **`tools/managed-export/provision.py` — Regex cắt cụt thân trigger tại dấu `;` đầu tiên:**
   - Dòng `re.findall(r'CREATE TRIGGER (\w+).*?FOR EACH ROW\s+(.*?)(?:\$\$|;)', script, re.S)` dừng ngay tại dấu chấm phẩy đầu tiên trong thân `BEGIN ... END$$`, khiến cả 6 trigger US-022 sai lệch với `information_schema.triggers.ACTION_STATEMENT` khi provisioning.
4. **`database/managed-export/desktop-grants.json` — Thiếu quyền khóa `SELECT ... FOR UPDATE` (`ERROR 1142`):**
   - `billing_vehicle_fence` chỉ có `"SELECT": true` và `vehicle_plate_keys` chỉ có `"SELECT": true, "INSERT": ["canonical_plate"]`. Trên MySQL 8.0/8.4, `SELECT ... FOR UPDATE` trả về `ERROR 1142` khi thiếu năng lực khóa tối thiểu (Dev-2 đã xác nhận trên cả 2 engine tại comments `#7956509995`, `#7956658103`).

**Các mục chưa kiểm thử tích hợp (`NOT RUN` — chờ bản sửa của Dev-1 & Dev-2):** MySQL migration/trigger collation fix, audit durability (`append_desktop_audit` + 7 metadata keys + rollback), correction same-canonical & plate-reuse (`V13`), concurrency/fence (`V09`, `V14`, `V16`, `Eng-S1..S6`), scoped desktop provisioning & grants.

---

## 3. US-004 — TRẠNG THÁI `AC12` & GHI NHẬN PHẠM VI HỌC THUẬT `AC12-R1`

- **Trạng thái hiện tại:** Giữ nguyên **`PARTIAL / AC12 BLOCKED`** (`PR #48`, `#49`).
- **Bảo toàn nguyên tắc:**
  - `AC12` gốc (yêu cầu dữ liệu BQT thật `VERIFIED_BQT`) **chưa được thỏa mãn**.
  - Không bịa đặt sổ BQT thật, không bypass `BaselineEvidenceVerifier.UNAVAILABLE`, không sửa production code, không thực thi migration production.
- **Ghi nhận scope revision được owner phê duyệt:** Dự án chuyển sang sử dụng dữ liệu `TEST/DEMO` giả lập có gắn nhãn rõ ràng cho nghiệm thu Sprint học thuật; PO đang chuẩn bị baseline chính thức **`AC12-R1`** theo prompt `22087`.
- **Kế hoạch sau khi `AC12-R1` được phê duyệt:** Đối soát bằng chứng synthetic hiện có của `#48/#49` (kể cả `257/257` kết quả dev PASS — không thay thế nghiệm thu độc lập của QA), chỉ chạy các check độc lập còn thiếu (provenance, baseline integrity, SHA-256, `priorPresentStatus`, audit atomicity, rollback, không có sự kiện lịch sử giả, bảo toàn hóa đơn đã phát hành, từ chối đổi nhãn synthetic thành `VERIFIED_BQT`), và xuất bản verdict học thuật **tách biệt** với `AC12` gốc.

---

## 4. ĐỀ XUẤT THAO TÁC TRÊN GITHUB UI & DỌN DẸP

- **US-015 (`#69`, `#74`, `#76`):** User tạo nhánh & mở **evidence-only PR** chứa `docs/test/us015-independent-qa-report.md` (hash `5AF29EFF...`) + báo cáo đối soát này; Lead ghi formal review disposition (`DEC-12/13`) để PO đóng WBS `2.4.1.4.1`.
- **US-022 (`#118`, `#119`, `#120`):** **DO NOT MERGE / Request changes** trên `#118` để Dev-1 sửa 4 blocker đã xác nhận (`QA-DDL-01` trigger binary compare, `VehicleServiceImpl` `Set.of`, `provision.py` delimiter-aware regex, `desktop-grants.json` least-privilege locking capability + metadata/reuse). PR `#119` có thể ghi nhận **Component UI PASS (`12/12`)**, nhưng vẫn chờ bản `#118` + `#120` sửa xong để QA chạy lại integrated acceptance.
- **US-004 (`#48`, `#49`):** Giữ `PARTIAL / AC12 BLOCKED`, chờ PO ban hành `AC12-R1`.
- **Dọn dẹp:** Đã xóa `.qa-tmp/` và `.worktrees/` sau khi hoàn thành (giữ nguyên file untracked `docs/test/us015-independent-qa-report.md` của workspace).
