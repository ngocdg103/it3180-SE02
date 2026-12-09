# US-010 — Final independent PO acceptance

Ngày 09/12/2026, Asia/Bangkok. **AC01 PASS · AC02 PASS · AC03 PASS · AC04 PASS** trên các HEAD dưới đây, trong phạm vi component JavaFX → Service thật → DAO thật → MySQL TEST. Không tuyên bố US-010 DONE, production navigation hoặc dữ liệu BQT đã được nghiệm thu. Không tự merge/retarget bất kỳ PR code nào.

## Baseline, dependency và nguồn yêu cầu

| Lớp | PR / exact HEAD | Dependency |
|---|---|---|
| DAO Dev-1 | [#62](https://github.com/ngocdg103/it3180-SE02/pull/62) — `59707daadfbd3acd63e482601e03bcc3b25e9976` | main |
| Service Dev-3 | [#64](https://github.com/ngocdg103/it3180-SE02/pull/64) — `78d39f1acb19a1a681f06b1aeed29b9620e3248f` | #62 ancestor; base feature/us010-dao-implementation |
| UI Dev-2 | [#63](https://github.com/ngocdg103/it3180-SE02/pull/63) — `80f1b206b6e72d4c538d2e5c4273c49eebdaba80` | #64 ancestor; base feature/s2-us010-service |

HEAD được fetch và đối chiếu GitHub trước chạy và trước bàn giao, không thay đổi. [Baseline #56](https://github.com/ngocdg103/it3180-SE02/pull/56), head `f6acad8907dfe0718a8afb08cf954d6b54061d08`, đã merge. Đã đọc [SRS AC01–AC04](../srs/SPRINT2_RequirementsBaseline.md#us-010--đóng-góp-tự-nguyện-should), [RTM](../design/sprint2-requirements-traceability.md), [Decision Log](../design/sprint2-decision-log.md) và [WBS ownership](../design/sprint2-wbs-ownership.md). Các nhãn lịch sử “chờ Lead/merge” trong baseline không được PO tự sửa thành DONE.

Main kiểm tra cuối: `d1d277b0e77b420ada401759262ed5274124de4c`, đã chứa #67 sửa Auth test. Worktree TEST detached từ #63, branch bằng chứng riêng từ main. Không thay source/seed/assertion tracked của Developer. `git diff --exit-code HEAD -- src/main database src/test` sạch; harness PO là file mới untracked được copy vào test checkout chỉ để chạy.

## Môi trường và tính độc lập

Windows; Temurin 17.0.14+7; Maven 3.9.9; JavaFX 17.0.18; MySQL Community 8.4.0 portable. PO khởi tạo datadir mới, server loopback `127.0.0.1:33323`, mysqlx OFF; bật log-bin-trust-function-creators trên server TEST này để cài audit triggers. User `po_us010` có quyền theo schema, password ngẫu nhiên local, không đưa vào evidence. Mỗi nhóm MySQL dùng schema sạch riêng, không dùng DB/log Developer, demo hoặc production.

Schema acceptance: `po_us010_accept_test`. Fixtures: hai hộ synthetic, hai căn hộ hợp lệ, actor ACCOUNTANT synthetic; tên/người nộp/note chỉ là marker kiểm thử. Tạo từ tracked schema và migrations US001/005/006/007/008/019/010, không import production. Những schema regression cụ thể được ghi trong [results.json](evidence/us010-po/results.json). DAO suite hard-code `bluemoon_us010_dao_test`: PO tạo catalog này mới trên chính server33323, không kết nối DB Developer cùng tên.

Đây là bằng chứng chức năng TEST-only; không phải approved dataset registry AC11 hoặc chứng cứ BQT thật AC12. Retry chỉ được kiểm trong cùng JVM, không tuyên bố recovery sau restart.

## Harness PO và cách tái hiện

[PoUs010AcceptanceMySqlIT.java](probes/PoUs010AcceptanceMySqlIT.java) do PO viết độc lập, không kế thừa/copy test fixture Developer. Harness tự dựng schema, session, JavaFX toolkit và kiểm trực tiếp DB/audit/financial counts. Probe chỉ quan sát thread/call và tạo barrier; happy path chuyển nguyên DTO vào Service thật. Fault injection ghi rõ: JDBC commit proxy, mất kết nối reconciliation, audit SQLException sau ghi audit, session thay đổi sau DAO write. Không thay implementation để đạt PASS.

Copy probe vào `src/test/java/com/bluemoon/services/`. Dùng server TEST cô lập và schema sạch tương ứng; set JAVA_HOME JDK17, BLUEMOON_MYSQL_TEST=1, BLUEMOON_DB_URL JDBC MySQL33323/schema, BLUEMOON_DB_USERNAME/PASSWORD từ local secret. Không in credential. Commands chạy thực tế:

```text
mvn -o -Dtest=PoUs010AcceptanceMySqlIT -Dsurefire.useManifestOnlyJar=false test
mvn -o -Dtest=*Test -Dsurefire.useManifestOnlyJar=false test
mvn -o -Dtest=ContributionMySqlIT,ContributionServiceMySqlIT,ContributionUiMySqlIT -Dsurefire.useManifestOnlyJar=false test
mvn -o -Dtest=ContributionMySqlIT -Dsurefire.useManifestOnlyJar=false test
mvn -o -Dtest=AuditLogMySqlIT -Dsurefire.useManifestOnlyJar=false test
mvn -o -Dtest=BillingMySqlIT -Dsurefire.useManifestOnlyJar=false test
mvn -o -Dtest=ReceiptMySqlIT -Dsurefire.useManifestOnlyJar=false test
mvn -o -Dtest=HouseholdMySqlIT -Dsurefire.useManifestOnlyJar=false test
mvn -o -Dtest=AuthMySqlIT -Dsurefire.useManifestOnlyJar=false test
mvn -o -Dtest=AuthMySqlIT,AuthServiceTest,AuthenticationContractTest,RoleBasedAuthorizationServiceTest -Dsurefire.useManifestOnlyJar=false test
```

DAO-only lần chạy cuối cần US010_MYSQL_URL trỏ catalog riêng nêu trên và US010_MYSQL_USER/PASSWORD. Initial combined Contribution run chưa set biến này: 8 DAO tests SKIP, 10 Service/UI PASS. Sau cấu hình đúng, chạy riêng đủ 8 DAO tests PASS, không sửa annotation hay bỏ test. Auth command cuối chạy ở exported dry-merge tree main + #63; mọi lệnh khác ở exact #63. JavaFX UI được khởi tạo và điều khiển trực tiếp trên FX thread, JDBC/Service chạy worker.

Lượt chuẩn bị harness đầu có lỗi accessor `fullName()` (thực tế `hoTen()`) và fixture apartment code không đúng validation Sprint1; PO sửa chính harness/fixture trước lượt acceptance hợp lệ. Không coi lỗi harness là product defect, không nới business assertion. Lượt acceptance hoàn chỉnh 15/15 dưới đây.

## Kết quả test độc lập từng AC

| AC | Verdict | Cases và kết quả thực tế |
|---|---|---|
| AC01 | PASS | P01 tạo campaign bằng UI, đọc lại DB/UI, ghi contribution, kiểm đúng một audit/actor ACCOUNTANT; so sánh 5 bảng tài chính trước/sau không đổi, hộ không đóng không phát sinh khoản đóng/nợ. P12 kiểm campaign/contribution/audit rollback nguyên tử. |
| AC02 | PASS | P02 nhiều mức đóng/UUID khác nhau, retry nguyên payload replay, đổi amount cùng UUID REQUEST_CONFLICT. P03 double-click chỉ một call/row/audit, loading và FX responsive. P04 commit đã ghi nhưng reconciliation unavailable: UI giữ UUID/toàn payload qua close/reopen, retry không ghi trùng. P05 commit chưa ghi: giữ key, retry ghi đúng một lần. P15 ba worker cạnh tranh cùng UUID: một fresh, một row/audit. |
| AC03 | PASS | P06 UI tiền rỗng/0/âm/lẻ/chữ/exponent/overflow không dispatch, DB/audit không đổi. P07 campaign/hộ không có, ngày trước/sau khoảng hoặc tương lai, mã đợt trùng: từ chối và dữ liệu giữ nguyên; kiểm cả UI và Service. P08 code20/21, name100/101, ngày đảo, payer100/101, note255/256, tiền tối đa storage19digits: boundary đúng. Không có API/UI sửa/hủy. |
| AC04 | PASS | P09 ACCOUNTANT ghi; ADMIN chỉ xem; RESIDENT/absent từ chối UI và Service. P10 session đổi trước dispatch: không ghi. P11 commit hợp lệ của actor cũ nhưng logout/relogin trước response: UI mới không nhận dữ liệu/không ghi thêm. P12 audit SQL failure rollback row+audit, lỗi UI redacted. P13 đổi actor trong transaction trước commit: DENIED và rollback. P14 empty/error/pending-read session change: clear rows, safe errors, worker không chặn FX. |

Các testcase chi tiết/assertions, log và XML: [machine-readable results](evidence/us010-po/results.json), [PO acceptance log](evidence/us010-po/po-accept.txt), [PO XML](evidence/us010-po/po-accept/TEST-com.bluemoon.services.PoUs010AcceptanceMySqlIT.xml). P01–P15 đều PASS, không SKIP/ERROR. Audit JSON không chứa synthetic payer/note; UI error không lộ SQL/credential/marker PII. Source ContributionController/Service/DAO không in exception/SQL ra logger/console.

## Regression — tách từng invocation, không cộng chồng

| Run | Tests | PASS | FAIL | ERROR | SKIP |
|---|---:|---:|---:|---:|---:|
| PO independent P01–P15 | 15 | 15 | 0 | 0 | 0 |
| Full `*Test` unit/UI regression | 796 | 796 | 0 | 0 | 0 |
| Contribution Service/UI + initial DAO skip | 18 | 10 | 0 | 0 | 8 |
| DAO final explicit env | 8 | 8 | 0 | 0 | 0 |
| AuditLog MySQL | 9 | 9 | 0 | 0 | 0 |
| Billing MySQL | 31 | 31 | 0 | 0 | 0 |
| Receipt MySQL | 11 | 11 | 0 | 0 | 0 |
| Household MySQL | 12 | 12 | 0 | 0 | 0 |
| Exact #63 AuthMySqlIT | 5 | 4 | 1 baseline | 0 | 0 |
| Current main + #63 dry-tree Auth/RBAC | 141 | 141 | 0 | 0 | 0 |

Full unit/UI selection bao gồm AuthService, AuthenticationContract, RBAC, SessionAuditTrail, AuditService, Contribution UI/Service/DAO, Dashboard/navigation, Billing/Receipt/Household và UI states. Đây là fresh PO executions, không dùng log được commit bởi Developer làm bằng chứng PASS.

Exact #63 chưa có [#67](https://github.com/ngocdg103/it3180-SE02/pull/67), nên `AuthMySqlIT.schemaAndSeedCanBeReappliedAndSrsAdminCanLogin` vẫn expected Admin / actual Ban Quản Trị Hệ Thống. [Raw candidate log](evidence/us010-po/candidate-auth.txt) giữ 4 PASS/1 FAIL, không sửa seed/assertion. Main chứa #67, PO export dry-tree main+#63 và chạy lại AuthMySqlIT 6/6 cùng Auth/RBAC regression: [141/141 PASS](evidence/us010-po/integrated-auth.txt). Lỗi cũ không bị che thành regression US-010; không mở issue trùng #67.

XML được bỏ duy nhất process `<properties>` (có thể chứa env), giữ testcase/failure/skip đầy đủ. Logs chỉ normalize whitespace, runtime secrets được scan trước publish. [SHA256 manifest](evidence/us010-po/SHA256SUMS.txt) bảo vệ artifact integrity. Không coi CI vắng mặt là PASS.

## Review phạm vi, ownership và integration gate

DAO chỉ thêm campaign/contributions và migration additive; không tạo billing/receipt/debt. DTO bất biến; case-sensitive code; canonical UUID; chỉ create/list/record. Service sở hữu READ_COMMITTED transaction, lock AuthService.AUTH_LOCK và kiểm lại actor/permission trước commit; audit SessionAuditTrail cùng connection. Replay không tạo audit lần hai. Commit unknown reconcile bằng key trên connection mới; không tìm được kết quả giữ uncertain. UI freeze UUID/payload, tắt form trong pending, chỉ cho discard khi no-write chắc chắn và chưa từng unknown; late responses bị chặn sau dispose/session replacement; worker Task giữ FX responsive. Draft lưu trong memory theo account, không durable qua process restart. Multi-window writer coordinator chưa thuộc scope; production integration phải giữ một writer component/account theo contract.

Auth change chỉ mở package visibility AUTH_LOCK, không đổi thuật toán đăng nhập. RBAC thêm đúng CONTRIBUTION_VIEW cho ADMIN/ACCOUNTANT, create/record cho ACCOUNTANT; không đổi quyền receipt cũ. Production navigation không được đăng ký/bật. Không thêm CRUD/cancel/refund/US020 reporting. WBS giữ Dev-1 Nguyễn Quang Minh DAO 2.2.1.2.1, Dev-2 Nguyễn Hữu Gia Vinh UI 2.2.1.2.2, Dev-3 Bùi Bằng Nam Service/integration 2.2.1.2.3. Không phát hiện product defect mới, không mở issue hoặc giao sửa chồng chéo.

Dry-merge main `d1d277b` riêng với từng cumulative branch đều không conflict:

| Cumulative tree | SHA |
|---|---|
| main + #62 | `54da5f12cbd0bbf283d0e19bbdff1b8decda2543` |
| main + #64 | `77ca4c1a0162260703feb156b55fd45660b3f305` |
| main + #63 | `1fab86d1761f896253c904f8dd162a5acec3f78f` |

Dùng git merge-tree --write-tree, không merge commit/branch thật. Diff --check đạt cho delta code và bằng chứng. [GitHub snapshot](evidence/us010-po/github-state.json): #62/#64/#63 OPEN, Draft, mergeable clean trên base hiện tại, reviews rỗng, check-runs=0/status_count=0. Các required reviews/protection/checks phải được Lead xác minh khi tích hợp; bản báo cáo không chứng nhận bypass hay tất cả merge gate đã đạt.

**Đề xuất Lead tích hợp theo thứ tự:** (1) chuyển Ready/review và merge #62 khi gate đạt; (2) retarget #64 về main, kiểm lại exact HEAD/diff/mergeability/reviews/checks rồi merge; (3) retarget #63 về main, kiểm lại tương tự rồi merge. Main/head thay đổi sau kiểm thử phải đánh giá delta và retest phần bị ảnh hưởng. Cumulative dry-tree không thay thế việc recheck sau từng merge. PO không tự retarget/merge, không bật production navigation và không tuyên bố DONE trước đủ acceptance + integration gate.
