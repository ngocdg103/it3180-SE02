# US-013 final independent retest after issue #66

Ngày 09/12/2026. **AC01 PASS / AC02 PASS / AC03 PASS / AC04 PASS** trong phạm vi own-account, local-process session và injectable real-Service UI được xác nhận. Issue #66 reproduced trước đây nay không còn tái hiện tại SHA dưới đây. Không production wiring/global revocation/US DONE claim. Không tự merge hoặc retarget #61 khi #60 chưa merge.

## Exact baselines

- #60 expected=actual: `78e54f31a0354f804a608a206d63b88bd0c39dd8`.
- #61 fix expected=actual: `bd5550e24b9cbd42a1a2e4176cb119a9081df83a`; #60 ancestor, vẫn stacked trên feature/s2-us013-dao-ui.
- Main lúc bắt đầu: `b12f081d9831823a1bdecda6a2cdd13f1f4b11c8`; trong lúc chạy #67 được merge, main mới `d1d277b0e77b420ada401759262ed5274124de4c`.
- #67: `0aad876445e9ca755979590b9e3f07d9ab8f3401`, test-only AuthMySqlIT + report; không thay production/seed. Không tự sửa seed hoặc baseline assertion để green.

[Evidence lần trước](us013-po-independent-acceptance-results.md) giữ nguyên historical FAIL. [Harness P01-P15](probes/PoUs013AcceptanceMySqlIT.java) lần này y hệt sau chuẩn hóa LF/CRLF, SHA-256 `92d27a6c016c9152b5f4448ec83fa5be406911a71da348ffcdf0be72a74647be`; không nới assertion P02. Thêm [7 PO shell cases](probes/PoUs013ShellRetestMySqlIT.java), không dùng Dev tests thay verdict.

## Environment / execution

Temurin17.0.14+7, Maven3.9.9, JavaFX17.0.18; MySQL Community8.4.0 portable, datadir mới của PO, chỉ loopback33322. Bốn schema sạch riêng: po_us013_accept_test, po_us013_retest_auth_test, po_us013_auth67_test, po_us013_integrated67_test. Credential PO ngẫu nhiên, schema-only, không DB Dev/demo/production. Trigger option bật lúc khởi động server TEST riêng; không cấp global privilege cho user test.

Env BLUEMOON_MYSQL_TEST=1, BLUEMOON_DB_* trỏ schema tương ứng từ local runtime secret không commit; JAVA_HOME=JDK17. Commands:

1. Fix checkout + hai harness PO tạm trong src/test:
   `mvn -o -Dtest=PoUs013AcceptanceMySqlIT,PoUs013ShellRetestMySqlIT -Dsurefire.useManifestOnlyJar=false test`
2. Sau kiểm tra harness, làm chặt propagation assertion worker S06, không đổi business expectation; chạy lại cả 7 shell cases:
   `mvn -o -Dtest=PoUs013ShellRetestMySqlIT -Dsurefire.useManifestOnlyJar=false test`
3. Regression trên head fix:
   `mvn -o -Dtest=AppShellTest,ProductionNavigationTest,PersonalAccountDashboardIntegrationTest,PersonalAccountMySqlIT,PersonalAccountServiceMySqlIT,PersonalAccountServiceTest,PersonalAccountUiTest,AuthServiceTest,AuthenticationContractTest,RoleBasedAuthorizationServiceTest,SessionAuditTrailTest,LoginUiTest -Dsurefire.useManifestOnlyJar=false test`
4. Candidate nguyên bản/schema riêng:
   `mvn -o -Dtest=AuthMySqlIT -Dsurefire.useManifestOnlyJar=false test`
5. #67 checkout riêng/schema sạch:
   `mvn -o -Dtest=AuthMySqlIT,AuthServiceTest,AuthenticationContractTest,RoleBasedAuthorizationServiceTest -Dsurefire.useManifestOnlyJar=false test`
6. Main mới + fix, export tree dry-merge không commit bằng git archive vào thư mục TEST, schema sạch thứ tư:
   `mvn -o -Dtest=AuthMySqlIT -Dsurefire.useManifestOnlyJar=false test`

## Results — per invocation, không cộng chồng thành số test độc nhất

| Run | Tests | PASS | FAIL | ERROR | SKIP |
|---|---:|---:|---:|---:|---:|
| PO P01–P15 + S01–S07 | 22 | 22 | 0 | 0 | 0 |
| PO S01–S07 final propagation recheck | 7 | 7 | 0 | 0 | 0 |
| Shared-shell/Auth/Session/UI/MySQL regression | 191 | 191 | 0 | 0 | 0 |
| Exact #61 chưa chứa #67, AuthMySqlIT | 5 | 4 | 1 baseline | 0 | 0 |
| #67 độc lập + Auth regression | 129 | 129 | 0 | 0 | 0 |
| Current main có #67 + #61 dry-tree, AuthMySqlIT | 6 | 6 | 0 | 0 | 0 |

[Machine-readable cases/commands metadata](evidence/us013-po-retest/results.json), [22-case log](evidence/us013-po-retest/po-22.txt), [7 final shell log](evidence/us013-po-retest/shell-final.txt), [191 regression log](evidence/us013-po-retest/regression.txt), [Auth head nguyên bản](evidence/us013-po-retest/candidate-auth-unchanged.txt), [#67 log](evidence/us013-po-retest/auth67-standalone.txt), [current main dry-tree Auth log](evidence/us013-po-retest/current-main-drytree-auth.txt). Sanitized XML lưu theo folder run; chỉ bỏ process properties, không bỏ testcase/failure. Original XML local. Không coi thiếu CI là PASS.

## P01–P15 / AC matrix

| AC | Verdict | PO evidence |
|---|---|---|
| AC01 | PASS | P01 own-account cả ba role; P02 tên mới trên Dashboard/Home không mất phiên; P03/04 boundaries; P15 form UI realService; S01 rename trong module và menu giữ nguyên |
| AC02 | PASS local-process scope | P05/06/07/08 password/cost12/old-new login/no trim; P15 real Login callback; S02 clear session và module của shell cũ bị chặn |
| AC03 | PASS | P04/06/07/09 validation/no side effects; P11 audit/transaction rollback; metadata audit redaction P13 |
| AC04 | PASS | P03/09 role/identity; P10 concurrency/version; P11 rollback; P12 logout race; P14 Auth; P15 background/no duplicate; S02–S07 bound-session/principal/role/listener lifecycle |

P01..P15 từng case đều PASS, cùng assertions cũ. S01..S07:
- S01: real JDBC rename → greeting/avatar/Home đúng; module mở được, rename khi module đang mở không đổi module title; switch Home/module khác không logout; greeting text changes chỉ FX thread; session ID giữ nguyên.
- S02: password commit clear session; shell cũ không mở module được.
- S03: logout/re-login cùng user tạo session ID mới; Dashboard bound phiên cũ bị từ chối, không mở module.
- S04: refresh đổi role bị chặn, thay principal role qua session mới không bypass shell guard.
- S05: đổi id hoặc username không reuse bound session, không mở module bằng shell cũ.
- S06: close unsubscribes (listener count về mốc), queued refresh không cập nhật view đã đóng; worker assertion propagate về test thread.
- S07: observer RuntimeException không phá post-commit publication, giữ identity/session và UI đúng.

## Shared-shell source review

Dashboard không còn dựa full Account name equality cho cùng phiên; giữ **bound session ID** và kiểm **id + username + role** trước navigation. AuthService thực dùng SessionContext.currentAccountForSession, không chấp nhận session mới chỉ vì cùng user. Profile refresh chỉ chấp nhận đúng object/session hiện hành, không đổi principal/role. Login/clear đổi hoặc xóa binding. Listener đọc lại live session, runLater khi ngoài FX; closed guard và unsubscribe ngăn queued update sau close. Module permission guard và release lifecycle giữ nguyên, được regression và S01 kiểm; không thay business navigation của US khác.

Delta #61 sau #60: 7 file, gồm 4 production files DashboardController/AuthService/PersonalAccountServiceImpl/SessionContext và 3 test files. Không sửa DAO/UI #60. PENDING multi-process/device revocation vẫn ngoài phạm vi; production profile routing chưa enable, không được báo đã triển khai.

## AuthMySqlIT / latest main

Exact head #61 chưa chứa #67 nên 4/1 baseline vẫn xuất hiện tại line68 expected Admin/actual Ban Quản Trị Hệ Thống, giống #65; không do fix #66. #67 test-only độc lập PO chạy 6/6 AuthMySqlIT (129 cả selected regression). Main merge #67 giữa lượt; chỉ test/doc đổi, production và seed không đổi. Để không bỏ qua thay baseline, PO chạy thêm AuthMySqlIT trên exported dry-merge tree main mới + #61: 6/6 PASS. Không chép assertion mới vào exact candidate rồi giả nhận nó thuộc head bd5550e.

## Merge recommendation / gates

Dry-merge latest main `d1d277b` với #60 → tree `c30cb729bc79c639b27c78f73c1a11ecbedf8d20`; latest main với #61 → `3982fc9531913bcab38ad0bab2ec199783c436b8`, no conflicts. Delta giữa hai tree đúng 7 file #61, không có change lạ. Auth test trên combined tree đạt. Không merge thật bất kỳ PR/main branch nào.

**PO đề xuất Lead merge #60 trước**, sau khi tác giả chuyển Ready for review và đạt reviews/protection/checks. **Chỉ sau #60 merge**, retarget #61 về main, kiểm lại head/delta/mergeability và baseline; nếu không thay code và gate đạt thì đề xuất merge #61. Nếu có head/main delta khác phần đã đánh giá thì retest phần ảnh hưởng. Hai PR hiện còn Draft; chưa có GitHub CI checks, không coi thiếu CI là tests PASS. Không tự retarget trước khi #60 merge, không bypass và không tự merge.

Issue #66: bản fix **VERIFIED by PO ở bd5550e**, đề nghị Lead/owner đóng theo quy trình sau xử lý integration; không tự tuyên bố US-013 DONE trước code main và các điều kiện nghiệm thu hoàn tất. WBS ownership giữ nguyên.
