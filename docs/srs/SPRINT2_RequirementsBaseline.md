# Sprint 2 — SRS/AC baseline trình duyệt

Ngày: 08/12/2026. Baseline đọc: `86d84517da2e1aa68bce1f01e99b9b968d014981`. Trạng thái: **REVIEW REQUIRED**, chưa phê duyệt nghiệp vụ hoặc cho phép implementation.

CONFIRMED = yêu cầu chính thức/SRS hoặc quyết định đã chốt có nguồn; PROPOSED = phương án trình PO/Lead, chưa duyệt; PENDING = thiếu nguồn/quyết định. WBS chỉ xác nhận phạm vi kế hoạch, ưu tiên và ownership; không biến mô tả task thành SRS đã được phê duyệt. Mọi flow, actor, field và AC Sprint 2 mới dưới đây đều **PROPOSED** trừ phần được gắn CONFIRMED và trích nguồn riêng.

Nguồn: [inventory](../design/sprint2-requirements-inventory.md), [Decision Log](../design/sprint2-decision-log.md), [RTM](../design/sprint2-requirements-traceability.md), [WBS ownership](../design/sprint2-wbs-ownership.md).

CONFIRMED kế thừa: EP01 US-002 §2.1/BR-04/05 mô tả validation tạo cư dân, chủ hộ, hệ số phí vệ sinh; EP06 US-018 mô tả quyền sửa hồ sơ của ADMIN, ACCOUNTANT chỉ đọc; EP03 bảo lưu snapshot hóa đơn, lịch sử đơn giá và tách phí tự nguyện. Không mở rộng các quy tắc tạo thành cập nhật/biến động khi chưa duyệt. DEC-01/02/03/05/06/07/08/11/12/13/14 tại WBS `04 QUYET DINH CHUNG` là nguồn quyết định đã chốt. Ràng buộc triển khai chính thức mới: Dev-1/Dev-3 chỉ bắt đầu nghiệp vụ khi SRS/AC liên quan được duyệt và merge main.

## US-003 — Cập nhật nhân khẩu

- **Mục tiêu / phạm vi kế hoạch:** Cập nhật nhân khẩu; Danh sách/chi tiết nhân khẩu; form cập nhật trạng thái. WBS `02 THEO USER STORY!B7:J7`; ưu tiên **Must** (CONFIRMED phân công kế hoạch).
- **Actor / quyền (PROPOSED):** ADMIN cập nhật; ACCOUNTANT chỉ xem; RESIDENT không sửa hồ sơ qua chức năng này. Quyền RESIDENT_PROFILE_UPDATE hiện có là căn cứ tham chiếu EP06, không tự cấp thêm quyền.
- **Preconditions (PROPOSED):** SRS/AC này đã được duyệt và merge; session hợp lệ; dữ liệu nguồn tồn tại; schema tương thích. Chỉ cấp quyền sau khi ma trận action/role được chốt.
- **Input / output (PROPOSED):** ID cư dân bất biến; cho sửa họ tên, ngày sinh, giới tính, CCCD; quan hệ chủ hộ chỉ qua xác nhận chuyển chủ hộ nguyên tử. Không sửa ma_ho/ngày chuyển đến/trạng thái cư trú qua form này: chuyển sang US-004.. Field length, required, unique, null và error code chưa có nguồn phải chốt trước contract cuối.
- **Main flow (PROPOSED):** Đọc hồ sơ và phiên bản; nhập thay đổi; validate; nếu thay chủ hộ thì xác nhận; lưu một transaction; đọc lại chi tiết.
- **Business rules / quyết định mở:** Kế thừa EP01 §2.1: tên 2–50 chữ/khoảng trắng, sinh trước hôm nay, NAM/NU, CCCD 9/12 số duy nhất và bắt buộc tuổi >=14; cho sửa CCCD phải không trùng người khác; ngày sinh mới làm tuổi >=14 phải có CCCD. Giữ BR-04 đúng một chủ hộ. Quy tắc áp dụng khi sửa là PROPOSED, quy tắc tạo gốc là CONFIRMED.
- **Alternative / exception flows (PROPOSED):** ID không tồn tại; mất quyền; sai field; CCCD trùng; mất chủ hộ/2 chủ hộ; hồ sơ bị thay đổi đồng thời: từ chối và giữ nguyên dữ liệu. Đề xuất lưu before/after các field được phép qua US-019; nếu audit bắt buộc lỗi thì rollback cùng transaction.
- **Dependencies:** US-002, US-018, US-019; US-004 sở hữu chuyển hộ/trạng thái. Dependency task chính xác xem bảng WBS, không thay bằng danh sách US này.
- **Điều kiện nghiệm thu:** QA chạy các AC đã phê duyệt trên SHA cụ thể, kiểm DB và quyền, negative/boundary/rollback khi ghi; evidence + peer review + dry merge không conflict + PO signoff theo DEC-12/13. Không coi build hoặc code sẵn là PASS.
- **Gate:** BLOCKED cho nghiệp vụ; xem `D-US-003`. Các AC dưới đây chưa là hợp đồng triển khai.

### AC đề xuất — chờ PO/Lead duyệt

- **US-003-S2-AC01 [PROPOSED]:** Given ADMIN và cư dân tồn tại, When đổi họ tên hợp lệ, Then đọc lại DB thấy tên mới, ID/hộ/ngày chuyển đến không đổi.
- **US-003-S2-AC02 [PROPOSED]:** Given cư dân từ 14 tuổi, When xóa CCCD hoặc nhập CCCD trùng người khác, Then báo lỗi field, toàn bộ hồ sơ và chủ hộ giữ nguyên.
- **US-003-S2-AC03 [PROPOSED]:** Given ACCOUNTANT/RESIDENT hoặc không có session, When gọi Service cập nhật trực tiếp, Then bị từ chối trước ghi DB.
- **US-003-S2-AC04 [PROPOSED]:** Given hai người cùng sửa cùng phiên bản, When request thứ hai lưu sau request đầu, Then báo stale; không ghi đè dữ liệu mới.
- **US-003-S2-AC05 [PROPOSED]:** Given hộ đã có chủ hộ, When đổi quan hệ mà không xác nhận hợp lệ, Then không thay quan hệ của bất kỳ thành viên nào.

## US-004 — Biến động cư trú

- **Mục tiêu / phạm vi kế hoạch:** Biến động cư trú; Form ghi biến động; lịch sử theo cư dân. WBS `02 THEO USER STORY!B8:J8`; ưu tiên **Must** (CONFIRMED phân công kế hoạch).
- **Actor / quyền (PROPOSED):** Đề xuất ADMIN ghi nhận và xem lịch sử; ACCOUNTANT chỉ đọc theo quyền được duyệt; RESIDENT không tự tạo biến động.
- **Preconditions (PROPOSED):** SRS/AC này đã được duyệt và merge; session hợp lệ; dữ liệu nguồn tồn tại; schema tương thích. Chỉ cấp quyền sau khi ma trận action/role được chốt.
- **Input / output (PROPOSED):** ID cư dân; loại sự kiện; hộ nguồn/đích nếu áp dụng; ngày hiệu lực; lý do; phiên bản. Các loại ứng viên từ WBS: chuyển đến, chuyển đi, sinh, mất, tạm trú, tạm vắng; chuyển hộ nội bộ là PROPOSED cần PO duyệt riêng.. Field length, required, unique, null và error code chưa có nguồn phải chốt trước contract cuối.
- **Main flow (PROPOSED):** Chọn cư dân/sự kiện; kiểm tra trạng thái hiện tại và ngày; chọn hộ đích nếu chuyển hộ; xác nhận thay chủ hộ khi cần; transaction ghi lịch sử và trạng thái/hộ hiện hành; refresh số nhân khẩu.
- **Business rules / quyết định mở:** Đề xuất ngày hiệu lực không sau hôm nay, không trước ngày sinh hoặc trước sự kiện cuối; không hỗ trợ backdate/future scheduling ở đợt đầu khi chưa có chính sách. Thường trú/tạm trú đang ở tính phí vệ sinh; chuyển đi/mất/tạm vắng không tính từ mốc được duyệt. Mốc chốt theo đầu kỳ hay thời điểm lập kỳ vẫn PENDING, không tự chọn.
- **Alternative / exception flows (PROPOSED):** Không tồn tại cư dân/hộ; chuyển trạng thái bất khả thi; chuyển cùng hộ; hộ đích trống không tương thích; sự kiện trùng; thiếu người thay chủ hộ: từ chối. Không hard delete cư dân/lịch sử; đề xuất lịch sử append-only, sửa sai bằng sự kiện đính chính có liên kết; transaction lỗi phải giữ nguyên cả hai hộ, head và count.
- **Dependencies:** US-001/002/003, US-007 snapshot, US-015, US-018/019. Dependency task chính xác xem bảng WBS, không thay bằng danh sách US này.
- **Điều kiện nghiệm thu:** QA chạy các AC đã phê duyệt trên SHA cụ thể, kiểm DB và quyền, negative/boundary/rollback khi ghi; evidence + peer review + dry merge không conflict + PO signoff theo DEC-12/13. Không coi build hoặc code sẵn là PASS.
- **Gate:** BLOCKED cho nghiệp vụ; xem `D-US-004`. Các AC dưới đây chưa là hợp đồng triển khai.

### AC đề xuất — chờ PO/Lead duyệt

- **US-004-S2-AC01 [PROPOSED]:** Given cư dân đang ở và ADMIN, When ghi chuyển đi ngày hợp lệ, Then có đúng một sự kiện và trạng thái/count thay đổi nguyên tử theo mốc đã được duyệt.
- **US-004-S2-AC02 [PROPOSED]:** Given cư dân là chủ hộ, When chuyển đi/chuyển hộ mà chưa chọn người thay, Then từ chối và lịch sử/hộ/count đều không đổi.
- **US-004-S2-AC03 [PROPOSED]:** Given biến động trước đó có hiệu lực D, When ghi ngày trước D hoặc sau hôm nay, Then từ chối theo phương án ngày được duyệt, không tạo sự kiện.
- **US-004-S2-AC04 [PROPOSED]:** Given chuyển hộ được phê duyệt và hai hộ hợp lệ, When ghi thành công, Then hộ nguồn giảm một, hộ đích tăng một, không nhân đôi cư dân; snapshot hóa đơn cũ giữ nguyên.
- **US-004-S2-AC05 [PROPOSED]:** Given lỗi ghi lịch sử hoặc cập nhật hộ, When transaction thất bại, Then cư dân, lịch sử và cả hai count khớp trạng thái trước thao tác.

## US-019 — Nhật ký thao tác

- **Mục tiêu / phạm vi kế hoạch:** Nhật ký thao tác; Danh sách audit log, bộ lọc theo người/thời gian. WBS `02 THEO USER STORY!B23:J23`; ưu tiên **Must** (CONFIRMED phân công kế hoạch).
- **Actor / quyền (PROPOSED):** Đề xuất ADMIN xem audit, backup/restore; các Service ghi audit bằng identity từ session; không cho caller giả người thao tác.
- **Preconditions (PROPOSED):** SRS/AC này đã được duyệt và merge; session hợp lệ; dữ liệu nguồn tồn tại; schema tương thích. Chỉ cấp quyền sau khi ma trận action/role được chốt.
- **Input / output (PROPOSED):** Audit: actor ID, timestamp có timezone thống nhất, action, object type/ID, kết quả, before/after cho field được duyệt; bộ lọc user/từ ngày/đến ngày. Backup: tập dữ liệu mẫu, manifest schema/version/checksum; không credential.. Field length, required, unique, null và error code chưa có nguồn phải chốt trước contract cuối.
- **Main flow (PROPOSED):** Thao tác nghiệp vụ được duyệt phát sinh audit; ADMIN lọc/xem; Dev-3 backup dữ liệu mẫu và restore DB sạch cô lập; so số bản ghi, liên kết và audit trước/sau.
- **Business rules / quyết định mở:** Đề xuất append-only qua ứng dụng; không ghi password/hash/token/secret vào payload. WBS .2.4 xác nhận thử backup/restore chỉ dữ liệu mẫu, không lưu credential thật; không suy thành yêu cầu restore production. Retention, tập sự kiện bắt buộc, atomic audit/business, quyền xem PII và phục hồi khi lỗi vẫn PENDING.
- **Alternative / exception flows (PROPOSED):** Lọc sai khoảng ngày; không đủ quyền; log storage lỗi; backup hỏng/checksum sai; restore nhầm DB không sạch hoặc schema không tương thích: đề xuất chặn, không phá DB hiện hành và không báo thành công giả.
- **Dependencies:** US-012/018 và các Service phát sinh sự kiện; US-003/004/013/017/021. Dependency task chính xác xem bảng WBS, không thay bằng danh sách US này.
- **Điều kiện nghiệm thu:** QA chạy các AC đã phê duyệt trên SHA cụ thể, kiểm DB và quyền, negative/boundary/rollback khi ghi; evidence + peer review + dry merge không conflict + PO signoff theo DEC-12/13. Không coi build hoặc code sẵn là PASS.
- **Gate:** BLOCKED cho nghiệp vụ; xem `D-US-019`. Các AC dưới đây chưa là hợp đồng triển khai.

### AC đề xuất — chờ PO/Lead duyệt

- **US-019-S2-AC01 [PROPOSED]:** Given thao tác thuộc danh mục audit được duyệt, When thành công, Then log có đúng actor/session, thời điểm, action và đối tượng, không chứa bí mật.
- **US-019-S2-AC02 [PROPOSED]:** Given ACCOUNTANT/RESIDENT chưa được cấp quyền, When truy vấn audit/restore trực tiếp, Then bị từ chối và DB nghiệp vụ không đổi.
- **US-019-S2-AC03 [PROPOSED]:** Given bộ lọc user và khoảng ngày hợp lệ, When xem log, Then chỉ trả các sự kiện đúng filter, kể cả trường hợp rỗng.
- **US-019-S2-AC04 [PROPOSED]:** Given backup dữ liệu mẫu và DB sạch riêng, When restore, Then số hàng từng bảng, FK, dữ liệu và audit khớp manifest; không dùng DB demo/production.
- **US-019-S2-AC05 [PROPOSED]:** Given backup hỏng hoặc lỗi ghi audit bắt buộc, When thực hiện, Then báo lỗi; policy rollback phải đúng quyết định được duyệt, không tự nuốt lỗi.

## US-010 — Đóng góp tự nguyện

- **Mục tiêu / phạm vi kế hoạch:** Đóng góp tự nguyện; Danh sách đợt đóng góp; form ghi nhận từng hộ. WBS `02 THEO USER STORY!B14:J14`; ưu tiên **Should** (CONFIRMED phân công kế hoạch).
- **Actor / quyền (PROPOSED):** ACCOUNTANT ghi nhận, ADMIN xem — đề xuất cần duyệt
- **Preconditions (PROPOSED):** SRS/AC này đã được duyệt và merge; session hợp lệ; dữ liệu nguồn tồn tại; schema tương thích. Chỉ cấp quyền sau khi ma trận action/role được chốt.
- **Input / output (PROPOSED):** Đợt đóng góp, hộ, số tiền, ngày, ghi chú; xuất tổng từng đợt. Field length, required, unique, null và error code chưa có nguồn phải chốt trước contract cuối.
- **Main flow (PROPOSED):** Chọn/tạo đợt; ghi đóng góp tự nguyện; tổng hợp
- **Business rules / quyết định mở:** Không đóng không tạo công nợ; cho số tiền khác nhau. PENDING: cho 0 hay chỉ không tạo bản ghi, sửa/hủy, trùng giao dịch, quyền và ngày
- **Alternative / exception flows (PROPOSED):** Không đủ quyền, dữ liệu thiếu/sai, bản ghi nguồn không tồn tại hoặc lỗi DB/I/O: đề xuất báo lỗi rõ, không ghi dữ liệu dở dang; chi tiết message và xử lý trùng cần quyết định.
- **Dependencies:** US-005/008/018/019, US-020. Dependency task chính xác xem bảng WBS, không thay bằng danh sách US này.
- **Điều kiện nghiệm thu:** QA chạy các AC đã phê duyệt trên SHA cụ thể, kiểm DB và quyền, negative/boundary/rollback khi ghi; evidence + peer review + dry merge không conflict + PO signoff theo DEC-12/13. Không coi build hoặc code sẵn là PASS.
- **Gate:** BLOCKED cho nghiệp vụ; xem `D-US-010`. Các AC dưới đây chưa là hợp đồng triển khai.

### AC đề xuất — chờ PO/Lead duyệt

- **US-010-S2-AC01 [PROPOSED]:** Given actor/phạm vi và fixture hợp lệ đã được duyệt, When chọn/tạo đợt; ghi đóng góp tự nguyện; tổng hợp, Then kết quả đóng góp tự nguyện khớp bản ghi nguồn và các rule đã phê duyệt.
- **US-010-S2-AC02 [PROPOSED]:** Given input thiếu/sai hoặc nguồn không tồn tại, When gửi request, Then báo lỗi phân biệt validation/not found; dữ liệu trước/sau không đổi.
- **US-010-S2-AC03 [PROPOSED]:** Given role ngoài phạm vi được duyệt hoặc không có session, When gọi Service trực tiếp, Then bị từ chối và không lộ dữ liệu.
- **US-010-S2-AC04 [PROPOSED]:** Given không có dữ liệu phù hợp, When truy vấn, Then trả kết quả rỗng có thông báo, không báo lỗi hệ thống.

## US-013 — Tài khoản cá nhân

- **Mục tiêu / phạm vi kế hoạch:** Tài khoản cá nhân; Trang hồ sơ; form đổi mật khẩu. WBS `02 THEO USER STORY!B17:J17`; ưu tiên **Must** (CONFIRMED phân công kế hoạch).
- **Actor / quyền (PROPOSED):** Người có session chỉ thao tác tài khoản của mình — đề xuất
- **Preconditions (PROPOSED):** SRS/AC này đã được duyệt và merge; session hợp lệ; dữ liệu nguồn tồn tại; schema tương thích. Chỉ cấp quyền sau khi ma trận action/role được chốt.
- **Input / output (PROPOSED):** Thông tin profile được phép sửa, mật khẩu hiện tại/mới/xác nhận; trả profile an toàn. Field length, required, unique, null và error code chưa có nguồn phải chốt trước contract cuối.
- **Main flow (PROPOSED):** Xem hồ sơ; nhập thay đổi hoặc xác minh mật khẩu cũ rồi đổi mật khẩu
- **Business rules / quyết định mở:** Không lộ mật khẩu theo WBS; kế thừa BCrypt/Service guard EP06. PENDING field profile, độ mạnh mật khẩu, đổi role bị cấm, logout các phiên và lockout
- **Alternative / exception flows (PROPOSED):** Không đủ quyền, dữ liệu thiếu/sai, bản ghi nguồn không tồn tại hoặc lỗi DB/I/O: đề xuất báo lỗi rõ, không ghi dữ liệu dở dang; chi tiết message và xử lý trùng cần quyết định.
- **Dependencies:** US-012/018/019. Dependency task chính xác xem bảng WBS, không thay bằng danh sách US này.
- **Điều kiện nghiệm thu:** QA chạy các AC đã phê duyệt trên SHA cụ thể, kiểm DB và quyền, negative/boundary/rollback khi ghi; evidence + peer review + dry merge không conflict + PO signoff theo DEC-12/13. Không coi build hoặc code sẵn là PASS.
- **Gate:** BLOCKED cho nghiệp vụ; xem `D-US-013`. Các AC dưới đây chưa là hợp đồng triển khai.

### AC đề xuất — chờ PO/Lead duyệt

- **US-013-S2-AC01 [PROPOSED]:** Given actor/phạm vi và fixture hợp lệ đã được duyệt, When xem hồ sơ; nhập thay đổi hoặc xác minh mật khẩu cũ rồi đổi mật khẩu, Then kết quả tài khoản cá nhân khớp bản ghi nguồn và các rule đã phê duyệt.
- **US-013-S2-AC02 [PROPOSED]:** Given input thiếu/sai hoặc nguồn không tồn tại, When gửi request, Then báo lỗi phân biệt validation/not found; dữ liệu trước/sau không đổi.
- **US-013-S2-AC03 [PROPOSED]:** Given role ngoài phạm vi được duyệt hoặc không có session, When gọi Service trực tiếp, Then bị từ chối và không lộ dữ liệu.
- **US-013-S2-AC04 [PROPOSED]:** Given không có dữ liệu phù hợp, When truy vấn, Then trả kết quả rỗng có thông báo, không báo lỗi hệ thống.

## US-015 — Thống kê cư dân

- **Mục tiêu / phạm vi kế hoạch:** Thống kê cư dân; Bộ lọc thống kê và bảng số lượng. WBS `02 THEO USER STORY!B19:J19`; ưu tiên **Should** (CONFIRMED phân công kế hoạch).
- **Actor / quyền (PROPOSED):** ADMIN/ACCOUNTANT xem — đề xuất
- **Preconditions (PROPOSED):** SRS/AC này đã được duyệt và merge; session hợp lệ; dữ liệu nguồn tồn tại; schema tương thích. Chỉ cấp quyền sau khi ma trận action/role được chốt.
- **Input / output (PROPOSED):** Bộ lọc cư dân, ngày chốt, nhóm thống kê; xuất danh sách và số lượng. Field length, required, unique, null và error code chưa có nguồn phải chốt trước contract cuối.
- **Main flow (PROPOSED):** Chọn filter; truy vấn thống kê; đối chiếu danh sách
- **Business rules / quyết định mở:** PENDING định nghĩa đang ở/tạm trú/vắng, tuổi tính tại ngày nào, nhóm giới tính/độ tuổi và quyền xem
- **Alternative / exception flows (PROPOSED):** Không đủ quyền, dữ liệu thiếu/sai, bản ghi nguồn không tồn tại hoặc lỗi DB/I/O: đề xuất báo lỗi rõ, không ghi dữ liệu dở dang; chi tiết message và xử lý trùng cần quyết định.
- **Dependencies:** US-002/003/004/018. Dependency task chính xác xem bảng WBS, không thay bằng danh sách US này.
- **Điều kiện nghiệm thu:** QA chạy các AC đã phê duyệt trên SHA cụ thể, kiểm DB và quyền, negative/boundary/rollback khi ghi; evidence + peer review + dry merge không conflict + PO signoff theo DEC-12/13. Không coi build hoặc code sẵn là PASS.
- **Gate:** BLOCKED cho nghiệp vụ; xem `D-US-015`. Các AC dưới đây chưa là hợp đồng triển khai.

### AC đề xuất — chờ PO/Lead duyệt

- **US-015-S2-AC01 [PROPOSED]:** Given actor/phạm vi và fixture hợp lệ đã được duyệt, When chọn filter; truy vấn thống kê; đối chiếu danh sách, Then kết quả thống kê cư dân khớp bản ghi nguồn và các rule đã phê duyệt.
- **US-015-S2-AC02 [PROPOSED]:** Given input thiếu/sai hoặc nguồn không tồn tại, When gửi request, Then báo lỗi phân biệt validation/not found; dữ liệu trước/sau không đổi.
- **US-015-S2-AC03 [PROPOSED]:** Given role ngoài phạm vi được duyệt hoặc không có session, When gọi Service trực tiếp, Then bị từ chối và không lộ dữ liệu.
- **US-015-S2-AC04 [PROPOSED]:** Given không có dữ liệu phù hợp, When truy vấn, Then trả kết quả rỗng có thông báo, không báo lỗi hệ thống.

## US-016 — Báo cáo thu phí/công nợ

- **Mục tiêu / phạm vi kế hoạch:** Báo cáo thu phí/công nợ; Chọn kỳ và xem bảng tổng hợp. WBS `02 THEO USER STORY!B20:J20`; ưu tiên **Must** (CONFIRMED phân công kế hoạch).
- **Actor / quyền (PROPOSED):** ADMIN/ACCOUNTANT xem — đề xuất
- **Preconditions (PROPOSED):** SRS/AC này đã được duyệt và merge; session hợp lệ; dữ liệu nguồn tồn tại; schema tương thích. Chỉ cấp quyền sau khi ma trận action/role được chốt.
- **Input / output (PROPOSED):** Kỳ, filter, phải thu/đã thu/còn thiếu; bảng tổng và chi tiết. Field length, required, unique, null và error code chưa có nguồn phải chốt trước contract cuối.
- **Main flow (PROPOSED):** Chọn kỳ đã lập; tổng hợp snapshot và phiếu thu; đối chiếu
- **Business rules / quyết định mở:** Không đổi snapshot đã chốt theo EP03. PENDING phạm vi báo cáo nhiều kỳ, nộp thừa/carry-forward và cách tính tỷ lệ khi phải thu=0; WBS gọi báo cáo, không phải quản lý xe
- **Alternative / exception flows (PROPOSED):** Không đủ quyền, dữ liệu thiếu/sai, bản ghi nguồn không tồn tại hoặc lỗi DB/I/O: đề xuất báo lỗi rõ, không ghi dữ liệu dở dang; chi tiết message và xử lý trùng cần quyết định.
- **Dependencies:** US-007/008/009/018. Dependency task chính xác xem bảng WBS, không thay bằng danh sách US này.
- **Điều kiện nghiệm thu:** QA chạy các AC đã phê duyệt trên SHA cụ thể, kiểm DB và quyền, negative/boundary/rollback khi ghi; evidence + peer review + dry merge không conflict + PO signoff theo DEC-12/13. Không coi build hoặc code sẵn là PASS.
- **Gate:** BLOCKED cho nghiệp vụ; xem `D-US-016`. Các AC dưới đây chưa là hợp đồng triển khai.

### AC đề xuất — chờ PO/Lead duyệt

- **US-016-S2-AC01 [PROPOSED]:** Given actor/phạm vi và fixture hợp lệ đã được duyệt, When chọn kỳ đã lập; tổng hợp snapshot và phiếu thu; đối chiếu, Then kết quả báo cáo thu phí/công nợ khớp bản ghi nguồn và các rule đã phê duyệt.
- **US-016-S2-AC02 [PROPOSED]:** Given input thiếu/sai hoặc nguồn không tồn tại, When gửi request, Then báo lỗi phân biệt validation/not found; dữ liệu trước/sau không đổi.
- **US-016-S2-AC03 [PROPOSED]:** Given role ngoài phạm vi được duyệt hoặc không có session, When gọi Service trực tiếp, Then bị từ chối và không lộ dữ liệu.
- **US-016-S2-AC04 [PROPOSED]:** Given không có dữ liệu phù hợp, When truy vấn, Then trả kết quả rỗng có thông báo, không báo lỗi hệ thống.

## US-017 — Thông tin cho cơ quan chức năng

- **Mục tiêu / phạm vi kế hoạch:** Thông tin cho cơ quan chức năng; Bộ lọc và màn hình xuất danh sách có kiểm soát. WBS `02 THEO USER STORY!B21:J21`; ưu tiên **Should** (CONFIRMED phân công kế hoạch).
- **Actor / quyền (PROPOSED):** ADMIN xuất theo phạm vi đã được phép — đề xuất
- **Preconditions (PROPOSED):** SRS/AC này đã được duyệt và merge; session hợp lệ; dữ liệu nguồn tồn tại; schema tương thích. Chỉ cấp quyền sau khi ma trận action/role được chốt.
- **Input / output (PROPOSED):** Cơ quan nhận, mục đích, filter, danh sách field; file xuất có kiểm soát. Field length, required, unique, null và error code chưa có nguồn phải chốt trước contract cuối.
- **Main flow (PROPOSED):** Xác minh quyền/phạm vi; xem trước; xuất và ghi audit
- **Business rules / quyết định mở:** PENDING căn cứ chia sẻ, danh sách field/PII, actor, định dạng và thời hạn lưu; không tự cho phép xuất toàn bộ cư dân
- **Alternative / exception flows (PROPOSED):** Không đủ quyền, dữ liệu thiếu/sai, bản ghi nguồn không tồn tại hoặc lỗi DB/I/O: đề xuất báo lỗi rõ, không ghi dữ liệu dở dang; chi tiết message và xử lý trùng cần quyết định.
- **Dependencies:** US-002/003/004/018/019. Dependency task chính xác xem bảng WBS, không thay bằng danh sách US này.
- **Điều kiện nghiệm thu:** QA chạy các AC đã phê duyệt trên SHA cụ thể, kiểm DB và quyền, negative/boundary/rollback khi ghi; evidence + peer review + dry merge không conflict + PO signoff theo DEC-12/13. Không coi build hoặc code sẵn là PASS.
- **Gate:** BLOCKED cho nghiệp vụ; xem `D-US-017`. Các AC dưới đây chưa là hợp đồng triển khai.

### AC đề xuất — chờ PO/Lead duyệt

- **US-017-S2-AC01 [PROPOSED]:** Given actor/phạm vi và fixture hợp lệ đã được duyệt, When xác minh quyền/phạm vi; xem trước; xuất và ghi audit, Then kết quả thông tin cho cơ quan chức năng khớp bản ghi nguồn và các rule đã phê duyệt.
- **US-017-S2-AC02 [PROPOSED]:** Given input thiếu/sai hoặc nguồn không tồn tại, When gửi request, Then báo lỗi phân biệt validation/not found; dữ liệu trước/sau không đổi.
- **US-017-S2-AC03 [PROPOSED]:** Given role ngoài phạm vi được duyệt hoặc không có session, When gọi Service trực tiếp, Then bị từ chối và không lộ dữ liệu.
- **US-017-S2-AC04 [PROPOSED]:** Given không có dữ liệu phù hợp, When truy vấn, Then trả kết quả rỗng có thông báo, không báo lỗi hệ thống.

## US-020 — Báo cáo đóng góp

- **Mục tiêu / phạm vi kế hoạch:** Báo cáo đóng góp; Bộ lọc theo đợt và bảng tổng hợp. WBS `02 THEO USER STORY!B24:J24`; ưu tiên **Should** (CONFIRMED phân công kế hoạch).
- **Actor / quyền (PROPOSED):** ADMIN/ACCOUNTANT xem — đề xuất
- **Preconditions (PROPOSED):** SRS/AC này đã được duyệt và merge; session hợp lệ; dữ liệu nguồn tồn tại; schema tương thích. Chỉ cấp quyền sau khi ma trận action/role được chốt.
- **Input / output (PROPOSED):** Đợt đóng góp, filter; tổng tiền và chi tiết hộ. Field length, required, unique, null và error code chưa có nguồn phải chốt trước contract cuối.
- **Main flow (PROPOSED):** Chọn đợt; tổng hợp; đối chiếu số liệu gốc
- **Business rules / quyết định mở:** PENDING hủy/sửa giao dịch đóng góp, filter/ngày và định dạng xuất; không gộp đóng góp vào nợ bắt buộc
- **Alternative / exception flows (PROPOSED):** Không đủ quyền, dữ liệu thiếu/sai, bản ghi nguồn không tồn tại hoặc lỗi DB/I/O: đề xuất báo lỗi rõ, không ghi dữ liệu dở dang; chi tiết message và xử lý trùng cần quyết định.
- **Dependencies:** US-010/018. Dependency task chính xác xem bảng WBS, không thay bằng danh sách US này.
- **Điều kiện nghiệm thu:** QA chạy các AC đã phê duyệt trên SHA cụ thể, kiểm DB và quyền, negative/boundary/rollback khi ghi; evidence + peer review + dry merge không conflict + PO signoff theo DEC-12/13. Không coi build hoặc code sẵn là PASS.
- **Gate:** BLOCKED cho nghiệp vụ; xem `D-US-020`. Các AC dưới đây chưa là hợp đồng triển khai.

### AC đề xuất — chờ PO/Lead duyệt

- **US-020-S2-AC01 [PROPOSED]:** Given actor/phạm vi và fixture hợp lệ đã được duyệt, When chọn đợt; tổng hợp; đối chiếu số liệu gốc, Then kết quả báo cáo đóng góp khớp bản ghi nguồn và các rule đã phê duyệt.
- **US-020-S2-AC02 [PROPOSED]:** Given input thiếu/sai hoặc nguồn không tồn tại, When gửi request, Then báo lỗi phân biệt validation/not found; dữ liệu trước/sau không đổi.
- **US-020-S2-AC03 [PROPOSED]:** Given role ngoài phạm vi được duyệt hoặc không có session, When gọi Service trực tiếp, Then bị từ chối và không lộ dữ liệu.
- **US-020-S2-AC04 [PROPOSED]:** Given không có dữ liệu phù hợp, When truy vấn, Then trả kết quả rỗng có thông báo, không báo lỗi hệ thống.

## US-021 — Danh sách loại phí cho thuế

- **Mục tiêu / phạm vi kế hoạch:** Danh sách loại phí cho thuế; Bộ lọc loại phí và xuất danh mục. WBS `02 THEO USER STORY!B25:J25`; ưu tiên **Should** (CONFIRMED phân công kế hoạch).
- **Actor / quyền (PROPOSED):** ADMIN/ACCOUNTANT xuất theo quyền được duyệt — đề xuất
- **Preconditions (PROPOSED):** SRS/AC này đã được duyệt và merge; session hợp lệ; dữ liệu nguồn tồn tại; schema tương thích. Chỉ cấp quyền sau khi ma trận action/role được chốt.
- **Input / output (PROPOSED):** Filter loại phí và ngày hiệu lực, danh mục field chia sẻ; file xuất. Field length, required, unique, null và error code chưa có nguồn phải chốt trước contract cuối.
- **Main flow (PROPOSED):** Chọn phạm vi; xem trước; xuất danh mục cho thuế
- **Business rules / quyết định mở:** PENDING người nhận, mục đích, field, thời điểm hiệu lực, định dạng và quyền; không suy diễn thuế suất hoặc nghiệp vụ khai thuế mới
- **Alternative / exception flows (PROPOSED):** Không đủ quyền, dữ liệu thiếu/sai, bản ghi nguồn không tồn tại hoặc lỗi DB/I/O: đề xuất báo lỗi rõ, không ghi dữ liệu dở dang; chi tiết message và xử lý trùng cần quyết định.
- **Dependencies:** US-005/006/018/019. Dependency task chính xác xem bảng WBS, không thay bằng danh sách US này.
- **Điều kiện nghiệm thu:** QA chạy các AC đã phê duyệt trên SHA cụ thể, kiểm DB và quyền, negative/boundary/rollback khi ghi; evidence + peer review + dry merge không conflict + PO signoff theo DEC-12/13. Không coi build hoặc code sẵn là PASS.
- **Gate:** BLOCKED cho nghiệp vụ; xem `D-US-021`. Các AC dưới đây chưa là hợp đồng triển khai.

### AC đề xuất — chờ PO/Lead duyệt

- **US-021-S2-AC01 [PROPOSED]:** Given actor/phạm vi và fixture hợp lệ đã được duyệt, When chọn phạm vi; xem trước; xuất danh mục cho thuế, Then kết quả danh sách loại phí cho thuế khớp bản ghi nguồn và các rule đã phê duyệt.
- **US-021-S2-AC02 [PROPOSED]:** Given input thiếu/sai hoặc nguồn không tồn tại, When gửi request, Then báo lỗi phân biệt validation/not found; dữ liệu trước/sau không đổi.
- **US-021-S2-AC03 [PROPOSED]:** Given role ngoài phạm vi được duyệt hoặc không có session, When gọi Service trực tiếp, Then bị từ chối và không lộ dữ liệu.
- **US-021-S2-AC04 [PROPOSED]:** Given không có dữ liệu phù hợp, When truy vấn, Then trả kết quả rỗng có thông báo, không báo lỗi hệ thống.

## US-022 — Phí gửi xe

- **Mục tiêu / phạm vi kế hoạch:** Phí gửi xe; Danh sách phương tiện theo hộ, phí theo kỳ. WBS `02 THEO USER STORY!B26:J26`; ưu tiên **Could** (CONFIRMED phân công kế hoạch).
- **Actor / quyền (PROPOSED):** ADMIN quản lý xe, ACCOUNTANT xem phí — đề xuất
- **Preconditions (PROPOSED):** SRS/AC này đã được duyệt và merge; session hợp lệ; dữ liệu nguồn tồn tại; schema tương thích. Chỉ cấp quyền sau khi ma trận action/role được chốt.
- **Input / output (PROPOSED):** Xe, biển số, loại xe, hộ, kỳ, biểu phí; danh sách xe/phí. Field length, required, unique, null và error code chưa có nguồn phải chốt trước contract cuối.
- **Main flow (PROPOSED):** Đăng ký xe; chọn giá theo loại và kỳ; tính phí
- **Business rules / quyết định mở:** Could theo DEC-11; PENDING quyết định commit scope, biển số trùng, xe ra/vào giữa tháng, prorate, quota, giá và ngày áp dụng
- **Alternative / exception flows (PROPOSED):** Không đủ quyền, dữ liệu thiếu/sai, bản ghi nguồn không tồn tại hoặc lỗi DB/I/O: đề xuất báo lỗi rõ, không ghi dữ liệu dở dang; chi tiết message và xử lý trùng cần quyết định.
- **Dependencies:** US-001/006/007/018. Dependency task chính xác xem bảng WBS, không thay bằng danh sách US này.
- **Điều kiện nghiệm thu:** QA chạy các AC đã phê duyệt trên SHA cụ thể, kiểm DB và quyền, negative/boundary/rollback khi ghi; evidence + peer review + dry merge không conflict + PO signoff theo DEC-12/13. Không coi build hoặc code sẵn là PASS.
- **Gate:** BLOCKED cho nghiệp vụ; xem `D-US-022`. Các AC dưới đây chưa là hợp đồng triển khai.

### AC đề xuất — chờ PO/Lead duyệt

- **US-022-S2-AC01 [PROPOSED]:** Given actor/phạm vi và fixture hợp lệ đã được duyệt, When đăng ký xe; chọn giá theo loại và kỳ; tính phí, Then kết quả phí gửi xe khớp bản ghi nguồn và các rule đã phê duyệt.
- **US-022-S2-AC02 [PROPOSED]:** Given input thiếu/sai hoặc nguồn không tồn tại, When gửi request, Then báo lỗi phân biệt validation/not found; dữ liệu trước/sau không đổi.
- **US-022-S2-AC03 [PROPOSED]:** Given role ngoài phạm vi được duyệt hoặc không có session, When gọi Service trực tiếp, Then bị từ chối và không lộ dữ liệu.
- **US-022-S2-AC04 [PROPOSED]:** Given không có dữ liệu phù hợp, When truy vấn, Then trả kết quả rỗng có thông báo, không báo lỗi hệ thống.

## US-023 — Thu hộ điện/nước/internet

- **Mục tiêu / phạm vi kế hoạch:** Thu hộ điện/nước/internet; Bảng thu hộ theo nhà cung cấp, kỳ, hộ. WBS `02 THEO USER STORY!B27:J27`; ưu tiên **Could** (CONFIRMED phân công kế hoạch).
- **Actor / quyền (PROPOSED):** ACCOUNTANT ghi thu hộ, ADMIN xem — đề xuất
- **Preconditions (PROPOSED):** SRS/AC này đã được duyệt và merge; session hợp lệ; dữ liệu nguồn tồn tại; schema tương thích. Chỉ cấp quyền sau khi ma trận action/role được chốt.
- **Input / output (PROPOSED):** Nhà cung cấp, hóa đơn, hộ, kỳ, số tiền; kết quả đối chiếu. Field length, required, unique, null và error code chưa có nguồn phải chốt trước contract cuối.
- **Main flow (PROPOSED):** Nhập hóa đơn nhà cung cấp; đối chiếu hộ/kỳ; ghi khoản thu hộ
- **Business rules / quyết định mở:** Could theo DEC-11; không tự thêm ngân hàng. PENDING định dạng import, khóa trùng, hoàn/hủy, đối soát và nguyên tử toàn lô/từng dòng
- **Alternative / exception flows (PROPOSED):** Không đủ quyền, dữ liệu thiếu/sai, bản ghi nguồn không tồn tại hoặc lỗi DB/I/O: đề xuất báo lỗi rõ, không ghi dữ liệu dở dang; chi tiết message và xử lý trùng cần quyết định.
- **Dependencies:** US-001/007/008/018. Dependency task chính xác xem bảng WBS, không thay bằng danh sách US này.
- **Điều kiện nghiệm thu:** QA chạy các AC đã phê duyệt trên SHA cụ thể, kiểm DB và quyền, negative/boundary/rollback khi ghi; evidence + peer review + dry merge không conflict + PO signoff theo DEC-12/13. Không coi build hoặc code sẵn là PASS.
- **Gate:** BLOCKED cho nghiệp vụ; xem `D-US-023`. Các AC dưới đây chưa là hợp đồng triển khai.

### AC đề xuất — chờ PO/Lead duyệt

- **US-023-S2-AC01 [PROPOSED]:** Given actor/phạm vi và fixture hợp lệ đã được duyệt, When nhập hóa đơn nhà cung cấp; đối chiếu hộ/kỳ; ghi khoản thu hộ, Then kết quả thu hộ điện/nước/internet khớp bản ghi nguồn và các rule đã phê duyệt.
- **US-023-S2-AC02 [PROPOSED]:** Given input thiếu/sai hoặc nguồn không tồn tại, When gửi request, Then báo lỗi phân biệt validation/not found; dữ liệu trước/sau không đổi.
- **US-023-S2-AC03 [PROPOSED]:** Given role ngoài phạm vi được duyệt hoặc không có session, When gọi Service trực tiếp, Then bị từ chối và không lộ dữ liệu.
- **US-023-S2-AC04 [PROPOSED]:** Given không có dữ liệu phù hợp, When truy vấn, Then trả kết quả rỗng có thông báo, không báo lỗi hệ thống.
