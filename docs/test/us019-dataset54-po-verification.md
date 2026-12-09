# PO independent verification — dataset candidate #54

Ngày 09/12/2026. **Reproducibility PASS / approved-dataset acceptance BLOCKED pending Lead decision.** Không phải dữ liệu BQT hoặc acceptance của US-003/004/019 lane QA cũ.

Head được kiểm: `9c43c09c51aef406bb1bce1f596f67a59343e537`. Source commit của recipe: `93942d6caf267b9215233db0ac4e926b7fc298be`. Manifest id `SAMPLE-TRACKED-SEED-93942d6`. Không bổ sung confirmed_by, approval_ref hay approved entry.

## PO tự thực hiện

- Checkout đúng head #54; đọc recipe và byte source từ git show commit:path, kiểm SHA-256 12 file với candidate manifest.
- Dựng MySQL portable 8.4.0 mới với datadir riêng chỉ loopback 33320; hai schema sạch độc lập `po_ds54_build1_test` / `po_ds54_build2_test`. Hai lượt cùng server instance, **không** tuyên bố hai server độc lập. Dev báo 8.4.13, PO độc lập xác minh trên 8.4.0 và ghi rõ khác version.
- Windows runner dùng Python subprocess/mysql.exe, cùng CREATE DATABASE (không IF NOT EXISTS), utf8mb4, thứ tự và raw git-show bytes như script #54; **không chạy trực tiếp shell .sh**. Mỗi file một lần, không SOURCE working-tree CRLF/reseed.
- Tài khoản quản trị dựng DB và reader kiểm checksum dùng mật khẩu ngẫu nhiên riêng, không credential demo/production; reader chỉ SELECT hai schema này. Không công bố credential trong evidence.
- `mvn -o -DskipTests test-compile` để biên dịch DatasetCandidateTool tại đúng checkout. Không chạy suite QA. Chạy `java -cp <test-classes;classes;mysql-connector-j-8.4.0.jar> com.bluemoon.services.DatasetCandidateTool SAMPLE-TRACKED-SEED-93942d6` với BLUEMOON_DB_* riêng từng schema.
- Chính BackupRestoreService.checksum/columns của #43/#54 được gọi, không dùng hash source thay checksum bảng. Không tạo SAMPLE marker, không chạy backup/restore hoặc đưa dataset vào approved registry.

## Kết quả

[JSON metadata và 12 hash nguồn, 11 hash bảng từng lượt](evidence/dataset54/po-verification.json), [build 1](evidence/dataset54/build1-checksums.txt), [build 2](evidence/dataset54/build2-checksums.txt).

Cả hai lượt: **12/12 hash nguồn MATCH, 11/11 checksum bảng MATCH** candidate Dev cung cấp; hai output byte-identical. Count users=3, apartments=6, households=6, residents=5; bảy bảng fee_types/fee_rates/billing_periods/invoices/invoice_lines/phieu_thu/apartment_credit rỗng. audit_logs rỗng và không thuộc fingerprint dataset. Đây là kiểm chứng độc lập mới theo Task 4, không tái dùng Dev tests PASS làm acceptance.

## Hai quyết định thật sự cần Lead

1. Candidate source nạp `database/seed.sql`, nên ba user ứng dụng có hash mật khẩu demo công khai. **Credential kết nối DB TEST của PO không tái sử dụng demo**, nhưng nguồn candidate vẫn có credential demo của ứng dụng. Backup encoder redact password_hash không chứng minh nguồn credential sạch. Khuyến nghị Dev-3 tạo candidate mới bỏ seed users hoặc thay bằng fixture không đăng nhập được theo recipe tracked mới, rồi PO dựng lại/checksum trước registry approval. Không tự sửa candidate hoặc gọi nó là approved khi chưa có lựa chọn Lead.
2. Bảy bảng tài chính rỗng: đủ chứng minh fingerprint cho dataset tối thiểu nhưng **không** chứng minh restore dữ liệu hóa đơn/phiếu thu có hàng hoặc toàn AC04. Lead chốt có chấp nhận candidate tối thiểu cho AC11 TEST-only với giới hạn ghi rõ, hay cần thêm SQL synthetic tĩnh rồi candidate mới. Không nới AC04 hoặc tuyên bố US-019 DONE.

Checksum manifest registry cuối **PENDING**: thuật toán gồm mọi id.* key=value newline sắp key, kể cả confirmed_by/approval_ref. Chưa có approval thật nên không tự điền người duyệt/link hoặc công bố final manifest_sha256. Hash từng bảng đã được xác minh; chúng không thay thế hash registry cuối.

Sau quyết định và candidate được chấp nhận, đề xuất Lead phê duyệt TEST-only bằng nguồn truy vết, rồi PR registry entry riêng (stack #43 nếu chưa merge) có manifest/hash đầy đủ. PR evidence này không thay thế approval dataset.

US-004 AC12 BQT thật vẫn PARTIAL/BLOCKED; không tạo hay xác nhận BQT. US-016 và retention cụ thể PENDING. Không yêu cầu QA kiểm thử lại PR cũ, không thay WBS ownership/AC hoặc merge code.
