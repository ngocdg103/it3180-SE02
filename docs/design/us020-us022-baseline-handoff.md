# US020 P0 baseline / US022 Could candidate —16/12/2026

Nguồn fetch main111fb3fb12fa27b654c8fc60ae5a48cfd1b37a62 đúng báo cáo Lead. PO Đỗ Gia Ngọc chốt US020 theo ủy quyền “P0 UNBLOCK US-020 & US-022 FOR IMPLEMENTATION” trong hội thoại ngày16/12/2026. Chỉ Markdown; không production/SQL/test/WBS change, không merge/DONE.

## Kết quả chốt / thứ tự

US020 AC01..04 **CONFIRMED PO**, READY nghiệp vụ, Lead review/merge baseline trước code. Đây là report đọc US010 theo một đợt + date/hộ optional, tổng/số giao dịch/nhóm hộ/detail cùng snapshot. Không export hoặc audit read mới, không sửa/hủy/refund transaction. US022 AC01..04 **PROPOSED**, Could commit/capacity/mapping giá đều PENDING; không phụ thuộc ngược chặn US020.

Đã đọc SRS/RTM/Decision Log; code Contribution/ContributionDAO/ContributionServiceImpl, us010_contributions.sql; Receipt/ReceiptService/us008_receipts.sql để phân biệt nguồn. US010 create/record/list, UUID idempotency, row+audit atomic có trên main. Không có cancel/refund/amendment status/flow; report không invent các giao dịch này hoặc netting. Receipt US008 gắn invoice/credit khác nguồn, không thể gọi contribution.amount là phieu_thu.

Đọc trực tiếp WBS không author workbook: sheet01 rows157..163 US020 và106..112 US022, sheet02 rows24/26, sheet03 rows24/26. Workbook SHA256 d8441de1c811a272146d5662a769260dd937bf7f48972aef16cc41c544629b7d, không đổi. Sheet03 contract “Chưa chốt”; tên ContributionReportService.summarizeCampaign/ParkingFeeService chỉ đề xuất, ownership thực thi theo sheet01. GitHub inventory16/12 chưa thấy PR riêng US020/022; #40 là draft US010 cũ không mở scope refund; #62/#64/#63 đóng và code đã tích hợp. Evidence #68/#71 là lịch sử, không lấy test PASS cũ làm acceptance US020.

## Acceptance cases US020 — NOT RUN, chuẩn để Dev/QA implement

Fixture TEST hợp lệ: campaign C_A starts01/12/2026 ends31/12/2026, today16/12/2026 Asia/Bangkok; H1/H2/H3 là hộ tồn tại. Contributions có UUID canonical khác nhau: A=H1,paid01/12,100000; B=H1,paid15/12,250000; C=H2,paid16/12,50000. Rows có CONTRIBUTION_RECORD/SUCCESS evidence; không cư dân/BQT thật. H3 chưa đóng. Các input dưới cùng campaign trừ khi ghi khác.

| ID / AC | Input / action | Expected output | Trường hợp từ chối / negative |
|---|---|---|---|
| R20-T01 / AC01 | campaign C_A, no date/hộ | count3,total400000,households2; H1=2/350000,H2=1/50000;detailA/B/C cùng snapshot | ReceiptUS008 thêm990000 không thay400000/3; campaign khác không tính |
| R20-T02 / AC01 | from01/12,to15/12 inclusive | count2,total350000,households1,detailA/B | Đảo from/to hoặc chỉ1 date => VALIDATION_ERROR, null report |
| R20-T03 / AC01 | H2 + day16/12 | count1,total50000,households1,detailC | Hộ không tồn tại NOT_FOUND; tồn tại H3 => empty không lỗi |
| R20-T04 / AC01 | Retry A cùng UUID/payload; thêm D UUID mới,H1,paid16/12,25000 | Replay không tăng; sau D count4,total425000,households2 | Cùng UUID payload khác US010 từ chối, report không tự sửa/nhân bản |
| R20-T05 / AC01 | Second connection commit D giữa đọc totals/detail | Old snapshot3/400000 hoặc new4/425000 nhất quán theo snapshot boundary | Không chấp nhận3/425000 hoặc4/400000; pagination không trộn |
| R20-T06 / AC02 | Missing campaign, code21, bad case khác mã có thật, whitespace, null | Missing/null input validation, đúng syntax nhưng không tồn tại NOT_FOUND | Không auto-uppercase/SQL injection; code20 hợp lệ nếu tồn tại |
| R20-T07 / AC02 | Dates invalid29/02/2025, to17/12 future, outside campaign, from>to, half pair | VALIDATION_ERROR, không partial report | Leap29/02/2024 được parser nhận nếu campaign/range tương ứng hợp lệ |
| R20-T08 / AC02 | Committed campaign row thiếu SUCCESS audit, invalid UUID/date/amount/required field hoặc unsupported source-state | INCOMPLETE_DATA/null report, không bỏ dòng/tổng0 | Chọn H3 hoặc date không khớp vẫn không che invalid row trong campaign; lỗi ở campaign khác không chặn C_A |
| R20-T09 / AC02 | Audit evidence duplicate cho A; sum max-row9999999999999999999 + row1 | A vẫn1 giao dịch; aggregate10000000000000000000 chính xác nếu tính được | Overflow implementation => SYSTEM_ERROR, không cast19digits/float/wrap; không tự tạo audit duplicate trong production |
| R20-T10 / AC03 | ADMIN và ACCOUNTANT cùng filter | Cùng scope/totals/detail đúng; read-only | RESIDENT/no session DENIED trước DAO; query lỗi không SQL/secret/PII |
| R20-T11 / AC03 | Logout/relogin cùng user hoặc role/principal đổi khi query chạy | Response cũ denied/discard, không publish vào phiên mới | Hash/count DB campaign/contribution/audit/billing/receipt/credit trước/sau không đổi bởi report |
| R20-T12 / AC04 | C_A filter H3, trusted rows; campaign rỗng/future chưa có khoản đóng | SUCCESS count0,total0,households0,groups/detail empty, message rõ | Thiếu audit/history nguồn đóng góp không dùngempty; không yêu cầu residence/BQT không liên quan |
| R20-T13 / AC04 | Loading, DB down, invalid filter, filter đổi/view dispose | Worker off-FX, loading/error/empty rõ, clear stale totals/rows, không success giả | SYSTEM_ERROR/null report nếu DB không đọc được, không0; không tạo audit export/file |

AC02 integrity check áp dụng các invariants schema/version được contract hiện tại biết; không tuyên bố phát hiện hoàn tiền bên ngoài hệ thống hoặc suy từ payer/note. Nếu có yêu cầu external reconciliation mới, đó là scope khác chờ Lead. Missing audit được kiểm existence qua cùng snapshot, không dùng audit amount làm nguồn tiền thay contributions.

## WBS / dependency chính xác

| US / task | Owner | Dependency sheet01 |
|---|---|---|
| US020 2.4.4.1.1 business | PO Đỗ Gia Ngọc | none |
| US020 2.4.4.2.1 DAO | Dev3 Bùi Bằng Nam | 2.4.4.1.1 + 2.2.1.2.1 US010 DAO |
| US020 2.4.4.2.2 UI | Dev3 Bùi Bằng Nam | 2.4.4.1.1 |
| US020 2.4.4.2.3 Service/integration | Dev1 Nguyễn Quang Minh | 2.4.4.2.1 +2.4.4.2.2 +2.2.1.2.3 US010 Service |
| US020 2.4.4.3.1 QA | QA Phạm Gia Kiên | 2.4.4.2.3 +2.2.1.3.2 US010 fix |
| US020 2.4.4.3.2 fix | Dev1 Nguyễn Quang Minh | 2.4.4.3.1 |
| US020 2.4.4.4.1 acceptance | PO Đỗ Gia Ngọc | 2.4.4.3.2 |
| US022 2.2.2.2.1 DAO | Dev1 Nguyễn Quang Minh | 2.2.2.1.1 chưa được chốt Could |
| US022 2.2.2.2.2 UI | Dev3 Bùi Bằng Nam | 2.2.2.1.1 |
| US022 2.2.2.2.3 Service | Dev1 Nguyễn Quang Minh | 2.2.2.2.1 +2.2.2.2.2 |
| US022 2.2.2.3.1 QA / .3.2 fix / .4.1 PO | QA / Dev2 Nguyễn Hữu Gia Vinh / PO | .2.3 / .3.1 / .3.2 tương ứng |

Dependencies đã có trên main111fb3f: ContributionDAO/model/schema #62, Service/RBAC/audit atomic #64, UI #63; Household US001; Auth/session US012/013, US018 guard, US019 audit schema. Code US008 dùng đối chứng exclusion, không extend receipt. Không cần US022/US021 managed export; không phát minh dependency vehicle/residence/BQT. Lead/QA giữ gate evidence US010 theo chỉ đạo DONE trước; code có trên main không thay acceptance US020 mới.

## Coding ngay sau baseline merge / contract handoff

1. Lead approve subset US020 và merge baseline này. US022 vẫn PROPOSED không ảnh hưởng quyết định merge subset.
2. Dev3 DAO .2.1 và Dev1 Service .2.3 ACK chung DTO filter/result/snapshot/error semantics và read-only query contract; method naming/snapshot/pagination strategy do owner/Lead review, không mở lại BR đã chốt. Có thể ghi ACK vào code PR đầu; không cần chờ US022/managed gateway.
3. Dev3 DAO implement consistent read contribution+campaign+household+audit-exists, validation/incomplete checks/BigDecimal sums, MySQL8 tests R20-T01..09; không write/migration nghiệp vụ không cần thiết. Dev3 UI .2.2 độc lập bằng mock interface đã ACK: campaign/dates/hộ, totals/groups/detail, loading/empty/error, không export.
4. Dev1 Service .2.3 có thể bắt đầu RBAC/session/validation và contract tests với fake repository sau ACK trong khi DAO/UI xây dựng; chỉ gọi integration xong khi dependencies thực đạt. Khi ghép, giữ same snapshot/role, không tái dùng listContributions + count riêng trên READ_COMMITTED thành snapshot report giả.
5. QA .3.1 chạy đúng SHA sau integration và US010 fix gate, Dev1 .3.2 sửa theo issue; PO .4.1 nghiệm thu độc lập MySQL8. Không đánh DONE hoặc PASS vì baseline merge.

## US022: đề xuất cụ thể nhưng chưa đủ commit Could

Khuyến nghị **chưa commit implementation US022** trong lượt này. WBS Could/DEC11 không là quyết định commit; workload Dev1 Service US020 và Dev3 DAO/UI cần ưu tiên. Candidate fields/plate/RBAC/cutoff/full-month-no-prorate trong SRS chỉ để Lead xét, không tạo giá giả. Mấu chốt thiếu: parking per-vehicle không có trong ChargeMethod hiện tại (THEO_DIEN_TICH/THEO_NHAN_KHAU/THEO_CAN_HO/TU_NGUYEN), source bảng giá/mapping MOTO/CAR chưa được phê duyệt, chống double billing fixed Sprint1 và interval migration chưa ACK.

C022-01: Lead có commit Could/capacity hay defer? Đề xuất defer implementation, tiếp tục tài liệu không chặn US020. C022-02: nếu commit, đề xuất canonical plate uppercase bỏ separator, unique active, MOTO/CAR, full tháng cutoff ngày1, no prorate; PO+Lead phải ACK. C022-03: Lead ACK method/schema/rate authority/invoice integration trước code tính/phát sinh phí; không map THEO_CAN_HO thành per-vehicle ngầm. Tất cả PENDING, owner không đổi. Không tự đổi US016 mapping đang PENDING.

## Merge gate và validation

Đề nghị Lead review/approve US020 business baseline và ACK contract approach, required checks/protection đạt, diff chỉ Markdown, merge vào main trước Dev1/Dev3 implementation. Các quyết định vượt thẩm quyền còn lại chỉ US022 Could/capacity/price/Billing architecture; không kéo thành blocker US020. Không có read audit/export task mới cho Dev2/Dev3. ACK kỹ thuật naming/query không cho phép tự thêm scope.

Kiểm docs: AC02001..04 unique CONFIRMED PO, testcases input/expected/refusal đủ4AC, link nội bộ, git diff --check và workbook byte-identical. Cases chưa thực chạy, không Maven/full regression vì docs-only. Giữ production/source/SQL/WBS/tag, không tự merge hoặc đánh US DONE.
