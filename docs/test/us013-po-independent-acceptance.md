# US-013 — PO independent acceptance plan

Ngày 09/12/2026. Nguồn: SRS US-013 AC01..04 đã được PO duyệt; implementation chờ Lead review/merge baseline. **READY TO RECEIVE CODE / NOT RUN**: chưa có PR code/SHA bàn giao, không có kết quả PASS/FAIL được tạo. PO kiểm thử độc lập, không lấy kết quả Dev làm verdict.

## Điều kiện bắt đầu

Lead merge baseline SRS; Dev-2/3 bàn giao PR code/head SHA; PO fetch SHA bất biến, đọc diff và migrations, xác minh dependencies. Tạo worktree và MySQL TEST cô lập mới với credential ngẫu nhiên riêng, không dùng demo/production. Ghi Java/MySQL/Maven version, schema/SHA và lệnh chính xác; không log secret. Giữ QA lane #48/#44/#49/#43 tách biệt; không đợi dataset để tạo fixture tài khoản hoàn toàn synthetic.

## Cases / oracle

Mỗi case ghi input, expected, actual, DB trước/sau, session/UI, audit redaction, log/XML và SHA; trạng thái ban đầu tất cả NOT RUN.

| ID | AC | Case và kết quả cần chứng minh |
|---|---|---|
| P01 | 01 | Từng ADMIN/ACCOUNTANT/RESIDENT xem own profile đúng SQL; response không hash/secret |
| P02 | 01 | Đổi tên Unicode hợp lệ; DB, session và Dashboard refresh đúng sau commit; identity/role/status giữ nguyên |
| P03 | 01/04 | Tamper userId/username/role/status của mình hoặc người khác qua Service: từ chối, cả hai account giữ nguyên |
| P04 | 03 | Tên rỗng/whitespace/51 ký tự bị từ chối; tên 1 và 50 ký tự hợp lệ |
| P05 | 02 | Đúng mật khẩu cũ/mới/xác nhận: BCrypt cost 12, không plaintext; logout local; cũ login fail, mới login success |
| P06 | 03 | Thiếu mỗi field password, wrong current, mismatch confirmation, same-as-old: không đổi hash/counter/lock/session |
| P07 | 02/03 | New password 5/6 ký tự và 71/72/73 byte UTF-8; Unicode nhiều byte; min6 và max72 kiểm riêng; không coi số ký tự là số byte |
| P08 | 02/03 | Password có khoảng trắng đầu/cuối: không trim; xác nhận phải khớp nguyên chuỗi |
| P09 | 04 | Thiếu/logout session và account bị khóa: Service deny trước ghi DB |
| P10 | 04 | Hai request cùng version: chỉ một commit; stale không ghi đè tên/hash mới |
| P11 | 04 | Inject lỗi giữa update và audit/commit: rollback hồ sơ/hash/audit cùng transaction; UI không success, session không publish tên mới |
| P12 | 04 | Password commit thành công xong logout; callback profile/login cũ không khôi phục session; kiểm tương tác đồng thời Auth/Session |
| P13 | 01..04 | Audit đúng actor/object/action/result; không password/hash/token/tên đầy đủ hay SQL/secret trong log/UI |
| P14 | 04 | Login đúng/sai/unknown/missing, lock ở lần sai thứ 6 và hết hạn 5 phút, logout, session role và RBAC dùng chung hồi quy đúng |
| P15 | 01..04 | UI loading/error/validation giữ input phù hợp, không double submit; không chặn FX bằng JDBC/BCrypt |

## Chạy khi có code

Đọc test hiện có và thêm independent harness/cases cần thiết nếu coverage thiếu; không sửa/nới assertions chỉ để PASS. Chạy nhóm AuthServiceTest/LoginUiTest/AuthenticationContractTest/RoleBasedAuthorizationServiceTest và MySQL cases liên quan profile/password/audit/session trên fixture độc lập; broader regression khi diff hoặc failure cho thấy cần. Lưu từng invocation/result; không cộng suite chồng nhau thành số test độc nhất. Dry merge ở worktree riêng vào main mới nhất; main/code thay đổi đánh giá lại phần ảnh hưởng. Không merge main/PR code chỉ vì dry merge không conflict.

## Verdict theo AC

| AC | Verdict hiện tại | Bằng chứng |
|---|---|---|
| AC01 | NOT RUN | Chưa bàn giao code |
| AC02 | NOT RUN | Chưa bàn giao code |
| AC03 | NOT RUN | Chưa bàn giao code |
| AC04 | NOT RUN | Chưa bàn giao code |

FAIL gửi đúng owner tầng: Dev-2 DAO/UI, Dev-3 Service/integration; Dev-1 task sửa lỗi theo WBS khi phối hợp Lead. PASS gửi Lead evidence/SHA/dependency/dry merge để quyết định merge; không bypass required checks/reviews, không tự đánh dấu US DONE trước code main. Đa tiến trình/máy khác là PENDING Lead, không ghi PASS cho phạm vi đó.
