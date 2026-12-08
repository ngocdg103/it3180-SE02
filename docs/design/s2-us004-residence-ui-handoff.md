# US-004 UI — Biến động cư trú (Dev-3, WBS 2.1.2.2.2) — handoff DRAFT

Baseline `origin/main` `86d8451`. Yêu cầu: `SPRINT2_RequirementsBaseline.md` US-004 (PO duyệt 08/12/2026, PR #35, chờ Lead merge).
DAO `2.1.2.2.1` và nghiệp vụ/ghép giao diện `2.1.2.2.3` thuộc **Dev-2**; PR này **không** có DAO, Service thật, migration hay quy tắc nghiệp vụ. UI chạy với mock Service trong test.

## 1. Màn hình (`ResidenceChangeController`)

`new ResidenceChangeController(ResidenceService, ResidentService, maHo, busyChanged)` → `view()`; `close()` khi rời màn.

- Trái: danh sách cư dân của hộ (`ResidentService.getHousehold`, đã có từ US-002). Chọn một người → tải lịch sử.
- Phải trên: trạng thái hiện tại + bảng lịch sử (mới nhất trước, thứ tự do Service trả): ngày hiệu lực, sự kiện (kèm `#id` nếu là đính chính), trạng thái trước → sau, hộ nguồn → đích, ghi chú, thời điểm ghi + người ghi (giờ Asia/Bangkok).
- Phải dưới: form ghi nhận: loại sự kiện (chỉ các sự kiện hợp lệ với trạng thái hiện tại theo bảng BR/AC07), ngày hiệu lực (DatePicker `dd/MM/yyyy`), hộ chuyển đến (bật cho `CHUYEN_HO`, `CHUYEN_DEN`), trạng thái khi chuyển đến (`THUONG_TRU`/`TAM_TRU`, chỉ `CHUYEN_DEN`), chủ hộ thay thế (chỉ khi người được chọn là chủ hộ và sự kiện `CHUYEN_DI`/`CHUYEN_HO`/`MAT`), sự kiện được đính chính (chọn dòng trong bảng), ghi chú.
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

10 case PASS (+1 case chụp ảnh chỉ chạy khi có `-Dbluemoon.evidence`): xem lịch sử + trạng thái + empty; lựa chọn sự kiện theo trạng thái (TAM_VANG, DA_MAT); lỗi Service hiện dưới field và giữ input; chuyển hộ của chủ hộ gửi hộ đích + chủ hộ thay thế rồi tải lại; chủ hộ thay thế chỉ bật khi chủ hộ rời đi; hủy xác nhận không gửi; bấm 2 lần khi đang lưu chỉ gửi 1 lần; đính chính tham chiếu dòng được chọn; lỗi tải + Thử lại; ACCOUNTANT chỉ xem.

```powershell
mvn test "-Dtest=ResidenceChangeUiTest"
mvn test "-Dtest=ResidenceChangeUiTest#screenshot" "-Dbluemoon.evidence=docs/test/evidence/s2-us004-residence-ui.png"
```

![US-004 UI](../test/evidence/s2-us004-residence-ui.png)

Ảnh dùng dữ liệu giả; dòng lỗi đỏ là ví dụ được gán trong test để thấy cách hiển thị lỗi Service.

## 4. Cần PO/Dev-2 xác nhận

1. `DINH_CHINH` luôn được phép (kể cả `DA_MAT`) vì AC08 cho sửa sai bằng sự kiện đính chính; SRS chưa nói nội dung đính chính thay đổi gì (ngày? loại?). UI gửi `correctsEventId` + ngày + ghi chú.
2. `SINH`, `TAM_TRU` (đăng ký mới), `CHUYEN_DEN` của người mới tạo nhân khẩu mới → thuộc luồng thêm nhân khẩu (US-002) hay màn này? UI hiện chỉ cho sự kiện trên cư dân đã có; `CHUYEN_DEN` chỉ cho người `DA_CHUYEN_DI`.
3. Quyền xem lịch sử: đề xuất `RESIDENT_PROFILE_VIEW` (ADMIN, ACCOUNTANT); ghi: `RESIDENT_PROFILE_UPDATE` (ADMIN) hay permission riêng.
4. Trạng thái của cư dân Sprint 1 chưa có sự kiện nào: Service trả `trangThaiHienTai` (đề xuất `THUONG_TRU`) — cần Dev-2/PO chốt cách backfill.
5. Ô "Hộ chuyển đến" là ô nhập mã; nếu PO muốn danh sách chọn, cần thêm API liệt kê hộ (đã có `HouseholdService` từ US-001).
