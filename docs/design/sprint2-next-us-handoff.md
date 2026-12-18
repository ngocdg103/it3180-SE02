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


## Immediate coding update —18/12/2026 — US016

Không có baseline CONFIRMED US016/023 trên maina75c78c lúc fetch hoặc PR baseline riêng trong inventory/search đã đọc. Sprint Backlog tracked là WBS sheet02 (US016 row20 Must report, US023 row27 Could utility); không thấy file Sprint Backlog độc lập trong tracked tree nên không tạo bản sao. Sửa SRS/RTM/Decision Log và chính handoff này, không tạo tài liệu baseline trùng.

**US016 AC01..04 CONFIRMED PO** theo nhiệm vụ “FINALIZE NEXT US FOR IMMEDIATE CODING”; chọn report đúng WBS và đồng bộ nhãn phương tiện cũ thành US022 candidate. Source/công thức US009/ReceiptDAO đã đọc: paid giữ full receipt, overpayment riêng, no netting giữa hộ; tỷ lệ có thể>100 và0.00 khi B=P=0. Kỳ một issued YYYY-MM bắt buộc; không nhiều kỳ/hồi tố/export. [SRS](../srs/SPRINT2_RequirementsBaseline.md) là rule chi tiết, source financial AC đã CONFIRMED không sửa.

### Acceptance cases — NOT RUN

Fixture kỳ2026-12, invoiceA billed1000/paid1200 (2receipts700+500), invoiceB billed2000/paid500 (receipt500), invoiceC billed0/paid0 hợp lệ; lines/header khớp. Expected B3000/P1700/D1500/S200, rate56.67%,count3,settled1 theo A DONG_THUA. Credit hiện tại củaA có thể gồm kỳ khác, không dùng bùB.

| Case / AC | Input/action | Expected / refusal |
|---|---|---|
| F16-T01 / AC01 | Staff chọn2026-12 fixture |3000/1700/1500/200;56.67%;3details, không1500-200 thành nợ1300 |
| F16-T02 / AC01 | Fixture kỳ chỉ có invoiceA paid1200/billed1000; receipt nộp01/2027 nhưng invoice12/2026 | Rate120.00%,debt0,surplus200; vẫn ghi nhận vào kỳ invoice, không cashflow theo ngày |
| F16-T03 / AC01 | Retry receipt sameUUID; add contributions9000/currentcredit700 từ kỳ khác | Paid vẫn1700, không duplicate/cộng contribution/credit; không consume số dư |
| F16-T04 / AC01 | Committed payment+balance update giữa2queries; sửa current fee/resident | Report old/new nhất quán, snapshot invoice area/people/rate không tính lại |
| F16-T05 / AC02 | null/blank/2026-13/26-12/space; valid missing2025-01 | VALIDATION_ERROR hoặc NOT_FOUND, null report; không latest fallback |
| F16-T06 / AC02 | paid sum mismatch/headercount mismatch/line sum mismatch/missingFK/unsupported refund version | INCOMPLETE_DATA toàn kỳ, không partial0; lỗi kỳ khác không chặn kỳ chọn |
| F16-T07 / AC02 | Period B0/P0 và valid empty; B0/P>0 inconsistent |0.00%/“không phát sinh phải thu”; inconsistent source từ chối, khôngdivide0 |
| F16-T08 / AC02 | Dòng lớn, nhiều rows vượt single storage19digits total | ExactBigDecimal hoặc safe error, không wrap/truncate/float |
| F16-T09 / AC03 | ADMIN/ACCOUNTANT vs RESIDENT/no session; SQL error | Staff same result; denied trước repository, safe error không SQL/PII |
| F16-T10 / AC03 | Logout/relogin/role đổi lúc query; DB snapshot trước/sau | No stale response, toàn bảng finance/audit unchanged by report |
| F16-T11 / AC04 | Issued period header0,total0,noinvoices vs periodkhông tồn tại |SUCCESS0/empty vs NOT_FOUND, khác missing-source lỗi |
| F16-T12 / AC04 | SlowDB/DBdown, đổi kỳ/dispose nhanh |Loading/error/offFX, clearoldrows/totals, không0 giả/success giả |

### Coding handoff ngay sau Lead baseline merge

| Task | Owner | Dependency WBS chính xác |
|---|---|---|
| 2.4.2.1.1 chốt rule | PO Đỗ Gia Ngọc | none |
| 2.4.2.2.1 DAO/read projection+integrity | Dev2 Nguyễn Hữu Gia Vinh |2.4.2.1.1 |
| 2.4.2.2.2 UI | Dev3 Bùi Bằng Nam |2.4.2.1.1 |
| 2.4.2.2.3 Service/integration | Dev1 Nguyễn Quang Minh |2.4.2.2.1 +2.4.2.2.2 |
| 2.4.2.3.1 QA | QA Phạm Gia Kiên |2.4.2.2.3 |
| 2.4.2.3.2 fix | Dev3 Bùi Bằng Nam |2.4.2.3.1 |
| 2.4.2.4.1 acceptance | PO Đỗ Gia Ngọc |2.4.2.3.2 |

Dev2/Dev1 ACK port/filter/result/error/snapshot contract trong đầu code PR sau baseline merge; WBS tên FinanceReportService chỉ đề xuất, không bắt tạo framework. Dev2 có thể reuse/extend query projection US009 trong read snapshot (không gọi nhiều endpoint tạo snapshot giả); làm MySQL8 checks đối soát trước. Dev3 UI làm song song với mock contract: period picker/totals/details/loading/empty/error, không export. Dev1 có thể làm guards/validation/aggregation+contract tests với fake repository trong lúc chờ DAO/UI, chỉ integration xong khi deps thực đạt. Không cần chờ US023/US021 hoặc tài liệu mới khác; không đổi WBS owner hoặc financial source semantics.

Lead review/merge PR này xác nhận mapping mô tả README phù hợp WBS và baseline/contract approach, required reviews/checks theo repo; PO không giả ACK đã có. Business đã CONFIRMED PO trong thẩm quyền nhiệm vụ, code sau merge. Nếu Lead muốn US016 vẫn là vehicle thì phải quyết định scope/WBS conflict trước, không sửa im lặng. Không tự merge/đánh DONE.

US023 vẫn PROPOSED/không mở code: Could chưa có quyết định commit, provider/import/đối-soát/refund/batch policy chưa chốt, không authoritative provider dataset. Owner giữ DAO Dev1 2.2.3.2.1, UI Dev3 .2.2, Service Dev2 .2.3, QA .3.1, fix Dev1 .3.2; E2E .3.3 và PO .4.1 giữ toàn dependency workbook. Đề xuất defer Could, không dùng để chặn US016 Must. No bank/tax integration được thêm.
