# US-010 / US-015 — Final scope and DAO draft compatibility

Ngày 09/12/2026. Main `d5afc08cadda5c6a514c36f08775c4ac029f521d`; PR #56 tiếp tục baseline P1 hiện có, stacked trên PR #55 đã đồng bộ main. Không tạo baseline trùng, không merge code hoặc coi draft DAO là implementation.

Nguồn quyết định PO vẫn là hai xác nhận 09/12/2026: “Duyệt phạm vi US-010”, “Duyệt phạm vi US-015”. Task Lead mới yêu cầu đối chiếu thêm #40/#41, không tự hủy scope đã phê duyệt. Các phần ngoài gói đã duyệt được ghi riêng PENDING Lead, không bật thành CONFIRMED.

## US-010 / #40

Contract draft: [#40](https://github.com/ngocdg103/it3180-SE02/pull/40), head `5233bfc42a5b31665ed0d54c118cb222cc42faaa`, `docs/design/s2-us010-contribution-dao-draft.md`. Đây là blocker/proposal, chưa có Java signature/schema/DAO được đồng thuận.

| Câu hỏi #40 / Lead | Quyết định hiện hành / compatibility |
|---|---|
| Field đợt | Mã duy nhất bất biến <=20 chữ/số/_/-, tên không rỗng <=100, ngày bắt đầu/kết thúc, bắt đầu <= kết thúc; không tự thêm field người nhận/quỹ/bank ngoài gói |
| Actor tạo/sửa/hủy | ACCOUNTANT tạo; ADMIN/ACCOUNTANT xem; RESIDENT không thao tác. Sửa/hủy/xóa đợt hoặc giao dịch đã ghi không được cung cấp trong lượt scope này, kể cả chưa có contribution; không suy từ quyền create thành update/cancel |
| Khi đã phát sinh | Đợt và giao dịch giữ nguyên; không hard delete/rewrite, không sửa kỳ/ngày làm giao dịch đã ghi mất hợp lệ; sửa sai/hủy/hoàn là scope mới cần Lead/PO duyệt |
| Contribution | Hộ và campaign tồn tại, ngày nộp trong đợt và <=hôm nay, VNĐ nguyên >0, payer không rỗng <=100, note <=255; không đóng không sinh nợ; nhiều lần/mức khác nhau hợp lệ |
| Uniqueness/retry | Campaign code unique; không unique(campaign,household) vì cho nhiều lần; cùng request ID/payload idempotent, khác payload conflict; code collation/normalization và định dạng key là contract kỹ thuật cần Dev/Lead review, không tự tạo giới hạn kinh doanh mới |
| Failure/audit | Guard Service trước write; nghiệp vụ và redacted audit cùng Connection/transaction; rollback toàn bộ nếu validation/constraint/audit lỗi; không commit độc lập ở DAO gây dở dang |
| Existing FeeType / status / maximum amount | Không có field liên kết bắt buộc DONG_GOP hay status vòng đời trong gói hiện hành. Nếu Dev muốn bắt buộc FeeType hoặc close/cancel state cần Lead quyết định scope. Trần số tiền kinh doanh chưa được phê duyệt; contract phải nêu storage capacity/overflow validation an toàn để Lead review, không tự công bố một max kinh doanh CONFIRMED |

Boundary createCampaign/record/list và create/find/list repository trong #40 tương thích scope đã duyệt; guarded update/cancel/correction đề xuất trong #40 **không được triển khai** chỉ vì có trong draft. Dev-1/2/3 thống nhất DTO/error/transaction contract trước ghép, không ghi các bên đã đồng ý khi chưa có evidence.

WBS: PO rules 2.2.1.1.1; **Dev-1 DAO 2.2.1.2.1**, Dev-2 UI 2.2.1.2.2, Dev-3 Service/integration 2.2.1.2.3, dependency giữ nguyên WBS. Sau Lead merge baseline: Dev-1 bắt đầu create/read campaign + record/idempotency/FK/amount/date/audit transaction contract; Dev-2 form/list mock đúng interface; Dev-3 guard/validation/Service theo dependency. Không đợi US-004/BQT hoặc dataset để mở luồng này.

## US-015 / #41

Contract draft: [#41](https://github.com/ngocdg103/it3180-SE02/pull/41), head `736b8a0ab8534d99c7da26b1eb1fe3e9fe125f70`, `docs/design/s2-us015-resident-report-dao-blocker.md`. Chưa là DAO/query hoàn thành.

| Câu hỏi #41 / Lead | Quyết định hiện hành / compatibility |
|---|---|
| Filters | Hộ, tầng, trạng thái cư trú, giới tính; chỉ allowlist đã duyệt. Không tự thêm CCCD/phone/age hoặc tìm lịch sử |
| Cột dữ liệu | Count và danh sách cùng population; identity cư dân phải giữ để chứng minh một người một dòng. DTO/cột UI đề xuất tối thiểu: mã nhân khẩu, họ tên, giới tính, mã hộ/số căn/tầng, trạng thái; đây là mapping hiển thị từ field đang dùng, Dev-2/3/Lead cần chốt contract, không thêm tuổi/CCCD/PII mới |
| Nhóm tuổi / tính tuổi | **Không có nhóm tuổi hoặc cột tuổi trong scope PO đã duyệt**, nên không tự chọn 0–14/15–60 hoặc cách tính tuổi. Nếu Lead cần tuổi theo prompt mới, **PENDING quyết định thay đổi scope**: nhóm/biên/ngày tham chiếu và phép tính phải được phê duyệt trước code; không bật age criterion chỉ từ draft #41 |
| Cutoff | Thống kê hiện tại tại thời điểm truy vấn, count/list cùng snapshot/filter; không hồi tố và không lấy cutoff 00:00 đầu tháng của billing làm cutoff report |
| Status/membership | Default THUONG_TRU/TAM_TRU; TAM_VANG/DA_CHUYEN_DI/DA_MAT chỉ khi chọn filter rõ. Hộ/tầng theo projection cư trú hiện tại hợp lệ, không COUNT(*) qua join nhiều event gây nhân đôi hoặc lấy hộ cũ |
| Thiếu BASELINE | Nguồn trạng thái/lịch sử chưa xác minh: báo chưa đủ dữ liệu, không đoán hoặc âm thầm loại rồi trả count 0. Người mới theo registration hợp lệ không cần baseline giả; cư dân legacy cần nguồn được xác minh theo US-004 |
| Roles/data scope | ADMIN/ACCOUNTANT xem toàn tòa theo quyền staff hiện hành; RESIDENT không xem thống kê toàn tòa, không thêm portal own-resident. Read-only, không export/ghi dữ liệu |

Query proposal một resident một resolved state của #41 tương thích current-snapshot scope; count/list cùng projection/predicates. Dùng ordering/correction contract US-004 được Lead duyệt, không tự chọn SQL/schema từ draft cũ. Exact WBS dependencies DAO: **2.4.1.1.1, 2.1.1.2.1, 2.1.2.2.1**; integration thêm US-003/004 Service theo workbook. Dev-1 DAO 2.4.1.2.1, Dev-2 UI 2.4.1.2.2, Dev-3 Service 2.4.1.2.3. **BLOCKED implementation** tới baseline được merge và dependency schema/history/verification hợp lệ sẵn sàng; không tuyên bố main đã có mọi backend #48.

## AC mapping / tests và gate chung

- US-010 AC01: create/record/view, audit; AC02: repeat/idempotency; AC03: field/date/amount/immutable scope; AC04: role/transaction/audit failure.
- US-015 AC01: same-snapshot filter/population; AC02: empty vs unverified distinction; AC03: filter validation/read-only; AC04: role deny/no extra scope.
- Các test MySQL được #40/#41 đề xuất chỉ chạy theo AC CONFIRMED. Update/cancel/age/as-of tests không thể tạo requirement đã duyệt bằng sự tồn tại của test. Contract chưa đồng thuận cần review, không báo PASS.
- Lead cần review/merge **#55 trước, #56 sau**; #56 hiện base branch #55 để tránh trộn diff. Khi #55 merge, retarget #56 về main và xác minh diff/mergeability, không merge tự động.
- US-010 phù hợp mở kế tiếp vì ít dependency; US-015 phải chờ US-003/004. QA lane PR cũ không bị PO rerun. PO independent acceptance nhận code SHA mới, TEST riêng, review/deps/targeted regression/dry merge rồi gửi Lead verdict, không tự merge hoặc US DONE.
