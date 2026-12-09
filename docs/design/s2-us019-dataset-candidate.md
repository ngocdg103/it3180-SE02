# US-019-S2-AC11 — dataset CANDIDATE `SAMPLE-TRACKED-SEED-93942d6` (chưa phê duyệt)

> **SAMPLE / SYNTHETIC, TEST ONLY.** Không phải dữ liệu BQT, không phải chứng nhận BQT, không phải approved entry.
> `database/test-env/approved-datasets.properties` **không đổi**. Không có `confirmed_by` / `approval_ref`: chỉ PO/Lead điền sau khi tự xác minh.

Ngày 09/12/2026, Dev-3. Checksum theo đúng thuật toán #43 tại `09a757f` (`BackupRestoreService.checksum`: bỏ cột generated, sắp theo PK, `getString`, TSV UTF-8 có escape, `users.password_hash` thay bằng placeholder).

## 1. Recipe

- **source_commit:** `93942d6caf267b9215233db0ac4e926b7fc298be` (`origin/main`, chứa đủ mọi file dưới đây; `database/` ở #43 `09a757f` chỉ thêm `test-env/*`).
- **MySQL:** 8.4.13 (image `mysql:8.4`), server `utf8mb4` / `utf8mb4_0900_ai_ci`, `innodb_autoinc_lock_mode=2`, một session, DB rỗng.
- **Lệnh:** `MYSQL="<mysql client + credentials>" database/test-env/build_sample_candidate.sh 93942d6caf267b9215233db0ac4e926b7fc298be <ten>_test`, sau đó `DatasetCandidateTool` (src/test, chạy tay) với `BLUEMOON_DB_*` trỏ vào DB vừa dựng.
- **Thứ tự** (= `docs/user-guide/developer-setup.md` + 2 migration tài liệu đó chưa liệt kê):

| # | File (đọc bằng `git show <commit>:<path>`) | SHA-256 nội dung | git blob |
|---:|---|---|---|
| 1 | `database/schema.sql` | `e4062662c19a88ba89c198ffa2c9c21df87970ed4b4b24fa4d895513a6159917` | `e6873bd0` |
| 2 | `database/seed.sql` | `0862eea8a8a42c1ad6d6826b2d5ef712d241ec95cd8f6d4349f22faeb3ff8c8c` | `f6894a8d` |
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

SHA-256 tính trên byte đã commit (LF). Bản working tree Windows (`core.autocrlf=true`, CRLF) cho hash khác: không dùng.

## 2. Checksum dữ liệu (11 bảng dataset; `audit_logs` không thuộc fingerprint)

| Bảng | Dòng | Cột lưu | SHA-256 (backup encoding #43) |
|---|---:|---:|---|
| users | 3 | 8 | `71c4f26e38b6a825d9ce34f6ad13bc5a2bed7265930af3e8f71bd02cd294c64b` |
| apartments | 6 | 4 | `5e4b565891654f0cc693af0b0d5b40766ae08401b99a09f8a8973d856d4a9a16` |
| households | 6 | 3 | `b084b46454628a93ca08131bbd6c8b778b3a2bd46bcc356edb4e3e353f3cbff1` |
| residents | 5 | 9 | `b96beeca53e5868fe2b9e8033fa91d83a9a2eadb0d762297aff604b2a45eed55` |
| fee_types, fee_rates, billing_periods, invoices, invoice_lines, phieu_thu, apartment_credit | 0 | 6/5/8/11/8/10/2 | `e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855` (rỗng) |

**Tái lập:** 2 lượt độc lập cho kết quả giống hệt (log file + 11 checksum, `diff` rỗng):
- Lượt 1: container `bluemoon-db` (MySQL 8.4.13), DB `ds_build1_test` (vẫn giữ để PO/Lead kiểm).
- Lượt 2: container mới tinh `mysql:8.4` (server khác, volume mới), DB `ds_build2_test`; container đã xóa sau khi so.

## 3. Manifest candidate (để PO/Lead xem; KHÔNG phải approved entry)

```properties
# CANDIDATE ONLY - SAMPLE/SYNTHETIC - NOT APPROVED. Do not copy into approved-datasets.properties
# until PO/Lead rebuild, verify and fill confirmed_by/approval_ref in a separate Lead-reviewed PR.
SAMPLE-TRACKED-SEED-93942d6.source_commit=93942d6caf267b9215233db0ac4e926b7fc298be
SAMPLE-TRACKED-SEED-93942d6.recipe=database/schema.sql,database/seed.sql,database/migrations/us001_household_apartment.sql,database/migrations/us001_seed.sql,database/migrations/us002_residents.sql,database/migrations/us002_seed.sql,database/migrations/us005_fee_types.sql,database/migrations/us006_fee_rates.sql,database/migrations/us007_billing.sql,database/migrations/us008_receipts.sql,database/migrations/us003_resident_version.sql,database/migrations/us019_audit_log.sql
SAMPLE-TRACKED-SEED-93942d6.users.sha256=71c4f26e38b6a825d9ce34f6ad13bc5a2bed7265930af3e8f71bd02cd294c64b
SAMPLE-TRACKED-SEED-93942d6.apartments.sha256=5e4b565891654f0cc693af0b0d5b40766ae08401b99a09f8a8973d856d4a9a16
SAMPLE-TRACKED-SEED-93942d6.households.sha256=b084b46454628a93ca08131bbd6c8b778b3a2bd46bcc356edb4e3e353f3cbff1
SAMPLE-TRACKED-SEED-93942d6.residents.sha256=b96beeca53e5868fe2b9e8033fa91d83a9a2eadb0d762297aff604b2a45eed55
SAMPLE-TRACKED-SEED-93942d6.fee_types.sha256=e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855
SAMPLE-TRACKED-SEED-93942d6.fee_rates.sha256=e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855
SAMPLE-TRACKED-SEED-93942d6.billing_periods.sha256=e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855
SAMPLE-TRACKED-SEED-93942d6.invoices.sha256=e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855
SAMPLE-TRACKED-SEED-93942d6.invoice_lines.sha256=e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855
SAMPLE-TRACKED-SEED-93942d6.phieu_thu.sha256=e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855
SAMPLE-TRACKED-SEED-93942d6.apartment_credit.sha256=e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855
# confirmed_by / approval_ref: PENDING PO/Lead. Not filled by Dev-3.
```

`manifest_sha256` (= SHA-256 các dòng `<id>.*` sắp theo key) **chưa tính được**: nó gồm `confirmed_by` và `approval_ref`, chỉ có sau khi PO/Lead duyệt.

## 4. Bước không tái lập / điều kiện bắt buộc (đã thử thực tế)

| # | Tình huống | Kết quả thử | Quy tắc |
|---|---|---|---|
| R1 | Client mysql không dùng utf8mb4 (`--default-character-set=latin1`) | `residents` checksum khác (`923ef975…`): tên tiếng Việt bị lưu sai. `us001_seed`/`us002_seed` không có `SET NAMES`. | Luôn `--default-character-set=utf8mb4` (script đã cố định). |
| R2 | Chạy lại seed sau khi dựng | Không nhân đôi dòng, nhưng `ON DUPLICATE KEY UPDATE` kích hoạt trigger `trg_residents_version` → `version` 0→1, `residents` checksum khác (`ea5cc916…`). | Chỉ dựng trên DB rỗng, mỗi file một lần (script từ chối DB đã tồn tại). |
| R3 | `SOURCE` từ working tree Windows | Byte file khác commit (CRLF) → hash file không khớp manifest. | Đọc bằng `git show <commit>:<path>`. |
| R4 | `id` AUTO_INCREMENT (`users`, `residents`) | Ổn định chỉ khi DB rỗng, một session, không chèn song song. | Như trên. |
| R5 | Dữ liệu sinh qua Service (kỳ thu, hóa đơn, phiếu thu như `BackupRestoreMySqlIT`) | `created_at`, UUID, ràng buộc kỳ = tháng hiện tại → khác mỗi lượt. | **Không** đưa vào candidate. Candidate này có 7 bảng nghiệp vụ rỗng. |
| R6 | `database/sample-data/bluemoon_sample_100_apartments.xlsx` | Chưa có SQL; README ghi lỗi dữ liệu (CCCD thiếu, VO/CHONG <18, hộ không chủ hộ…); diện tích lấy từ tin đăng công khai (CC BY-NC 4.0), không hoàn toàn tổng hợp. | Không dùng. Muốn dùng cần chuyển SQL + sửa lỗi + candidate mới. |

## 5. Câu hỏi cho PO/Lead (chưa tự quyết)

1. `users` lấy từ `database/seed.sql`: 3 tài khoản mẫu `admin`/`accountant`/`resident` có bcrypt hash mật khẩu demo công khai (README). Backup thay hash bằng placeholder, nhưng DB nguồn vẫn chứa hash. Chấp nhận, hay bỏ `seed.sql` khỏi recipe (khi đó `users` rỗng, checksum = `e3b0c442…`, cần candidate mới)?
2. Candidate chỉ có hộ/nhân khẩu/căn hộ (bảng phí, hóa đơn, phiếu thu rỗng). Có đủ cho nghiệm thu AC04/AC11 hay cần thêm seed phí/hóa đơn tĩnh (SQL tổng hợp, không qua Service) trong một candidate mới?
3. Bổ sung `us003` và `us019` vào `developer-setup.md` (thuộc owner tài liệu, không sửa ở đây).

## 6. Quy trình duyệt (theo handoff PR #51 mục 2)

PO/Lead tự dựng lại bằng script ở đúng `source_commit`, so 11 checksum với mục 2, xác nhận TEST-only, rồi **một PR riêng** (stack trên #43) thêm entry với `confirmed_by`, `approval_ref` thật; Lead review trước merge. Dev-3 không tạo entry, người duyệt hay `approval_ref`. Đổi dữ liệu/recipe → candidate mới.
