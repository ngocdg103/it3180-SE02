# US-019 — Audit Log: contract bàn giao (Dev-3 → Dev-2, Dev-1)

WBS: `2.3.2.2.1` (DAO, Dev-3) + `2.3.2.2.3` (nghiệp vụ/tích hợp, Dev-3). UI danh sách + bộ lọc `2.3.2.2.2` thuộc Dev-2.
Nguồn yêu cầu: `docs/srs/SPRINT2_RequirementsBaseline.md` mục US-019, US-019-S2-AC01..07 **CONFIRMED** (PO duyệt 08/12/2026, PR #35 đã merge).
Baseline: `origin/main` `f1a9ec2` (đã merge vào nhánh; so với `86d8451` main chỉ thêm tài liệu).

## 1. Bảng `audit_logs` (`database/migrations/us019_audit_log.sql`)

| Cột | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | BIGINT PK | tăng dần |
| `occurred_at` | DATETIME(6), UTC | thời điểm ghi (đồng hồ ứng dụng) |
| `actor_user_id`, `actor_username`, `actor_role` | BIGINT, VARCHAR(50), ENUM | snapshot tài khoản **lấy từ `SessionContext`**, không nhận từ caller (AC01); không FK tới `users` |
| `action` | VARCHAR(40) | giá trị `AuditAction` |
| `object_type` | VARCHAR(30) | suy ra từ `action` (`HOUSEHOLD`, `RESIDENT`, `FEE_TYPE`, `FEE_RATE`, `BILLING_PERIOD`, `RECEIPT`, `BACKUP`, `NOTICE`) |
| `object_id` | VARCHAR(64) NULL | mã đối tượng (`ma_ho`, `ma_nhan_khau`, `ma_loai_thu`, `ky_thu`, `ma_phieu_thu`, backup id) |
| `outcome` | ENUM `SUCCESS/STARTED/FAILED` | ghi DB nghiệp vụ luôn `SUCCESS` (chỉ ghi khi commit); `STARTED/FAILED` chỉ dùng cho backup/restore và xuất thông báo HTML (AC09, mục 3b) |
| `before_data`, `after_data` | JSON NULL | chỉ field trong allowlist, đã che (mục 4) |

Append-only: trigger `trg_audit_logs_no_update` / `trg_audit_logs_no_delete` từ chối UPDATE/DELETE. Không có API sửa/xóa. Chưa có quy tắc retention (SRS chưa duyệt) nên không có purge.

## 2. API cho UI Dev-2 (`2.3.2.2.2`)

```java
// com.bluemoon.services
public interface AuditService { AuditLogResult<AuditPage> search(AuditQuery query); }
// Production: new AuditServiceImpl(new AuditLogDAO(connections), new RoleBasedAuthorizationService(null))

record AuditQuery(String actorUsername, LocalDate fromDate, LocalDate toDate, int page, int pageSize)
    // AuditQuery.firstPage(user, from, to) = trang 1, 20 dòng
record AuditPage(List<AuditEntry> items, int page, int pageSize, long total)   // pageCount()
record AuditEntry(long id, Instant occurredAt, long actorUserId, String actorUsername, Role actorRole,
                  AuditAction action, String objectId, AuditOutcome outcome, String beforeData, String afterData)
    // objectType()
```

Quy tắc lọc / sắp xếp / phân trang:
- `actorUsername`: so khớp **chính xác** username, không phân biệt hoa thường, tự trim; rỗng/null = mọi người.
- `fromDate`/`toDate`: ngày lịch **Asia/Bangkok**, bao gồm cả hai đầu; null = không giới hạn. `from > to` → `VALIDATION_ERROR`, `fieldErrors["date_range"]`.
- Sắp xếp cố định: mới nhất trước (`occurred_at DESC, id DESC`).
- `page` bắt đầu từ 1; `pageSize` 1..100 (mặc định 20). Sai → `VALIDATION_ERROR`, `fieldErrors["page"]`.
- Không khớp → `SUCCESS` với `items` rỗng, `total = 0` (AC03). Lỗi DB → `SYSTEM_ERROR` (không trả danh sách rỗng giả).
- Hiển thị thời gian: `occurredAt.atZone(AuditLogDAO.ZONE)`. `beforeData/afterData` là JSON đã che, hiển thị nguyên văn (không cần parse).

Quyền (`Permission`, thêm vào ma trận US-018): `AUDIT_LOG_VIEW`, `DATA_BACKUP`, `DATA_RESTORE` — **chỉ ADMIN**. ACCOUNTANT/RESIDENT/không session gọi `search` → `AccessDeniedException` trước khi đọc DB (AC02). UI nên ẩn menu bằng `canAccess(AUDIT_LOG_VIEW)` nhưng Service vẫn chặn.

Mock cho UI: implement `AuditService` trong test, trả `AuditLogResult.success(new AuditPage(...), msg)`.

## 3. Ghi audit trong nghiệp vụ (`2.3.2.2.3`)

`dao.AuditTrail.record(Connection, AuditAction, objectId, before, after)` ghi **trên connection và transaction của DAO nghiệp vụ**, trước `commit()`. Lỗi audit ném `SQLException` → DAO rollback toàn bộ (AC05). Không session → `SessionAuditTrail` ném lỗi → rollback (không ghi log ẩn danh).

Đã tích hợp (wiring production truyền `new SessionAuditTrail()`):

| Thao tác (SRS) | DAO | Action |
|---|---|---|
| Tạo hộ/căn hộ | `HouseholdDAO.insert` | `HOUSEHOLD_CREATE` |
| Sửa hộ/căn hộ (gồm BR-02 diện tích, trạng thái) | `HouseholdDAO.update` | `HOUSEHOLD_UPDATE` (before/after) |
| Thêm nhân khẩu | `ResidentDAO.insert` | `RESIDENT_CREATE` |
| Đổi chủ hộ khi thêm chủ hộ mới | `ResidentDAO.insert` | `HOUSEHOLD_HEAD_CHANGE` |
| Tạo/sửa/ngừng khoản thu | `FeeTypeDAO.insert/update/deactivate` | `FEE_TYPE_*` |
| Thêm đơn giá | `FeeRateDAO.insert` | `FEE_RATE_CREATE` |
| Lập kỳ thu | `BillingDAO` (trong `finalizePeriod`) | `BILLING_PERIOD_CREATE` |
| Thu tiền | `ReceiptDAO.record` | `PAYMENT_RECORD` (request lặp lại không ghi thêm) |

Constructor cũ `XxxDAO(DatabaseConnection)` giữ nguyên hành vi (`AuditTrail.NONE`) cho đọc và test hiện có. Wiring đã đổi: `ProductionModules`, `BillingModule`, `FeeCategoryModule`, `FeeRateModule`, `ReceiptModule`.

**Cho Dev-1/Dev-2 (US-003, US-004, US-013, export):** nhận `AuditTrail` qua constructor DAO, gọi `audit.record(connection, AuditAction.RESIDENT_UPDATE | RESIDENCE_CHANGE | ..., id, before, after)` trước `commit()`; production truyền `new SessionAuditTrail()`. Truyền giá trị thô: Trail tự che. Chỉ field trong `SessionAuditTrail.PLAIN` được lưu; cần thêm field → thêm vào allowlist trong PR của mình để reviewer thấy.

## 3b. Xuất thông báo HTML US-011 (AC09, #52) — chờ Dev-1 ACK

Điểm tích hợp duy nhất: `services/NoticeExportService` (mới, Dev-3 2.3.2.2.3). Không sửa `NoticeService`/`NoticeServiceImpl` của Dev-1.

```java
public BillingResult<Integer> export(List<NoticeSlip> slips, String bankInfo, Path target, boolean all);
// Production (NoticeModule.open, composition Dev-1 1.3.1.2.3):
new NoticeExportService(authorization, new AuditLogDAO(connections)::append, new SessionAuditTrail());
```

| Bước | Hành vi |
|---|---|
| 1 | `requirePermission(DEBT_REPORT_VIEW)` (ADMIN/ACCOUNTANT). Sai quyền/không session → `AccessDeniedException`, **không audit, không file**. |
| 2 | Kiểm tra: có thông báo, cùng kỳ, ONE = đúng 1, có thông tin tài khoản nhận, có đích → `VALIDATION_ERROR`, không audit, không file. |
| 3 | Ghi `NOTICE_EXPORT/STARTED` bằng commit riêng (`AuditLogDAO.append`). Lỗi → `SYSTEM_ERROR` "Không ghi được nhật ký xuất dữ liệu…", **không tạo/ghi đè file**. |
| 4 | Ghi file tạm cùng thư mục rồi `ATOMIC_MOVE` đè đích. Lỗi I/O → `FAILED` (`loi=IO_ERROR`), đích cũ giữ nguyên, file tạm bị xóa. |
| 5 | Ghi `SUCCESS`. Lỗi → `SYSTEM_ERROR` "Tệp đã được ghi nhưng không ghi được nhật ký kết quả…", không báo thành công. File **không** rollback như SQL; dòng `STARTED` là dấu vết bền vững. |

`object_id`: `ma_thong_bao` (ONE) hoặc `ky_thu` (ALL). `after_data`: `request_id` (ghép STARTED với kết quả), `pham_vi` (ONE/ALL), `ky_thu`, `so_thong_bao`, `ma_thong_bao` (ONE), `loi` (FAILED). Không HTML, tên, thông tin ngân hàng, đường dẫn file hay nội dung exception. `NoticeController` không còn tự ghi file.

## 3c. STARTED không có kết quả cuối — phát hiện và đối soát (AC09)

Một `request_id` có `STARTED` nhưng không có `SUCCESS`/`FAILED` khi:

| Tình huống | File đích | Ghi chú |
|---|---|---|
| Ứng dụng dừng sau `STARTED`, trước khi move | không có / file cũ giữ nguyên | có thể còn `.notice-*.tmp` trong thư mục đã chọn (chứa PII) |
| File đã move, ghi `SUCCESS` lỗi (hoặc ứng dụng dừng ngay sau move) | **có** | quyết định Lead: giữ file, trả `SYSTEM_ERROR` |
| Lỗi I/O, ghi `FAILED` cũng lỗi | không có / file cũ giữ nguyên | người dùng đã thấy "Không ghi được tệp" |

Phát hiện (chỉ đọc, không đổi schema): `NoticeExportReconciliation.unfinished(Duration grace)` — ADMIN (`AUDIT_LOG_VIEW`), trả các dòng `NOTICE_EXPORT/STARTED` cũ hơn `grace` (mặc định 10 phút, tránh báo nhầm export đang chạy) mà `request_id` chưa có `SUCCESS`/`FAILED`. Truy vấn tương đương cho DBA:

```sql
SELECT s.id, s.occurred_at, s.actor_username, s.object_id, s.after_data
FROM audit_logs s
WHERE s.action = 'NOTICE_EXPORT' AND s.outcome = 'STARTED' AND s.occurred_at < UTC_TIMESTAMP(6) - INTERVAL 10 MINUTE
  AND NOT EXISTS (SELECT 1 FROM audit_logs r WHERE r.action = s.action AND r.outcome IN ('SUCCESS', 'FAILED')
      AND JSON_UNQUOTE(JSON_EXTRACT(r.after_data, '$.request_id')) = JSON_UNQUOTE(JSON_EXTRACT(s.after_data, '$.request_id')))
ORDER BY s.occurred_at, s.id;
```

Công cụ **không ghi gì**: không tự thêm `SUCCESS` vì có `STARTED`, không thêm `FAILED` khi không chứng minh được, không xóa/ghi đè file. Audit không lưu đường dẫn nên hệ thống không thể tự kiểm file.

Runbook ADMIN:
1. Chạy đối soát; với mỗi dòng ghi lại `request_id`, `actor_username`, thời điểm, `object_id` (kỳ hoặc mã thông báo).
2. Liên hệ người xuất, xác định file có tồn tại/đã phát cho cư dân chưa; nhắc xóa `.notice-*.tmp` còn sót trong thư mục họ đã chọn.
3. Ghi kết luận vào biên bản vận hành ngoài audit (dòng audit là append-only, giữ nguyên làm bằng chứng). Nếu cần, xuất lại: lần xuất mới có `request_id` mới và đủ STARTED/kết quả.
4. Dòng cũ vẫn xuất hiện trong lần đối soát sau. Muốn đánh dấu "đã đối soát" ngay trong audit cần outcome/hành động mới (đổi ENUM `outcome` hoặc catalogue) — vượt AC09, **chờ PO quyết định**.

## 4. Che dữ liệu (AC06)

Allowlist `SessionAuditTrail.PLAIN` (mã, số tiền, ngày nghiệp vụ, trạng thái). Mọi key khác (password, hash, token, credential, ghi chú tự do...) bị **bỏ**. Riêng: `so_cccd` → giữ 3 số cuối (`*********345`); `ho_ten`, `nguoi_nop` → chữ cái đầu (`N.V.A.`); `ngay_sinh` → `nam_sinh` (chỉ năm).

## 5. Test

- Unit: `SessionAuditTrailTest` (4), `AuditServiceImplTest` (6), `RoleBasedAuthorizationServiceTest` (ma trận 25 quyền).
- MySQL IT: `AuditLogMySqlIT` (9) — actor/thời gian/before-after, che PII, rollback khi audit lỗi / không session, wiring production, không log trùng (replay thanh toán, insert trùng, update mã không tồn tại), lọc theo người + ngày Bangkok + phân trang, ACCOUNTANT bị từ chối, append-only.

## 6. Đối chiếu AC (SRS `f1a9ec2`)

| AC | Đáp ứng | Bằng chứng |
|---|---|---|
| AC01 actor từ session, thời gian/action/object/kết quả, before/after được phép | `SessionAuditTrail` lấy actor từ `SessionContext`; `AuditTrail` không có tham số actor | `AuditLogMySqlIT` actor/thời gian/before-after, wiring production |
| AC02 ACCOUNTANT/RESIDENT/không session bị từ chối, không lộ log | `requirePermission(AUDIT_LOG_VIEW)` trước khi đọc DB | `AuditServiceImplTest`, `AuditLogMySqlIT` |
| AC03 lọc người/thời gian, rỗng, khoảng ngày sai | mục 2 | `AuditServiceImplTest`, `AuditLogMySqlIT` |
| AC04 restore khớp manifest, không credential | PR #43 | `BackupRestoreMySqlIT` |
| AC05 lỗi audit → rollback; export/backup/restore ghi ý định trước, kết quả sau | mục 3, 3b; backup/restore ở PR #43 | `AuditLogMySqlIT` rollback, `BackupRestoreMySqlIT` |
| AC06 không lưu bí mật, tên/ngày sinh không đầy đủ, CCCD che | mục 4 | `SessionAuditTrailTest`, `AuditLogMySqlIT` |
| AC07 đích production/demo/có dữ liệu, checksum/schema lỗi → từ chối trước ghi | PR #43 | `BackupRestoreMySqlIT` |

## 7. Còn mở (không tự quyết)

1. Format che cụ thể (chữ cái đầu tên, năm sinh, 3 số cuối CCCD): SRS chỉ chốt "che"/"không đầy đủ" và ghi "redaction cụ thể cần Lead/Dev review trước merge" → Lead review.
2. Ghi audit khi thao tác **thành công** khớp BR "thao tác ghi thành công"; đăng nhập/thao tác bị từ chối không ghi.
3. Retention/purge: SRS ghi rõ PENDING → giữ vĩnh viễn, không có API xóa.
4. 3 permission mới trong ma trận US-018: SRS chốt "chỉ ADMIN"; tên permission là đề xuất → Lead/Dev-1 xác nhận.
5. ~~Xuất thông báo phí HTML (US-011) có thuộc "xuất dữ liệu nhạy cảm" không?~~ Đã chốt ở #52 (AC09): có audit, xem mục 3b/3c. Còn mở: đánh dấu "đã đối soát" trong audit (mục 3c bước 4) chờ PO.
6. Chưa tích hợp vì code chưa có: US-003 sửa nhân khẩu (Dev-2 DAO/Dev-1 Service), US-004 biến động (Dev-2), US-013 profile/mật khẩu/quyền (D-US-013 PENDING), US-017 xuất dữ liệu (D-US-017 PENDING). Chủ US gọi API mục 3.
