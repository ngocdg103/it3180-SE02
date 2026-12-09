# US-019 — Sao lưu & khôi phục dữ liệu mẫu (WBS 2.3.2.2.4, Dev-3)

Nguồn: `docs/srs/SPRINT2_RequirementsBaseline.md` US-019-S2-AC02, AC04, AC05, AC07 — **CONFIRMED** (PR #35 đã merge, main `f1a9ec2`). Phụ thuộc PR audit `feature/s2-us019-audit-backend` (bảng `audit_logs`, `SessionAuditTrail`, permission `DATA_BACKUP`/`DATA_RESTORE`).

## 1. Phạm vi

- Chỉ dữ liệu mẫu/test. 12 bảng theo thứ tự cha → con: `users, apartments, households, residents, fee_types, fee_rates, billing_periods, invoices, invoice_lines, phieu_thu, apartment_credit, audit_logs`.
- Không có credential: `users.password_hash` được thay bằng `!restored-without-credential` (không đăng nhập được). Tài khoản khôi phục phải đặt lại mật khẩu nếu cần dùng.
- Không sao lưu schema DDL: CSDL đích được tạo bằng chính các migration của repo; manifest ghi danh sách cột để kiểm tra tương thích.
- Chỉ ADMIN (`DATA_BACKUP`, `DATA_RESTORE`). Người khác/không session → `AccessDeniedException`, không ghi file, không đổi DB.
- Chỉ chạy được trong môi trường test được kiểm soát, nhờ rào chắn môi trường (mục 3a, Lead duyệt 08/12/2026). Không có backup dữ liệu production.

## 2. Định dạng bản sao lưu (một thư mục)

| File | Nội dung |
|---|---|
| `manifest.properties` | `format=bluemoon-backup-1`, `backup_id`, `created_at`, `source_database`, `tables`, `redacted=users.password_hash`; với mỗi bảng: `<bang>.columns`, `<bang>.rows`, `<bang>.sha256` |
| `<bang>.tsv` | mỗi dòng một bản ghi, sắp theo khóa chính; cột ngăn bằng TAB; `\N` = NULL; `\\`, `\t`, `\n`, `\r` được escape |

Cột sinh tự động (`con_thieu`, `head_ma_ho`, `no_cccd_key`) không được lưu: MySQL tự tính lại. Toàn bộ bảng được đọc trong một snapshot REPEATABLE READ.

## 3. Quy trình

```java
// Tài khoản riêng chỉ có SELECT, INSERT trên các CSDL test (không dùng tài khoản của ứng dụng hay root).
var config = DatabaseConfig.load().withAccount("bm_backup", backupPassword);
var service = new BackupRestoreService(new DatabaseConnection(config),
        new RoleBasedAuthorizationService(null));          // ADMIN đã đăng nhập (SessionContext)
var report = service.backup(Path.of("backup/2026-12-08"));  // thư mục trống hoặc chưa tồn tại

var target = new DatabaseConnection(config.withUrl("jdbc:mysql://host:3306/bluemoon_restore_test"));
service.restore(Path.of("backup/2026-12-08"), target);
```

### 3a. Chuẩn bị môi trường test (người quản trị môi trường test làm bằng tay, tài khoản admin DB)

1. **Cấu hình tin cậy của tiến trình**, qua biến môi trường hoặc `config/db.properties`:
   - `BLUEMOON_APP_ENV=TEST` (hoặc `app.environment`). Phải đúng giá trị `TEST`; thiếu hoặc giá trị khác đều bị từ chối.
   - `BLUEMOON_TEST_DATABASES=bluemoon_sample_test,bluemoon_restore_test` (hoặc `backup.test-databases`): danh sách chính xác các CSDL test được phép.
2. **CSDL nguồn mẫu:** tạo CSDL tên `*_test`, chạy schema + migration, nạp dữ liệu mẫu theo đúng công thức của entry đã duyệt (mục 3b). Trong **cùng một session**, `SET @manifest_id=…, @source_commit=…, @manifest_sha256=…, @confirmed_by=…;` bằng giá trị của entry đó, rồi chạy `database/test-env/mark_sample.sql`. Thiếu giá trị nào thì CHECK từ chối.
3. **CSDL đích:** `CREATE DATABASE bluemoon_restore_test CHARACTER SET utf8mb4;`, chạy theo thứ tự `database/schema.sql`, `us001_household_apartment.sql`, `us002_residents.sql`, `us005_fee_types.sql`, `us006_fee_rates.sql`, `us007_billing.sql`, `us008_receipts.sql`, `us019_audit_log.sql` (**không** chạy seed), rồi chạy `database/test-env/mark_restore_target.sql`.
4. **Tài khoản backup** (ghi `\_` để dấu `_` không thành ký tự đại diện trong GRANT):
   ```sql
   CREATE USER 'bm_backup'@'%' IDENTIFIED BY '...';
   GRANT SELECT, INSERT ON `bluemoon\_sample\_test`.* TO 'bm_backup'@'%';
   GRANT SELECT, INSERT ON `bluemoon\_restore\_test`.* TO 'bm_backup'@'%';
   ```

**Giới hạn của script đánh dấu:**
- Script nằm trong `database/test-env/`, **không** thuộc `schema.sql`, seed hay `database/migrations`, nên không tự xuất hiện trên demo/production.
- Ràng buộc CHECK của bảng marker từ chối mọi CSDL có tên không kết thúc `_test`.
- **Không** đánh dấu CSDL demo/production.

**Rào chắn (fail-closed, không có tham số bỏ qua).** Mỗi CSDL, nguồn hay đích, đều phải qua lần lượt các kiểm tra sau:
1. Môi trường ứng dụng là `TEST`.
2. Tên CSDL **thực tế** (`SELECT DATABASE()`, không lấy từ chuỗi URL):
   - nằm trong `testDatabases`;
   - kết thúc `_test`;
   - không chứa `prod`/`demo`.
3. Bảng `bluemoon_environment` có **đúng một** dòng:
   - vai trò đúng: nguồn `SAMPLE`, đích `RESTORE_TARGET`;
   - `database_name` bằng tên thực tế, nên một marker bị sao chép từ CSDL khác không hợp lệ.
4. `SHOW GRANTS` của tài khoản đang dùng:
   - chỉ có `USAGE ON *.*` và `SELECT`/`INSERT` trên CSDL nằm trong `testDatabases`;
   - không có quyền global, role hay `GRANT OPTION`.
5. Restore còn kiểm thêm: đích khác nguồn (`@@server_uuid` + tên).

**Thời điểm kiểm và ghi audit:**
- Các kiểm tra chạy **trước** khi đọc bất kỳ bảng nghiệp vụ nào, trước khi tạo file, và trước audit ý định.
- Bị từ chối thì không xuất dữ liệu và **không ghi audit**: CSDL chưa qua xác minh thì không được nhận lệnh ghi. Thông báo lỗi trả về ADMIN.

**Lưu ý:** marker là rào chắn vận hành bổ sung, **không** phải bằng chứng không thể giả mạo. Người có quyền admin DB vẫn có thể tự tạo marker; vì vậy marker luôn đi kèm các kiểm tra 1, 2 và 4.

### 3b. Provenance dữ liệu mẫu (US-019-S2-AC11, Decision S2-019-08)

**Bằng chứng đã duyệt:** file tracked `database/test-env/approved-datasets.properties` (đổi đường dẫn bằng `BLUEMOON_DATASET_REGISTRY` / `backup.dataset-registry`). Entry chỉ được thêm qua PR có Lead review. Với mỗi manifest id `<id>`, entry gồm:
- `source_commit`: commit 40 hex của schema/seed/dataset tracked dùng để dựng CSDL;
- `recipe`: các file đã chạy;
- `confirmed_by`: người xác nhận;
- `approval_ref`: link tới xác nhận đó;
- `<bảng>.sha256`: checksum mã hóa backup của từng bảng, trừ `audit_logs`.

Checksum của manifest bằng SHA-256 của mọi dòng `<id>.*` dạng `key=value
`, sắp theo key.

**Backup**, kiểm sau các rào chắn ở mục 3a, trước audit ý định, trong một snapshot chỉ đọc. Từ chối và không ghi audit khi:
1. Marker `SAMPLE` không có đủ `manifest_id`, `source_commit`, `manifest_sha256`, `confirmed_by`. Marker cũ không có các cột này cũng bị từ chối.
2. Manifest id không có trong danh sách đã duyệt, hoặc entry thiếu commit 40 hex, người xác nhận, tham chiếu phê duyệt hay checksum của bảng nào.
3. Commit, checksum manifest hoặc người xác nhận trong marker khác entry.
4. Dữ liệu thật của **từng bảng** khác checksum của entry: đã sửa, đã thêm dữ liệu khác hoặc không phải bộ đã duyệt. Đây là đối chiếu dữ liệu, không chỉ kiểm tra có giá trị.

Lúc dump, nếu bảng nào khác checksum đã duyệt thì backup FAILED. `manifest.properties` ghi `provenance.manifest_id`, `source_commit`, `manifest_sha256`, `confirmed_by`, `approval_ref`.

**Restore**: trước lần ghi đầu tiên, provenance của bản sao lưu và checksum từng bảng phải khớp đúng entry đã duyệt.

**Giới hạn:**
- Service không gọi git để kiểm commit có tồn tại. Người duyệt entry kiểm việc đó khi review PR.
- CSDL đã dùng để thao tác thử (thêm hóa đơn, thu tiền…) không còn khớp entry, nên không backup được. Cách đúng: backup ngay sau khi dựng, hoặc xin duyệt một entry mới.

### Backup
1. Kiểm quyền → rào chắn môi trường cho nguồn (`SAMPLE`) → kiểm thư mục đích trống.
2. Ghi audit `DATA_BACKUP / STARTED` (commit riêng). Không ghi được → dừng, không tạo file.
3. Đọc snapshot, ghi `.tsv` + manifest.
4. Ghi audit `SUCCESS` (số bảng, số dòng). Lỗi ở bước 3/4 → audit `FAILED` (nếu ghi được) và báo lỗi, không báo thành công.

### Restore — mọi kiểm tra trước lần ghi đầu tiên
1. Kiểm quyền; rào chắn môi trường cho nguồn (`SAMPLE`); đọc manifest đúng `format`/danh sách bảng.
2. SHA-256 và số dòng từng file khớp manifest (file bị sửa → từ chối).
3. Rào chắn môi trường cho đích (`RESTORE_TARGET`), và đích phải khác CSDL ứng dụng.
4. Schema đích: mỗi bảng có đúng tập cột như manifest.
5. CSDL đích sạch: cả 12 bảng đều rỗng.
6. Ghi audit `DATA_RESTORE / STARTED` vào CSDL ứng dụng (không ghi được → dừng).
7. Chèn toàn bộ trong **một transaction**, FK checks bật; đọc lại từng bảng từ đích, tính SHA-256 và so với manifest **trước khi commit**. Lệch/lỗi → rollback, audit `FAILED`.
8. Commit, audit `SUCCESS`. Không ghi được audit kết quả → báo lỗi (dữ liệu đích đã commit, nhật ký thiếu dòng kết quả — xem mục 5).

## 4. Bằng chứng kiểm thử

`BackupRestoreMySqlIT`: 21/21 PASS (MySQL 8.4): 14 test cũ và 7 test AC11.
- Nguồn: CSDL `*_test` có seed US-001/002, khoản thu, kỳ thu, phiếu thu, audit, và đã đánh dấu `SAMPLE`.
- Đích: `bluemoon_restore_test` đánh dấu `RESTORE_TARGET`.
- Service chạy bằng tài khoản chỉ có SELECT/INSERT; root chỉ dùng để dựng dữ liệu.
- `BackupPolicyTest`: 2/2 PASS.
- AC11: nguồn còn được đánh dấu bằng provenance của một registry tạm, ghi rõ **`SYNTHETIC_TEST_ONLY`** (không phải phê duyệt), dựng từ đúng CSDL của test.

| # (yêu cầu Lead) | Test | Kết quả kiểm |
|---|---|---|
| 1 Không có marker | `guard1SourceWithoutMarkerIsRefused`, `guard7…` (đích) | từ chối; không tạo thư mục; không có audit |
| 2 Marker sai | `guard2WrongMarkerRoleOrDatabaseIsRefused` (sai vai trò; `database_name` của CSDL khác) | từ chối |
| 3 Marker `SAMPLE` trên CSDL demo | `guard3And4…` (`bm_it_demo_test` có marker và **được liệt kê nhầm** là tin cậy) | backup và restore đều bị từ chối |
| 4 CSDL production | `guard3And4…` (`bm_it_production_test`; thêm `bm_it_unlisted_test` không nằm trong danh sách) | từ chối; CSDL đó không có bảng nào được tạo |
| 5 Môi trường không phải TEST | `guard5…` (`DEMO`, `PRODUCTION`, rỗng, `test` chữ thường) | backup và restore đều bị từ chối |
| 6 Đích không sạch | `ac07TargetWithDataIsRefusedAndLeftUnchanged` | từ chối; đích giữ nguyên |
| 7 Đích không có `RESTORE_TARGET` | `guard7…` (không có marker; marker `SAMPLE`) | từ chối; đích rỗng |
| 8 Checksum/manifest lỗi | `ac07TamperedBackupIsRefusedBeforeAnyWrite` (trước khi ghi); `guard8…` (lệch phát hiện **sau** khi insert) | từ chối, hoặc **rollback** toàn bộ kèm audit `STARTED` + `FAILED`, không có `SUCCESS` |
| 9 Không phải ADMIN | `ac02NonAdminCannotBackupOrRestore` | `AccessDeniedException` |
| 10 Hợp lệ | `ac04BackupThenRestoreIntoCleanTestDbMatchesRowsFkDataAndAudit` | PASS: số dòng/FK/tiền khớp, không còn hash, audit khớp |
| AC11 hợp lệ | `ac11BackupCarriesTheApprovedProvenanceAndRestoreAcceptsIt` | manifest có đủ 5 trường provenance và checksum khớp entry; restore PASS |
| AC11 chưa duyệt | `ac11TrackedRegistryHasNoApprovedDatasetSoBackupIsRefused` (registry tracked; registry không đọc được) | từ chối; không có audit |
| AC11 marker thiếu | `ac11MarkerWithoutProvenanceIsRefused` (marker cũ; script từ chối giá trị NULL/rỗng) | từ chối |
| AC11 marker sai | `ac11MarkerValuesMustEqualTheApprovedEntry` (id, commit, checksum manifest, người xác nhận) | từ chối |
| AC11 entry thiếu | `ac11RegistryEntryWithoutConfirmerOrApprovalReferenceIsRefused` (người xác nhận; tham chiếu phê duyệt; checksum bảng) | từ chối |
| AC11 dữ liệu khác | `ac11DataThatDiffersFromTheApprovedDatasetIsRefused` (sửa 1 cư dân; thêm 1 căn hộ) | từ chối |
| AC11 restore | `ac11RestoreOfABackupWithoutMatchingProvenanceIsRefusedBeforeAnyWrite` (thiếu id, sai người xác nhận/commit, dữ liệu khác entry) | từ chối; đích rỗng |
| Thêm | `guardAccountWithMoreThanSelectInsertIsRefused` (root); `ac07IncompatibleTargetSchemaIsRefused`; `ac07ApplicationOrNonTestDatabaseIsNeverATarget`; `ac05NoIntentAuditMeansNoBackupAndNoRestore` | từ chối |

**Kiểm chứng test bằng cách phá rào chắn (mutation):** khi tạm tắt kiểm tra `TEST` và kiểm tra marker, đúng 4 test `guard1`, `guard2`, `guard5`, `guard7` fail. Như vậy các negative test này thật sự bắt được việc thiếu rào chắn.
Với AC11, khi tạm tắt phép so marker với entry và phép so checksum dữ liệu, đúng 2 test `ac11MarkerValues…` và `ac11DataThatDiffers…` fail. Riêng test dữ liệu vẫn bị chặn ở lần kiểm thứ hai lúc dump (backup FAILED), nhưng sai thông báo mong đợi.

**Chạy lại:**
```
BLUEMOON_MYSQL_TEST=1 BLUEMOON_DB_URL=jdbc:mysql://localhost:<port>/<db>_test BLUEMOON_DB_USERNAME=root ... mvn -Pmysql-it test -Dtest=BackupRestoreMySqlIT
```
Test tự tạo và xóa `bluemoon_restore_test`, các CSDL `bm_it_*_test` và user `bm_backup_it` trên cùng server.

## 5. Còn mở / cần PO-Lead

1. Chưa có màn hình hoặc CLI cho ADMIN: WBS không có task UI backup/restore. Đề xuất: thêm nút trong màn Audit Log (Dev-2) hoặc một CLI nhỏ — cần PO quyết định.
2. Restore thành công nhưng ghi audit kết quả lỗi: dữ liệu đích (DB test riêng) đã commit, service báo lỗi; SRS không yêu cầu xóa đích. Đề xuất giữ nguyên hành vi.
3. Tên chứa `prod`/`demo` bị chặn, cộng thêm quy tắc `_test` (an toàn thêm, không mở rộng quyền).
4. Dữ liệu cá nhân trong bản sao lưu (tên, CCCD của dữ liệu mẫu) được giữ nguyên vì cần để khôi phục; thư mục sao lưu phải được bảo quản như dữ liệu gốc.
5. Toàn bộ dữ liệu được nạp vào bộ nhớ: phù hợp dữ liệu mẫu (~100 căn hộ), không dành cho dữ liệu lớn.
6. Rào chắn môi trường: phương án A đã được Lead duyệt kèm điều kiện, đã implement (mục 3a). Ai chạy script đánh dấu thì thuộc quy trình vận hành môi trường test, ngoài phạm vi code.
7. **BLOCKER AC11 (PO/Lead):** chưa có bộ dữ liệu mẫu nào được duyệt. `approved-datasets.properties` hiện không có entry, nên mọi backup thật đều bị từ chối. Test IT dùng registry tạm ghi rõ `SYNTHETIC_TEST_ONLY`, không phải phê duyệt. Cần:
   - (a) PO/Lead chốt công thức dataset: đề xuất `schema.sql` + migration + `seed.sql` + `us001_seed.sql` + `us002_seed.sql`. File `database/sample-data/*.xlsx` chưa được chuyển sang SQL và README ghi còn lỗi dữ liệu.
   - (b) Người xác nhận dựng CSDL ở một commit cụ thể, lấy checksum, rồi thêm entry qua PR có Lead review.
