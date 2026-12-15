# US-021 AC03 managed export — PO proposal, 15/12/2026

**PROPOSED — NOT CONFIRMED. Lead ACK required before changing the confirmed contract or production implementation.** PO Đỗ Gia Ngọc thực hiện chỉ thị “P0 DECISION US-021 AC03 EXPORT CONTRACT” trong hội thoại 15/12/2026. Chỉ thị cho phép đề xuất cụ thể, không phải phê duyệt các thay đổi bên dưới. Không sửa code, không merge, không đổi WBS/DONE hoặc đổi verdict #79.

## Nguồn đã đối chiếu và kết luận

- SRS/RTM baseline #73 trên main `d9250c9be59294663a77ba9c1b493d7ef1c27da1`, AC03 CONFIRMED; BR yêu cầu chọn nơi lưu cục bộ, SUCCESS bền vững trước publish và không công bố file cuối khi audit cuối lỗi.
- [PO rejection #79](https://github.com/ngocdg103/it3180-SE02/pull/79), head e57ea6a9f9c39cb7050be1660337782f36bff5cc: bản filesystem 3771ffc trả SYSTEM_ERROR nhưng final CSV vẫn tồn tại khi SUCCESS audit lỗi. Không chuyển FAIL cũ thành PASS qua tài liệu mới.
- [Prototype contract tại đúng SHA](https://github.com/ngocdg103/it3180-SE02/blob/35215fdbd2cda8d68b0ec5f778884598700e3749/docs/design/us021-managed-export-prototype.md), #78 head fetch=expected35215fdbd2cda8d68b0ec5f778884598700e3749; và publication-decision cùng SHA. Prototype chỉ test source, không có UI/backend production/gateway HTTP. Prototype 4MiB/16Mbyte không phải limit đã duyệt. Báo cáo/test prototype không phải PO acceptance lần này.

**Kết luận đề xuất:** chọn managed artifact/gateway, cần revision AC03 và BR delivery/audit liên quan. Giữ mục tiêu không có dữ liệu truy cập được nếu transaction artifact/SUCCESS không commit, nhưng chuyển điểm publication từ đường dẫn local sang visibility qua gateway. Artifact available khác file được người dùng tải/lưu. Không gọi đây là sửa wording không đổi hành vi: lựa chọn đường dẫn, audit meaning, quyền truy cập và retention đều thay đổi thật.

## Năm quyết định đề xuất cụ thể

### D-ME-01 — Delivery

Không bắt buộc người dùng cung cấp đường dẫn trực tiếp cho Service. Sau preview, chọn mã và xác nhận metadata, UI yêu cầu tạo artifact; khi receipt xác nhận committed, có nút **Tải CSV**. Adapter/gateway trả attachment với filename chung (không PII), MIME text/csv, UTF-8; trình duyệt/hệ điều hành hoặc desktop download adapter cho người dùng chọn lưu. Không upload file tới bên thứ ba, không email/auto-send; không mở rộng tính/kê khai thuế hay công nợ.

Thông điệp tạo thành công: **“Đã tạo bản xuất. Bạn có thể tải CSV trong phiên hiện tại trước thời hạn hiển thị.”** Không ghi “Đã lưu vào máy”. Người dùng hủy/chặn tải không làm artifact creation thất bại; không ghi download/save thành công. Chỉ UI lưu local có bằng chứng riêng mới được báo “Đã lưu tại vị trí bạn chọn”; HTTP hoàn thành không chứng minh local save. Bytes đã trả không thể bị thu hồi khỏi máy người dùng.

Giữ nguyên chín cột, dữ liệu/giá/marker/CSV escaping/formula protection của AC01. Không persist recipient/purpose ngoài confirmation, không đưa vào CSV/audit. Các bản CSV đã tải do người dùng quản lý; TTL artifact không có nghĩa xóa bản sao local.

### D-ME-02 — Audit và success

SUCCESS của **EXPORT_ARTIFACT** nghĩa duy nhất: immutable CSV bytes + metadata kiểm soát (request ID, owner, bound-session, digest, byte count, row count, created/expires, trạng thái COMMITTED) và audit SUCCESS đã commit **trong cùng một transaction InnoDB**. STARTED là intent redacted durable trước transaction này. Không dùng một SUCCESS đó để xác nhận download/local-save hoặc mỗi lần tải.

Gateway chỉ trả bytes khi đọc thấy artifact COMMITTED chưa expired/revoked và SUCCESS tương ứng, digest/size đúng; audit/transaction failure trước commit không có artifact khả dụng. Việc ghi tên COMMITTED trong transaction chưa commit không đủ. Bytes không nằm trong AuditLog; audit chỉ actor/time/request ID/action/outcome/row count/phase và mã lỗi allowlist, không đường dẫn/CSV/metadata free text/secret. Đây là event scope US021, không mở lại toàn bộ US019.

Download là operation riêng: audit **DOWNLOAD_STARTED** durable trước cấp bytes; audit đầu lỗi thì deny tải. Ghi **DOWNLOAD_RESPONSE_COMPLETED** chỉ khi adapter xác nhận response đã hoàn tất; disconnect/không xác định phải FAILED/UNKNOWN, không ghi SUCCESS local-save. Audit hoàn tất download lỗi sau khi bytes đã gửi: báo chưa xác nhận kết quả tải nếu có thể, giữ artifact creation SUCCESS đúng nghĩa, không xóa/sửa audit hoặc giả bytes chưa được gửi. Không hứa atomic DB+network hay chứng minh trình duyệt đã lưu; đây là giới hạn được đề xuất minh bạch.

Tên enum/API chính thức để Lead/Dev2 ACK contract; ngữ nghĩa ba operation creation/download/delete là bắt buộc trong revision nếu được duyệt, không mặc định prototype đã có download audit.

### D-ME-03 — Authorization

Chọn **same-owner + same original login session only**. ADMIN và ACCOUNTANT đều chỉ tải artifact do chính mình tạo, trong cùng phiên tạo, chưa hết hạn; ADMIN không có đặc quyền đọc artifact của người khác. Request UUID là khóa idempotency, không phải capability độc lập. RESIDENT/no session/role khác bị deny trước access.

Logout/relogin cùng tài khoản, role/principal đổi, hết phiên hoặc restart process: artifact cũ không được tải; không tự gắn nó vào phiên mới. Không cam kết phục hồi tải sau đăng nhập lại. Phiên/key phải không tái sử dụng qua restart. Tạo/export kiểm role/session/token trước đọc nguồn, revalidate snapshot, rồi kiểm lại ngay trước transaction commit. Tải kiểm role/owner/session/state/expiry/digest trước bắt đầu trả dữ liệu và tại từng chunk nếu streaming; revocation trong khi tải dừng các chunk chưa gửi, bytes đã gửi không thể thu hồi. UI close/filter change hủy preview, không dùng token cũ tạo artifact; artifact đã commit giữ đến TTL/revoke, không giả định đóng view là logout.

ADMIN có quyền quản trị **metadata reconcile/cleanup**, không nhờ reconcile mà tải bytes của phiên cũ/người khác. Sau relogin, người tạo chỉ được xem trạng thái redacted của request mình để hiểu kết quả/được hướng dẫn tạo preview mới khi trạng thái cũ đã được resolve, không tải payload cũ. Kết quả metadata không chứa recipient/purpose/CSV/path. Prototype hiện resolve bound-session; metadata-only relogin administration là delta contract cần triển khai/review, không tuyên bố đã có.

### D-ME-04 — Capacity, retention, cleanup và delete

Đề xuất giới hạn sản phẩm ban đầu, tất cả **chưa được duyệt/chưa benchmark**:

| Limit | Giá trị đề xuất / rule |
|---|---|
| Rows mỗi artifact | 1..1000 selected unique rows; 1001 từ chối, không truncate |
| Bytes CSV sau UTF8 encoding | <=4 MiB =4194304 bytes; vượt từ chối trước artifact/SUCCESS |
| Đồng thời | tối đa1 create đang xử lý mỗi actor, tối đa8 toàn service; vượt trả busy, không tự retry |
| Quota artifact + reservation | 16 MiB/actor, 256 MiB toàn store; tính cả bytes đang stage/reserve, committed kể cả session đã revoke nhưng chưa cleanup; không xóa artifact người khác để nhường chỗ |
| TTL payload | 24 giờ từ server committed_at, UTC; expires_at hiển thị UI theo timezone người dùng. Ngay tại expires_at gateway deny, không chờ cleanup |
| Cleanup schedule | chạy mỗi15 phút, xóa payload expired/revoked; lỗi cleanup retry ở lượt sau, cảnh báo operator, quota vẫn tính bytes còn lưu |

Resource bounds phải được kiểm trước/bên trong encoding có giới hạn, không cấp phát toàn bộ nguồn không giới hạn rồi mới kiểm byte cap. Quota/reservation/concurrency phải chống hai request vượt trần đồng thời, release chỉ khi rollback/resolve/deletion đã biết kết quả. Oversize/quota trả validation/capacity message, không artifact/SUCCESS, không đổi dữ liệu nghiệp vụ. Không silent eviction; chưa benchmark thì deployment vẫn BLOCKED dù con số được PO đề xuất.

Người tạo ADMIN/ACCOUNTANT trong phiên tạo được **Xóa bản xuất** của chính mình sau xác nhận; ADMIN quản trị được revoke/delete payload expired, orphan hoặc theo yêu cầu có reference, nhưng không đọc bytes qua quyền này. Scheduled cleanup chỉ identity quản trị của service, không raw DB credentials cho desktop user. Xóa/revoke làm gateway không trả bytes ngay; payload removal + deletion audit/state trong transaction có cùng visibility boundary. Delete audit lỗi thì rollback, không báo đã xóa; expiry vẫn deny theo thời gian. Không sửa CSV đã commit, muốn bản mới phải preview lại.

**TTL này chỉ áp dụng artifact payload/quota reservation, không AuditLog.** Audit creation/download/delete và minimal idempotency/resolve records không bị purge theo TTL24h. Retention AuditLog cụ thể vẫn PENDING; không TTL/purge tùy ý. Giữ minimal request ledger để UUID expired/deleted không bị tái dùng tạo artifact khác; không lưu recipient/purpose/CSV trong ledger. Policy purge ledger riêng còn chờ Lead, mặc định không purge trong lượt này. Unknown/in-progress request không được cleanup như rollback: trước hết reconcile trạng thái bền vững, có lock/lease phục hồi do Lead ACK, không đoán theo tuổi intent; vẫn deny bytes và giữ reservation khi chưa chứng minh được kết quả.

### D-ME-05 — Failure, retry, resolve

| Tình huống | UI / quyền thao tác đề xuất |
|---|---|
| Input/selection/stale source | Lỗi đúng field hoặc yêu cầu preview/xác nhận lại; không artifact khả dụng, không tự refresh rồi export |
| Known rollback artifact hoặc SUCCESS audit | “Không tạo được bản xuất”; FAILED chỉ sau rollback được chứng minh. Không tải. Request đã terminal FAILED không tái sử dụng; thao tác mới phải do người dùng xác nhận và preview mới |
| Commit timeout/ack lost, crash | **“Chưa xác định kết quả tạo bản xuất. Không tạo yêu cầu mới; chọn Kiểm tra kết quả.”** Giữ UUID và fingerprint toàn payload ở request coordinator; không SUCCESS/FAILED giả, không auto-new UUID |
| Resolve chứng minh committed artifact+SUCCESS đúng digest | Trả receipt cũ, không insert artifact/audit SUCCESS thứ hai. Nếu phiên tạo còn hợp lệ thì cho Tải; nếu phiên đã đổi chỉ trả trạng thái redacted, không bytes |
| Resolve thấy intent nhưng chưa chứng minh terminal | Vẫn UNKNOWN/IN_PROGRESS, disable tải và tạo lại thao tác đó; không suy rollback từ một lần đọc chưa thấy artifact hoặc timeout |
| Retry cùng UUID/payload | Idempotent trả kết quả cũ hoặc UNKNOWN dưới request lock; UUID khác payload từ chối CONFLICT, không insert/write/download |
| Download lỗi/đứt kết nối | “Tải chưa hoàn tất/chưa xác định. Có thể thử tải lại nếu phiên và TTL còn hợp lệ”; retry tải cùng artifact, không tạo export mới hoặc reuse creation SUCCESS thành download SUCCESS |
| Expired/revoked/deleted | Không tải, UI trạng thái rõ. Chỉ tạo bản mới từ preview mới và xác nhận khi request cũ terminal/đã resolve; không hồi sinh bytes cũ |

Request UUID/fingerprint phải bền vững phía service; local UI mất draft/restart không được coi đó là quyền tạo lại mù. Sau restart/relogin metadata-only resolve cho own request hoặc ADMIN support như D-ME-03; không biết request ID thì dùng danh sách trạng thái own redacted, không liệt kê artifacts người khác. “Tạo lại” yêu cầu explicit confirmation về artifact cũ không tải được, nguồn có thể đã đổi và ID mới; không có automatic republish. Adapter phải giữ loading/busy/error/unknown rõ và off-FX; không success toast khi response không xác định.

## Wording revision có thể kiểm thử

**US-021-S2-AC03-R1 [PROPOSED, replaces AC03 only after explicit Lead ACK + baseline merge]:**

Given ADMIN/ACCOUNTANT hợp lệ, preview còn hiệu lực và selection/metadata hợp lệ trong giới hạn; When yêu cầu tạo managed export với request UUID và fingerprint; Then nguồn được revalidate, immutable artifact/state và creation SUCCESS commit cùng transaction; chỉ receipt committed được báo “Đã tạo bản xuất”, không có public path/direct table access. Given lỗi artifact/SUCCESS hoặc rollback/crash-before-commit, Then gateway không trả bytes và không SUCCESS creation. Given commit chưa xác định, Then UNKNOWN và resolve/retry cùng UUID, không tạo mới tự động; khác fingerprint CONFLICT; resolve committed trả receipt cũ, known failed không tái sử dụng.

Given request download, When gateway nhận yêu cầu, Then kiểm role, owner, original login, non-revoked, time<expires_at, committed artifact+SUCCESS và digest; RESIDENT/no session/new login/foreign owner/expired/inconsistent state bị deny không bytes. DOWNLOAD_STARTED audit phải bền trước bytes; chỉ adapter-confirmed response completion được ghi download-response-completed, không chứng nhận local save. Download/audit-after-response lỗi không tạo false success, không đảo ngược creation SUCCESS hay giả định bytes đã gửi có thể thu hồi. Session revoke giữa stream dừng phần chưa gửi.

Given artifact quá1000 rows/4194304 bytes/quota hoặc actor/global concurrency vượt giới hạn, Then từ chối/busy an toàn không artifact/SUCCESS/partial result. Given expiry/manual delete/scheduled cleanup, Then gateway deny đúng thời điểm, payload deletion/revoke audit nguyên tử; audit append-only và request-id tombstone còn nguyên, không purge AuditLog. Thử đúng/vượt từng boundary, logout/relogin/restart, audit đầu/cuối, lost commit reply, crash và retry song song; không SQL/credential/PII leak, không sửa bảng nghiệp vụ.

### Các BR liên quan phải sửa cùng revision (PROPOSED)

- Delivery BR: thay “chọn nơi lưu cục bộ” tại Service bằng tạo managed artifact + tải/lưu qua adapter riêng. Không đổi chín columns/prices/selection/snapshot/formula protection AC01; test thêm content gateway bằng bytes CSV đã xác nhận.
- Audit/publication BR: thay pre-SUCCESS-then-local-publish bằng atomic artifact/state/creation-SUCCESS visibility, download tách event. Không còn fallback writer local từ Service.
- AC02 giữ nghĩa input/selection/stale nhưng test thêm row/byte/quota/request-ID limits ở D-ME-04/05. AC04 giữ loading/empty/error/off-FX, test thêm states created/download/unknown/expired và browser/OS cancel; không thêm US hay đánh dấu các AC này đã retest/PASS revision.
- Dependency “file writer cục bộ” phải thay bằng service-controlled store/gateway và backend auth boundary sau ACK; code API/migration do Lead/Dev2 review, không do PO quyết định từ tên prototype.

## Lead ACK và gate triển khai

Đề nghị Lead phê duyệt **trọn gói D-ME-01..05 + AC03-R1 + BR delta**, ghi người phê duyệt thật/ngày/comment URL hoặc commit review; hiện tất cả ACK fields là **PENDING, chưa có reference**. Có thể approve/reject từng D-ME nhưng production contract chưa mở nếu gói không nhất quán.

Lead cần ACK riêng deployment feasibility: service/backend identity giữ DB credentials ngoài desktop người dùng, không raw DB/BLOB/filename bypass, auth session trusted, private storage/network, quota/concurrency/cleanup ownership và capacity test MySQL packet/LOB/memory. Same-process Java gateway trên cùng OS account không đủ boundary. HTTP/backend adapter chưa có trong prototype; không tự giao thêm backend task/owner hoặc hạ tầng production ngoài WBS. Nếu cần thêm deployment scope/WBS thì Lead quyết định trước, giữ BLOCKED phần đó. Đề xuất số liệu quota/TTL không là chứng cứ capacity đã test.

Owner giữ Dev2 2.4.5.2.3 implementation/integration, QA .3.1, fix Dev1 .3.2, PO .4.1. Quyền chuẩn bị proposal không là quyền đổi WBS hay tự giao Dev3. Sau ACK thật và merge baseline mới, Dev2 mới chốt contract/migration/adapter và triển khai theo nhiệm vụ Lead; QA/PO kiểm độc lập trên MySQL8 + gateway thật với failures/crash/resource bounds. Prototype35215fd không tự trở thành production hay PASS; #79 FAIL trên3771ffc giữ nguyên. Không merge #78, bật production hoặc tuyên bố US021 DONE qua PR tài liệu này.
