# US-021 AC03 managed export — PO proposal, 15/12/2026

**CURRENT — 16/12/2026: architecture APPROVED; AC03-R1 CONFIRMED by final Lead baseline decision, effective on merge of #81. Production implementation is authorized after that merge; production release remains gated on TF-01..06 and independent QA/PO ME-T01..13.** See the final decision below. Earlier PROPOSED/NOT CONFIRMED statements are preserved history and superseded by this dated decision, not evidence of production acceptance. PO Đỗ Gia Ngọc prepared the five policies and cases; no WBS change or retrospective PASS for #79.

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

**US-021-S2-AC03-R1 [CONFIRMED — final Lead decision 16/12/2026; effective on merge of #81; implementation acceptance NOT RUN]:**

Given ADMIN/ACCOUNTANT hợp lệ, preview còn hiệu lực và selection/metadata hợp lệ trong giới hạn; When yêu cầu tạo managed export với request UUID và fingerprint; Then nguồn được revalidate, immutable artifact/state và creation SUCCESS commit cùng transaction; chỉ receipt committed được báo “Đã tạo bản xuất”, không có public path/direct table access. Given lỗi artifact/SUCCESS hoặc rollback/crash-before-commit, Then gateway không trả bytes và không SUCCESS creation. Given commit chưa xác định, Then UNKNOWN và resolve/retry cùng UUID, không tạo mới tự động; khác fingerprint CONFLICT; resolve committed trả receipt cũ, known failed không tái sử dụng.

Given request download, When gateway nhận yêu cầu, Then kiểm role, owner, original login, non-revoked, time<expires_at, committed artifact+SUCCESS và digest; RESIDENT/no session/new login/foreign owner/expired/inconsistent state bị deny không bytes. DOWNLOAD_STARTED audit phải bền trước bytes; chỉ adapter-confirmed response completion được ghi download-response-completed, không chứng nhận local save. Download/audit-after-response lỗi không tạo false success, không đảo ngược creation SUCCESS hay giả định bytes đã gửi có thể thu hồi. Session revoke giữa stream dừng phần chưa gửi.

Given artifact quá1000 rows/4194304 bytes/quota hoặc actor/global concurrency vượt giới hạn, Then từ chối/busy an toàn không artifact/SUCCESS/partial result. Given expiry/manual delete/scheduled cleanup, Then gateway deny đúng thời điểm, payload deletion/revoke audit nguyên tử; audit append-only và request-id tombstone còn nguyên, không purge AuditLog. Thử đúng/vượt từng boundary, logout/relogin/restart, audit đầu/cuối, lost commit reply, crash và retry song song; không SQL/credential/PII leak, không sửa bảng nghiệp vụ.

### Các BR liên quan phải sửa cùng revision (PROPOSED)

- Delivery BR: thay “chọn nơi lưu cục bộ” tại Service bằng tạo managed artifact + tải/lưu qua adapter riêng. Không đổi chín columns/prices/selection/snapshot/formula protection AC01; test thêm content gateway bằng bytes CSV đã xác nhận.
- Audit/publication BR: thay pre-SUCCESS-then-local-publish bằng atomic artifact/state/creation-SUCCESS visibility, download tách event. Không còn fallback writer local từ Service.
- AC02 giữ nghĩa input/selection/stale nhưng test thêm row/byte/quota/request-ID limits ở D-ME-04/05. AC04 giữ loading/empty/error/off-FX, test thêm states created/download/unknown/expired và browser/OS cancel; không thêm US hay đánh dấu các AC này đã retest/PASS revision.
- Dependency “file writer cục bộ” phải thay bằng service-controlled store/gateway và backend auth boundary sau ACK; code API/migration do Lead/Dev2 review, không do PO quyết định từ tên prototype.

## Lead ACK và gate triển khai

Lead Dev đã ACK D-ME-01/02/03/05, ACK D-ME-04 có điều kiện capacity/isolation, ACK AC03-R1 về nguyên tắc. Nguồn: chỉ thị “FINALIZE US-021 AC03-R1 BASELINE” trong hội thoại ngày15/12/2026, chỉ rõ reviewed head84604891fc6d376a06b575d5eb932452a099b813. Không tự tạo tên người ký/GitHub review reference; chưa có final gate/approval kỹ thuật hoặc xác nhận merge. Các phần đề xuất trước trong tài liệu là rationale chính sách, trạng thái hiện hành theo bản ghi ACK này. Production contract chưa mở và AC03-R1 chưa CONFIRMED.

Lead cần ACK riêng deployment feasibility: service/backend identity giữ DB credentials ngoài desktop người dùng, không raw DB/BLOB/filename bypass, auth session trusted, private storage/network, quota/concurrency/cleanup ownership và capacity test MySQL packet/LOB/memory. Same-process Java gateway trên cùng OS account không đủ boundary. HTTP/backend adapter chưa có trong prototype; không tự giao thêm backend task/owner hoặc hạ tầng production ngoài WBS. Nếu cần thêm deployment scope/WBS thì Lead quyết định trước, giữ BLOCKED phần đó. Đề xuất số liệu quota/TTL không là chứng cứ capacity đã test.

Owner giữ Dev2 2.4.5.2.3 implementation/integration, QA .3.1, fix Dev1 .3.2, PO .4.1. Quyền chuẩn bị proposal không là quyền đổi WBS hay tự giao Dev3. Sau ACK thật và merge baseline mới, Dev2 mới chốt contract/migration/adapter và triển khai theo nhiệm vụ Lead; QA/PO kiểm độc lập trên MySQL8 + gateway thật với failures/crash/resource bounds. Prototype35215fd không tự trở thành production hay PASS; #79 FAIL trên3771ffc giữ nguyên. Không merge #78, bật production hoặc tuyên bố US021 DONE qua PR tài liệu này.


## Finalization — acceptance mapping và điều kiện đóng gate

### Wording định lượng bổ sung cho AC03-R1 (cùng revision, không thêm US/AC mới)

- Given một request được chấp nhận, When commit artifact/state/SUCCESS thành công, Then chỉ “Đã tạo bản xuất”/receipt được trả; không báo đã tải/lưu. Given download bị hủy hoặc response hoàn tất nhưng không có local-save confirmation, Then không có thông báo đã lưu máy; artifact SUCCESS không bị đổi nghĩa.
- Given 1000 rows và encoded CSV4194304 bytes, When các giới hạn khác còn đủ, Then được nhận;1001 rows hoặc4194305 bytes bị từ chối trước artifact/SUCCESS. Không truncate output. MiB là1048576 bytes; row count không gồm header.
- Given quota reserved+stored actor16777216 bytes/global268435456 bytes, When request mới làm tổng đúng trần, Then được nhận nếu concurrency còn slot; vượt1 byte thì capacity error. Actor2 simultaneous creates hoặc global9th create trả busy, không insert duplicate/reservation vượt trần. Giải phóng slot/reservation sau kết quả terminal đã xác minh, không suy rollback từ timeout.
- Given artifact committed tại T UTC, expires_at=T+24h, When time>=expires_at, Then deny bytes dù cleanup chưa chạy; trước mốc và đủ guard thì tải được. Scheduled cleanup tối đa mỗi15min phải thử xử lý payload eligible, không tự mở lại artifact khi cleanup lỗi. Payload expired/revoked còn lưu vẫn tính quota. AuditLog/UUID tombstone không purge theo TTL.
- Given người tạo xóa trong phiên tạo hoặc ADMIN quản trị revoke/delete theo D-ME-04, When deletion transaction+audit commit, Then payload không còn tải được, creation audit/ledger còn nguyên. Audit delete lỗi rollback/no success. Unknown/in-flight request phải resolve/lock trước cleanup, không bị job sweep đoán FAILED.

### Acceptance cases bắt buộc (NOT RUN — chỉ hoàn thiện baseline)

| ID | Mapping | Setup / action | Expected kiểm chứng |
|---|---|---|---|
| ME-T01 | AC03-R1 creation, AC01 | Preview/selection hợp lệ; commit | Artifact, COMMITTED và1 SUCCESS cùng visibility; bytes/digest/count/chín cột đúng; receipt không nói local-save |
| ME-T02 | AC03-R1 rollback | Inject lỗi insert artifact hoặc SUCCESS, rollback và crash trước commit | Không gateway bytes, không committed SUCCESS; chỉ FAILED sau rollback đã chứng minh; bảng phí/giá bất biến |
| ME-T03 | AC03-R1 UNKNOWN | Commit đã xảy ra nhưng reply mất, hoặc timeout chưa biết commit | UNKNOWN; same UUID/fingerprint resolve receipt cũ hoặc pending; không second artifact/SUCCESS; fingerprint khác CONFLICT |
| ME-T04 | AC03-R1 restart/concurrency | Crash after intent/during transaction/after commit;2 callers cùng ID | Reconcile durable truth, không auto-new ID/republish; không duplicate hoặc false FAILED từ một lần read-miss |
| ME-T05 | AC03-R1 authorization | ADMIN/ACCOUNTANT owner; RESIDENT/no session/foreign actor/role change | Chỉ owner+original-login đủ quyền nhận bytes; UUID không là quyền truy cập; ADMIN không có quyền đọc foreign payload |
| ME-T06 | AC03-R1 revocation | Logout/relogin cùng user, process restart, revoke trước trả hoặc giữa chunks | Phiên mới không tải cũ, metadata-only resolve; phần chưa gửi bị dừng; không claim thu hồi bytes đã gửi |
| ME-T07 | AC03-R1 capacity, AC02 | Row1000/1001; byte4194304/4194305; actor/global quota đúng/vượt1 | Accept đúng biên nếu slot đủ, reject trước SUCCESS khi vượt; không truncate, không buffer nguồn vô hạn; reservation atomic |
| ME-T08 | AC03-R1 concurrency, AC04 | Một actor2 jobs, global9 jobs; rollback/timeout | Slot vượt bị busy; UI off-FX; known-terminal release, UNKNOWN không tự giải phóng quota chưa xác minh |
| ME-T09 | AC03-R1 retention | Server clock T+24h-1unit và đúng T+24h; cleanup chưa chạy/lỗi | Expiry đúng mốc deny độc lập job; retry cleanup không resurrect; quota đúng bytes còn lưu |
| ME-T10 | AC03-R1 cleanup/delete | Owner delete, ADMIN revoke, actor không quyền, audit-delete fail, unresolved intent | Đúng quyền và audit nguyên tử, rollback khi audit fail; không sweep unknown; creation/download audit+UUID ledger không bị purge |
| ME-T11 | AC03-R1 delivery, AC04 | DOWNLOAD_STARTED fail; disconnect; response completion/audit cuối lỗi; OS cancel | Không bytes nếu audit đầu fail; không false downloaded/saved; creation SUCCESS vẫn nói artifact commit; retry download không tạo export mới |
| ME-T12 | AC03-R1 isolation | Desktop credential/raw DB/BLOB/direct filename attempt; forged session; tamper digest/state | Không bypass gateway; deny trước bytes; không rò SQL/secret/PII; security test trên deployment boundary thật, không chỉ injected class |
| ME-T13 | AC01/02/04 regression | Giá/CSV/filter/stale/selection; UI preview→created→download/unknown/expired | Giữ snapshot/chín cột/marker/formula protection, stale phải preview lại; không thêm thuế/công nợ; không kế thừa PASS từ prototype |

### Technical feasibility register — PENDING, không giả tạo evidence

| Gate | Evidence phải có trước Lead final gate | Hiện trạng |
|---|---|---|
| TF-01 boundary/isolation | Deployment diagram + identities/grants; desktop không có credential đọc artifact tables; không file path bypass; trusted auth/session + gateway transport; ME-T12 trên topology thật | PENDING: prototype test Java class và TEST credentials không chứng minh boundary này |
| TF-02 memory/encoding | Bounded source query/encoding/download, row/byte caps trong lúc xử lý; heap measurement với8 jobs, JDBC buffers/defensive copies; backpressure/cancel | PENDING: prototype buffer nhiều copies;4MiB*8=32MiB chỉ payload thô, không phải total heap/capacity evidence |
| TF-03 DB capacity | max_allowed_packet, BLOB/storage type, driver/server timeout, redo/binlog/storage headroom cho4MiB/transaction; observed commit latency/error path, no silent truncation | PENDING: MEDIUMBLOB prototype capacity không chứng nhận packet/transaction/backend nguồn lực |
| TF-04 quota/concurrency | DB/service-level atomic reservation và slot control, concurrent tests actor/global limits, rollback/UNKNOWN recovery;256MiB payload quota cộng metadata/index/binlog/retained ledger | PENDING: cap payload không tương đương tổng DB disk cap; cần resource plan và thử nghiệm |
| TF-05 cleanup/operator | Service identity/job ownership/monitoring, server UTC clock, expiry independent cleanup, deletion transaction/audit và unknown-request locking; fault/restart tests | PENDING: prototype chưa có TTL/purge API/production scheduler; AuditLog retention vẫn riêng và chưa chốt |
| TF-06 UI/gateway adapter | Backend download adapter/session propagation, response status/delivery audit, CSV save/cancel UX và inability-to-confirm-local-save messages | PENDING: prototype chưa có HTTP/production adapter/controller contract mới |

Các con số D-ME-04 được Lead ACK **có điều kiện**, không tăng/giảm âm thầm để code chạy. Nếu TF evidence không đáp ứng, Dev2 trình Lead lựa chọn capacity/deployment hoặc chỉnh limit qua change request; PO không tự CONFIRM/đổi AC. Hạ tầng/backend/task mới ngoài WBS chỉ Lead được điều phối; giữ owner hiện có, không tự giao Dev3.

**Đề xuất baseline: READY FOR REVIEW về wording/chính sách; BLOCKED technical feasibility và CONFIRM/production implementation.** Sau TF-01..06 evidence thực, Lead final ACK tại HEAD cụ thể và baseline merge, mới ghi CONFIRMED bằng cập nhật có căn cứ; merge một PR proposal đơn thuần không tự gỡ gate. Acceptance cases ở trên chưa chạy, prototype/evidence#79 không được relabel PASS. #79 FAIL và contract hiện hành giữ nguyên đến khi revision chính thức được thay thế; production managed export phải được QA/PO retest sau triển khai.

## Final Lead architecture / AC03-R1 decision — 16/12/2026 (current)

Authority: explicit user instruction **“BLUEMOON – LEAD DEV | FINAL ARCHITECTURE
APPROVAL & AC03-R1 BASELINE #81”**, delegating the final architecture gate and
merge if it passes. Reviewed inputs: #81 `edc92e47a1076f5c5dc757d4c41253234d5978b1`,
#83 `9cd6e3d1cda814e310da3ccb2558b7546f8705cf`, #82
`1bea0a8a21bbb52a151455a30916b5245a6d0e25`; main includes US020 baseline #84
at `6cc088d65d81c38641d76c3acd187f23a346e0b7`. This records an actual delegated
Lead decision, not an invented PO acceptance or infrastructure evidence.

**Architecture APPROVED; WBS scope fits Dev-2. D-ME-01..05 and AC03-R1 are
CONFIRMED as the implementation contract on merge.** A dedicated backend, its
auth/DB adapters, provisioning scripts, cleanup/reconciliation worker and runbook
are explicitly approved as the bounded implementation scope under Dev-2
2.4.5.2.1/.2.2/.2.3. No new task/member is assigned and the WBS workbook is
unchanged. QA .3.1, fix Dev-1 .3.2 and PO .4.1 retain existing responsibilities.
About 32 files in #83 is an estimate, not new AC or permission to build unrelated
infrastructure. No external production host/cloud purchase or operator staffing
is provisioned by this documentation merge.

### Approved trust/auth/transaction boundary

- Use a dedicated trusted backend service process, outside JavaFX and outside the
  untrusted workstation user's OS account. Initial deployment is one backend
  process with bounded workers; HA is not added here. HTTPS is mandatory for
  client transport. Desktop only receives opaque login/preview capabilities and
  redacted receipts; no artifact/source-reader/auth-administrator DB credentials.
- Provision a separate managed schema and distinct migration, auth, runtime and
  cleanup/reconciliation DB principals, as scoped in #83. No effective desktop
  role may SELECT payload/chunks/descriptors/ledger/sessions/export audit or use
  privileged routines, FILE, wildcard/admin grants to bypass this. Runtime audit
  is SELECT/INSERT only, no UPDATE/DELETE. Trusted auth principal can verify
  existing account credentials/status/role and issue/revoke sessions but cannot
  read artifact payload. Provisioning identity is offline, not runtime/client.
  Real grant/role, OS-secret-ACL and network-denial verification is a release gate.
- Backend authentication verifies the user's credentials against the authoritative
  account source and issues cryptographically random server-owned capabilities;
  JavaFX Account/SessionContext/claimed role cannot establish authority. Auth and
  runtime use separately scoped credentials even if hosted in this backend process.
  Server session state binds actor, role, original-login generation, expiry and
  backend boot epoch. Logout/relogin, role/principal change, session expiry and
  backend restart invalidate the old capability. The boot epoch never repeats;
  a restart cannot restore download access to an old artifact. Fresh authenticated
  login permits own redacted metadata resolve; ADMIN metadata support never grants
  payload access. Recheck authority before source access, before commit, before
  first byte and each unsent chunk. UI view/filter close invalidates preview.
- Artifact descriptor/chunks, COMMITTED state and creation SUCCESS use the same
  InnoDB transaction and JDBC connection on one MySQL transaction resource.
  STARTED is a separately durable redacted intent. No arbitrary filesystem path,
  local writer fallback or DB/filesystem/network atomicity claim. DOWNLOAD_STARTED
  must commit before bytes; response completion and local-save proof stay distinct.
  Delete/revoke state, payload removal and deletion audit share a transaction.

### #83 clarifications required to conform to the unchanged PO policy

These resolve implementation ambiguities in #83; they do not weaken #81:

1. #83's statement that backend restart preserves a usable login is superseded:
   original-session download authority is invalidated across restart as D-ME-03
   and ME-T06 require; only ledger/metadata recovery survives.
2. #83's conservative fixed-4MiB reservation must not reject a smaller artifact
   that fits the exact remaining quota. Acquire the create slot before bounded
   source work, determine exact encoded size/digest with a bounded counting pass
   over a consistent source snapshot, then atomically reserve that exact byte
   count before staging payload. Replay encoding from that same snapshot into
   bounded chunks, checking count/digest/size. Do not read a fresh mixed source on
   pass two. Define lock ordering so counting does not hold a global quota lock;
   release slots/bytes only on proven terminal outcome. Oversize is rejected,
   never truncated. Durable UNKNOWN retains the actual reserved amount.
3. 64KiB immutable chunks are an approved implementation choice; 8 concurrent
   downloads is an initial bounded worker configuration for resource validation,
   not a new PO product limit. Preserve all creation limits exactly: 1000 rows,
   4194304 bytes, 16777216 bytes/actor, 268435456 bytes globally, 1 active create
   per actor, 8 globally. Memory budget and deployment storage headroom require
   measurement before release, not inference from 32MiB raw payload.
4. Recipient/purpose remain confirmation-only: no plaintext storage in artifact,
   audit or ledger. If required in request equality, fingerprint canonical request
   content using a server-keyed one-way digest without retaining free text.

### Release gates — not prerequisites to starting the approved implementation

| Gate | Required production evidence before release/navigation |
|---|---|
| TF-01 / ME-T05/06/12 | Protected OS service/HTTPS, effective grants and secret packaging, real desktop direct SQL/routine/file denial; forged/revoked/new-login/restart/foreign-owner tests before bytes and between chunks. |
| TF-02 / ME-T07/11/13 | Bounded source/encoding/JDBC/HTTP queues; exact row/byte boundaries; eight independent creates and bounded slow/cancelled downloads, heap/RSS and backpressure; same nine columns/prices/snapshot/formula rules. |
| TF-03 / MySQL | Use #83 Java 8.0.46/8.4.0 15-test compatibility matrix as baseline. Run the new production implementation on both versions, including packet/binary payload, transaction/timeout/redo/binlog/storage checks and no truncation. The Python auth failure remains recorded; no Python production dependency is required. |
| TF-04 / ME-T03/04/07/08 | Atomic exact-byte actor/global reservations and 1/8 create slots under races; common artifact+SUCCESS commit, real lost reply/crash/restart, same UUID/fingerprint no duplicates/conflict, fenced UNKNOWN reconciliation; never infer FAILED from one read-miss/age/timeout. |
| TF-05 / ME-T09/10 | Server UTC expires at commit+24h independent of job; monitored service-owned cleanup every 15min, bounded batches/retries/leases and audited owner-delete/admin-revoke; preserve creation/download/delete audit and UUID ledger/tombstones. Audit and ledger purge remain disabled. |
| TF-06 / ME-T01..13 | Real gateway/JavaFX integration, off-FX worker, created/download/unknown/expired/error/cancel UX, no false local-save; all 13 cases independently executed by QA/PO at exact production HEAD, including affected AC01/02/04 regression. |

The 13 ME case rows above are unchanged and **NOT RUN on production**. Historical
#79 rejection remains FAIL. AC03-R1 replaces only the old delivery/publication,
audit/session/resource BRs on merge; AC01/02/04 business rules remain unchanged
with the already proposed regression mapping. Other user stories, including US020
and PROPOSED/BLOCKED US022, are unaffected. Merge this baseline only after exact
final HEAD/review/protection/diff checks. Do not merge #75/#78/#82/#83 through it.
After merge Dev-2 may implement the approved backend, token/session/RBAC, atomic
storage/audit, bounded streaming, quota/expiry/cleanup and UNKNOWN/idempotency
contract immediately in a separate production-code PR. **Architecture approval
and permission to implement are not production readiness, navigation approval or
US-021 DONE.**
