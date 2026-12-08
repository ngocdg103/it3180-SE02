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

## 4. Đối chiếu US-004-S2-AC01..18 (contract #48 `cf883b1`; AC14–18 từ #50, main `98660ae`)

**Bằng chứng tích hợp:** nhánh `integration/s2-us004-ui-final` (`706f60a`) = Dev-2 `ebc3714` (#48 `cf883b1` + adapter test) + UI này. Không sửa DAO/Service.
- `ResidenceUiIntegratedMySqlIT`: 18 PASS. Gồm 13 test core, 2 test UI của Dev-2 và 3 test UI Dev-3 chạy qua Service thật:
  - BASELINE chưa xác minh / MÔ PHỎNG + ACCOUNTANT chỉ xem;
  - đính chính qua `correct()`, bản gốc giữ nguyên, đính chính lại bản đã bị thay thế thì bị từ chối;
  - `register()` nguyên tử: lỗi validation US-002 không để lại hồ sơ, sự kiện, ledger hay audit.
- `ResidenceCompletionMySqlIT` (Dev-2): 40 PASS.
- `mvn test`: 748 run, 0 fail, 1 skip.

Đây là trạng thái của dev, **chưa phải nghiệm thu QA**.

| AC | UI | Trạng thái |
|---|---|---|
| AC01 | gửi sự kiện; sau khi lưu tải lại lịch sử và trạng thái | PASS |
| AC02 | chủ hộ thay thế; lỗi `ma_chu_ho_moi` hoặc `eligibility` hiện ra | PASS. Điều kiện được làm người thay: **BLOCKED PO** |
| AC03 | chặn ngày sau hôm nay; chặn sự kiện mới có ngày trước sự kiện cuối | PASS |
| AC04 | chuyển hộ: gửi hộ đích; người đã chuyển rời khỏi danh sách | PASS |
| AC05 | lỗi thì giữ input, không báo thành công | PASS (IT core) |
| AC06 | không hiển thị trên màn này (cutoff 00:00 ngày 01, Asia/Bangkok, ở backend) | PASS backend |
| AC07 | chỉ liệt kê `allowedEvents`; không bao giờ có `BASELINE` | PASS |
| AC08 | dòng "Đính chính #id: loại"; bản gốc giữ nguyên và ghi "(đã đính chính bởi #n)" | PARTIAL: luồng thường PASS; đảo chủ hộ trong quá khứ BLOCKED PO (#48) |
| AC10 | form đính chính theo allowlist: loại đúng, ngày, hộ nguồn/đích, lý do, chủ hộ thay thế; điền sẵn từ dòng gốc; gửi `correct()`, không bao giờ `record(DINH_CHINH)`; Trước/Sau khi chọn dòng | PARTIAL: như AC08 |
| AC09 | khóa form khi thiếu `RESIDENT_PROFILE_UPDATE` | PASS |
| AC11 | hộp "Đăng ký cư dân mới" gọi `register()` một lần; mỗi hộp thoại giữ một UUID qua các lần thử lại | PASS (UI → Service → MySQL) |
| AC12 | banner lấy từ `verification(id)`. MÔ PHỎNG và chưa xác minh hiện màu cảnh báo. Dòng BASELINE ghi "Mốc BASELINE (migration)", không gọi là BQT. Chỉ `fieldErrors[baseline]` mới được coi là chưa xác minh | PARTIAL: UI PASS; chưa có dữ liệu BQT thật (Lead xác nhận) |
| AC13 | ACCOUNTANT chỉ xem, nút đăng ký bị khóa; caller không có quyền xem thấy thông báo từ chối | PASS |
| AC14 eligibility (S2-HEAD-01) | UI liệt kê mọi thành viên khác; lỗi `eligibility` hiện trong thông báo | BLOCKED: backend `cf883b1` chưa áp quy tắc S2-HEAD-01; UI cần API danh sách ứng viên hợp lệ (đề xuất ở #38) |
| AC15 replay theo chuỗi đính chính | không hiển thị trên UI ngoài lịch sử/Trước-Sau | PARTIAL: replay có từ #48, cần kiểm lại theo AC15 |
| AC16 xác nhận chủ hộ từng hộ bị ảnh hưởng | chưa có: contract hiện chỉ có một `replacementHead` | BLOCKED: cần contract preview + xác nhận theo hộ, Lead review |
| AC17 khóa/kiểm phiên bản nhiều hộ | không áp dụng UI (chỉ hiện lỗi xung đột) | BLOCKED: phụ thuộc contract AC16 |
| AC18 synthetic ≠ VERIFIED_BQT | banner ghi "MÔ PHỎNG… KHÔNG phải xác minh BQT"; dòng BASELINE không gọi là BQT | PASS (dev) |

**Ảnh** (Service thật, dữ liệu fixture `SYNTHETIC_TEST_ONLY`):
- `docs/test/evidence/s2-us004-baseline-unverified.png`
- `docs/test/evidence/s2-us004-baseline-synthetic.png`
- `docs/test/evidence/s2-us004-correction.png`

## 5. Đã chốt và còn mở

**Đã chốt** (#38 ngày 08/12, `docs/design/s2-us004-completion-contract.md` ở #48):
- `history`/`record` và `ResidenceChange` 12 field giữ nguyên.
- `correct(ResidenceCorrectionForm)`: dòng đính chính mang loại đã sửa và `correctsEventId`.
- `register(ResidenceNewResidentForm)`.
- `verification(id)`.
- `fieldErrors["baseline"]` dành riêng cho trường hợp chưa xác minh.
- Từ chối quyền bằng `AccessDeniedException`.

**Còn mở**, không tự đặt Business Rule:
1. ~~PO: eligibility và đối soát chủ hộ~~: đã chốt ở #50 (S2-HEAD-01/02, AC14–18). Còn chờ: Dev-2 áp quy tắc vào backend; Lead duyệt contract xác nhận theo hộ (AC16/17).
2. **PO/BQT:** dữ liệu BASELINE thật.
3. **Dev-2:** #48 `cf883b1` làm `ResidentUpdateMySqlIT` (US-003) fail 2/9; trên main `ef524f6` bộ này 9/9.
4. **Chưa có:** ô hộ đích dạng danh sách chọn, và điều hướng production. Chưa bật khi AC10/11/12 còn mở.
