# Sprint 2 — Decision Log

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
| D-US-010 | Chốt actor, field đợt đóng góp, 0/không đóng, sửa/hủy, duplicate và ngày. Khuyến nghị tách khoản tự nguyện khỏi nợ bắt buộc, không tự tạo nghĩa vụ đóng. | PO; Lead xác nhận contract/khả thi | PENDING PO DECISION | Chưa có |
| D-US-013 | Chốt field profile, chính sách mật khẩu mới, xác minh mật khẩu cũ, đổi role và vô hiệu hóa session. Khuyến nghị chỉ sửa chính mình, không cho đổi role qua profile. | PO; Lead xác nhận contract/khả thi | PENDING PO DECISION | Chưa có |
| D-US-015 | Chốt filter/nhóm tuổi/giới tính, thời điểm chốt dân số và trạng thái được đếm. Khuyến nghị chung định nghĩa với US-004, đối chiếu tổng với danh sách cùng filter. | PO; Lead xác nhận contract/khả thi | PENDING PO DECISION | Chưa có |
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
