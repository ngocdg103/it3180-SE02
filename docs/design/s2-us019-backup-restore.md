# US-019 — Sao lưu & khôi phục dữ liệu mẫu (WBS 2.3.2.2.4, Dev-3)

Nguồn: `docs/srs/SPRINT2_RequirementsBaseline.md` US-019-S2-AC02, AC04, AC05, AC07 — **CONFIRMED** (PR #35 đã merge, main `f1a9ec2`). Phụ thuộc PR audit `feature/s2-us019-audit-backend` (bảng `audit_logs`, `SessionAuditTrail`, permission `DATA_BACKUP`/`DATA_RESTORE`).

## 1. Phạm vi

- Chỉ dữ liệu mẫu/test. 12 bảng theo thứ tự cha → con: `users, apartments, households, residents, fee_types, fee_rates, billing_periods, invoices, invoice_lines, phieu_thu, apartment_credit, audit_logs`.
- Không có credential: `users.password_hash` được thay bằng `!restored-without-credential` (không đăng nhập được). Tài khoản khôi phục phải đặt lại mật khẩu nếu cần dùng.
- Không sao lưu schema DDL: CSDL đích được tạo bằng chính các migration của repo; manifest ghi danh sách cột để kiểm tra tương thích.
- Chỉ ADMIN (`DATA_BACKUP`, `DATA_RESTORE`). Người khác/không session → `AccessDeniedException`, không ghi file, không đổi DB.

## 2. Định dạng bản sao lưu (một thư mục)

| File | Nội dung |
|---|---|
| `manifest.properties` | `format=bluemoon-backup-1`, `backup_id`, `created_at`, `source_database`, `tables`, `redacted=users.password_hash`; với mỗi bảng: `<bang>.columns`, `<bang>.rows`, `<bang>.sha256` |
| `<bang>.tsv` | mỗi dòng một bản ghi, sắp theo khóa chính; cột ngăn bằng TAB; `\N` = NULL; `\\`, `\t`, `\n`, `\r` được escape |

Cột sinh tự động (`con_thieu`, `head_ma_ho`, `no_cccd_key`) không được lưu: MySQL tự tính lại. Toàn bộ bảng được đọc trong một snapshot REPEATABLE READ.

## 3. Quy trình

```java
var service = new BackupRestoreService(new DatabaseConnection(DatabaseConfig.load()),
        new RoleBasedAuthorizationService(null));          // ADMIN đã đăng nhập (SessionContext)
var report = service.backup(Path.of("backup/2026-12-08"));  // thư mục trống hoặc chưa tồn tại

var target = new DatabaseConnection(DatabaseConfig.load().withUrl("jdbc:mysql://host:3306/bluemoon_restore_test"));
service.restore(Path.of("backup/2026-12-08"), target);
```

Chuẩn bị CSDL đích: `CREATE DATABASE bluemoon_restore_test CHARACTER SET utf8mb4;` rồi chạy theo thứ tự `database/schema.sql`, `us001_household_apartment.sql`, `us002_residents.sql`, `us005_fee_types.sql`, `us006_fee_rates.sql`, `us007_billing.sql`, `us008_receipts.sql`, `us019_audit_log.sql` — **không** chạy file seed.

### Backup
1. Kiểm quyền → kiểm thư mục đích trống.
2. Ghi audit `DATA_BACKUP / STARTED` (commit riêng). Không ghi được → dừng, không tạo file.
3. Đọc snapshot, ghi `.tsv` + manifest.
4. Ghi audit `SUCCESS` (số bảng, số dòng). Lỗi ở bước 3/4 → audit `FAILED` (nếu ghi được) và báo lỗi, không báo thành công.

### Restore — mọi kiểm tra trước lần ghi đầu tiên
1. Kiểm quyền; đọc manifest đúng `format`/danh sách bảng.
2. SHA-256 và số dòng từng file khớp manifest (file bị sửa → từ chối).
3. CSDL đích: tên kết thúc `_test`, khác CSDL ứng dụng, không chứa `prod`/`demo`.
4. Schema đích: mỗi bảng có đúng tập cột như manifest.
5. CSDL đích sạch: cả 12 bảng đều rỗng.
6. Ghi audit `DATA_RESTORE / STARTED` vào CSDL ứng dụng (không ghi được → dừng).
7. Chèn toàn bộ trong **một transaction**, FK checks bật; đọc lại từng bảng từ đích, tính SHA-256 và so với manifest **trước khi commit**. Lệch/lỗi → rollback, audit `FAILED`.
8. Commit, audit `SUCCESS`. Không ghi được audit kết quả → báo lỗi (dữ liệu đích đã commit, nhật ký thiếu dòng kết quả — xem mục 5).

## 4. Bằng chứng kiểm thử

`BackupRestoreMySqlIT` (MySQL 8.4, nguồn `*_test` có seed US-001/002, khoản thu, kỳ thu, phiếu thu, audit):

| Test | AC |
|---|---|
| backup → restore vào `bluemoon_restore_test` sạch: số dòng 12 bảng khớp, không orphan FK, tổng tiền hóa đơn khớp, không còn hash `$2a$` trong file và DB đích, `audit_logs` khôi phục, audit STARTED/SUCCESS trong DB ứng dụng | AC04, AC05 |
| restore lần 2 vào DB đã có dữ liệu bị từ chối, đích giữ nguyên | AC07 |
| file `.tsv` bị sửa → từ chối checksum, đích rỗng, không có audit restore | AC07 |
| schema đích khác (thêm cột) → từ chối | AC07 |
| đích = CSDL ứng dụng hoặc `mysql` → từ chối, dữ liệu nguồn không đổi | AC07 |
| ACCOUNTANT / không session → `AccessDeniedException` | AC02 |
| không ghi được audit ý định → không tạo bản sao lưu, không restore | AC05 |

Chạy lại: `BLUEMOON_MYSQL_TEST=1 BLUEMOON_DB_URL=jdbc:mysql://localhost:33062/<db>_test ... mvn -Pmysql-it test -Dtest=BackupRestoreMySqlIT`. Test tự tạo/xóa `bluemoon_restore_test` trên cùng server.

## 5. Còn mở / cần PO-Lead

1. Chưa có màn hình hoặc CLI cho ADMIN: WBS không có task UI backup/restore. Đề xuất: thêm nút trong màn Audit Log (Dev-2) hoặc một CLI nhỏ — cần PO quyết định.
2. Restore thành công nhưng ghi audit kết quả lỗi: dữ liệu đích (DB test riêng) đã commit, service báo lỗi; SRS không yêu cầu xóa đích. Đề xuất giữ nguyên hành vi.
3. Tên đích chứa `prod`/`demo` bị chặn ngoài quy tắc `_test` (an toàn thêm, không mở rộng quyền).
4. Dữ liệu cá nhân trong bản sao lưu (tên, CCCD của dữ liệu mẫu) được giữ nguyên vì cần để khôi phục; thư mục sao lưu phải được bảo quản như dữ liệu gốc.
5. Toàn bộ dữ liệu được nạp vào bộ nhớ: phù hợp dữ liệu mẫu (~100 căn hộ), không dành cho dữ liệu lớn.
6. BR "backup chỉ dữ liệu mẫu" chưa có rào chắn bằng code. Lead yêu cầu rào chắn fail-closed (review 08/12/2026). Phương án ở mục 6 đang **chờ PO/Lead chọn**, chưa viết quy tắc kiểm tra.

## 6. Rào chắn môi trường — PROPOSED, chờ PO/Lead xác nhận

Yêu cầu từ Lead:
- Không cho restore vào production/demo.
- Không cho backup từ nguồn bị SRS cấm.
- Không dựa duy nhất vào tên `_test`.
- Không có cờ hay tham số nào để bỏ qua giới hạn.
- Có negative test chứng minh thao tác bị từ chối trước khi đọc hoặc ghi dữ liệu.

**A (khuyến nghị): dấu môi trường nằm trong chính CSDL, mặc định từ chối.**

- **Bảng dấu:** `bluemoon_environment(id TINYINT PK = 1, kind ENUM('SAMPLE','RESTORE_TARGET'), dataset VARCHAR(60), marked_at DATETIME)`.
  - Bảng này **không** nằm trong `schema.sql`, migration hay seed.
  - Chỉ tạo bằng script riêng (`database/sample-data/mark_sample.sql`, `mark_restore_target.sql`), do người chuẩn bị CSDL mẫu hoặc CSDL test chạy tay.
  - CSDL production/demo không có dấu, nên mọi thao tác trên chúng bị từ chối.
- **Backup**, theo thứ tự:
  1. Kiểm quyền.
  2. Kiểm dấu nguồn phải là `SAMPLE`. Thiếu bảng, thiếu dòng, giá trị khác hay lỗi đọc đều bị từ chối.
  3. Kiểm thư mục đích.
  4. Ghi audit ý định.
  5. Đọc dữ liệu.

  Bị từ chối ở bước 2 thì chưa đọc bảng nghiệp vụ nào và chưa tạo file.
- **Restore:**
  - Giữ các kiểm tra hiện có: tên `_test`, khác CSDL ứng dụng, 12 bảng rỗng, manifest/checksum/schema.
  - Thêm: đích phải có dấu `RESTORE_TARGET`.
  - Bảng dấu không thuộc 12 bảng, nên không được sao lưu/khôi phục và không ảnh hưởng kiểm tra "sạch".
- **Không có cách bỏ qua:** không có tham số, biến môi trường hay cờ `--force`. Muốn đổi chính sách phải sửa code qua PR.
- **Negative test (MySQL IT):**
  - Backup bị từ chối khi nguồn không có dấu, có dấu `RESTORE_TARGET`, hoặc bảng dấu rỗng. Kiểm thêm: không tạo thư mục, không có audit `STARTED`.
  - Restore bị từ chối khi đích `_test` sạch nhưng không có dấu, hoặc có dấu `SAMPLE`. Kiểm thêm: đích vẫn rỗng, không có audit restore.
- **Giới hạn:** người có quyền ghi CSDL production vẫn có thể tự chèn dấu. Đó là hành vi cố ý ở tầng DB, không phải một cờ của ứng dụng; quy trình vận hành cần cấm việc này.

**B: allowlist URL trong config hoặc biến môi trường.** Không khuyến nghị: chỉ cần sửa config là bỏ qua được, tương đương `--force`.

**C: nhận diện theo nội dung**, ví dụ mọi CCCD đều dạng giả `999…` như bộ #34. Không khuyến nghị làm điều kiện duy nhất: seed hiện có dùng CCCD `001…`, và dữ liệu demo thay đổi trong lúc dùng.

**Cần PO/Lead quyết định:**
1. Chọn phương án A, B hay C.
2. CSDL demo đã nạp bộ mẫu #34 có được đánh dấu `SAMPLE` để backup không? SRS cấm restore vào demo nhưng không nói rõ về backup từ demo. Đề xuất mặc định: không đánh dấu demo; chỉ backup từ CSDL mẫu riêng.
3. Ai được chạy script đánh dấu.

Sau khi có quyết định, tôi sẽ implement và thêm negative test, rồi mới chuyển #43 sang Ready.
