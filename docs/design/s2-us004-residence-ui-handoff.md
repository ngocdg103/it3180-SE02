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

## 4. Đối chiếu US-004-S2-AC01..13 (main `34c4815`, gồm #45)

Bằng chứng tích hợp: nhánh `integration/s2-us004-ui-real-service` = Dev-2 `aa40710` (main + #46 + #48) + UI này.
Trạng thái là của dev, **chưa phải nghiệm thu QA**.

| AC | UI làm gì | Trạng thái |
|---|---|---|
| AC01 chuyển đi hợp lệ | gửi sự kiện + ngày; sau khi lưu tải lại lịch sử và trạng thái | PASS: UI → Service → MySQL; tính nguyên tử theo IT core #48 |
| AC02 chủ hộ rời đi cần người thay | ô "Chủ hộ thay thế" bật khi chủ hộ chuyển đi, chuyển hộ hoặc mất; lỗi `ma_chu_ho_moi` hiện dưới ô | PASS (UI mock + IT core). Ai được làm người thay: xem mục 5 |
| AC03 ngày trước sự kiện cuối hoặc sau hôm nay | chặn trước khi gửi (Asia/Bangkok); Service kiểm lại | PASS |
| AC04 chuyển hộ nội bộ | gửi hộ đích; sau khi lưu người đã chuyển rời khỏi danh sách hộ nguồn | PASS (UI mock + IT core) |
| AC05 lỗi thì rollback | lỗi giữ nguyên input, không báo thành công | PASS (IT core: audit lỗi thì rollback) |
| AC06 cutoff đầu tháng | không hiển thị trên màn này | PASS phía backend (`countsAt`) |
| AC07 transition | chỉ liệt kê các sự kiện hợp lệ (`allowedEvents`); không bao giờ có `BASELINE` | PASS |
| AC08 đính chính, giữ bản gốc | dòng có `correctsEventId` hiện "Đính chính #id"; bản gốc vẫn còn và ghi "(đã đính chính bởi #n)"; không có nút xóa/sửa | PARTIAL: hiển thị xong; Service còn từ chối ghi, chờ AC10 |
| AC09 không phải ADMIN | khóa form khi thiếu `RESIDENT_PROFILE_UPDATE` | PASS (Service guard + UI) |
| AC10 đính chính có allowlist + before/after | chọn dòng đính chính thì hiện Trước/Sau (loại, ngày, hộ nguồn/đích, lý do) | BLOCKED: DTO `ResidenceCorrectionForm` (#38) chưa chốt; UI chưa có form allowlist |
| AC11 người mới (SINH/TAM_TRU/CHUYEN_DEN) | chưa có | BLOCKED: seam tạo hồ sơ US-002 + sự kiện trên cùng transaction chưa có |
| AC12 BASELINE | đã xác minh thì hiện "đã xác minh từ mốc BQT dd/MM/yyyy"; thiếu BASELINE thì hiện "Lịch sử chưa xác minh", không có nút Thử lại, khóa form | PARTIAL: UI PASS với Service thật; còn chờ dữ liệu BQT và DTO trạng thái trước của TAM_VANG |
| AC13 quyền xem lịch sử | ACCOUNTANT chỉ xem; caller không có quyền xem thấy thông báo từ chối của Service, không có nút Thử lại | PASS (Service thật cho ACCOUNTANT; RBAC thật cho RESIDENT) |

## 5. Đã chốt và còn mở

Đã chốt (#45, #38):
- Đính chính: S2-004-01.
- Người mới: S2-004-02.
- BASELINE: S2-004-03, kèm enum `BASELINE` bổ sung từ #48.
- Quyền: S2-004-04. Xem bằng `RESIDENT_PROFILE_VIEW`, ghi bằng `RESIDENT_PROFILE_UPDATE`.

Contract UI giả định thêm (đã nêu ở #38):
- `history()` trả `VALIDATION_ERROR` nghĩa là chưa có mốc BASELINE.
- Dòng đính chính mang giá trị đã sửa và `correctsEventId`; bản gốc không đổi.

Còn mở, không tự đặt Business Rule:
1. Chủ hộ thay thế được chọn trong số nào? Có được chọn người TAM_VANG, người chưa có BASELINE hoặc người ở trạng thái kết thúc không? SRS chưa nêu. Dev-2 nêu ở #48 là eligibility liên module US-003/004; cần PO/Dev-2 chốt. Hiện UI liệt kê mọi thành viên khác và để Service quyết.
2. Màn nhập cho người mới (AC11) đặt ở form thêm nhân khẩu US-002 hay ở màn này. Chờ API transaction chung.
3. Ô "Hộ chuyển đến" vẫn là ô nhập mã hộ.
