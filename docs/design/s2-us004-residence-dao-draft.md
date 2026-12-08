# US-004 — contract reconciliation after PR #35/#42/#45

Status: DRAFT for peer acknowledgment. Baseline origin/main 34c4815.

@bbnahihi @nqminhh-1711 Dev-2 phản hồi sau fetch main `34c4815`: #35/#42/#45 đều đã merge. Áp dụng US-004 AC01..13; không còn gate chờ #45.

**AuditTrail A1–A4: ACK toàn bộ**: constructor injection SessionAuditTrail production; cùng Connection trước commit; RESIDENT_UPDATE/RESIDENCE_CHANGE/HOUSEHOLD_HEAD_CHANGE và keys đã nêu; IT wiring thật áp us019_audit_log.sql. Không actor form; audit lỗi rollback.

**ResidenceService B1–B6:**
1. ACK `history(long)` / `record(ResidenceChangeForm)` trả ResidentResult, UI chỉ gọi Service. DAO boundary riêng nội bộ.
2. ACK 12 field ResidenceChange của #44 gồm sáu field còn thiếu trong draft. Giữ ResidenceChangeForm hiện tại cho các biến động người đã có.
3. ACK mới nhất trước `(ngay_hieu_luc DESC,id DESC)`; xử lý chuỗi nghiệp vụ dùng thứ tự hiệu lực tăng dần riêng.
4. ACK keys `loai_su_kien, ngay_hieu_luc, ma_ho_dich, trang_thai_moi, ma_chu_ho_moi, dinh_chinh, ghi_chu`.
5. ACK enums trong `models`, không chuyển package làm hỏng import UI.
6. ACK recordedBy từ SessionContext và recordedAt từ clock Service; không nhận actor từ form.

**Các điểm mới sau #45 cần bổ sung contract, không coi UI #44 đã đáp ứng:**
- AC10 đính chính: BLOCKED API hiện tại không có loại sự kiện thay thế/ngày/hộ nguồn và before/after correction. Đề xuất DTO bổ sung `ResidenceCorrectionForm(originalEventId, correctedEventType, effectiveDate, sourceHousehold, targetHousehold, reason, replacementHead)`; append linked event, replay toàn chuỗi dưới lock, giữ nguyên bản gốc. Không overload trangThaiMoi thành event type.
- AC11 người mới: BLOCKED tích hợp với US-002 create chưa có seam dùng chung JDBC Connection. Đề xuất API riêng nhận ResidentForm + initial event, dùng validation US-002 và insert/event/audit trong một transaction, không gọi Service create đã tự commit rồi ghi event.
- AC12 BASELINE: cần BQT xác nhận trạng thái từng cư dân; không tự backfill THUONG_TRU. Đề xuất migration staging + admin-confirmed baseline, chặn cutoff trước baseline. Chưa có dữ liệu xác nhận BQT; không bịa lịch sử.
- AC13 ACK guard history dùng RESIDENT_PROFILE_VIEW (ADMIN/ACCOUNTANT), record/correction ADMIN qua RESIDENT_PROFILE_UPDATE. Không mở quyền RESIDENT.

Nhờ Dev-3 xác nhận DTO bổ sung AC10/11 trước khi chỉnh UI; UI #44 hiện tại giữ nguyên API. Dev-2 sẽ bàn giao backend theo phạm vi kiểm chứng được và báo rõ phần chưa hoàn tất, không đánh dấu US-004 DONE khi còn các blocker trên. #38 giữ Draft contract.
