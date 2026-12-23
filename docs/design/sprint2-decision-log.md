# Sprint 2 — Decision Log

## D-FINAL-ACADEMIC-US022-US023 — PO decisions issued 2026-12-23

Owner 22187 authorized conditional merge in US-022 → US-023 order without waiving review/QA. Lead merged the exact candidates and verified source equivalence. PO issued separate [US-022](https://github.com/ngocdg103/it3180-SE02/pull/133#issuecomment-7981675558) and [US-023](https://github.com/ngocdg103/it3180-SE02/pull/134#issuecomment-7981678579) academic ACCEPT/DONE decisions after reviewing independent [QA 22183](https://github.com/ngocdg103/it3180-SE02/blob/89a57b5f43e9daf0d19c9ca9382ebef2d21b0d33/docs/test/qa-22183-us022-us023-final-report.md) and corrected [Rev 5 matrix](https://github.com/ngocdg103/it3180-SE02/blob/cf285a730cd5b90c102abcf0cf11e6b226bfb7a9/docs/test/qa-us023-rev5-normative-matrix-addendum.md). Original 23-story baseline reaches 23/23; 10-story committed Sprint subset remains 10/10. No backdated decision, actual effort/cost claim or blanket WBS task completion. CR-024/US-024 is a separately approved extension with AC01–AC05 and Draft implementation #135/#136, not an amendment to this original denominator. Authentic BQT AC12 remains BLOCKED, RG01–RG06 OPEN, production navigation DISABLED.

## D-US015-DEC12-13-REMEDIATION — CONFIRMED OWNER policy; execution gates retained

Owner explicitly confirmed “Duyệt remediation đúng phạm vi nêu trên” for the [published one-time proposal](https://github.com/ngocdg103/it3180-SE02/pull/122#issuecomment-7960534526); [actual PO record of confirmation](https://github.com/ngocdg103/it3180-SE02/pull/122#issuecomment-7960685210). Accept current-time independent retrospective review plus corrective engineering/QA/recorded remediation for historical69/74/76 review-sequence deviation only. Do not claim historical pre-merge compliance, backdate approvals, change general future policy, waive defect/QA/PO gates or infer merge authority. Owner policy question CLOSED; final operational remediation closure still requires published corrective evidence review, authorized integration, exact final candidate and renewed PO acceptance.

Owner later stated in the same PO session: “Cho phép Lead merge #121, #122, #123, #125 sau khi từng PR đáp ứng đầy đủ review, evidence, dependency và governance. Không cho phép merge US-022/023 hoặc bật production navigation.” This is conditional **Lead** integration authority for those four PRs only, not PO self-merge authority or final US004/US015 acceptance. Record actual review and merge dates/SHAs when they occur; no backdating. The earlier no-implicit-merge-grant sentence applies to the first policy confirmation alone and is superseded for the four named PRs by this explicit conditional authorization.

Owner forwarded full QA-Consolidated-20261223.md (2026-12-23T00:01:18+07:00): US004 academic18/18/R1matrix13/13 reportedPASS; US015 corrective22/22 reportedPASS, separate from historical121143/143+8/8. Raw logs/probe sources/checksums/pinned publication remain pending, and Owner expressly withholds final ACCEPT before necessary evidence review. [Readiness/observation/count assessment](../verification/final-sprint-acceptance/closure-readiness.md). OBS-HARNESS-US004-01 LOW/test-only/nonblocking academic business requirement on correctly provisioned TEST; follow-up OPEN, raw provisioning/rerun proof still to inspect. No new tests or final verdict fabricated.8/10 DONE unchanged; RG01–RG06 OPEN/navigation DISABLED. This current record supersedes earlier unanswered-governance and missing-full-narrative notes below, not historical source data.

## D-US015-SESSION-RACE-CLOSURE — current status correction, prompt22098

Authority: Owner's explicit status-correction instruction; [PO publication](https://github.com/ngocdg103/it3180-SE02/pull/76#issuecomment-7957375752) and [formal Service REQUEST CHANGES6462986158](https://github.com/ngocdg103/it3180-SE02/pull/76#pullrequestreview-6462986158) on09ab677ba41ef649a8fe5e8c8fe935cdf1ce44cd. Confirmed original-principal capture/session-generation race yields SUCCESS after logout/replacement ADMIN; reviewer reports1test/1FAIL, not a new PO run. Current US015 BLOCKED requires corrective Service implementation, targeted independent QA, final engineering approval, DEC-12/13 governance remediation and updated PO acceptance. Earlier missing-reference-only/no-fix conclusions below are historical and superseded, not evidence of current readiness.

DAO69 [APPROVE6462980084](https://github.com/ngocdg103/it3180-SE02/pull/69#pullrequestreview-6462980084) and UI74 [APPROVE6462956796](https://github.com/ngocdg103/it3180-SE02/pull/74#pullrequestreview-6462956796) are actual retrospective independent dispositions, not backdated pre-merge approval or approval of Service. Recovered historical QA ACCEPT143/143 automated+8/8 probes is acknowledged as reported by Owner/review; PO4/4+6/6+142/142 and historical fixture ERRORs/limitations retained. Durable evidence binding remains a traceability action but does not replace the corrective gates. No original test result erased or aggregate double count.

Service owner Dev-3 and Lead coordinate exact corrective slice with existing Dev-1 WBS fix-task responsibility; QA Phạm Gia Kiên independently checks fix SHA/tree, then PO renews acceptance after gates. No ownership transfer, AC/DoD change, new scope or production code change. DEC-12/13 retrospective governance disposition remains required, not waived by this record. [Detailed current handoff](../verification/final-sprint-acceptance/us015-closure-reconciliation.md). Workbook unchanged; current-status narrative supersedes prior initial-merge task cache interpretation.8/10 DONE=80%, denominator10;022/023 excluded. AC12-R1 coordination proceeds independently; RG01–RG06 OPEN/navigation DISABLED.

## D-US004-AC12-R1-ACADEMIC — Owner-authorized academic acceptance revision

**CONFIRMED OWNER business policy; revised baseline pending Lead review/merge; execution and final QA/PO/DoD gates PENDING.** Authority: explicit human Owner instruction “OWNER-AUTHORIZED US-004 AC12 SCOPE REVISION”, [durably recorded by PO](https://github.com/ngocdg103/it3180-SE02/pull/116#issuecomment-7956936783). No invented Owner account/approval signature or independent QA result. The Owner reports QA found no authentic BQT register in inspected repository evidence; academic TEST/DEMO context requires transparent defense disclosure.

Decision: introduce academic US-004-S2-AC12-R1 with labeled synthetic register/provenance/deterministic oracle, actual SHA-256/metadata and prior validation, isolated TEST verifier, single BASELINE+linked evidence, atomic audit/migration, invalid/mismatched/relabel rejection, no fabricated prehistory, immutable issued invoices, fail-closed unverified billing and no production bypass. [Full measurable policy, R1-T01–13 evidence dispositions/targeted gaps, fixture manifest and mandatory Vietnamese disclosure](../verification/final-sprint-acceptance/us004-ac12-r1-academic.md). Existing #48/#49 evidence reused only where assertions/results match; old64hex test constant is not fixture-byte provenance. Prepared fixture/scenarios NOT RUN; no automatic R1 PASS or story DONE.

Rationale: avoid blocking bounded academic behavior evaluation on an unavailable external real register while preserving truthfulness and all safety invariants. Original AC12 wording/earlier S2-004-03 decisions remain historical and authentic-data BLOCKED/NOT PASSED. Actual authorized BQT source, trusted production verifier and real migration verification stay production release obligations, not silently waived. AC18/eligibility and other accepted ACs unchanged. No DoD/owner/effort/dependency/formula change. One revised academic slot, not an extra AC inflating counts.

Lead reviews revised baseline/composition; QA Phạm Gia Kiên maps evidence and performs only missing targeted paths; PO finalizes only after applicable gates. WBS2.1.2.3.1/.4.1 remain In Progress; workbook unchanged. [Risk register](../verification/sprint2-risk-register.md) OPEN.10 committed/8DONE=80%,022/023 excluded; US022 activation preserved, US015 independent. RG01–RG06 OPEN/navigation DISABLED. Historical sections below retain original decisions as history; their authentic-source gate is no longer the only academic route, but never marked passed.

Ngày lập: 08/12/2026. Người chuẩn bị theo nhiệm vụ PO: Đỗ Gia Ngọc. Không giả lập approval của PO/Lead. **PENDING PO DECISION** là blocker; phần khuyến nghị là **PROPOSED**, không phải quyết định cuối.

## Quyết định đã có căn cứ (CONFIRMED)

- C-S2-01: Phạm vi rà soát đúng 12 US trong chỉ thị PO đính kèm; giữ đủ năm thành viên và ownership WBS. Không tăng scope từ các ý tưởng backlog trong KNOWN_LIMITATIONS.
- C-S2-02: Dev-1/Dev-3 chỉ bắt đầu nghiệp vụ sau khi SRS/AC liên quan được phê duyệt và merge main (cập nhật quy trình Lead trong chỉ thị). Có thể duyệt/merge US-003/004/019 trước.
- C-S2-03: PR tài liệu cần Lead Dev review/phê duyệt trước merge; DEC-13 WBS yêu cầu tối thiểu một approval. Không sửa tag Sprint 1.
- C-S2-04: Không chạy regression cho thay đổi chỉ tài liệu trừ required checks; khi QA đã chạy đúng SHA, checks đạt và dry merge thành công, không tự chạy lại full suite. Code/baseline đổi thì đánh giá lại phần ảnh hưởng.
- C-S2-05: WBS DEC-01..14 có trạng thái đã chốt; áp dụng trong phạm vi nội dung gốc. Không suy rằng các AC Sprint 2 còn thiếu đã được chốt theo đó.

## Các quyết định cần ký

Mỗi dòng cần: người phê duyệt, lựa chọn/ngoại lệ, ngày, PR/comment có thể truy vết và AC bị ảnh hưởng. Hiện chưa có các trường approval đó; ô trống không phải đồng ý.

| ID | Nội dung / phương án đề xuất | Chủ thể quyết định | Trạng thái | Approval / ngày / nguồn |
|---|---|---|---|---|
| D-US-003 | Gói quyết định chính thức tại SRS US-003; thay phương án dự thảo trước đây | PO Đỗ Gia Ngọc; Lead duyệt cập nhật trước merge | CONFIRMED (PO); chờ Lead review/merge | 08/12/2026; hội thoại PR #35: “Duyệt cả 3 gói” |
| D-US-004 | Gói quyết định chính thức tại SRS US-004; thay phương án dự thảo trước đây | PO Đỗ Gia Ngọc; Lead duyệt cập nhật trước merge | CONFIRMED (PO); chờ Lead review/merge | 08/12/2026; hội thoại PR #35: “Duyệt cả 3 gói” |
| D-US-019 | Gói quyết định chính thức tại SRS US-019; thay phương án dự thảo trước đây | PO Đỗ Gia Ngọc; Lead duyệt cập nhật trước merge | CONFIRMED (PO); chờ Lead review/merge | 08/12/2026; hội thoại PR #35: “Duyệt cả 3 gói” |
| D-US-010 | Phạm vi Should đã chốt ở section P1 và SRS dưới đây | PO Đỗ Gia Ngọc | CONFIRMED PO; chờ Lead/merge/dependencies | 09/12/2026; hội thoại “Duyệt phạm vi US-010” |
| D-US-013 | Được thay bằng D-US-013-MUST bên dưới | PO Đỗ Gia Ngọc | CONFIRMED PO gói Must; đa tiến trình PENDING Lead | 09/12/2026; hội thoại “Duyệt gói Must US-013” |
| D-US-015 | Phạm vi Should đã chốt ở section P1 và SRS dưới đây | PO Đỗ Gia Ngọc | CONFIRMED PO; chờ Lead/merge/dependencies | 09/12/2026; hội thoại “Duyệt phạm vi US-015” |
| D-US-016 | Lead/PO giải quyết xung đột US-016 báo cáo (WBS) vs phương tiện (KNOWN_LIMITATIONS/README); chốt kỳ/filter/công thức nộp thừa/tỷ lệ. Khuyến nghị giữ mã WBS cho báo cáo và US-022 cho phí xe, chưa coi mapping này là thay đổi scope đã duyệt. | PO; Lead xác nhận contract/khả thi | PENDING PO DECISION | Chưa có |
| D-US-017 | Chốt cơ quan nhận, cơ sở/phạm vi chia sẻ, field PII, actor, định dạng, mục đích và audit. Khuyến nghị allowlist tối thiểu theo yêu cầu cung cấp; không mở export toàn bộ dữ liệu. | PO; Lead xác nhận contract/khả thi | PENDING PO DECISION | Chưa có |
| D-US-020 | Chốt filter đợt, ngày, xử lý giao dịch hủy/sửa, đối chiếu và quyền. Khuyến nghị chỉ dùng giao dịch US-010 đã ghi nhận hợp lệ. | PO; Lead xác nhận contract/khả thi | PENDING PO DECISION | Chưa có |
| D-US-021 | Chốt field/phạm vi chia sẻ cho thuế, actor, định dạng và hiệu lực giá. Khuyến nghị chỉ xuất danh mục đã chọn, không tự thêm tính thuế hay khai thuế. | PO; Lead xác nhận contract/khả thi | PENDING PO DECISION | Chưa có |
| D-US-022 | PO xác nhận có commit Could trong Sprint 2 hay không; loại xe, biển số, đơn giá, prorate, trùng xe và ownership. Khuyến nghị chỉ thiết kế sau khi có quyết định năng lực và policy giá. | PO; Lead xác nhận contract/khả thi | PENDING PO DECISION | Chưa có |
| D-US-023 | PO xác nhận commit Could; provider, định dạng import, đối chiếu/trùng hóa đơn, batch atomicity, sửa/hủy. Khuyến nghị nhập/đối chiếu thủ công theo file được duyệt, không thêm tích hợp ngân hàng. | PO; Lead xác nhận contract/khả thi | PENDING PO DECISION | Chưa có |

## Các blocker liên nguồn

- D-SOURCE: PO cung cấp hoặc xác nhận thay thế Product Backlog, `SE_02-W02-UserStory.xlsx`, `SE_02-W02-Features.xlsx` và `SE_02_2.WBS.xlsx` được WBS `00 HUONG DAN!B4` dẫn chiếu. Không khẳng định các file này không tồn tại ngoài repo; chúng không nằm trong tree main đã đọc.
- D-SCOPE: KNOWN_LIMITATIONS còn nêu bank/QR, web/mobile portal, phản ánh và native PDF. Không tự đưa chúng thành US mới hoặc yêu cầu của 12 US này. PO/Lead xác nhận mapping/priorities riêng.
- D-CONTRACT: Sheet `03 HOP DONG TICH HOP` ghi “Chưa chốt” cho 12 US; tên method/entity là đề xuất theo `00 HUONG DAN!B13`. Dev giữ quyền đề xuất contract nhưng không dùng contract để tự quyết BR.

## Quy trình đóng từng blocker

PO ghi lựa chọn; Lead review yêu cầu/contract; cập nhật đúng AC và cột trạng thái trong RTM; một approval có thể chỉ rõ subset US được duyệt. Merge phần đã duyệt vào main, ghi final SHA và gửi handoff cho Dev-1/2/3. Những US còn PENDING vẫn bị chặn; merge tài liệu review không tự làm chúng thành CONFIRMED.

## Phê duyệt PO ngày 08/12/2026

Nguồn: người giao việc với vai trò PO Đỗ Gia Ngọc trả lời nguyên văn **“Duyệt cả 3 gói”** sau khi ba gói US-003/004/019 được trình đầy đủ trong hội thoại. Không coi đây là GitHub review của Lead.

Lựa chọn và lý do: US-003 allowlist field, ADMIN-only, đổi chủ hộ nguyên tử, version check và audit rollback để tương thích Sprint 1 và tránh mất cập nhật. US-004 hỗ trợ chuyển hộ nội bộ, lịch sử sự kiện, cutoff 00:00 ngày đầu tháng Asia/Bangkok để Dev không tự chọn thời điểm tính người; giữ snapshot hóa đơn cũ. US-019 ADMIN-only, audit cùng transaction nghiệp vụ, redaction và restore chỉ dữ liệu mẫu vào DB test sạch để không tác động production. Nội dung chi tiết và AC cuối cùng tại SRS là nguồn thực thi của ba gói.

Còn PENDING: chín US khác, đặc biệt xung đột US-016; retention audit và chi tiết kỹ thuật chưa nằm trong ba gói không được tự suy thành yêu cầu đã phê duyệt. D-SOURCE vẫn là thiếu nguồn lịch sử, không phủ định quyết định PO trực tiếp cho ba US này. Contract/migration/redaction cụ thể cần Lead/Dev review trước merge, không tự thêm quyền hay scope.

## Bổ sung US-004 / US-019 — PO phê duyệt 08/12/2026

Baseline mới: `f1a9ec2fbb7e6c9581695f17b5914c65f7ad6219` (main đã merge PR #35). Người duyệt: **PO Đỗ Gia Ngọc**. Nguồn: hai câu trả lời trong hội thoại “DECISIONS NEEDED FOR US-004 / US-019”: **“Duyệt phương án bổ sung US-004”**, **“Duyệt phương án bổ sung US-019”**. Đây là phê duyệt nghiệp vụ PO, không giả lập review approval của Lead. Phần quyết định trước ở trên giữ như lịch sử tại thời điểm PR #35; tám dòng dưới bổ sung, không mở lại AC đã CONFIRMED.

| ID | Nội dung | Quyết định CONFIRMED (PO) | Lý do | Approval |
|---|---|---|---|---|
| S2-004-01 | DINH_CHINH | Chỉ đính chính loại biến động, ngày hiệu lực, hộ nguồn/đích, lý do của sự kiện sai. Không sửa ID cư dân, actor/thời điểm ghi gốc hoặc field nhân thân US-003. Tạo sự kiện mới liên kết bản gốc, giữ before/after trong lịch sử nghiệp vụ; audit che dữ liệu theo US-019. Kiểm lại toàn chuỗi trạng thái và không sửa hóa đơn đã lập. | Sửa sai có truy vết, không biến đính chính thành sửa nhân thân hoặc sửa lịch sử hóa đơn. | PO Đỗ Gia Ngọc; 08/12/2026; xác nhận hội thoại nêu trên |
| S2-004-02 | Cư dân hoàn toàn mới | US-002 sở hữu tạo hồ sơ và validation; US-004 sở hữu sự kiện SINH/TAM_TRU/CHUYEN_DEN. Ghép tạo hồ sơ, sự kiện và audit trong một transaction; lỗi bất kỳ bước nào rollback toàn bộ. Không giao lại ownership WBS. | Tái sử dụng validation Sprint 1 và không tạo hai hồ sơ cho cùng người. | PO Đỗ Gia Ngọc; 08/12/2026; xác nhận hội thoại nêu trên |
| S2-004-03 | Backfill Sprint 1 | Tạo sự kiện mốc BASELINE tại thời điểm migration với trạng thái được BQT xác nhận; không bịa lịch sử trước mốc. Chặn lập kỳ cần lịch sử nhân khẩu chưa xác minh. BASELINE là mốc migration, không phải sự kiện cư trú do người dùng tự ghi. Giữ cutoff 00:00 ngày đầu tháng Asia/Bangkok và snapshot hóa đơn cũ. | Không suy trạng thái đầu kỳ từ số người hiện tại; phần chặn lập kỳ là tác động cần Lead review trước implementation. | PO Đỗ Gia Ngọc; 08/12/2026; xác nhận hội thoại nêu trên |
| S2-004-04 | Quyền xem và ghi lịch sử | ADMIN và ACCOUNTANT xem lịch sử trong phạm vi xem hồ sơ hiện có; chỉ ADMIN ghi biến động/đính chính. RESIDENT không được mở rộng quyền từ quyết định này; guard xem và guard ghi phải tách biệt tại Service. | Kế toán tra cứu được nhưng không thay đổi dữ liệu cư trú. | PO Đỗ Gia Ngọc; 08/12/2026; xác nhận hội thoại nêu trên |
| S2-019-05 | Retention | Chưa phê duyệt số ngày/tháng lưu. Giữ AuditLog, không purge/TTL tự động hoặc xóa tùy ý. Bất kỳ chính sách xóa nào phải được phê duyệt riêng. | Không biến thiếu thời hạn thành quyền xóa log; thời hạn cụ thể vẫn PENDING. | PO Đỗ Gia Ngọc; 08/12/2026; xác nhận hội thoại nêu trên |
| S2-019-06 | US-011 HTML | Xuất thông báo phí HTML US-011 thuộc xuất dữ liệu nhạy cảm: ghi audit ý định bền vững trước thực hiện và kết quả sau; không lưu nội dung HTML/PII vào audit. Áp dụng policy audit thất bại đã CONFIRMED, không báo thành công giả. | HTML chứa dữ liệu thu phí theo hộ; tích hợp audit US-011 là tác động liên US trình Lead review trước implementation. | PO Đỗ Gia Ngọc; 08/12/2026; xác nhận hội thoại nêu trên |
| S2-019-07 | Hình thức backup/restore | Chấp nhận thao tác quản trị có kiểm soát theo WBS Dev-3, không bắt buộc UI/CLI sản phẩm mới. Vẫn xác minh ADMIN, ghi audit và kiểm đích test sạch; cấm production/demo và ghi đè DB có dữ liệu. Không phân thêm task/owner. | Đáp ứng thử backup/restore WBS mà không tăng scope giao diện. | PO Đỗ Gia Ngọc; 08/12/2026; xác nhận hội thoại nêu trên |
| S2-019-08 | Nguồn dữ liệu mẫu | Chỉ DB test cô lập tạo từ schema/seed/dataset tổng hợp tracked, có commit nguồn, manifest và người xác nhận. Cấm bản sao production kể cả anonymized, credential thật và dữ liệu cư dân thật. File tracked hoặc suffix _test đơn lẻ không đủ chứng minh nguồn mẫu. | Nguồn có thể kiểm tra và tái lập, tránh backup nhầm dữ liệu thật. | PO Đỗ Gia Ngọc; 08/12/2026; xác nhận hội thoại nêu trên |

PENDING còn lại: thời hạn retention cụ thể; các US chưa phê duyệt, đặc biệt US-016 xung đột nguồn. Quyền tùy ý purge không còn là phương án mở. Các thay đổi tích hợp US-011/US-007 và migration phải đợi Lead duyệt PR bổ sung + merge trước implementation; không suy từ PO approval thành quyền merge.

## Quyết định cuối về chủ hộ — PO duyệt 08/12/2026

Baseline main: `ef524f611603f23f2f879d6680f32651134bdad8`. Đối chiếu US-003 AC04/05/06, US-004 AC02/04/05/08/10/12 và contract PR #48 tại head `cf883b1976a73660bd6f9071d959ca39b0064e31`.

Người phê duyệt: **PO Đỗ Gia Ngọc**. Nguồn trực tiếp: hai câu trả lời trong hội thoại “FINAL BUSINESS DECISIONS FOR US-004”: **“Duyệt eligibility US-003/004”**, **“Duyệt reconciliation chủ hộ”** sau khi phương án được trình đầy đủ. Đây là PO approval về nghiệp vụ, không giả lập approval GitHub của Lead.

### S2-HEAD-01 — Eligibility chủ hộ thay thế [CONFIRMED PO]

- Chỉ chọn người thuộc cùng hộ sau thao tác, lịch sử hợp lệ xác định THUONG_TRU/TAM_TRU tại thời điểm thay chủ hộ và tại trạng thái cuối sau replay.
- Người mới có sự kiện đăng ký hợp lệ không cần BASELINE giả; cư dân Sprint 1 cần BASELINE đã xác minh thật.
- Không chọn TAM_VANG, người thiếu lịch sử/BASELINE xác minh, DA_CHUYEN_DI hoặc DA_MAT; không tự đổi trạng thái cư trú để đủ điều kiện. Không thêm điều kiện tuổi/CCCD ngoài validation đã duyệt.
- Hộ còn người nhưng không có ứng viên hợp lệ: từ chối thao tác làm mất chủ hộ, giữ nguyên dữ liệu. Hộ không còn người được phép không có chủ hộ.
- SYNTHETIC_TEST_ONLY chỉ dùng trong test cô lập, không đủ điều kiện nghiệm thu dữ liệu thật. Không tạo bằng chứng BQT thật hoặc tự nâng synthetic/UNVERIFIED thành VERIFIED_BQT.

Lý do: đồng nhất eligibility US-003 và US-004 với trạng thái cư trú đã xác minh, không suy quyền chủ hộ từ bản ghi có sẵn hoặc tự sửa trạng thái để vượt lỗi. Áp dụng khi chọn chủ hộ thay thế, không tự động tước chủ hộ hiện hành chỉ vì một thao tác đọc hồ sơ.

### S2-HEAD-02 — Reconciliation khi DINH_CHINH thay đổi chủ hộ [CONFIRMED PO]

- Giữ sự kiện gốc bất biến; theo chuỗi đính chính lấy phiên bản hiệu lực. Replay toàn chuỗi theo ngày hiệu lực rồi ID sự kiện gốc, giữ thứ tự cùng ngày; kiểm mọi transition và tính liên tục hộ nguồn/đích.
- Tính lại mọi hộ bị ảnh hưởng. Giữ chủ hộ hiện tại nếu còn hợp lệ; không tự khôi phục chủ hộ quá khứ hoặc tự chọn ứng viên.
- Nếu chủ hộ hiện tại không còn hợp lệ, ADMIN phải chọn rõ người thay cho từng hộ bị ảnh hưởng, xem before/after và xác nhận. Người thay phải đạt S2-HEAD-01; hộ không còn người được không có chủ hộ.
- Từ chối khi thiếu xác minh lịch sử, chuỗi sai, không có ứng viên hợp lệ, thiếu xác nhận, nhiều/thiếu chủ hộ trong hộ còn người hoặc phiên bản thay đổi đồng thời. Không tự sửa sự kiện khác để vượt lỗi.
- Khóa/kiểm phiên bản lại tất cả hồ sơ/hộ liên quan; đính chính, projection, chủ hộ, phiên bản và audit ghi trong cùng transaction. Lỗi bất kỳ bước nào rollback toàn bộ.
- Lịch sử nghiệp vụ giữ before/after; audit tuân thủ che dữ liệu US-019. Không đổi snapshot hóa đơn hoặc cutoff nhân khẩu đã duyệt.
- Nếu contract hiện có chỉ nhận một replacementHead, không tự suy thành cho phép xử lý một phần: Dev đề xuất contract xác nhận từng hộ cần thiết theo WBS, Lead review trước implementation; không giao thêm owner/task mới.

Lý do: replay có thể thay đổi nhiều hộ và làm lựa chọn chủ hộ cũ không còn hợp lệ. Cần xác nhận tường minh và kiểm đồng thời để tránh phục hồi chủ hộ sai hoặc commit một phần.

Ảnh hưởng: bổ sung điều kiện eligibility và reconciliation vào AC đã duyệt; không xóa hoặc làm yếu AC cũ. Phải qua PR tài liệu riêng để Lead review/merge trước implementation thay đổi. WBS ownership giữ nguyên.

PENDING: Lead review/merge PR bổ sung; contract/schema/version/confirmation đa hộ cần Dev-1/2/3 phối hợp theo WBS và QA trên SHA mới. Không có bằng chứng BQT thật được tạo trong nhiệm vụ này; AC12 nghiệm thu dữ liệu thật vẫn chưa được chứng minh. Retention cụ thể, US-016 và các US chưa duyệt khác vẫn PENDING. Không tự merge #48, bật production hoặc ghi US DONE.

## S2-019-DATASET-V2-APPROVAL — Lead decision record, 09/12/2026

**Business decision: APPROVED, giới hạn TEST-only provenance AC11. Registry/acceptance gate: BLOCKED cho đến đủ các bước bên dưới.** Đây là một record duy nhất cho candidate v2, không phải approval candidate v1 hoặc blanket approval US-019.

### Nguồn và danh tính

Người quyết định: **Lead Dev**, theo chỉ thị trực tiếp người giao việc cung cấp ngày 09/12/2026 mang tiêu đề **“LEAD TASK — PO: RECORD DATASET APPROVAL DECISION FOR US-019 AC11”**, mục Decision A–D. Người ghi nhận: **PO Đỗ Gia Ngọc**. Chỉ thị nêu rõ Lead đã chấp thuận candidate và giao PO ghi quyết định, không giao quyền merge/production.

Không có tên cá nhân/GitHub account của Lead trong chỉ thị; không tự gán tác giả comment Dev-3 hoặc tài khoản PO làm Lead approver. Registry owner phải lấy confirmed_by từ danh tính Lead/PO xác nhận thực tế, không dùng fixture name, guessed username hoặc “SYNTHETIC_TEST_ONLY (not an approval)”. Record này ghi approval được chuyển qua chỉ thị, không giả làm GitHub review trực tiếp của Lead.

### Candidate được phê duyệt

- Candidate ID: **SAMPLE-TESTONLY-0900c5a**.
- Source commit: `0900c5a52fb71b0ade9da4637719ff20b7422212`.
- PR candidate: [#54](https://github.com/ngocdg103/it3180-SE02/pull/54), head đã đối chiếu `3c7620fbe5e63aa9be226a7f283d6376313cc22d`, OPEN/chưa merge tại lần kiểm tra.
- Recipe v2 thay `database/seed.sql` bằng `database/test-env/sample_users_test_only.sql`; ba synthetic users id cố định 1–3, LOCKED quản trị, locked_until NULL, hash không phải BCrypt, không đăng nhập được theo thiết kế. Không mang hash credential demo cũ; không đổi seed/dev-demo của ứng dụng.

### Decision A–D (CONFIRMED Lead theo chỉ thị)

| Decision | Lựa chọn chính thức | Giới hạn / lý do |
|---|---|---|
| A — Candidate | APPROVE SAMPLE-TESTONLY-0900c5a cho TEST-only provenance verification | Không dùng cho production, demo đăng nhập hoặc chứng nhận dữ liệu thực tế |
| B — Credentials | APPROVE thay demo credential hash bằng ba synthetic users không thể đăng nhập | LOCKED, không hash demo; không tự mở khóa để dùng demo |
| C — Coverage | APPROVE bảy bảng tài chính rỗng để chứng minh tính tái lập và integrity | Không phải dữ liệu đủ nghiệm thu nghiệp vụ phí/hóa đơn/phiếu thu, AC04 có hàng tài chính hoặc BQT thật |
| D — Registry gate | AC11 chỉ được xét nghiệm thu sau khi registry approval được ghi hợp lệ, merge và kiểm chứng | Không tự chuyển AC11 hoặc US-019 thành DONE |

Bảy bảng được chấp nhận rỗng: fee_types, fee_rates, billing_periods, invoices, invoice_lines, phieu_thu, apartment_credit. Các thay đổi recipe/dữ liệu khác candidate này cần phê duyệt mới; không mở rộng approval hiện có.

### Evidence và giới hạn phiên bản

- [Recipe/manifest v2 pinned](https://github.com/ngocdg103/it3180-SE02/blob/3c7620fbe5e63aa9be226a7f283d6376313cc22d/docs/design/s2-us019-dataset-candidate.md): source hashes/checksums và ba user LOCKED; [source users pinned](https://github.com/ngocdg103/it3180-SE02/blob/0900c5a52fb71b0ade9da4637719ff20b7422212/database/test-env/sample_users_test_only.sql).
- [Dev-3 evidence cập nhật #54](https://github.com/ngocdg103/it3180-SE02/pull/54#issuecomment-7548133791): v2 12/12 source hashes và 11/11 checksums, các clean builds giống nhau, kiểm login khóa và checksum không đổi. Đây là báo cáo Dev-3, không đổi nhãn thành PO independent PASS.
- [PR #57 independent evidence](https://github.com/ngocdg103/it3180-SE02/pull/57), head `6836f0b72cbef8284880327fa26800e2514f84ce`: hiện là **v1** SAMPLE-TRACKED-SEED-93942d6, hai build độc lập. Mười bảng ngoài users trùng v2, nhưng users v2 và sample_users_test_only.sql chưa có kiểm chứng độc lập PO theo hồ sơ repo hiện tại.
- Chỉ thị Lead báo 12/12 nguồn, 11/11 bảng, hai clean rebuild trùng và quyết định chấp thuận v2. Record giữ nguyên quyết định nghiệp vụ đó, đồng thời công khai rằng #57 không phải evidence độc lập v2. Không sửa/xóa evidence v1 hay tạo chứng nhận BQT.
- PO trong nhiệm vụ ghi decision chỉ đọc source/manifest, đối chiếu ID/source commit và ba dòng LOCKED; không chạy lại rebuild/tests hoặc tự công bố đã independent verify v2.

### Registry handoff / gate triển khai

Owner: **Dev-3 Bùi Bằng Nam**, WBS **2.3.2.2.4**, không chuyển ownership cho PO hoặc Dev-2. Registry PR **phải tạo branch riêng từ origin/main hiện tại** (lần kiểm tra: `396b648e9e84ae270233e7038d84b8e86a3d0696`), **không stacked lên #54/#57 hay branch chưa merge**.

1. Bảo đảm file recipe v2 và source_commit có thể truy vết từ main sau Lead xử lý #54. #54 hiện OPEN, file sample_users_test_only.sql chưa trên main. Nếu squash/rebase làm đổi khả năng truy vết source thì Lead/owner phải xác định candidate/source hợp lệ trước registry; không tự thay source_commit của approved candidate. Không merge #54 trong nhiệm vụ PO này.
2. Dùng đúng manifest ID/source commit/recipe và 11 checksum v2; không dùng users checksum v1. Đóng gap kiểm chứng v2 (users + source users file và evidence independent đúng phiên bản) nếu chưa có hồ sơ bổ sung, không ghi v1 là v2.
3. confirmed_by phải là người xác nhận/phê duyệt thật. Hiện record chỉ biết vai trò Lead qua chỉ thị; chờ tên/account thực hoặc PO confirmation dataset có thẩm quyền được ghi riêng. approval_ref dùng link thật tới quyết định này sau khi được review/merge, hoặc approval comment/review của Lead; không dùng URL dự đoán, fake commit/test-only reference. Người ghi record không đồng nghĩa người duyệt dataset.
4. Chốt hai giá trị trên rồi tính manifest_sha256 bằng SHA-256 mọi dòng id.* key=value newline được sắp key, gồm confirmed_by/approval_ref. Không thêm manifest_sha256 vào entry nếu làm thành self-reference. Không tự điền checksum cuối khi reference/identity chưa chốt.
5. Lead review registry PR từ main; merge theo protection/reviews/checks, rồi kiểm marker, manifest/checksum nguồn và backup/restore guard theo approved scope trên TEST. Chỉ sau đó mới đánh giá AC11; việc merge decision record hoặc code provenance không đủ đóng AC11/US-019.

### Các trạng thái giữ nguyên

AC11: **candidate scope APPROVED; registry acceptance BLOCKED**. US-004 AC12 thật PARTIAL/BLOCKED; không có BQT evidence được tạo hoặc xác nhận. US-016 và thời hạn retention cụ thể PENDING. #55/#56 tiếp tục trạng thái hiện tại, không sửa lại nội dung đã xác nhận. Không bật production, không tự merge, không đổi WBS/AC ngoài phạm vi record.

## US-013 Must — PO phê duyệt 09/12/2026

**D-US-013-MUST: CONFIRMED PO.** Người duyệt: Đỗ Gia Ngọc; nguồn trực tiếp trong hội thoại Requirements & Parallel Acceptance Lane: **“Duyệt gói Must US-013”** sau khi trình đầy đủ field, password, own-account RBAC, session, audit/rollback và giới hạn đa tiến trình. Thay thế dòng D-US-013 còn PENDING ở vòng dự thảo; không phê duyệt US khác.

Lựa chọn/lý do: chỉ sửa tên, không đổi username/role/status để giữ Must và schema Sprint 1. Password 6 ký tự..72 byte UTF-8, BCrypt cost 12, xác minh cũ/mới/xác nhận và không trim để tương thích Auth/JBCrypt. Own-account cả ba role lấy identity từ session, không mở chức năng quản trị. Profile refresh session sau commit; password đổi thành công logout tiến trình hiện tại. Audit redacted cùng transaction và từ chối stale để tránh mất cập nhật hoặc session mới khi DB rollback. Sai mật khẩu hiện tại không gọi login() hoặc thay counter/lock US-012.

Đối chiếu main 93942d6: AuthService serialize login/logout bằng AUTH_LOCK private, SessionContext chỉ static Account đồng bộ; AccountDAO chỉ cập nhật lock/counter, chưa có profile/password write/version. Dev-2/3 cần DAO/contract/session coordination phù hợp; không tự khai global invalidation đã có. **PENDING Lead:** có yêu cầu thu hồi session máy/tiến trình khác hay không; gói PO duyệt hiện chỉ local-process. Không chặn mở US-013 vì dataset provenance hoặc các US cũ; vẫn chờ Lead review/merge tài liệu trước implementation.

Lead giao PO independent acceptance cho US mới ngày 09/12/2026; đây là lane vận hành, không đổi owner WBS. QA tiếp tục #48/#44/#49/#43; PO không rerun các PR đó. PO chuẩn bị tests, chỉ chạy acceptance khi có PR code/SHA và DB TEST riêng. Không tự merge code.

## US-010 / US-015 — PO phê duyệt 09/12/2026 (P1)

PO Đỗ Gia Ngọc xác nhận trực tiếp trong hội thoại **“Duyệt phạm vi US-010”**, **“Duyệt phạm vi US-015”** sau gói field/role/rule/exception/scope; CONFIRMED PO, không giả lập approval Lead. Hai dòng D-US-010/D-US-015 dự thảo cũ được thay bằng nội dung ở đây và SRS tương ứng.

US-010: ACCOUNTANT tạo đợt/ghi đóng góp, staff xem; mã/tên/ngày/tiền/người nộp/ghi chú có giới hạn, tự nguyện không phát sinh nợ; nhiều khoản được phép, request-id chống lặp; audit nguyên tử. Chưa sửa/hủy/hoàn khoản hoặc gộp báo cáo US-020. Lý do: mở luồng ít dependency hơn US-015, tránh sửa giao dịch phức tạp trong lượt đầu.

US-015: staff read-only, count/list cùng snapshot hiện tại với filter hộ/tầng/trạng thái/giới tính; default đang ở, không đoán trạng thái thiếu xác minh. Không hồi tố/tuổi/export. Lý do: giữ scope thống kê tối thiểu; dependency US-003/004 vẫn phải đạt, không dùng dữ liệu synthetic để tự xác nhận BQT.

Gate: ưu tiên US-010 mở kế tiếp sau baseline Lead review/merge; US-015 chờ dependencies WBS (US-003/004) và baseline. Cùng owner Dev-1 DAO, Dev-2 UI, Dev-3 Service nhưng không chuyển task/ownership giữa US. US-016 và retention cụ thể không thay đổi. PR P1 tách review khỏi US-013 P0.

## Contract compatibility follow-up — final execution 09/12/2026

Đã đối chiếu #40 head 5233bfc và #41 head 736b8a0: cả hai còn draft tài liệu, không phải code contract đã đồng thuận. [Compatibility mapping](us010-us015-contract-compatibility.md) phân biệt các quy tắc PO đã duyệt với đề xuất Dev. US-010 không update/cancel đợt/giao dịch đã ghi; không auto suy CRUD. US-015 current snapshot, **không nhóm tuổi/cách tính tuổi trong scope đã duyệt**. Nếu Lead muốn age/as-of hoặc campaign edit/cancel/FeeType bắt buộc thì PENDING thay đổi scope, chưa CONFIRMED. Không tự mở lại gói đã duyệt chỉ vì báo cáo gần nhất gọi PROPOSED.

US-013 #55 đã chuẩn bị riêng và cập nhật main sau #59; #56 chỉ scope P1, không tự merge. WBS giữ Dev-1 DAO, Dev-2 UI, Dev-3 Service. Không đổi các gate acceptance/code main.

## Quyết định mở nhóm tiếp theo — 14/12/2026

**D-NEXT-STATUS [RECORDED Lead direction]:** Ghi US-003/019/010/013 DONE theo AC, US004 AC12 BLOCKED, US015 IN PROGRESS theo thông điệp “UNLOCK NEXT USER STORIES” của Lead qua người dùng trong hội thoại 14/12/2026. Không giả tạo biên bản QA/giảng viên hoặc mở rộng phạm vi nghiệm thu. Trạng thái hiện hành ở đầu RTM/SRS; không xóa historical evidence.

**D-NEXT-021 [CONFIRMED PO; Lead review PENDING]:** PO Đỗ Gia Ngọc, ngày 14/12/2026, thực thi ủy quyền chốt AC nghiệp vụ tại mục TASK2 của cùng thông điệp. Chọn duy nhất US021 cho lượt mở tiếp: WBS sheet02 row25/B:K là FeeType/FeeRate catalog; task sheet01 row165..167 đều Dev2, không phải mặc định Dev1DAO/Dev3Service. US005/006/018/019 trên main cung cấp nguồn/guard/audit, không chờ US015 hay BQT US004 AC12. Chốt fields/filter/giá/CSV/RBAC/metadata người nhận/validation/error/audit theo 4 AC SRS mới. Lý do: read-only, không PII cư dân, không thêm tính thuế, ít dependency và có thể nghiệm thu độc lập bằng fixture MySQL8. Không coi tên “cho thuế” là cho phép gửi tự động hay certification pháp lý. Thay thế D-US-021 dự thảo ở bảng cũ chỉ cho phạm vi này.

**D-NEXT-CONTRACT [PENDING Lead]:** Lead review/merge SRS này và xác nhận contract Dev2 cho DTO/status/snapshot token, action audit US021, file staging/publish và điểm nối UI. WBS sheet03 row25 ghi “Chưa chốt”; tên exportFeeCatalog là đề xuất, không ép method/signature/schema mới. Chủ task integration vẫn Dev2 2.4.5.2.3; không chuyển việc audit sang Dev3 hoặc mở lại US019 DONE. Không code nghiệp vụ trước gate. Sau baseline merge, Dev2 có thể đề xuất/ACK contract và viết DAO/query + UI preview theo rule; export integration chỉ sau Lead ACK lifecycle/audit. Không thay retention.

**D-NEXT-016 [PENDING Lead, không CONFIRMED]:** Workbook sheet02 row20 gọi US016 báo cáo thu phí/công nợ, README:187 và KNOWN_LIMITATIONS mục US016 gọi quản lý phương tiện. Đề xuất A giữ US016 cho report theo WBS, phương tiện chỉ US022; không thay WBS/rename code trước Lead chốt mapping. Đề xuất scope nhỏ tiếp theo: một kỳ đã lập, đọc invoice snapshot + receipt allocation, không nhiều kỳ/forecast/export, đối chiếu phải thu/đã thu/còn thiếu, tách credit chưa phân bổ. PO cần chốt nguồn paid/credit và tỷ lệ denominator0 sau Lead xác nhận mapping/contract với US009. Đây chỉ phương án, AC01..04 hiện vẫn PROPOSED; owner DAO Dev2/UI Dev3/Service Dev1 giữ nguyên.

**D-NEXT-017 [PENDING business evidence + Lead]:** Chưa có tài liệu xác thực cơ quan nhận/căn cứ/phạm vi PII/field allowlist/định dạng/thời hạn lưu bản xuất. Đề xuất preview+export ADMIN-only cho danh sách tối thiểu theo yêu cầu có căn cứ, intent/result audit và không auto-send; chưa CONFIRMED receiver/fields hoặc tự tạo căn cứ pháp lý. Không mở export toàn cư dân. US004 AC12 thiếu lịch sử xác minh có thể chặn dòng dữ liệu liên quan, không được che bằng synthetic. Sau khi yêu cầu nhận dữ liệu thật được xác nhận mới chốt đủ AC. Giữ DAO Dev2/UI+Service Dev1.

Thứ tự thực tế: US015 tiếp tục lane hiện tại; mở một US mới US021 sau gate; US016 Must có thể đứng tiếp ngay khi Lead giải quyết nguồn và PO chốt công thức; US017 chỉ khi đủ căn cứ chia sẻ. Không mở đồng thời cả ba, không đổi Must/Should WBS. D-SOURCE vẫn ghi thiếu các workbook nguồn ngoài repo, không giả định chúng đã được bổ sung; ủy quyền này chỉ đủ chốt subset US021 theo WBS và source main đã đối chiếu.


## D-US021-MANAGED-P0 — 15/12/2026 — PROPOSED, Lead ACK PENDING

Proposer: PO Đỗ Gia Ngọc theo chỉ thị “P0 DECISION US-021 AC03 EXPORT CONTRACT” trong hội thoại cùng ngày. Nguồn: SRS#73, PO rejection#79, prototype#78 SHA35215fdbd2cda8d68b0ec5f778884598700e3749. Đây là ủy quyền đề xuất, không phải Lead phê duyệt nội dung mới; approver/date/reference **PENDING**.

Lựa chọn cụ thể đề xuất: (D-ME-01) managed artifact tải qua gateway, không bắt buộc Service nhận local path; (02) creation SUCCESS=artifact/state/SUCCESS atomic commit, download response là event riêng không chứng minh local save; (03) staff own/original-session-only, relogin/restart không tải cũ, metadata-only resolve được đề xuất; (04)1000rows/4MiB,16MiB actor/256MiB store,1create actor/8global, TTL24h, cleanup15min, delete/revoke có audit, không purge AuditLog/UUID ledger; (05) UNKNOWN giữ UUID/fingerprint, resolve thực trạng, không auto retry-new/false success. [Wording đầy đủ và rationale](us021-managed-export-po-proposal.md).

Cần revision AC03-R1 và BR delivery/audit/resource limits liên quan; không diễn giải managed delivery là đã đáp ứng unchanged local-path AC03. Lý do: cùng transaction có thể giữ không-artifact-khả-dụng-khi-audit-fail, đồng thời không hứa atomic DB+filesystem/network. Backend credential isolation, gateway authorization, resource bounds/capacity/deployment scope phải Lead ACK trước production. Không nhận prototype thành implementation đạt AC, không đổi FAIL#79 hoặc ownership. Chỉ sau ACK thật và merge revision mới được CONFIRM và giao code; không tự sửa AC để hợp thức hóa bản fail.


## D-US021-MANAGED-FINALIZE — 15/12/2026

Lead Dev (không tự tạo tên cá nhân/signature) ACK qua chỉ thị “FINALIZE US-021 AC03-R1 BASELINE” trong hội thoại, reference reviewed PR81 head84604891fc6d376a06b575d5eb932452a099b813. D-ME01/02/03/05 ACK, D-ME04 ACK có điều kiện capacity/isolation, AC03-R1 ACK nguyên tắc **chưa CONFIRMED**. Chưa có final technical approval hoặc merge reference; không giả thành GitHub Approve.

PO hoàn thiện wording/cases ME-T01..13 và technical register TF01..06 theo năm chính sách, không đổi số liệu có điều kiện để hợp thức hóa prototype. Creation committed khác download response và local save;4MiB*8=32MiB chỉ payload, không là total heap/disk estimate. Gateway cần service identity/credential boundary thật; TEST DB credentials và cùng-process desktop class không chứng minh isolation. Quota/storage/memory/packet/streaming/concurrency/expiry/cleanup/adapter evidence đều PENDING. Artifact TTL không purge AuditLog hay UUID ledger; audit retention vẫn PENDING như trước.

Đề xuất READY wording/review, BLOCKED CONFIRM/production do TF chưa có evidence. Lead phải xác nhận evidence ở HEAD cụ thể + final gate và baseline merge trước CONFIRMED; merge proposal không là acceptance. Giữ #79 FAIL lịch sử, không test/prod change/WBS đổi/thuế/công nợ/US DONE. [Mapping/rules/test cases](us021-managed-export-po-proposal.md).

## D-US020-P0 —16/12/2026 — CONFIRMED PO, Lead baseline review PENDING

Người quyết định PO Đỗ Gia Ngọc thực thi ủy quyền cụ thể “P0 UNBLOCK US-020 & US-022 FOR IMPLEMENTATION” trong hội thoại16/12/2026. Nguồn main111fb3fb12fa27b654c8fc60ae5a48cfd1b37a62, WBS01 rows157..163/02 row24/03 row24, US010 committed+atomic audit/idempotency/no edit-cancel-refund, US008 receipt/invoice riêng. Lead final approval/merge reference chưa có; không tự tạo GitHub Approve.

Chốt AC02001..04: screen-only contribution report một campaign, date paid_on inclusive optionalpair/full-campaign default, hộ optional; count/BigDecimal amount/distinct households/groups/details một snapshot, requestUUID một lần; không receipt/credit hoặc audit-multiplication. Kiểm toàn campaign integrity+audit SUCCESS trước filter; thiếu/corrupt/unsupported transaction version báo INCOMPLETE_DATA, không bỏ dòng/tổng0 giả. Valid no match0/empty. ADMIN/ACCOUNTANT đọc, RESIDENT/no session deny, session đổi discard, không write/export/audit-read mới. Không thêm cancel/refund/tax/bank/debt. Lý do: khớp nguồn US010 hiện có, không tự thiết kế giao dịch đảo chiều để mở report.

D-US-020 PROPOSED trong bảng lịch sử được thay thế bởi quyết định này cho scope nhỏ; không còn PENDING business cancellation/refund/export vì đã quyết định loại khỏi lượt này. Thêm các flow đó cần change request riêng. [AC và cases/handoff](us020-us022-baseline-handoff.md). WBS DAO/UI Dev3, Service/fix Dev1 giữ nguyên. READY business; implementation sau Lead review+merge/owner contract ACK, không chờ US022.

## D-US022-COULD-CANDIDATE —16/12/2026 — PROPOSED, NOT CONFIRMED

Đề xuất defer coding Could US022 để ưu tiên US020, vẫn chuẩn bị candidate có fields/plate unique active/effective interval, MOTO/CAR, full-month cutoff ngày1/no-prorate, role/audit/validation và missing-rate fail-closed. Chưa có quyết định commit Could, capacity, bảng giá được duyệt hoặc mapping per-vehicle/Billing bảo toàn snapshot/chống tính trùng. Không invent price hoặc map THEO_CAN_HO ngầm. C022-01 commit/capacity,02 business candidate,03 price authority/schema/Billing ACK đều PENDING Lead; PO chưa CONFIRM AC02201..04. DAO/Service Dev1, UI Dev3, fix Dev2 giữ WBS; US016 source mapping không tự đóng. [Đề xuất và gate](us020-us022-baseline-handoff.md). Các pending này không chặn US020.


## D-US021-ARCH-APPROVED ? 16/12/2026 ? FINAL Lead architecture / baseline decision

Authority: explicit delegated instruction ?FINAL ARCHITECTURE APPROVAL & AC03-R1 BASELINE #81? in this conversation. Reviewed #81 edc92e47a1076f5c5dc757d4c41253234d5978b1, #83 9cd6e3d1cda814e310da3ccb2558b7546f8705cf, #82 1bea0a8a21bbb52a151455a30916b5245a6d0e25; reconcile latest main6cc088d after US020 baseline #84. Earlier NOT CONFIRMED/PENDING final-gate entries above are history, superseded by this decision. No invented external signoff.

**Architecture APPROVED; D-ME-01..05 / AC03-R1 CONFIRMED as implementation contract on merge of #81.** Approve the bounded trusted backend/auth/provisioning/worker/adapter scope within existing Dev-2 WBS2.4.5.2.1/.2.2/.2.3, not a reassignment or workbook change. QA .3.1, Dev-1 fix .3.2, PO .4.1 unchanged. No unrelated host/cloud procurement or extra staff task authorized. Architecture approval is not production readiness.

Approved topology: protected standalone backend service outside JavaFX/workstation OS principal; authenticated HTTPS; separate migration/auth/runtime/cleanup DB identities; desktop has no effective managed-schema/routine/file/admin bypass or backend secrets. Server-issued login and role/revocation authority, nonreused backend boot epoch; restart/relogin invalidates old payload capability, own/admin redacted metadata resolve only. Artifact descriptor/chunks + COMMITTED + creation SUCCESS use one InnoDB transaction/connection; no arbitrary filesystem publication. Audit download/delete semantics and append-only audit/UUID retention follow D-ME unchanged.

Policy alignment overrides two #83 ambiguities: do not preserve old download session across backend restart; do not conservatively reserve4MiB if an exact-size smaller artifact fits quota. Bounded counting/digest and replay from the same source snapshot precede exact-byte reservation/staging, with create-slot admission and consistent locking/fenced UNKNOWN recovery. 64KiB chunks and bounded download workers are implementation choices, not altered PO product limits.

Compatibility baseline is #83 Java15/15 on MySQL8.0.46/8.4.0 with both tested collations. No wait for historical QA log; Python experiment is retained without becoming a production dependency or false PASS. TF01..06 remain **release gates**: real grant/OS/TLS/session boundary, bounded heap/streaming and exact boundaries, production MySQL matrix/packet/timeouts/storage, quota/concurrency/crash/UNKNOWN,24h expiry/15min audited cleanup and preserved ledger, real UI+gateway plus independent QA/PO ME-T01..13 and AC01/02/04 regression. No release/navigation/DONE until satisfied. Historical #79 rejection remains FAIL.

[Full approved boundary, policy clarifications, release matrix and Dev-2 implementation handoff](us021-managed-export-po-proposal.md). AC01/02/04 wording unchanged; all13 ME case rows unchanged and production NOT RUN. AC03-R1 supersedes only old local-path/publication and associated approved BRs on baseline merge. US020/US022 and other scope unchanged. Merge reviewed final HEAD by merge commit after review/protection/diff gates; record actual merge SHA in GitHub handoff rather than invent a self-referential SHA here.


## D-US016-NOW —18/12/2026 — CONFIRMED PO, Lead baseline review/merge pending

PO Đỗ Gia Ngọc theo ủy quyền “FINALIZE NEXT US FOR IMMEDIATE CODING” trong hội thoại18/12/2026 chọn mở US016 Must trước US023 Could. Maina75c78c đã có US007/008/009 và nguồn report; SRS/RTM trước đó chỉ PROPOSED. Inventory PR titles và content-search US016/023 không tìm thấy baseline riêng CONFIRMED (US016 search có10 PR lịch sử liên quan, không baseline mới; US023 search0). Không tạo lại tài liệu có sẵn: sửa SRS, RTM, handoff hiện hữu và mô tả mapping trong README/KNOWN_LIMITATIONS. Sprint Backlog tracked là workbook WBS sheet02, không có file backlog độc lập trong tree; không tạo bản sao hoặc sửa workbook.

Quyết định PO: US016=report theo WBS row20, phương tiện=US022 Could; README/KNOWN_LIMITATIONS nhãn cũ được đề nghị đồng bộ trong cùng PR cho Lead review. Không tự thay WBS/scope đã CONFIRMED. Scope report một kỳ phát hành, không export/nhiều kỳ/filter/hồi tố/payment write. Chốt AC01601..04, formulas US009 giữ full-paid kể cả thừa, debt=max từnginvoice, surplus riêng, tỷ lệ>100 cho phép,0.00% khi B=P=0 quyước có nhãn; không auto consume credit hoặc cộng contribution. Receipt/line/header/source consistency lỗi thì fail-closed, no false0. Staff readonly, deny/clear phiên cũ, offFX.

[AC/cases/owner/coding handoff](sprint2-next-us-handoff.md) current18/12 supersedes các câu US016 PENDING PO cũ về lựa chọn business trong tài liệu lịch sử; Lead review/ACK mapping + merge baseline vẫn cần theo quy trình trước code. Không giả final Lead approval hoặc implementation PASS. WBS2.4.2 DAO Dev2/UI Dev3/Service Dev1/fix Dev3 giữ nguyên. Naming/query/DTO contract ACK trong code PR đầu bởi owner/Lead, không thêm dependency chờ US023. Các source financial AC US007/008/009 không đổi.

D-US023-Could giữ PROPOSED: chưa có commit Could/capacity/provider/import/hoàn-hủy/batch policy, không đủ căn cứ mở coding. Đề xuất defer và tập trung US016; giữ DAO Dev1/UI Dev3/Service Dev2/fix Dev1 và E2E dependency workbook. Không tự thêm nghiệp vụ thuế/ngân hàng hoặc phê duyệt dataset provider. Không chặn US016 bằng quyết định US023.


## US-017 draft decision matrix — review only

[Concrete decision matrix, proposed AC/scenarios and unchanged WBS dependencies](us017-requirements-draft.md). Receiver/mandate/PII allowlist and delivery/retention remain unapproved; all new wording PROPOSED. BLOCKED / NOT READY FOR CODING. Human stakeholder responses and Lead baseline review/merge required; no authority fabricated. Independent of US-016 and unrelated release gates.


## US-017 operator update — synthetic demo scope authorized

Human instruction authorizes continuation in isolated synthetic demo scope only. [Current scoped decision](us017-requirements-draft.md) selects fictional receiver/purpose and synthetic five-column demo for Lead review; no actual receiver/mandate/PII authority claimed. Delivery/publication/retention/resource contract and Lead baseline review/merge remain open. BLOCKED / NOT READY FOR CODING; no real-data sharing, code or owner change.


## D-US017-FINAL — operator-approved synthetic demo baseline

PO Đỗ Gia Ngọc records the human instruction FINALIZE US-017 REQUIREMENTS BASELINE PR #106: simulated ward police / residence management department, BM-US017-DEMO-001, residence verification/reporting; ADMIN, explicit households/statuses, preview, exact5fields. [Full matrix/AC/12cases/contracts](us017-requirements-draft.md). CONFIRMED PO synthetic scope only, no actual legal authority/disclosure. Internal HTML selected from SRS-supported formats; no CSV or new gateway. Lead ACK required for controlled internal render/temp lifecycle, audit/source/session fencing and1000rows/4MiB safety limits before baseline merge/coding. No added PII DB copy, metadata audit under existing retention/no purge. Business READY for Lead review; coding BLOCKED pending engineering ACK+merge. WBS2.4.3 unchanged; US013/021 gates independent. Earlier pending receiver/format paragraphs are historical and superseded only for this bounded synthetic scope.


## US022/023 parallel preparation — PROPOSED / Could uncommitted

[Readiness/dependency matrix and US022 candidate with12 scenarios](us022-us023-readiness-candidate.md), based on maind65a06f. Recommend US022 preparation first; neither Could has a commit or coding approval. Existing SRS16/12 candidate reused; actual pricing/scope/cutoff and per-vehicle BillingTx/model/legacy-charge compatibility require approval. US023 provider/collection/import policies open, final E2E retains US017/US022 task predecessors. Shared Dev-1/Dev-3 capacity must not interrupt US017. Lead feasibility review requested, no task/AC/ownership promotion; US016/#98 unchanged.


### Operator response — supersedes uncommitted-scope recommendation only

Human requests BOTH US022/US023 commitments after Lead confirms capacity/dependencies/contracts; no commitment/coding gate closed yet. US022 MOTO/CAR, effective canonical uniqueness, first-day full-month/no-prorate/no retrospective invoice edits CONFIRMED PO; synthetic TEST/DEMO configurable prices MOTO100000 and CAR1000000 approved, no actual tariff/hardcoding. [Current candidate and12scenarios](us022-us023-readiness-candidate.md) updated incl1200000 subtotal for2MOTO+1CAR. US023 policies remain pending. Lead review required before coding; WBS unchanged.


## US022 R1/R2 approved; R3/C1 re-review; US017 UI ownership amendment

[Resolution matrix/BR22/C22/M22/20scenarios](us022-review-resolution.md), source [Lead REQUEST CHANGES](https://github.com/ngocdg103/it3180-SE02/pull/108#issuecomment-7911164865) plus explicit human R1/R2 approvals in this session. R1 globally nonoverlapping/reusable canonical plate intervals, atomic transfer and issued-cutoff freeze CONFIRMED PO. R2 TEST/DEMO GUI_XE_MOTO100000/GUI_XE_CAR1000000 effective2027-01-01, activation2027-01, exact PHI_GUI_XE replacement with INCOMPLETE_DATA whole rollback on conflict CONFIRMED PO. SRS four business AC updated, additive shared contract/migration proposed for Lead ACK; capacity/commitment NOT confirmed. US017 UI2.4.3.2.2 now Dev-3, prior Dev-1 retained as history; Service/API stays Dev-1. Workbook01F152/G152 +03G21 updated, only3values; all other values/formulas preserved. US022 DAO workbookF107/G107 stays Dev-1 until explicit capacity activation to preferred Dev-2. No simultaneous Dev-2 US022 DAO/US023 Service. READY FOR LEAD RE-REVIEW; coding BLOCKED, no deadline/hours fabricated; US016/#98 untouched.


## US022 focused R3 refinement — all-publication fence

[Focused C22-03/V16 resolution](us022-review-resolution.md) now covers preactivation/enabled/feature-disabled invoice publications whenever registry mutations are available. Fence before source snapshot, fresh issued-cutoff locking read, both race orders; unsafe unfenced coexistence blocks registry mutation capability until all publication paths are upgraded/excluded. Legacy BillingTx/BillingCalculator arithmetic and R1/R2 remain unchanged. R3 awaiting focused Lead ACK; coding/commitment/DAO reassignment remain blocked. Workbook presentation normalization disclosure corrected: ALL sheets00/01/02/03/04 affected, not only00/03/04; prior readback guarantees3changed values and unchanged other values/formulas, not presentation identity. No workbook re-export or source code change in this refinement.


## D-US023-MANUAL — human-approved selected business scope; Lead review pending

[Draft baseline/12 scenarios/coding vs E2E dependencies](us023-requirements-draft.md). Human approves synthetic manual one-invoice entry (no batch), ACCOUNTANT obligation+separate full receipt confirmation, ADMIN read, provider+bill unique/idempotent and changed payload conflict; no partial/overpayment/refund/cancel/bank/settlement, no US016 contamination/new payment platform. Four selected business AC CONFIRMED PO; exact normalization/bounds/schema/API/capacity/commit/Lead ACK+merge still pending. WBS owners unchanged; US017 UI effective change and conditional US022 DAO traced to #108 Lead approval. US023 E2E2.2.3.3.3 retains all original predecessors incl US017/022; local independent coding only after its own gate opens. READY FOR REVIEW, BLOCKED FOR CODING; no additional Could commit or DONE.


## US023 confirmed synthetic input refinements / engineering ACK pending

Human explicitly approved catalog PWR_DEMO/WATER_DEMO/NET_DEMO, surrounding-whitespace trim/preserve case+zeros/no aliases, entry-time apartment snapshot and max17integer whole-VND exactBigDecimal/DECIMAL(19,2). [C01..09 contract and20cases](us023-requirements-draft.md) now specify Service-owned atomic transaction, durable UUID namespace/payload comparison, business key/lock order, one confirmation, permissions/redacted audit, additive migration/restricted rollback and US016 isolation. No engineering ACK, capacity or Sprint commitment assumed; coding BLOCKED. Existing obligation vs full-receipt semantics and exclusions unchanged.

## Committed-scope closure reconciliation — US004 / US015

Authority: human PO/SM instruction “FINAL COMMITTED SPRINT SCOPE CLOSURE”, denominator10. This records evidence reconciliation, not a change to AC/DoD or a fictional stakeholder approval. [US004 formal handoff](https://github.com/ngocdg103/it3180-SE02/pull/48#issuecomment-7955760066): AC12 remains BLOCKED for actual BQT register/trusted verifier/targeted migration proof. UNAVAILABLE verifier remains fail-closed; no new regression or demand to rewrite accepted ACs. Existing source may be supplied for reconciliation; otherwise PO/Lead must separately decide external-dependency disposition, with no silent synthetic substitution.

[US015 formal reconciliation](https://github.com/ngocdg103/it3180-SE02/pull/76#issuecomment-7955826305): recover PO77 AC01–04 PASS (4/4 PO,6/6 integration,142/142 targeted regression; historical4fixtureERROR retained); exact tested/final-head/merged tree3249f8de matches. Dependencies69/74/76 merged and ancestors of main940e3584. Functional ACCEPT, final closure BLOCKED pending named QA evidence and cross-review/approval reference under workbook DEC-12/13. Request existing references first; no invented approval or unnecessary rerun. QA Phạm Gia Kiên supplies results/verdict; Lead reconciles review; PO closes only after gates. No actual new product defect or requirements change identified.

Dashboard remains8/10 DONE=80%;022/023 excluded. Twelve additional workbook task-status inputs reconciled:8Done (requirements/merged implementation),4InProgress (QA/PO external/evidence closure, not claims of fresh execution); formula story results004/015 remain InProgress. Other inputs/formulas/owners/effort/dependencies preserved. RG01–06 remain OPEN, navigation disabled, existing NOT RUN limits retained; US022 rolling work unaffected.

## Final PO acceptance US017 / US013 / US021 and committed denominator

Authority: owner's “FINAL SPRINT ACCEPTANCE” instruction plus explicit confirmation in-session of10committedUS003/004/010/013/015/016/017/019/020/021. [Separate final reports/evidence](../verification/sprint2-acceptance-ledger.md): US017AC01–04/T01–12 ACCEPT, US013AC01–04 ACCEPT, US021AC01/02/AC03-R1/04+ME01–13 ACCEPT within disclosed synthetic TEST Sprint scope, merged940e3584/treee2379d9b. WBS2.4.3.4.1/2.3.1.4.1/2.4.5.4.1 COMPLETE; PO owner unchanged. Evidence sources/QA vs PO counts and historical errors/NOTRUN explicitly retained. RG01–06 production gates remain OPEN/nav disabled; no purge/real-data/deployment approval. Current ledger8DONE/10committed=80%, no partial credit, no inference of US015DONE;022/023 excluded from the original10-story acceptance denominator; US022 implementation and Dev-2 VehicleDAO/test assignment ACTIVE under [formal activation112/7955244747](https://github.com/ngocdg103/it3180-SE02/pull/112#issuecomment-7955244747), not DONE; US023 remains uncommitted/BLOCKED. This acceptance PR itself grants no new activation. Earlier conditional/hold wording is historical and superseded by that activation; workbook ownership/effort/dependencies/formulas are not edited by this correction. Older pending PO/merge labels superseded for these finalized increments only, not reopened requirements or erased diagnostics. Workbook updates21 completed task-status inputs across these3US; original3story-status formulas recalculate toDone, unchanged. No effort/date/cost/owner/dependency changes; nonblocking backlog observations not closed.
## PO-S2-FINAL-004-015 — 2026-12-23 (+07:00) — final academic Sprint acceptance

PO independently reviewed corrected QA evidence #126 at `b80eee1e54e5981d038a45947d32141ed071319b` (9/9 committed-byte checksums), Lead independent verification and merge `96b141251fd7eff8512e45f573120b311feaeca3`; no tests rerun. [US-015 ACCEPT/DONE](https://github.com/ngocdg103/it3180-SE02/pull/122#issuecomment-7962769914) and [US-004 academic AC12-R1 ACCEPT/DONE](https://github.com/ngocdg103/it3180-SE02/pull/123#issuecomment-7962780162) are separate actual PO decisions. D-US015-DEC12-13-REMEDIATION applies once, retains pre-merge approval deviations, original review timestamps and superseded findings. US-004 original authentic BQT AC12 remains BLOCKED; synthetic evidence has no real-data authenticity claim. OBS-HARNESS-US004-01 remains OPEN LOW/test-only. Mandatory Vietnamese defense disclosure in [AC12-R1 baseline](../verification/final-sprint-acceptance/us004-ac12-r1-academic.md) remains required. Committed10/10 versus original12-story10/12 are separate metrics. RG01–RG06 OPEN/navigation DISABLED.

Owner separately authorized US-023 coding against approved PR #124 Rev5 and UI PR #115; this does not change its Could priority, Sprint commitment, NOT RUN implementation status or merge/navigation/DONE gates. US-022 coding remains active. Historical status paragraphs below are superseded only where this dated decision explicitly says so.
