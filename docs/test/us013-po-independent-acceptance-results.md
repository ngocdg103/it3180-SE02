# US-013 — PO independent acceptance AC01–AC04

> Historical verdict tại head 5554229. Xem [final retest sau issue #66](us013-po-final-retest.md) cho head bd5550e; không dùng FAIL cũ làm trạng thái bản fix.

Ngày 09/12/2026. **Verdict: FAIL — không đề xuất merge #60/#61 ở head hiện tại.** Đây là PO chạy độc lập, không dùng kết quả Dev làm acceptance; không merge code, không bật production hoặc ghi US DONE.

## Baseline / scope / dependency

| Thành phần | SHA |
|---|---|
| Main đối chiếu và kiểm cuối | `b12f081d9831823a1bdecda6a2cdd13f1f4b11c8` |
| #60 DAO/UI expected = actual | `78e54f31a0354f804a608a206d63b88bd0c39dd8` |
| #61 Service/Auth expected = actual | `55542292c7171d52a9ab910faf216546e172464f` |

#61 base feature/s2-us013-dao-ui và chứa #60 nguyên vẹn; incremental diff #61 chỉ AuthService lock visibility + PersonalAccountServiceImpl + hai test Service. Không thay DAO/UI của Dev-2. Main đã merge SRS/RTM/Decision Log US-013. PO giữ nguyên tracked source/test/seed của cả hai baseline, chỉ đưa harness mới tạm vào src/test của worktree để chạy.

SRS AC01..04 và [P01–P15 plan](us013-po-independent-acceptance.md) là nguồn expected; không bỏ yêu cầu refresh UI/Dashboard hoặc session liên quan chỉ để tạo PASS. Kiểm trực tiếp DAO/Service thật và JavaFX thật; test component UI được inject real Service. Production routing US-013 chưa được enable trong candidate; callback quay Login ở P15 do harness ghép với AuthenticationNavigator thật, không tuyên bố production wiring đã có.

## Môi trường / commands

Temurin17.0.14+7, Maven3.9.9, JavaFX17.0.18; MySQL Community8.4.0 portable với datadir PO mới, chỉ loopback33321. Tài khoản DB ngẫu nhiên riêng, có quyền chỉ ba schema PO mới: po_us013_accept_test, po_us013_main_auth_test, po_us013_candidate_auth_test. Không dùng DB/credential Dev-2/Dev-3/demo/production. Fixture tài khoản hoàn toàn synthetic; không BQT evidence.

Biến môi trường BLUEMOON_MYSQL_TEST=1, BLUEMOON_DB_URL trỏ schema tương ứng, BLUEMOON_DB_USERNAME/PASSWORD lấy runtime riêng không commit. JAVA_HOME trỏ JDK17. `-Dsurefire.useManifestOnlyJar=false` dùng cho Windows.

1. Candidate + [harness PO](probes/PoUs013AcceptanceMySqlIT.java) tạm sao vào src/test/java/com/bluemoon/services:
   `mvn -o -Dtest=PoUs013AcceptanceMySqlIT -Dsurefire.useManifestOnlyJar=false test`
2. Candidate regression:
   `mvn -o -Dtest=PersonalAccountMySqlIT,PersonalAccountServiceMySqlIT,PersonalAccountServiceTest,PersonalAccountUiTest,AuthServiceTest,AuthenticationContractTest,RoleBasedAuthorizationServiceTest,SessionAuditTrailTest,LoginUiTest -Dsurefire.useManifestOnlyJar=false test`
3. Main schema mới riêng, rồi candidate schema mới riêng:
   `mvn -o -Dtest=AuthMySqlIT -Dsurefire.useManifestOnlyJar=false test`

Lần setup đầu trigger migration bị chặn vì binary logging + schema user không có SUPER. Chỉ trên server PO cô lập, root fixture bật log_bin_trust_function_creators=1; không cấp global privilege cho user test. Lưu [lỗi setup ban đầu](evidence/us013-po/initial-test-environment.txt). Lần tái lập đầu JavaFX future bọc assertion thành ERROR; helper chỉ unwrap cause để report assertion FAIL đúng loại, không đổi/nới assertion. [Log đầu tái lập](evidence/us013-po/first-failure-reproduction.txt) và log cuối đều giữ. Không sửa assertion AuthMySqlIT hoặc seed.

## Kết quả theo lượt — không cộng thành số test độc nhất

| Lượt PO chạy | Tests | PASS | FAIL | ERROR | SKIP |
|---|---:|---:|---:|---:|---:|
| Harness P01–P15 cuối | 15 | 14 | 1 | 0 | 0 |
| DAO/Service/UI/Auth regression được chọn | 173 | 173 | 0 | 0 | 0 |
| AuthMySqlIT main nguyên bản | 5 | 4 | 1 | 0 | 0 |
| AuthMySqlIT candidate nguyên bản | 5 | 4 | 1 | 0 | 0 |

[Machine-readable results](evidence/us013-po/results.json), [acceptance log](evidence/us013-po/acceptance-final.txt), [regression log](evidence/us013-po/regression-final.txt), [main Auth log](evidence/us013-po/auth-main.txt), [candidate Auth log](evidence/us013-po/auth-candidate.txt). XML giữ nguyên testcase/failure, bỏ process properties để không công bố metadata máy; original XML lưu local. Không coi thiếu CI là PASS.

## P01–P15

| Case | Kết quả | Bằng chứng thực hiện |
|---|---|---|
| P01 | PASS | Ba role view own identity khớp SQL/version, không hash/secret |
| P02 | **FAIL** | SQL và session đã tên mới nhưng Dashboard đang mở giữ tên cũ; Home làm logout |
| P03 | PASS | Forged id/username/role không được cập nhật, DB giữ nguyên; API không nhận immutable fields |
| P04 | PASS | Tên blank/51 từ chối, Unicode 1/50 chấp nhận |
| P05 | PASS | BCrypt cost12, raw old password không login, new login, local session clear |
| P06 | PASS | Thiếu/sai current/mismatch/same old không đổi hash/counter/lock/version/session/audit |
| P07 | PASS | Min5/6 ký tự, max71/72/73 byte, Unicode 72/73 byte kiểm riêng |
| P08 | PASS | Không trim password, trimmed value không login được |
| P09 | PASS | Missing session và LOCKED bị từ chối, không side effect |
| P10 | PASS | Cùng version đồng thời đúng một commit, một CONFLICT |
| P11 | PASS | Real audit insert rồi SQLException: rollback cả update/audit; session không publish/signout sai |
| P12 | PASS | Delayed profile commit so với logout: Auth lock bảo đảm logout cuối không bị callback khôi phục |
| P13 | PASS | SQL audit actor/action đúng, không password/hash/tên đầy đủ |
| P14 | PASS | Auth thật sai lần6 khóa, 299s vẫn khóa, 300s login lại; role/logout đúng; thêm regression suites |
| P15 | PASS | Controller + Service/DAO/MySQL thật: async không FX IO, loading/disable, double submit chỉ một write; đổi password gọi real Login navigator |

## Verdict theo AC

| AC | Verdict | Lý do |
|---|---|---|
| AC01 | **FAIL** | Own-profile persist/session/component UI qua nhưng P02 không refresh Dashboard đang mở |
| AC02 | **PASS** trong phạm vi local-process/component đã xác nhận | Password old/new/confirm, cost12, session clear và real Login callback đạt; không global invalidation/production wiring claim |
| AC03 | **PASS** | Boundary/validation và DB/audit rollback giữ dữ liệu khi thất bại |
| AC04 | **FAIL** phần shared-session integration | Role/stale/concurrency/audit rollback tests qua; P02 cho thấy sau rename, navigation Dashboard hợp lệ làm mất session |

## Lỗi mới — single owner Dev-3 Service/integration

**P02 minimal repro**: mở Dashboard FXML thật với Account session hiện hành → real PersonalAccountServiceImpl.updateName(version, tên mới) → DB và SessionContext đổi tên thành công → greeting vẫn tên cũ → bấm Home → onLogout chạy, session rỗng. Harness thu ba assertion failures trong một case; hai lượt đều tái lập. P15 cho thấy component form gọi real Service thành công, không phải lỗi DAO/name validation.

Vị trí candidate:
- PersonalAccountServiceImpl.java:60 publish Account mới sau commit.
- DashboardController.java:24 giữ `final Account account`, :74 greeting lấy account lúc khởi tạo, :107 authenticated() so sánh full Account bằng equals; tên mới làm account cũ không bằng session dù id/username/role không đổi.

Dashboard design có trước US-013; regression tích hợp xuất hiện khi feature mới publish Account đổi tên mà shell không được cập nhật. Không đánh đồng với lỗi baseline AuthMySqlIT. Giao **Dev-3 Bùi Bằng Nam, 2.3.1.2.3 Service/integration (#61)** điều phối fix session/shell theo contract hiện hành và thêm regression P02; nếu shell ownership cần review thì phối hợp Lead, không đồng thời yêu cầu Dev-2 sửa DAO/UI. Không chỉ xóa assertion/giữ session tên cũ/nới auth guard để làm PASS. PO retest head mới đúng phạm vi ảnh hưởng trước verdict mới.

## Lỗi baseline Auth — phân biệt rõ

Cả main và candidate cùng 4 PASS / 1 FAIL tại `AuthMySqlIT.schemaAndSeedCanBeReappliedAndSrsAdminCanLogin:68`: expected **Admin**, actual **Ban Quản Trị Hệ Thống**. XML testcase/status/message hai baseline giống hệt. AuthMySqlIT và seed không đổi giữa hai SHA; #61 AuthService chỉ thay visibility của AUTH_LOCK. Đây là baseline requirement/seed assertion discrepancy, không là regression US-013, không tự sửa để green. PO không bỏ test đỏ khỏi report.

## Dry merge / final gate

`git merge-tree --write-tree <main b12f081> <#60 78e54f3>` → tree `6f662ee80b080798dcebb9f89065fc4869000882`, no conflict.
`git merge-tree --write-tree <#60 78e54f3> <#61 5554229>` → tree `48ebfc19a12395a638f293e82dd87356587af7fb`, bằng tree #61, no conflict. Không merge thật bất kỳ PR/main branch nào. SHA main/head kiểm lại cuối không đổi.

**Không đề xuất merge ở head đang FAIL**. Sau Dev-3 sửa, PO kiểm P02 + session/UI/Auth liên quan đúng head mới và cập nhật verdict; chỉ khi AC đạt mới gửi Lead đề xuất thứ tự #60 trước #61 (retarget #61 về main sau #60 merge). Baseline Auth failure cần Lead/owner xử lý riêng, không bypass protection/checks. US-013 chưa DONE, không production enablement.

## Handoff lỗi sau verdict

[Issue #66](https://github.com/ngocdg103/it3180-SE02/issues/66) đã giao duy nhất Dev-3 @bbnahihi (Bùi Bằng Nam, WBS 2.3.1.2.3). Verdict/evidence được thông báo trên #60/#61. Không yêu cầu Dev-2 sửa chồng chéo. PO chờ code head mới để retest phần ảnh hưởng, chưa đề xuất merge.
