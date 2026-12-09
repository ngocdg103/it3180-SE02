# US-019-S2-AC11 — dataset CANDIDATE `SAMPLE-TESTONLY-0900c5a` (chưa phê duyệt)

> **SAMPLE / SYNTHETIC, TEST ONLY.** Không phải dữ liệu BQT, không phải chứng nhận BQT, không phải approved entry.
> `database/test-env/approved-datasets.properties` **không đổi**. Không có `confirmed_by` / `approval_ref`: chỉ PO/Lead điền sau khi tự xác minh.

Ngày 09/12/2026, Dev-3. Checksum tính theo đúng thuật toán #43 tại `09a757f` (`BackupRestoreService.checksum`):
- bỏ cột generated;
- sắp theo PK;
- đọc bằng `getString`;
- TSV UTF-8 có escape;
- `users.password_hash` thay bằng placeholder.

Candidate v1 `SAMPLE-TRACKED-SEED-93942d6` đã **bị thay thế** (mục 5).

## 1. Recipe v2

- **source_commit:** `0900c5a52fb71b0ade9da4637719ff20b7422212`. Commit này trên nhánh PR #54 chứa mọi file dưới đây. Các file `database/` lấy từ main có byte giống `93942d6`.
- **MySQL:** 8.4.13 (image `mysql:8.4`).
  - Server dùng `utf8mb4` / `utf8mb4_0900_ai_ci` và `innodb_autoinc_lock_mode=2`.
  - Dựng trong một session, trên DB rỗng.
- **Lệnh:**
  1. `MYSQL="<mysql client + credentials>" database/test-env/build_sample_candidate.sh 0900c5a52fb71b0ade9da4637719ff20b7422212 <ten>_test`
  2. Chạy `DatasetCandidateTool` (src/test, chạy tay) với `BLUEMOON_DB_*` trỏ vào DB vừa dựng. Tham số: manifest id.
- **Thứ tự file:** theo `docs/user-guide/developer-setup.md`, có 2 khác biệt:
  - `seed.sql` được thay bằng các user TEST-only không đăng nhập được (mục 4).
  - Thêm 2 migration mà tài liệu đó chưa liệt kê (`us003`, `us019`).

| # | File (đọc bằng `git show <commit>:<path>`) | SHA-256 nội dung | git blob |
|---:|---|---|---|
| 1 | `database/schema.sql` | `e4062662c19a88ba89c198ffa2c9c21df87970ed4b4b24fa4d895513a6159917` | `e6873bd0` |
| 2 | `database/test-env/sample_users_test_only.sql` | `a97c48dfb9384ee0bc08f68bd454efce89fae9f725a4cd960ad0672b6abc1dc5` | `202b379a` |
| 3 | `database/migrations/us001_household_apartment.sql` | `76a1debcdd0565a7eafbd17c3825352f785b8649ddfa6a4b133aee5d5f6bf12f` | `0171354e` |
| 4 | `database/migrations/us001_seed.sql` | `f0c64eaed90f98fc08243aa30c5e42906812645d8ef02c7a66d0e2723ed08dcd` | `db380bfa` |
| 5 | `database/migrations/us002_residents.sql` | `dd8330c20fb01782825264128e319c05408ada02cf2b453454feaa402456e44f` | `3593a689` |
| 6 | `database/migrations/us002_seed.sql` | `da78ea6ff763f188ddd666661a947a1545e23c3b0d841a7ae1543da6828f8a7a` | `44f5ee50` |
| 7 | `database/migrations/us005_fee_types.sql` | `4c609d7a9a40cf2802e01d3983cb53cac0660ccbb2bd0671cfb910d43b9f7ceb` | `87954eaf` |
| 8 | `database/migrations/us006_fee_rates.sql` | `8ed32e5ea279db17aa88df42b81ba3fe4bee53beb640db058d209d438c5178cc` | `79936aea` |
| 9 | `database/migrations/us007_billing.sql` | `8b1a44b07eb7ce8d4cdc4a9e435be443bed24e82acbeaa65241dcfa4c1e7a279` | `b9bc0421` |
| 10 | `database/migrations/us008_receipts.sql` | `1ba127451c7ce991abf500012385e686e4ec34c1fbce0a55e828015058ccc12f` | `f5338094` |
| 11 | `database/migrations/us003_resident_version.sql` | `a4c307a74319afb331f0b3ae67559a287ee3c42c90adb72e2096ca4fcc91b982` | `1fb7cac9` |
| 12 | `database/migrations/us019_audit_log.sql` | `c35c5b546b7378a4dd849eb17490226fe350e8e947ee3b9bb1f45cd6e4e931be` | `9c4f54f2` |

SHA-256 tính trên byte đã commit (LF). Bản working tree Windows (`core.autocrlf=true`, CRLF) cho hash khác, nên không dùng bản đó.

## 2. Checksum dữ liệu

Có 11 bảng dataset. `audit_logs` không thuộc fingerprint.

| Bảng | Dòng | Cột lưu | SHA-256 (backup encoding #43) |
|---|---:|---:|---|
| users | 3 | 8 | `73e750e7c4bc660b95f07efea5cdec369c22306a1991658388458f0106d507b9` |
| apartments | 6 | 4 | `5e4b565891654f0cc693af0b0d5b40766ae08401b99a09f8a8973d856d4a9a16` |
| households | 6 | 3 | `b084b46454628a93ca08131bbd6c8b778b3a2bd46bcc356edb4e3e353f3cbff1` |
| residents | 5 | 9 | `b96beeca53e5868fe2b9e8033fa91d83a9a2eadb0d762297aff604b2a45eed55` |
| fee_types, fee_rates, billing_periods, invoices, invoice_lines, phieu_thu, apartment_credit | 0 | 6/5/8/11/8/10/2 | `e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855` (rỗng) |

**Tái lập:** 2 lượt dựng độc lập cho kết quả giống hệt (log file và 11 checksum, `diff` rỗng):
- Lượt 1: container `bluemoon-db`, DB `ds_v2a_test`. DB này được giữ lại để PO/Lead kiểm.
- Lượt 2: một container `mysql:8.4` mới hoàn toàn (server khác, volume mới), DB `ds_v2b_test`. Container đã xóa sau khi so.

So với v1, chỉ checksum `users` đổi. 10 bảng còn lại giữ nguyên.

## 3. Manifest candidate (để PO/Lead xem; KHÔNG phải approved entry)

```properties
# CANDIDATE ONLY - SAMPLE/SYNTHETIC - NOT APPROVED. Do not copy into approved-datasets.properties
# until PO/Lead rebuild, verify and fill confirmed_by/approval_ref in a separate Lead-reviewed PR.
SAMPLE-TESTONLY-0900c5a.source_commit=0900c5a52fb71b0ade9da4637719ff20b7422212
SAMPLE-TESTONLY-0900c5a.recipe=database/schema.sql,database/test-env/sample_users_test_only.sql,database/migrations/us001_household_apartment.sql,database/migrations/us001_seed.sql,database/migrations/us002_residents.sql,database/migrations/us002_seed.sql,database/migrations/us005_fee_types.sql,database/migrations/us006_fee_rates.sql,database/migrations/us007_billing.sql,database/migrations/us008_receipts.sql,database/migrations/us003_resident_version.sql,database/migrations/us019_audit_log.sql
SAMPLE-TESTONLY-0900c5a.users.sha256=73e750e7c4bc660b95f07efea5cdec369c22306a1991658388458f0106d507b9
SAMPLE-TESTONLY-0900c5a.apartments.sha256=5e4b565891654f0cc693af0b0d5b40766ae08401b99a09f8a8973d856d4a9a16
SAMPLE-TESTONLY-0900c5a.households.sha256=b084b46454628a93ca08131bbd6c8b778b3a2bd46bcc356edb4e3e353f3cbff1
SAMPLE-TESTONLY-0900c5a.residents.sha256=b96beeca53e5868fe2b9e8033fa91d83a9a2eadb0d762297aff604b2a45eed55
SAMPLE-TESTONLY-0900c5a.fee_types.sha256=e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855
SAMPLE-TESTONLY-0900c5a.fee_rates.sha256=e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855
SAMPLE-TESTONLY-0900c5a.billing_periods.sha256=e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855
SAMPLE-TESTONLY-0900c5a.invoices.sha256=e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855
SAMPLE-TESTONLY-0900c5a.invoice_lines.sha256=e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855
SAMPLE-TESTONLY-0900c5a.phieu_thu.sha256=e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855
SAMPLE-TESTONLY-0900c5a.apartment_credit.sha256=e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855
# confirmed_by / approval_ref: PENDING PO/Lead. Not filled by Dev-3.
```

`manifest_sha256` là SHA-256 của các dòng `<id>.*` sắp theo key. Giá trị này **chưa tính được**: nó gồm `confirmed_by` và `approval_ref`, mà hai giá trị đó chỉ có sau khi PO/Lead duyệt.

## 4. Credentials: vì sao bỏ `seed.sql`

- **Phụ thuộc credential demo:** `database/seed.sql` nạp `admin`/`accountant`/`resident` với bcrypt hash của mật khẩu demo **công khai trong README**.
  - Đã thử trên DB dựng theo v1: đăng nhập bằng `AuthService` thật với `admin` + mật khẩu README → **SUCCESS**.
  - Checksum backup không thấy hash (placeholder). Vì vậy checksum không chứng minh được DB *không* chứa credential demo.
- **Recipe TEST-only:** dùng `database/test-env/sample_users_test_only.sql`.
  - id cố định 1-3, tên tổng hợp không dấu.
  - `password_hash='!test-only-no-login'`, không phải bcrypt.
  - `trang_thai='LOCKED'`, `locked_until=NULL` (khóa quản trị).
  - `AuthService` trả `ACCOUNT_LOCKED` trước khi kiểm mật khẩu. Hành vi này đã có test: `AuthServiceTest.administrativeLockWithoutDeadlineDoesNotAutoUnlock`. Nếu bị mở khóa thì hash sai cho `SYSTEM_ERROR` (`invalidStoredHashIsSystemError…`).
  - Đã thử trên DB v2: `sampleadmin`/`sampleaccountant`/`sampleresident` → `ACCOUNT_LOCKED`; `admin` + mật khẩu README → `INVALID_CREDENTIALS`. Checksum v2 không đổi sau các lần thử.
- **Ngoài phạm vi:** `seed.sql` và README (dev/demo) giữ nguyên. Các IT đang dùng `seed.sql` (`AuthMySqlIT`, `BackupRestoreMySqlIT` fixture) không đổi.
- **Lưu ý:** DB dựng từ v2 không có tài khoản đăng nhập được. Backup/restore (AC10) chạy như thao tác quản trị có kiểm soát với session ADMIN của harness, không qua đăng nhập trên DB mẫu.

## 5. Bước không tái lập / điều kiện bắt buộc (đã thử thực tế)

| # | Tình huống | Kết quả thử | Quy tắc |
|---|---|---|---|
| R1 | Client mysql không dùng utf8mb4 (`--default-character-set=latin1`) | `residents` checksum khác (`923ef975…`): tên tiếng Việt bị lưu sai. `us001_seed`/`us002_seed` không có `SET NAMES`. | Luôn dùng `--default-character-set=utf8mb4`; script đã cố định. |
| R2 | Chạy lại seed sau khi dựng | Không nhân đôi dòng. Nhưng `ON DUPLICATE KEY UPDATE` kích hoạt trigger `trg_residents_version` → `version` 0→1, checksum `residents` khác (`ea5cc916…`). Riêng `sample_users_test_only.sql` chạy lại sẽ lỗi duplicate key. | Chỉ dựng trên DB rỗng, mỗi file chạy một lần. Script từ chối DB đã tồn tại. |
| R3 | `SOURCE` từ working tree Windows | Byte file khác bản commit (CRLF) → hash file không khớp manifest. | Đọc bằng `git show <commit>:<path>`. |
| R4 | `id` AUTO_INCREMENT (`residents`) | Chỉ ổn định khi DB rỗng, một session, không chèn song song. `users` dùng id cố định. | Như R2. |
| R5 | Dữ liệu sinh qua Service (kỳ thu, hóa đơn, phiếu thu như `BackupRestoreMySqlIT`) | `created_at`, UUID và ràng buộc kỳ = tháng hiện tại → khác mỗi lượt. | **Không** đưa vào candidate. |
| R6 | `database/sample-data/bluemoon_sample_100_apartments.xlsx` | Chưa có SQL. README ghi lỗi dữ liệu. Diện tích lấy từ nguồn CC BY-NC 4.0. | Không dùng. |
| R7 | Login thử trên DB đã dựng | Login thành công/thất bại có thể cập nhật `so_lan_sai`/trạng thái → đổi checksum `users`. Với v2 không đổi vì tài khoản khóa trả về trước khi ghi. | Không dùng DB candidate để thử đăng nhập trước khi đo checksum. |

**Candidate v1 (`SAMPLE-TRACKED-SEED-93942d6`, đã thay thế):**
- Khác v2 ở bước 2: v1 dùng `seed.sql`, có credential demo.
- Checksum `users` của v1 là `71c4f26e…`; 10 bảng còn lại trùng v2.
- DB `ds_build1_test` đã xóa vì bị thay thế; dựng lại được bằng script.

## 6. Đề xuất sửa tài liệu (owner khác: chờ ACK, chưa sửa)

- `docs/user-guide/developer-setup.md`: commit gần nhất `647917b` của PO Đỗ Gia Ngọc; gốc của Dev-1.
- `README.md`: cùng danh sách bước, cùng owner.

Dev-3 **không sửa** hai tài liệu này. Đề xuất diff:

```diff
--- a/docs/user-guide/developer-setup.md
+++ b/docs/user-guide/developer-setup.md
@@ -33,4 +33,6 @@
    SOURCE database/migrations/us006_fee_rates.sql;
    SOURCE database/migrations/us007_billing.sql;
    SOURCE database/migrations/us008_receipts.sql;
+   SOURCE database/migrations/us003_resident_version.sql;  -- sau us002_residents; version + trigger cho US-003/US-004
+   SOURCE database/migrations/us019_audit_log.sql;         -- bảng audit_logs (US-019)
    ```
--- a/README.md
+++ b/README.md
@@ -128,3 +128,5 @@
 9. `SOURCE database/migrations/us007_billing.sql;`
 10. `SOURCE database/migrations/us008_receipts.sql;`
+11. `SOURCE database/migrations/us003_resident_version.sql;`
+12. `SOURCE database/migrations/us019_audit_log.sql;`
```

Vì sao cần sửa:
- Thiếu `us003` thì ghi nhân khẩu (US-003/US-004) lỗi do thiếu cột `version`.
- Thiếu `us019` thì mọi thao tác ghi có audit lỗi và rollback, vì không có `audit_logs`.

Thứ tự được chọn là thêm hai file vào cuối, để không đổi các bước sẵn có.

## 7. Quyết định của Lead (09/12/2026) và giới hạn sử dụng

Lead chấp thuận về **định hướng**. Đây không phải merge approval, không phải registry approval, không phải nghiệm thu US-019.

1. Dùng 3 user TEST-only (LOCKED, không đăng nhập được, mục 4) thay `seed.sql`.
2. Bảy bảng tài chính rỗng (`fee_types`, `fee_rates`, `billing_periods`, `invoices`, `invoice_lines`, `phieu_thu`, `apartment_credit`) được chấp nhận **chỉ cho kiểm chứng provenance AC11**.

**Giới hạn:** dataset này chỉ chứng minh fingerprint/provenance của một DB TEST tối thiểu. **Không** chứng minh:
- đủ dữ liệu nghiệp vụ;
- restore có hóa đơn/phiếu thu (AC04);
- dữ liệu BQT thật.

Không dùng cho demo đăng nhập, vì không có tài khoản đăng nhập được. Cần thêm dữ liệu tài chính thì lập candidate mới.

Còn mở: ACK của owner cho đề xuất sửa tài liệu ở mục 6.

## 8. Quy trình duyệt (theo handoff PR #51 mục 2)

#43 đã merge vào main (`396b648`). PR registry approval mở **riêng, từ main**.

`source_commit` `0900c5a` chỉ nằm trên nhánh #54. 11/12 file recipe trên main có byte giống hệt; chỉ `database/test-env/sample_users_test_only.sql` chưa có trên main. Để `git show 0900c5a:<path>` dùng được từ main, #54 phải merge bằng **merge commit**, không squash/rebase. Nếu Lead chọn cách khác, cần candidate mới với `source_commit` trên main.

Các bước:
1. PO/Lead tự dựng lại `SAMPLE-TESTONLY-0900c5a` bằng script ở đúng `source_commit`, rồi chạy `DatasetCandidateTool`.
2. So 12 SHA-256 nguồn (mục 1) và 11 checksum (mục 2); xác nhận 3 user LOCKED, không đăng nhập được.
3. PR riêng từ main: thêm entry mục 3 vào `approved-datasets.properties`, có `confirmed_by` và `approval_ref` thật, rồi tính `manifest_sha256`. Lead review trước khi merge.

Bằng chứng hiện có:
- Dev-3, 2 lượt v2 (mục 2), cộng lượt thứ 3 ngày 09/12 (`ds_v2c_test`, MySQL 8.4.13): 11/11 checksum khớp. Đăng nhập: 3 user `ACCOUNT_LOCKED`; `admin`/`accountant`/`resident` với mật khẩu README → `INVALID_CREDENTIALS`. Checksum không đổi sau các lần thử.
- PO PR #57: xác minh **v1** `SAMPLE-TRACKED-SEED-93942d6` (head `9c43c09`), 2 lượt khớp 12/12 nguồn và 11/11 bảng. 10 bảng ngoài `users` trùng checksum v2. **`users` v2 (`73e750e7…`) và file `sample_users_test_only.sql` chưa có kiểm chứng độc lập của PO.**

Dev-3 không tạo entry, người duyệt hay `approval_ref`. Nếu đổi dữ liệu hoặc recipe thì phải lập candidate mới.
