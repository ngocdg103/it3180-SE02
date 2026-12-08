# US-004 UI — Biến động cư trú (Dev-3, WBS 2.1.2.2.2) — handoff DRAFT

Baseline `origin/main` `f1a9ec2` (PR #35 đã merge). Yêu cầu: `SPRINT2_RequirementsBaseline.md` US-004-S2-AC01..09 **CONFIRMED**.
DAO `2.1.2.2.1` và nghiệp vụ/ghép giao diện `2.1.2.2.3` thuộc **Dev-2**; PR này **không** có DAO, Service thật, migration hay quy tắc nghiệp vụ. UI chạy với mock Service trong test.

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

## 4. Đối chiếu 9 AC (phần UI; nghiệp vụ/transaction do Service Dev-2)

| AC | UI làm gì | Trạng thái |
|---|---|---|
| AC01 chuyển đi hợp lệ | form gửi sự kiện + ngày, tải lại lịch sử/trạng thái sau khi lưu | UI PASS (mock); nguyên tử/cutoff chờ Service |
| AC02 chủ hộ rời đi cần người thay | ô "Chủ hộ thay thế" bật khi chủ hộ chuyển đi/chuyển hộ/mất; lỗi `ma_chu_ho_moi` của Service hiện dưới ô | UI PASS (mock) |
| AC03 ngày trước sự kiện cuối / sau hôm nay | chặn trước khi gửi + hiển thị lỗi `ngay_hieu_luc` của Service | UI PASS |
| AC04 chuyển hộ nội bộ | gửi hộ đích; sau lưu người chuyển biến khỏi danh sách hộ nguồn | UI PASS (mock); nguyên tử chờ Service |
| AC05 lỗi → rollback | lỗi giữ nguyên input, không báo thành công | chờ Service |
| AC06 cutoff đầu tháng | không có trên màn này | Service/US-007 |
| AC07 transition | chỉ liệt kê sự kiện hợp lệ với trạng thái hiện tại (`allowedEvents`) | UI PASS |
| AC08 đính chính | chọn dòng gốc, gửi `correctsEventId`; lịch sử không có nút xóa/sửa | UI PASS (mock) |
| AC09 không phải ADMIN | form khóa nếu thiếu `RESIDENT_PROFILE_UPDATE` | UI PASS; Service vẫn phải từ chối |

## 5. Cần PO/Dev-2 xác nhận

1. `DINH_CHINH` luôn được phép (kể cả `DA_MAT`) vì AC08 cho sửa sai bằng sự kiện đính chính; SRS chưa nói nội dung đính chính thay đổi gì (ngày? loại?). UI gửi `correctsEventId` + ngày + ghi chú.
2. `SINH`, `TAM_TRU` (đăng ký mới), `CHUYEN_DEN` của người mới tạo nhân khẩu mới → thuộc luồng thêm nhân khẩu (US-002) hay màn này? UI hiện chỉ cho sự kiện trên cư dân đã có; `CHUYEN_DEN` chỉ cho người `DA_CHUYEN_DI`.
3. Ghi: SRS chốt ADMIN → UI dùng `RESIDENT_PROFILE_UPDATE` (ADMIN). Xem lịch sử: SRS không nêu; đề xuất `RESIDENT_PROFILE_VIEW` (ADMIN, ACCOUNTANT).
4. Trạng thái của cư dân Sprint 1 chưa có sự kiện nào: Service trả `trangThaiHienTai` (đề xuất `THUONG_TRU`) — cần Dev-2/PO chốt cách backfill.
5. Ô "Hộ chuyển đến" là ô nhập mã; nếu PO muốn danh sách chọn, cần thêm API liệt kê hộ (đã có `HouseholdService` từ US-001).
