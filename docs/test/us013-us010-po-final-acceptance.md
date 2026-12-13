# MySQL 8 independent rerun — 13/12/2026

Bản cập nhật này thay thế blocker MariaDB của báo cáo lịch sử bên dưới. PO tìm được MySQL Community **8.4.0** portable, tạo datadir mới và tự chạy tests trên loopback **33326**. Không dùng DB/log Developer; user po71 và credentials ngẫu nhiên mới, chỉ cấp quyền theo schema TEST. Không sửa/bỏ CHECK hoặc sửa production schema/DAO/seed. Server TEST đã được shutdown sau chạy.

Năm HEAD fetch lại đều khớp yêu cầu; ancestors #60→#61 và #62→#64→#63 được kiểm tra. Các suite US-013 chạy tại bd5550e24b9cbd42a1a2e4176cb119a9081df83a; US-010 tại 80f1b206b6e72d4c538d2e5c4273c49eebdaba80.

## Kết quả MySQL8 mới

| Suite | Schema riêng | PASS | FAIL | ERROR | SKIP |
|---|---|---:|---:|---:|---:|
| PersonalAccountMySqlIT | po71_personal_test | 8 | 0 | 0 | 0 |
| AuthMySqlIT | po71_auth_test | 4 | 1 | 0 | 0 |
| AuditLogMySqlIT | po71_audit_test | 9 | 0 | 0 | 0 |
| ProductionNavigationMySqlIT | po71_navigation_test | 5 | 0 | 0 | 0 |
| PoUs013AcceptanceMySqlIT,PoUs013ShellRetestMySqlIT | po71_po013_test | 0 | 2 | 0 | 0 |
| ContributionServiceMySqlIT | po71_service010_test | 7 | 0 | 0 | 0 |
| ContributionUiMySqlIT | po71_ui010_test | 3 | 0 | 0 | 0 |
| PoUs010AcceptanceMySqlIT | po_us010_accept_test | 15 | 0 | 0 | 0 |
| ContributionMySqlIT | bluemoon_us010_dao_test | 8 | 0 | 0 | 0 |
| PoUs013AcceptanceMySqlIT,PoUs013ShellRetestMySqlIT | po_us013_accept_test | 22 | 0 | 0 | 0 |

Lượt harness013 đầu bị setup guard từ chối tên schema po71_po013_test; đã tạo đúng po_us013_accept_test trên server PO và rerun đủ **22/22 PASS**, không sửa assertion. Giữ cả kết quả setup lỗi để truy vết.

Commands: `mvn -o -Dtest=<Suite trong bảng> -Dsurefire.useManifestOnlyJar=false test`. Môi trường JDK17.0.14+7/Maven3.9.9; BLUEMOON_MYSQL_TEST=1 và BLUEMOON_DB_URL/USERNAME/PASSWORD trỏ schema riêng trên MySQL33326. DAO suite dùng thêm US010_MYSQL_URL/USER/PASSWORD trỏ bluemoon_us010_dao_test mới trên chính server PO. Harness US010 giữ nguyên CHECK; 15/15 gồm UI→Service→DAO thật, UUID replay/conflict, double-click, unknown commit retry, RBAC/session, rollback và billing unchanged. Không dùng synthetic làm BQT evidence.

[Engine version](evidence/po71-mysql8/engine.txt), [results/HEAD/schema](evidence/po71-mysql8/results.json), logs và XML theo suite nằm trong cùng thư mục evidence. XML chỉ bỏ process properties để không lưu secret. Không sửa seed/test tracked. Credentials chỉ lưu local ngoài Git.

## Verdict cuối

| US | AC01 | AC02 | AC03 | AC04 | Final gate |
|---|---|---|---|---|---|
| US-013 | PASS | PASS local-process | PASS | PASS | **BLOCKED regression gate**: AuthMySqlIT exact HEAD còn 4 PASS/1 FAIL baseline tên Admin |
| US-010 | PASS | PASS | PASS | PASS | **PASS independent acceptance**, chờ review/merge gates |

US013 PersonalAccount8/8, Audit9/9, ProductionNavigation5/5 và PO22/22 đã PASS trên MySQL8.4, blocker hạ tầng được giải quyết. AuthMySqlIT fail tại schemaAndSeedCanBeReappliedAndSrsAdminCanLogin:68, expected Admin / actual Ban Quản Trị Hệ Thống; không còn lỗi version MariaDB. Đây là baseline đã được xử lý trong #67 trên main, nhưng exact HEAD #61 chưa chứa thay đổi đó. Không tự sửa assertion hay seed. Lead cần tích hợp baseline #67 và xác minh Auth trên tree retarget trước chốt merge US013; không báo tất cả required suites PASS tại exact HEAD hiện tại.

Đề xuất Lead US010 #62→retarget/review #64→retarget/review #63 khi gate đạt. US013 #60→#61 chỉ sau xử lý regression gate nêu trên. Mỗi bước kiểm lại HEAD/diff/mergeability/reviews/checks; không coi thiếu CI là PASS. Không tự merge/retarget, bật production hoặc tuyên bố US DONE. Giữ ownership WBS. Không mở issue trùng lỗi baseline #67.

---

## Báo cáo lịch sử trên MariaDB (không dùng làm final MySQL8 evidence)

# PO Final Independent Acceptance Report â€” US-013 (Retest after #66) + US-010

- **Date**: 2026-12-13
- **Role**: PO (Independent Acceptance, no code merge, no WBS change, no AC expansion, no US DONE claim)
- **Baseline `origin/main`**: `0c669f17c0fae18ce949797eaec0502055902611`

---

## 1. Exact PR HEAD SHAs & Stack / Dry-Merge Verification

| US | PR | Expected HEAD | Actual Fetched HEAD | Match | Stack / Merge Check |
|---|---|---|---|---|---|
| US-013 | #60 (DAO/UI) | `78e54f31a0354f804a608a206d63b88bd0c39dd8` | `78e54f31a0354f804a608a206d63b88bd0c39dd8` | YES | Dry-merge with `origin/main` clean (`a6cf9a261a92d104a5f82ed691bf1d1d0f36aea2`) |
| US-013 | #61 (Service/Int) | `bd5550e24b9cbd42a1a2e4176cb119a9081df83a` | `bd5550e24b9cbd42a1a2e4176cb119a9081df83a` | YES | `#60` is ancestor (`exit 0`); dry-merge with `origin/main` clean (`5d8b10d2ed79a76b162040d9892f1f46ac4d3399`) |
| US-010 | #62 (DAO) | `59707daadfbd3acd63e482601e03bcc3b25e9976` | `59707daadfbd3acd63e482601e03bcc3b25e9976` | YES | Ancestor of `#64` (`exit 0`) |
| US-010 | #64 (Service) | `78d39f1acb19a1a681f06b1aeed29b9620e3248f` | `78d39f1acb19a1a681f06b1aeed29b9620e3248f` | YES | `#62` ancestor (`exit 0`), ancestor of `#63` (`exit 0`) |
| US-010 | #63 (UI) | `80f1b206b6e72d4c538d2e5c4273c49eebdaba80` | `80f1b206b6e72d4c538d2e5c4273c49eebdaba80` | YES | Dry-merge with `origin/main` clean (`c2a910d68faf602b6a0c7e0422555a6eb2c2aa33`) |

---

## 2. Independent Test Environment & Database

- **JDK**: `tools\jdk-17.0.14+7` (Java 17.0.14)
- **Maven**: `tools\apache-maven-3.9.9\bin\mvn.cmd` (`-o` offline mode)
- **Database Server**: Isolated `mysqld.exe` (`10.11.16-MariaDB`, XAMPP) initialized on a fresh scratch datadir (`127.0.0.1:33323`, `--log-bin-trust-function-creators=1`), schema-only user `po_test` on clean `*_test` schemas (`po_us013_accept_test`, `po_us013_retest_test`, `po_us013_auth_test`, `po_us010_accept_test`).
- **Environment Gap**: No MySQL 8.x binary or Docker is installed on this Windows host. MariaDB 10.11.16 reports `DatabaseMajorVersion == 5` (instead of `8`) and does not support MySQL 8.0 `REGEXP_LIKE(...)` inside `CHECK` constraints or `SELECT ... FOR SHARE`.

---

## 3. TASK 1 â€” US-013 Retest After Issue #66 (`#60` + `#61`)

### Commands & Results (per invocation)

| Run | Scope / DB | Command | PASS | FAIL | ERROR | SKIP | Notes |
|---|---|---|---:|---:|---:|---:|---|
| 1 | `PoUs013AcceptanceMySqlIT` (P01â€“P15) + `PoUs013ShellRetestMySqlIT` (S01â€“S07) on `po_us013_accept_test` | `mvn.cmd -o "-Dtest=PoUs013AcceptanceMySqlIT,PoUs013ShellRetestMySqlIT" "-Dsurefire.useManifestOnlyJar=false" test` | 22 | 0 | 0 | 0 | Rename updates Dashboard/Home without deleting valid session; password change logs out; logout/re-login, old Dashboard rejected, identity/role guard, listener lifecycle all PASS |
| 2 | Targeted regression (12 classes) on `po_us013_retest_test` | `mvn.cmd -o "-Dtest=AppShellTest,ProductionNavigationTest,PersonalAccountDashboardIntegrationTest,PersonalAccountMySqlIT,PersonalAccountServiceMySqlIT,PersonalAccountServiceTest,PersonalAccountUiTest,AuthServiceTest,AuthenticationContractTest,RoleBasedAuthorizationServiceTest,SessionAuditTrailTest,LoginUiTest" "-Dsurefire.useManifestOnlyJar=false" test` | 183 | 1 | 0 | 0 | 11/12 classes (incl. `PersonalAccountServiceMySqlIT` 9/9) PASS; `PersonalAccountMySqlIT.setup:25` failed on `expected: <8> but was: <5>` (MariaDB vs MySQL 8.x check) |
| 3 | `AuthMySqlIT` on `po_us013_auth_test` | `mvn.cmd -o "-Dtest=AuthMySqlIT" "-Dsurefire.useManifestOnlyJar=false" test` | 0 | 1 | 0 | 0 | `AuthMySqlIT.setup:34` failed on `MySQL 8.x required ==> expected: <8> but was: <5>` |
| 4 | `AuditLogMySqlIT,ProductionNavigationMySqlIT` on `po_us013_retest_test` | `mvn.cmd -o "-Dtest=AuditLogMySqlIT,ProductionNavigationMySqlIT" "-Dsurefire.useManifestOnlyJar=false" test` | 0 | 0 | 2 | 0 | `schema()` failed on MariaDB 10.11.16: `REGEXP_LIKE() cannot be used in the CHECK clause of chk_apartments_so_can_ho` |

### US-013 AC Verdict (on this host)

- **AC01**: **PASS** (verified by P01â€“P04, P15, S01 on `po_us013_accept_test`: own-account view/rename across roles, Dashboard/Home live refresh without dropping valid session).
- **AC02**: **PASS (local-process scope)** (verified by P05â€“P08, P15, S02: BCrypt cost 12, password change logs out current session and rejects old password/old shell).
- **AC03**: **PASS** (verified by P04, P06, P07, P09, P11, P13: validation boundaries, no side effects, atomic audit redaction & rollback).
- **AC04**: **PARTIAL / ENV-BLOCKED FOR MYSQL 8.x DAO/AUTH IT**: Shell/Session/Service/Concurrency/Listener guards PASS (`P03, P09â€“P14, S02â€“S07`, `PersonalAccountServiceMySqlIT` 9/9, unit/UI regression 174/174). However, `PersonalAccountMySqlIT`, `AuthMySqlIT`, `AuditLogMySqlIT`, and `ProductionNavigationMySqlIT` could not complete on this host because MySQL 8.x is not installed (MariaDB 10.11.16 only).

### US-013 Recommendation
- **Environment Blocker on this host**: Re-run `PersonalAccountMySqlIT`, `AuthMySqlIT`, `AuditLogMySqlIT`, and `ProductionNavigationMySqlIT` on a real **MySQL 8.x** instance before Lead merges `#60 â†’ #61`. No code defect was found in `#60` or `#61`.

---

## 4. TASK 2 â€” US-010 Independent Acceptance (`#62 â†’ #64 â†’ #63`)

### Commands & Results (per invocation)

| Run | Scope / DB | Command | PASS | FAIL | ERROR | SKIP | Notes |
|---|---|---|---:|---:|---:|---:|---|
| 1 | `ContributionServiceTest,ContributionUiTest,ContributionServiceMySqlIT,ContributionUiMySqlIT` on `po_us010_accept_test` | `mvn.cmd -o "-Dtest=ContributionServiceTest,ContributionUiTest,ContributionServiceMySqlIT,ContributionUiMySqlIT" "-Dsurefire.useManifestOnlyJar=false" test` | 22 | 0 | 2 | 0 | `ContributionServiceTest` (10/10) & `ContributionUiTest` (12/12) PASS; `ContributionServiceMySqlIT` & `ContributionUiMySqlIT` errored in `schema()` on `REGEXP_LIKE` in `CHECK` (MariaDB 10.11.16) |
| 2 | Targeted regression (14 classes: Auth, audit, JavaFX, DAO, Billing, Receipt) | `mvn.cmd -o "-Dtest=ContributionServiceTest,ContributionUiTest,ContributionDAOTest,RoleBasedAuthorizationServiceTest,AuthServiceTest,AuthenticationContractTest,SessionAuditTrailTest,AuditServiceImplTest,AppShellTest,LoginUiTest,ProductionNavigationTest,AuditLogControllerTest,ReceiptServiceTest,BillingServiceTest" "-Dsurefire.useManifestOnlyJar=false" test` | 277 | 0 | 0 | 0 | All 277 unit/UI/DAO/Auth/Audit/Billing/Receipt tests PASS |
| 3 | Independent PO harness `PoUs010AcceptanceMySqlIT` (UI -> real Service -> real DAO -> MariaDB 10.11.16, `REGEXP_LIKE` stripped in test DDL) on `po_us010_accept_test` | `mvn.cmd -o "-Dtest=PoUs010AcceptanceMySqlIT" "-Dsurefire.useManifestOnlyJar=false" test` | 1 | 3 | 0 | 0 | `AC04` PASS (RBAC, audit rollback); `AC01â€“AC03` FAILED with `SYSTEM_ERROR` because `ContributionDAO` executes MySQL 8.0 `SELECT ... FOR SHARE`, which MariaDB 10.11.16 rejects (`ERROR 1064`) |

### US-010 AC Verdict (on this host)

- **AC01**: **BLOCKED (ENV)** â€” Unit/UI (`ContributionServiceTest`, `ContributionUiTest`, `ContributionDAOTest`) pass, but live `ContributionDAO.record()` fails on MariaDB 10.11.16 (`SELECT ... FOR SHARE` syntax requires MySQL 8.0+).
- **AC02**: **BLOCKED (ENV)** â€” Idempotency/replay/conflict/lost-response retry logic verified in unit/UI tests; live DB execution blocked by `FOR SHARE` on MariaDB 10.11.16. Same-process pending retry limitation (`ContributionController.drafts` in-memory `ConcurrentHashMap`) confirmed by code inspection and `ContributionUiTest`.
- **AC03**: **BLOCKED (ENV)** â€” DTO/Service validation and no-update/no-delete boundaries verified in unit tests; live DB `NOT_FOUND`/`VALIDATION_ERROR` in `record()` blocked by `FOR SHARE` on MariaDB 10.11.16.
- **AC04**: **PASS (in `PoUs010AcceptanceMySqlIT` + unit/UI)** â€” RBAC (`ACCOUNTANT` write, `ADMIN` read-only, `RESIDENT`/`null` denied), stale session guard, and atomic rollback on injected audit failure verified.

### US-010 Recommendation
- **BLOCKED FOR MERGE ON THIS HOST**: Do **not** merge `#62 â†’ #64 â†’ #63` until `ContributionMySqlIT`, `ContributionServiceMySqlIT`, `ContributionUiMySqlIT`, and `PoUs010AcceptanceMySqlIT` are executed and passed on a real **MySQL 8.x** server (since `schema.sql`, `us010_contributions.sql`, and `ContributionDAO.java` rely on MySQL 8.0+ `REGEXP_LIKE` `CHECK` constraints and `SELECT ... FOR SHARE`).
