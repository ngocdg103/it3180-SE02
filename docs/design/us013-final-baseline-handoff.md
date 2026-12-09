# US-013 — Final baseline handoff / execution gate

Ngày 09/12/2026; đối chiếu main sau #59 `d5afc08cadda5c6a514c36f08775c4ac029f521d`. Đây là cập nhật handoff PR #55, không tạo PR baseline trùng hoặc mở lại gói đã được PO duyệt.

[SRS US-013](../srs/SPRINT2_RequirementsBaseline.md), [Decision Log D-US-013-MUST](sprint2-decision-log.md), [RTM](sprint2-requirements-traceability.md), [test plan PO](../test/us013-po-independent-acceptance.md).

## Decisions / feasibility

AC01..04 **CONFIRMED PO** từ xác nhận “Duyệt gói Must US-013” ngày 09/12/2026. Chỉ xem own account (userId từ session) cho cả ba role, chỉ sửa tên <=50 không rỗng; định danh/quyền/status bất biến. Password old/new/confirm, không trim, min6 ký tự/max72 byte UTF-8, khác cũ, BCrypt cost12. Profile refresh session sau commit; password success logout process hiện tại, login lại bằng password mới. Audit redacted cùng transaction; rollback và stale không công bố session sai. Sai current password không gọi login() hay thay lock/counter US-012.

Auth main vẫn có AUTH_LOCK private, SessionContext static currentUser và AccountDAO chỉ cập nhật lock/counter; AccountService/password-write/version chưa có. Vì vậy Dev-2/3 cần thống nhất boundary giao dịch, expected-version và phối hợp session/login/logout theo Auth lock; không thể dùng lời hứa cross-process invalidation khi chưa có session store. **PENDING Lead** nếu muốn thu hồi phiên nhiều máy/tiến trình; không tự thêm vào Must. Audit backend main đã có; không phụ thuộc dataset/BQT hoặc các PR QA cư trú.

## WBS / phần có thể giao ngay sau baseline merge

| Task | Owner | Gate / output |
|---|---|---|
| 2.3.1.2.1 DAO | Dev-2 Nguyễn Hữu Gia Vinh | Sau Lead merge #55: đề xuất schema/version và DAO đọc/cập nhật own profile/password; cùng Connection audit/rollback, prepared SQL, targeted MySQL |
| 2.3.1.2.2 UI | Dev-2 Nguyễn Hữu Gia Vinh | Sau baseline: form profile/password ba field và service interface, validation/loading/error, không SQL/BCrypt trên FX |
| 2.3.1.2.3 Service/integration | Dev-3 Bùi Bằng Nam | Phụ thuộc DAO/UI theo WBS; role/own-user guard, BCrypt/password verification, transaction/audit/session-after-commit, phối hợp Auth |
| 2.3.1.3.2 Sửa lỗi | Dev-1 Nguyễn Quang Minh | Giữ đúng WBS; issue cụ thể sau test, không tự chuyển DAO/UI/Service ownership |
| Lane PO | PO Đỗ Gia Ngọc | Independent acceptance chỉ khi có PR code/head bàn giao, DB TEST riêng; không thay QA owner workbook hoặc rerun lane PR cũ |

Dev có thể review contract và chuẩn bị công việc ngay; **chưa implementation trước Lead review/merge baseline**. PR #55 chỉ docs; không tự merge #55 ở nhiệm vụ này. Sau Lead merge, bàn giao final main SHA để Dev-2 bắt đầu DAO/UI, Dev-3 theo dependency thực tế.

## Consistency / acceptance

Bốn AC ánh xạ P01..P15 trong test plan. Tất cả acceptance NOT RUN, không coi docs validation hoặc Dev tests là acceptance PASS. PO sẽ fetch đúng code SHA, đọc diff/deps, chạy tests mới/targeted Auth regression độc lập, dry merge worktree; nếu main/head đổi đánh giá lại phần ảnh hưởng. Verdict theo từng AC + evidence gửi Lead; không tự merge code, không US DONE trước code main và nghiệm thu đủ.
