# US-019 AC09 / AC11 provenance / US-004 AC12 — PO handoff

Ngày 09/12/2026. Main đã fetch: `93942d6caf267b9215233db0ac4e926b7fc298be`. PR #43 vẫn OPEN tại `09a757f830441bd6ab8ccb0487f9d0c08542cc81`. Chỉ review source/workbook; không chạy lại suite, không dựng dữ liệu BQT hoặc tự ghi nhận dataset approval. Kết quả QA trong chỉ thị được ghi là **QA reported**, không phải test do PO chạy.

## 1. AC09 — export HTML thực sự tồn tại, audit chưa có

Nguồn main: `src/main/java/com/bluemoon/controllers/NoticeController.java`, `NoticeModule.java`, `services/NoticeService.java`, `NoticeFormatter.java` và `docs/design/us-011-notice-handoff.md`.

Luồng thực: người dùng chọn một thông báo hoặc toàn kỳ → kiểm quyền DEBT_REPORT_VIEW (ADMIN/ACCOUNTANT), ngân hàng, danh sách → FileChooser → NoticeFormatter.html → worker Files.writeString UTF-8. Không có audit ý định/kết quả bao quanh ghi file. NoticeService chỉ có getNotice/getNotices, chưa có API export được audit. Không suy từ việc có UI hoặc preview thành AC09 PASS.

### Ownership xác minh từ workbook

Nguồn: `SE_02_Implementation_WBS.xlsx`, sheet `01 TASK THUC THI`:

| WBS ID | Dòng | Task | Owner giữ nguyên | Dependency gốc |
|---|---:|---|---|---|
| 1.3.1.2.1 | 57 | US-011 DAO/đọc dữ liệu | Dev-1 Nguyễn Quang Minh | 1.3.1.1.1, 1.2.3.2.1, 1.4.1.2.1 |
| 1.3.1.2.2 | 58 | US-011 UI | Dev-3 Bùi Bằng Nam | 1.3.1.1.1 |
| 1.3.1.2.3 | 59 | US-011 nghiệp vụ và ghép UI | Dev-1 Nguyễn Quang Minh | 1.3.1.2.1, 1.3.1.2.2, 1.2.3.2.3 |
| 2.3.2.2.1 | 129 | US-019 AuditLog DAO | Dev-3 Bùi Bằng Nam | 2.3.2.1.1 |
| 2.3.2.2.3 | 131 | US-019 nghiệp vụ và tích hợp | Dev-3 Bùi Bằng Nam | 2.3.2.2.1, 2.3.2.2.2 |
| 2.3.2.2.4 | 132 | Backup/Restore | Dev-3 Bùi Bằng Nam | 2.3.2.2.1 |

**Giao Dev-3 phụ trách tích hợp audit AC09 theo 2.3.2.2.3 và UI US-011 theo 1.3.1.2.2; phối hợp Dev-1 cho contract/Service export và composition US-011 theo 1.3.1.2.3.** Không chuyển Service US-011 sang Dev-3, không chuyển AC09 sang Dev-2 UI AuditLog. Dev-2 giữ 2.3.2.2.2 (UI xem/lọc log); QA Phạm Gia Kiên giữ kiểm thử, PO Đỗ Gia Ngọc nghiệm thu theo WBS.

Dependency đã có: luồng export US-011, invoice snapshot US-007, AuditService/SessionAuditTrail/DAO trên main. Gap cần code: nối side effect xuất file vào audit thực, không tạo lại export hoặc đổi kênh phát hành.

### Phạm vi code và kiểm thử giao owner

- Dev-1/3 thống nhất boundary export Service + NoticeController/NoticeModule composition; không để caller lách audit bằng đường ghi file cũ. Kiểm quyền tại boundary nghiệp vụ; giữ quyền export ADMIN/ACCOUNTANT hiện có, không nhầm quyền ADMIN xem log với quyền phát sinh audit.
- Ghi ý định STARTED bền vững sau khi chọn đích và trước ghi file; không ghi được thì không xuất. Ghi SUCCESS/FAILED sau I/O; lỗi ghi kết quả phải trả lỗi, không báo thành công giả. Không thay đổi snapshot hóa đơn, template/escape HTML hoặc logic tính phí.
- Payload audit chỉ metadata theo allowlist/redaction đã duyệt; không HTML, tên/CCCD/ngày sinh đầy đủ, thông tin ngân hàng hoặc đường dẫn máy có dữ liệu cá nhân. Chi tiết metadata kỹ thuật do Dev đề xuất theo contract, không tạo BR mới ở tài liệu bàn giao.
- Test cần có: xuất một/toàn kỳ có intent trước file và kết quả sau; audit intent lỗi không tạo/ghi đè file; I/O lỗi có FAILED; result-audit lỗi không success giả; cancel không xuất; sai quyền/thiếu session không ghi; kiểm payload không HTML/PII; UI gọi Service thật; thông báo và invoice snapshot không đổi. Unit boundary + integration audit/MySQL + UI/export targeted theo phần thay đổi; QA đúng SHA.
- **AC09: FAIL / NOT IMPLEMENTED trên baseline đọc**, theo QA và source đối chiếu; không bỏ/nới AC để đóng US-019 DONE.

## 2. Provenance #43 — chưa đủ điều kiện thêm approved entry

Đã kiểm: commit `09a757f830441bd6ab8ccb0487f9d0c08542cc81` tồn tại và có registry/Service/fixture liên quan. Đây là **code review source**, không phải approved source_commit của dataset.

| Hạng mục | Hiện trạng | Kết luận |
|---|---|---|
| Recipe fixture | BackupRestoreMySqlIT nạp schema/migrations, seed, thêm users/phí, sinh kỳ/phiếu thu qua Service; có UUID ngẫu nhiên và ID/timestamp từ DB/runtime | Có recipe test, chưa có recipe dataset bất biến được phê duyệt |
| source_commit | FIXTURE_COMMIT = 0123456789abcdef0123456789abcdef01234567 | Placeholder; không dùng làm source_commit approved |
| manifest id | SYNTHETIC-TEST-ONLY-backup-it; registry trong @TempDir | Chỉ fixture, không entry tracked được duyệt |
| confirmed_by / approval_ref | SYNTHETIC_TEST_ONLY (not an approval) / test-only:BackupRestoreMySqlIT | Không có người duyệt/tham chiếu phê duyệt dataset thật sự |
| Checksum bảng | Fixture tính từ DB của từng lượt chạy; không có bộ checksum DB ứng viên và manifest được cung cấp để PO xác minh | Chưa chốt; không lấy hash file source làm hash dữ liệu |
| Registry tracked | approved-datasets.properties chỉ có comment, không có entry | Fail-closed đúng; chưa đủ điều kiện mở PR approved entry |

Checksum nguồn đã đọc (SHA-256 của **file source**, không phải dữ liệu bảng):

- `src/test/java/com/bluemoon/services/BackupRestoreMySqlIT.java`: `c62402e16eb0e3914eef242327fffbd273694ffaa3196cb40f81cd947290a576`
- `database/test-env/approved-datasets.properties`: `18a0fa4ee23426f34072677f74620dd945dca5f979cfd74b09e7ba9d8f715cf4`
- `src/main/java/com/bluemoon/services/BackupRestoreService.java`: `88d69c02362239e94b1a01e6d0dc8776cfb602b4f25921d15e384f3bc3d824b8`

### Bàn giao Dev-3 hoàn thiện candidate dataset

1. Cung cấp recipe tracked với input hoàn toàn tổng hợp, dữ liệu/thời gian/ID ổn định; pin commit 40 hex thực chứa schema/seed/dataset đã dùng. Không copy production/demo, kể cả anonymized.
2. Dựng trong TEST cô lập và xuất manifest gồm thứ tự file, hash file nguồn, số dòng/cột và checksum backup encoding của 11 bảng dữ liệu; audit_logs không thuộc fingerprint dataset theo Service #43. Không tái dùng fake commit hoặc người duyệt fixture.
3. Kiểm lại tính tái lập trên DB sạch; kiểm checksum theo đúng algorithm #43: loại cột generated, thứ tự PK, getString/JDBC, UTF-8 TSV, escape, password_hash được thay placeholder. SHA manifest registry = SHA-256 của mọi dòng id.* key=value newline, sắp key. Không suy checksum từ tên recipe hoặc kết quả test PASS.
4. PO/Lead xem candidate cụ thể, xác nhận TEST-only, pin manifest/source commit và ghi người duyệt + ngày + approval_ref truy vết. Có thay đổi dữ liệu thì lập candidate/approval mới.
5. **Chỉ sau khi đủ bằng chứng và xác nhận dataset**, mở PR riêng bổ sung approved-datasets.properties (phụ thuộc #43 hoặc stack trên branch đó nếu chưa merge). Lead review entry trước merge; không tự thêm entry có approval_ref giả. Approval của code provenance không phải approval dataset.

**AC11:** QA reported code provenance PASS; nghiệm thu approved dataset **BLOCKED**. Chưa tạo approved entry trong nhiệm vụ này vì thiếu candidate manifest/checksum và dataset approval. Không chạy backup/restore hoặc đánh dấu SAMPLE để vượt gate.

## 3. US-004 AC12 — bằng chứng BQT thật chưa có

**PARTIAL / BLOCKED đối với nghiệm thu dữ liệu thật**: tests SYNTHETIC_TEST_ONLY chỉ chứng minh code path trong TEST. Không có register/evidence hash/verifier BQT thật được cung cấp hoặc xác minh trong nhiệm vụ này. Không tự tạo chứng nhận hay nâng synthetic thành VERIFIED_BQT; không backfill dữ liệu thật hoặc mở gate lập kỳ bằng chứng giả.

Theo dõi phạm vi nghiệm thu với giảng viên: PO/Lead cần chốt có chấp nhận demo synthetic với giới hạn được công bố hay yêu cầu dữ liệu BQT thực được phép sử dụng; ghi biên bản phạm vi trước buổi nghiệm thu. Đây là câu hỏi PENDING, không là waiver đã duyệt hoặc AC12 PASS.

US-016 và thời hạn retention cụ thể vẫn PENDING. Giữ nguyên SRS/AC và WBS ownership. Không tuyên bố US-019 DONE.
