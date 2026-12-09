# US-004 UI — Biến động cư trú (Dev-3, WBS 2.1.2.2.2) — handoff (tích hợp #48, DRAFT)

Baseline `origin/main` `34c4815` (gồm #35/#42/#45). Yêu cầu: `SPRINT2_RequirementsBaseline.md` US-004-S2-AC01..13 (AC10..13 bổ sung theo #45).
DAO `2.1.2.2.1` và nghiệp vụ/ghép `2.1.2.2.3` thuộc **Dev-2** (#48). PR này **không** chứa DAO, Service thật hay migration. Test trong PR dùng mock Service; đường chạy Service thật nằm ở nhánh tích hợp (mục 4).

## 1. Màn hình (`ResidenceChangeController`)

`new ResidenceChangeController(ResidenceService, ResidentService, maHo, busyChanged)` → `view()`; `close()` khi rời màn.

- Trái: danh sách cư dân của hộ (`ResidentService.getHousehold`, đã có từ US-002). Chọn một người → tải lịch sử.
- Phải trên: trạng thái hiện tại + bảng lịch sử (mới nhất trước, thứ tự do Service trả): ngày hiệu lực, sự kiện (kèm `#id` nếu là đính chính), trạng thái trước → sau, hộ nguồn → đích, ghi chú, thời điểm ghi + người ghi (giờ Asia/Bangkok).
- Phải dưới: form ghi nhận: loại sự kiện (chỉ các sự kiện hợp lệ với trạng thái hiện tại theo bảng BR/AC07), ngày hiệu lực (DatePicker `dd/MM/yyyy`), hộ chuyển đến (bật cho `CHUYEN_HO`, `CHUYEN_DEN`), trạng thái khi chuyển đến (`THUONG_TRU`/`TAM_TRU`, chỉ `CHUYEN_DEN`), chủ hộ thay thế (chỉ khi người được chọn là chủ hộ và sự kiện `CHUYEN_DI`/`CHUYEN_HO`/`MAT`), sự kiện được đính chính (chọn dòng trong bảng), ghi chú.
- Trước khi mở hộp xác nhận, UI kiểm ngày theo AC03: không sau hôm nay (Asia/Bangkok), không trước ngày hiệu lực mới nhất trong lịch sử — áp dụng cho **mọi** sự kiện kể cả `DINH_CHINH`: UI không cho đính chính ngoại lệ về ngày hay quyền sửa lịch sử, vì nội dung đính chính chưa được đặc tả. Service vẫn phải kiểm lại.
- Nút "Ghi nhận biến động" → hộp xác nhận (lịch sử không xóa được) → `ResidenceService.record`. Thành công: xóa form, tải lại danh sách hộ + lịch sử (người chuyển hộ biến khỏi danh sách); lỗi: hiển thị `message` + `fieldErrors` dưới từng field, giữ nguyên dữ liệu đã nhập.
- Trạng thái: loading (spinner, khóa danh sách/form/nút), empty ("Hộ chưa có nhân khẩu", "Chọn một cư dân…", "Chưa có biến động nào được ghi nhận"), error (thông báo + nút **Thử lại** chạy lại thao tác tải gần nhất).
- Quyền: form chỉ mở khi `canAccess(RESIDENT_PROFILE_UPDATE)` (ADMIN); ACCOUNTANT xem lịch sử, thấy "Chỉ ADMIN được ghi nhận biến động cư trú". UI chỉ là lớp phụ: Service vẫn phải từ chối (AC09).
- Theme: dùng style hiện có (`bm-page-title`, `bm-step-title`, `primary-button`, bảng trong `bm-module-host`). Không thêm CSS.

## 2. Contract đề xuất cho Dev-2 (cần xác nhận trước khi Dev-2 code)

```java
public interface ResidenceService {                                  // services
    ResidentResult<ResidenceHistory> history(long maNhanKhau);         // RESIDENT_PROFILE_VIEW
    ResidentResult<ResidenceChange> record(ResidenceChangeForm form);  // ADMIN; atomic (AC05)
}
record ResidenceHistory(Resident resident, ResidenceStatus trangThaiHienTai, List<ResidenceChange> events)  // newest first
record ResidenceChange(long id, long maNhanKhau, ResidenceEventType loaiSuKien, LocalDate ngayHieuLuc,
        ResidenceStatus trangThaiTruoc, ResidenceStatus trangThaiSau, String maHoNguon, String maHoDich,
        Long correctsEventId, String ghiChu, Instant recordedAt, String recordedBy)
record ResidenceChangeForm(long maNhanKhau, ResidenceEventType loaiSuKien, String ngayHieuLuc /*yyyy-MM-dd*/,
        String maHoDich, ResidenceStatus trangThaiMoi, Long maChuHoMoi, Long correctsEventId, String ghiChu)
enum ResidenceStatus { THUONG_TRU, TAM_TRU, TAM_VANG, DA_CHUYEN_DI, DA_MAT }   // allowedEvents() = bảng BR
enum ResidenceEventType { CHUYEN_DEN, CHUYEN_DI, SINH, MAT, TAM_TRU, TAM_VANG, TRO_LAI, CHUYEN_HO, DINH_CHINH }
```

- Kết quả dùng lại `ResidentResult` (Sprint 1): mọi từ chối nghiệp vụ = `VALIDATION_ERROR`, không lưu gì. `fieldErrors` key: `loai_su_kien, ngay_hieu_luc, ma_ho_dich, trang_thai_moi, ma_chu_ho_moi, dinh_chinh, ghi_chu`.
- `recordedBy`/thời điểm do Service lấy từ session/đồng hồ, không từ form (khớp US-019 AC01). Audit: Service/DAO gọi `AuditTrail.record(connection, AuditAction.RESIDENCE_CHANGE, ...)` trong cùng transaction (contract US-019, PR backend audit).
- So với draft Dev-2 (PR #38: `append(NewResidenceChange)`, `findByResidentId`): giữ append-only, thêm trạng thái trước/sau, hộ nguồn/đích, tham chiếu đính chính. DAO signature do Dev-2 quyết; UI chỉ phụ thuộc `ResidenceService`.
- Ghép vào app (`2.1.2.2.3`, Dev-2): mở controller từ màn chi tiết hộ, truyền Service thật. PR này **không** sửa `ProductionModules`/`HouseholdNavigator`/`ResidentPanelController` để tránh đụng nhánh US-003 của Dev-1.

## 3. Test (`ResidenceChangeUiTest`, JavaFX thật + mock Service)

11 case PASS (+1 case chụp ảnh chỉ chạy khi có `-Dbluemoon.evidence`): xem lịch sử + trạng thái + empty; lựa chọn sự kiện theo trạng thái (TAM_VANG, DA_MAT); lỗi Service hiện dưới field và giữ input; ngày sau hôm nay/trước sự kiện cuối bị chặn trước khi gửi (kể cả đính chính); chuyển hộ của chủ hộ gửi hộ đích + chủ hộ thay thế rồi tải lại; chủ hộ thay thế chỉ bật khi chủ hộ rời đi; hủy xác nhận không gửi; bấm 2 lần khi đang lưu chỉ gửi 1 lần; đính chính tham chiếu dòng được chọn; lỗi tải + Thử lại; ACCOUNTANT chỉ xem.

```powershell
mvn test "-Dtest=ResidenceChangeUiTest"
mvn test "-Dtest=ResidenceChangeUiTest#screenshot" "-Dbluemoon.evidence=docs/test/evidence/s2-us004-residence-ui.png"
```

![US-004 UI](../test/evidence/s2-us004-residence-ui.png)

Ảnh dùng dữ liệu giả; dòng lỗi đỏ là ví dụ được gán trong test để thấy cách hiển thị lỗi Service.

## 4. Đối chiếu US-004-S2-AC01..18 (#48 `0ce5f74`, main `98660ae` có #50)

**Bằng chứng tích hợp:** nhánh `integration/s2-us004-ui-final` (`99e2183`) = #48 `0ce5f74` + UI này (`5b3dcf7`) + E2E. Không sửa DAO/Service.
MySQL 8.4, mỗi bộ một CSDL `*_test` mới:

| Bộ test | Kết quả |
|---|---|
| `ResidenceUiIntegratedMySqlIT` (UI → Service → DAO → MySQL) | 24 PASS, gồm 3 test AC14–17 đính chính và 3 test mới AC14 ghi biến động thường |
| `ResidenceCandidatesMySqlIT` (Dev-2) | 33 PASS |
| `ResidenceMySqlIT` (Dev-2) | 13 PASS |
| `ResidenceHeadReconciliationMySqlIT` (Dev-2) | 25 PASS |
| `ResidenceCompletionMySqlIT` (Dev-2) | 40 PASS |
| Regression US-003: `ResidentUpdateMySqlIT` / `ResidentMySqlIT` / `ResidentSearchMySqlIT` / `ResidentPanelUiMySqlIT` | 9 / 21 / 5 / 6 PASS |
| `ResidenceChangeUiTest` (JavaFX, Service giả) | 27 PASS / 1 SKIPPED (test chụp ảnh) |
| `mvn test` | 767 run, 0 fail, 1 skip |

3 test E2E mới, dùng kịch bản của Dev-2: chủ hộ chuyển HK-1002 → HK-0101 rồi đính chính hộ đích thành HK-0508, ảnh hưởng 3 hộ.
- **Version đổi sau preview** (cập nhật một hồ sơ HK-0508): Service từ chối, CSDL không đổi (`CHECKSUM TABLE` cư dân, sự kiện, audit, bằng chứng, hóa đơn). UI khóa hộp thoại và yêu cầu tải lại preview. Tải lại, chọn lại, xác nhận lại thì thành công: HK-1002/HK-0101/HK-0508 có đúng chủ hộ đã chọn hoặc giữ nguyên, bản gốc còn, hóa đơn đã phát hành không đổi.
- **Không có ứng viên hợp lệ** (mọi người còn lại ở HK-0101 tạm vắng): hộp thoại báo, không cho xác nhận, CSDL không đổi.
- **Audit lỗi ở lần ghi thứ 2**: UI báo "Không có thay đổi nào được ghi", CSDL không đổi (rollback toàn bộ các hộ).

Mutation: bỏ điều kiện khóa nút "Xác nhận đính chính" thì 4 test JavaFX AC14–17 fail. Thay danh sách `headCandidates` bằng mọi thành viên khác thì 2 test JavaFX AC14 ghi biến động thường fail.

3 test E2E mới cho AC14 luồng ghi biến động thường (chủ hộ HK-1002 chuyển đi 01/12/2026):
- **Chỉ ứng viên hợp lệ:** một thành viên đang tạm vắng không có trong danh sách; không chọn sẵn. Chọn người còn lại, ghi: người đó thành chủ hộ, có audit `HOUSEHOLD_HEAD_CHANGE`.
- **Không có ứng viên:** mọi thành viên khác tạm vắng. UI báo "Không có người đủ điều kiện thay chủ hộ", không có ai để chọn. Gửi thì Service từ chối, CSDL không đổi.
- **Trạng thái đổi sau khi tải danh sách:** phiên khác ghi tạm vắng cho ứng viên đã chọn. Service từ chối bằng thông báo tiếng Việt, CSDL không đổi. UI tải lại danh sách, bỏ lựa chọn cũ; chọn lại thì ghi thành công.

Đây là trạng thái của dev, **chưa phải nghiệm thu QA**.

| AC | UI | Trạng thái |
|---|---|---|
| AC01 | gửi sự kiện; sau khi lưu tải lại lịch sử và trạng thái | PASS |
| AC02 | chọn chủ hộ thay thế khi chủ hộ rời đi; Service kiểm S2-HEAD-01, lỗi `ma_chu_ho_moi`/`eligibility` hiện ra | PASS (danh sách chọn xem AC14) |
| AC03 | chặn ngày sau hôm nay; chặn sự kiện mới có ngày trước sự kiện cuối | PASS |
| AC04 | chuyển hộ: gửi hộ đích; người đã chuyển rời khỏi danh sách | PASS |
| AC05 | lỗi thì giữ input, không báo thành công | PASS |
| AC06 | cutoff 00:00 ngày 01 (Asia/Bangkok) ở backend | PASS backend |
| AC07 | chỉ liệt kê `allowedEvents`; không bao giờ có `BASELINE` | PASS |
| AC08 | dòng "Đính chính #id: loại"; bản gốc giữ nguyên, ghi "(đã đính chính bởi #n)"; Trước/Sau | PASS |
| AC09 | khóa form khi thiếu `RESIDENT_PROFILE_UPDATE` | PASS |
| AC10 | form theo allowlist (loại đúng, ngày, hộ nguồn/đích, lý do), điền sẵn từ dòng gốc; chủ hộ chọn theo từng hộ ở bước preview; gửi `previewCorrection` rồi `correct`, không bao giờ `record(DINH_CHINH)` | PASS |
| AC11 | "Đăng ký cư dân mới" gọi `register()` một lần, một UUID mỗi hộp thoại | PASS |
| AC12 | banner từ `verification(id)`; MÔ PHỎNG/chưa xác minh màu cảnh báo; chỉ `fieldErrors[baseline]` là chưa xác minh | PASS chức năng trên dữ liệu `SYNTHETIC_TEST_ONLY`. Chưa có dữ liệu BQT thật: fixture mô phỏng **không** phải bằng chứng BQT |
| AC13 | ACCOUNTANT chỉ xem, nút đăng ký khóa; caller không có quyền thấy thông báo từ chối | PASS |
| AC14 | **đính chính:** ô chọn chỉ chứa `eligibleReplacementHeads` của Service, không chọn sẵn; không có ứng viên thì báo và không cho gửi. **Ghi biến động thường:** ô chọn chỉ chứa `headCandidates()` của Service, tải lại khi đổi sự kiện/ngày, không chọn sẵn; không có ứng viên thì báo; lỗi `version`/`eligibility`/`ma_chu_ho_moi` thì giữ input, hiện thông báo tiếng Việt, bỏ lựa chọn cũ và tải lại danh sách | PASS (dev) |
| AC15 | preview hiển thị trước/sau theo replay của Service | PASS (dev; replay và thứ tự cùng ngày do Dev-2 test) |
| AC16 | mỗi hộ bị ảnh hưởng một khối: trước/sau, chủ hộ hiện tại, giữ nguyên hay phải chọn; ADMIN chọn và tick xác nhận từng hộ; gửi map đủ mọi hộ, `replacementHead=null`; chưa đủ thì nút xác nhận bị khóa | PASS (dev) |
| AC17 | lỗi `reconciliation` (version/thành viên đổi) hoặc lỗi hệ thống: khóa hộp thoại, không gửi lại xác nhận cũ, yêu cầu "Tải lại preview" | PASS (dev) |
| AC18 | banner "MÔ PHỎNG… KHÔNG phải xác minh BQT"; dòng BASELINE không gọi là BQT | PASS (dev) |

**Ảnh** (Service thật, dữ liệu fixture `SYNTHETIC_TEST_ONLY`):
- `docs/test/evidence/s2-us004-record-candidates.png`, `s2-us004-record-no-candidate.png`, `s2-us004-record-stale-candidate.png`: AC14 luồng ghi biến động thường.
- `docs/test/evidence/s2-us004-reconcile-preview.png`: preview 3 hộ, chọn người thay ở HK-0101.
- `docs/test/evidence/s2-us004-reconcile-stale.png`: version đổi, hộp thoại bị khóa, yêu cầu tải lại preview.
- `docs/test/evidence/s2-us004-baseline-unverified.png`, `s2-us004-baseline-synthetic.png`, `s2-us004-correction.png`.

## 5. Đã chốt và còn mở

**Đã chốt** (#38, `docs/design/us004-pr48-head-reconciliation-contract.md` ở #48 `0ce5f74`):
- `previewCorrection(ResidenceCorrectionForm)` → `ResidenceCorrectionPreview` (mỗi hộ: `beforeMembers`, `afterMembers`, `retainedHead`, `eligibleReplacementHeads`). Chỉ đọc, ADMIN.
- `correct(ResidenceCorrectionForm)` với field thứ 8 `householdConfirmations: Map<maHo, ResidenceHeadConfirmation(expectedMembers, selectedHead, confirmed)>`; key phải đủ mọi hộ bị ảnh hưởng; `replacementHead=null`.
- Lỗi: `reconciliation` (thiếu/chưa xác nhận/cũ/ngoài hộ/không hợp lệ), `dinh_chinh`, `baseline`; `SYSTEM_ERROR` khi SQL/audit lỗi, không ghi gì.
- `history`, `record`, `register`, `verification` giữ nguyên chữ ký.

**Còn mở:**
1. ~~Dev-2: `headCandidates`~~: có ở #48 `0ce5f74`, UI đã nối (AC14 PASS).
2. ~~Dev-2: thông báo tiếng Anh~~: đã Việt hóa ở `0ce5f74`.
3. **PO/BQT:** dữ liệu BASELINE thật (AC12). UI đã PASS chức năng trên fixture mô phỏng; nghiệm thu với dữ liệu BQT thật chờ PO.
4. **Chưa có:** ô hộ đích dạng danh sách chọn; điều hướng production (chưa bật).
5. **`expectedVersions` (trường thứ 9 của `ResidenceChangeForm`):** UI chưa gửi, vì #48 không có API đọc version cư dân cho UI (`ResidentUpdateService.get` thuộc US-003 #49). `record()` vẫn kiểm version và eligibility trong transaction (E2E trạng thái đổi ở trên). Hạn chế: một sửa hồ sơ cá nhân hoàn tất **trước** khi bấm ghi sẽ không bị coi là stale. Sẽ gửi version khi #49 được ghép.
