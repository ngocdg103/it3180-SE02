# Handoff nhóm US kế tiếp — 14/12/2026

Nguồn main đã fetch: `1016442c5f04fa01bac8baa03c04a29fb9fcedb2`. Chỉ tài liệu; không sửa source/SQL/workbook/ownership, không merge code. SRS/RTM/Decision Log ghi rõ CONFIRMED PO khác Lead approval và khác test PASS.

## Đối chiếu nguồn và PR

Đã đọc SRS Sprint2, RTM, Decision Log, inventory, WBS ownership và trực tiếp workbook SE_02_Implementation_WBS.xlsx: sheet01 rows143..170, sheet02 rows20/21/25, sheet03 rows20/21/25. Workbook không bị thay đổi. Mapping contract sheet03 đều “Chưa chốt”; proposal method/entity không thay AC nghiệp vụ.

Đã đối chiếu FeeType, FeeRate, FeeRateRepository, FeeKind/ChargeMethod/FeeStatus, AuditAction main; không dùng soTienMacDinh làm đơn giá chính thức. AuditAction hiện chưa có event export catalog riêng, nên Lead cần duyệt mapping contract; không giả định audit đã tích hợp.

GitHub PR inventory đọc 14/12/2026: không thấy PR riêng US016/017/021 trong danh sách toàn bộ PR hiện có. #69 US015 DAO OPEN head6468bc6cef7ee1d5630636bf67fc34bb5a7aabff; #41 contract US015 cũ OPEN head736b8a0ab8534d99c7da26b1eb1fe125f70, không coi draft là baseline mới. #40 US010 draft cũng không mở scope đã DONE. #60/#61 và #62/#64/#63 CLOSED, source tích hợp đã có trên main. #70 dataset registry CLOSED; #72 backup IT fix OPEN, không dùng trạng thái PR test để mở lại toàn bộ US019 đã được Lead ghi DONE. Historical evidence #65/#68/#71 vẫn giữ nguyên giới hạn; chỉ thị hiện tại xác nhận DONE theo AC, không tạo evidence mới thay chúng.

## Nhóm nhỏ đề nghị Lead duyệt

US021: 4 AC CONFIRMED PO. Giá theo ngày từ FeeRate, trạng thái là current FeeType, CSV allowlist không PII cư dân; chọn rõ mã, preview cùng snapshot, giá thiếu không fallback/0, voluntary không giá bắt buộc. ADMIN/ACCOUNTANT xem/xuất; no session/RESIDENT deny. Intent/result audit và publish file an toàn phải được review trước export integration. Không tính thuế/kê khai/auto-send. [AC đầy đủ](../srs/SPRINT2_RequirementsBaseline.md), [quyết định](sprint2-decision-log.md).

| US | DAO | UI | Service / integration | QA / fix / PO | Dependency WBS giữ nguyên |
|---|---|---|---|---|---|
| US021 | Dev2 2.4.5.2.1 | Dev2 2.4.5.2.2 | Dev2 2.4.5.2.3 | QA .3.1 / Dev1 .3.2 / PO .4.1 | DAO/UI chờ 2.4.5.1.1; Service chờ .2.1 + .2.2 |
| US016 (chưa mở) | Dev2 2.4.2.2.1 | Dev3 2.4.2.2.2 | Dev1 2.4.2.2.3 | QA .3.1 / Dev3 .3.2 / PO .4.1 | DAO/UI chờ 2.4.2.1.1; Service chờ .2.1 + .2.2 |
| US017 (chưa mở) | Dev2 2.4.3.2.1 | Dev1 2.4.3.2.2 | Dev1 2.4.3.2.3 | QA .3.1 / Dev1 .3.2 / PO .4.1 | DAO chờ 2.4.3.1.1 + 2.1.1.2.1 + 2.1.2.2.1; UI chờ .1.1; Service chờ .2.1/.2.2 + 2.1.1.2.3 + 2.1.2.2.3 |

Không diễn giải dependency kỹ thuật mới thành sửa dependency trong workbook. US017 QA còn phụ thuộc fix US003/004 theo sheet01 dòng154. QA/sửa lỗi/PO phải đi đúng chuỗi trước nghiệm thu, không bỏ vì đọc-only.

## Giao việc sau baseline merge

1. Dev2 xác nhận contract field/filter/price-state/result-errors từ SRS, đề xuất DTO/snapshot token/query và event audit/catalog file lifecycle; Lead ACK trước integration/export. Không tự dùng NOTICE_EXPORT cho loại object khác hay đổi API audit của Dev3.
2. Dev2 DAO 2.4.5.2.1: query read-only FeeType+effective FeeRate trong snapshot, kiểm enum/date/selection và missing-price; MySQL8 tests ngày biên, zero rows, voluntary, giữ bảng billing/receipt. Không yêu cầu migration nghiệp vụ mới nếu query hiện có đủ; mọi migration/contract extension trình Lead.
3. Dev2 UI 2.4.5.2.2 có thể làm độc lập bằng mock interface đã ACK: filter/ngày/selection, preview và loading/empty/error. Không bật production navigation/export khi chưa có Service/guard/audit.
4. Dev2 Service/integration 2.4.5.2.3 sau DAO+UI+Lead contract ACK: RBAC session guard, serialize CSV an toàn, audit + staging/publish failure, không auto-send. Không chuyển công việc này sang Dev3.
5. QA .3.1 chuẩn bị case từng AC sau baseline; thực thi sau integration. Dev1 fix .3.2 theo issue, PO .4.1 nghiệm thu độc lập exact SHA/MySQL8/file/audit sau QA. Không tự gắn PASS chỉ vì PR tài liệu merge.

## Quyết định còn thiếu

- Lead: merge/ACK baseline US021 và contract export snapshot/audit/publish trước code tương ứng; capacity/điểm nối shell có thể review riêng, không tự thay WBS.
- US016: xác nhận mapping A WBS=report, phương tiện=US022; sau đó chốt công thức credit/paid/tỷ lệ0 và scope một kỳ với PO. AC vẫn PROPOSED, không giao code report/vehicle dưới US016.
- US017: nguồn yêu cầu cơ quan nhận thật, mục đích/căn cứ, field PII allowlist, format và policy bản xuất; không tạo tên/approval giả. Hiện BLOCKED.
- Retention cụ thể, US004 AC12 chứng cứ BQT, session revocation liên máy US013 tiếp tục có giới hạn như baseline. Không tạo synthetic thay chứng cứ thật. US015 tiếp tục IN PROGRESS không bị mở lại AC.

Thứ tự khuyến nghị: giữ lane US015; mở US021 trước; US016 Must lên kế tiếp khi mapping/BR đóng; US017 sau khi đủ căn cứ chia sẻ. Không mở thêm US020/022/023 trong PR này.

## Kiểm tra tài liệu

Chỉ Markdown: kiểm diff --check, AC02101..04 duy nhất, link nội bộ, WBS workbook byte-identical, trạng thái đúng chỉ đạo. Không chạy Maven/regression do không đổi code; required checks của GitHub vẫn phải đạt trước Lead merge.
