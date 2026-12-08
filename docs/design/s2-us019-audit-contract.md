# US-019 — Audit Log: contract bàn giao (Dev-3 → Dev-2, Dev-1)

WBS: `2.3.2.2.1` (DAO, Dev-3) + `2.3.2.2.3` (nghiệp vụ/tích hợp, Dev-3). UI danh sách + bộ lọc `2.3.2.2.2` thuộc Dev-2.
Nguồn yêu cầu: `docs/srs/SPRINT2_RequirementsBaseline.md` mục US-019 (PO duyệt 08/12/2026, PR #35 — chờ Lead merge).
Baseline code: `origin/main` `86d8451`.

## 1. Bảng `audit_logs` (`database/migrations/us019_audit_log.sql`)

| Cột | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | BIGINT PK | tăng dần |
| `occurred_at` | DATETIME(6), UTC | thời điểm ghi (đồng hồ ứng dụng) |
| `actor_user_id`, `actor_username`, `actor_role` | BIGINT, VARCHAR(50), ENUM | snapshot tài khoản **lấy từ `SessionContext`**, không nhận từ caller (AC01); không FK tới `users` |
| `action` | VARCHAR(40) | giá trị `AuditAction` |
| `object_type` | VARCHAR(30) | suy ra từ `action` (`HOUSEHOLD`, `RESIDENT`, `FEE_TYPE`, `FEE_RATE`, `BILLING_PERIOD`, `RECEIPT`, `BACKUP`) |
| `object_id` | VARCHAR(64) NULL | mã đối tượng (`ma_ho`, `ma_nhan_khau`, `ma_loai_thu`, `ky_thu`, `ma_phieu_thu`, backup id) |
| `outcome` | ENUM `SUCCESS/STARTED/FAILED` | ghi DB nghiệp vụ luôn `SUCCESS` (chỉ ghi khi commit); `STARTED/FAILED` chỉ dùng cho backup/restore |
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

## 4. Che dữ liệu (AC06)

Allowlist `SessionAuditTrail.PLAIN` (mã, số tiền, ngày nghiệp vụ, trạng thái). Mọi key khác (password, hash, token, credential, ghi chú tự do...) bị **bỏ**. Riêng: `so_cccd` → giữ 3 số cuối (`*********345`); `ho_ten`, `nguoi_nop` → chữ cái đầu (`N.V.A.`); `ngay_sinh` → `nam_sinh` (chỉ năm).

## 5. Test

- Unit: `SessionAuditTrailTest` (4), `AuditServiceImplTest` (6), `RoleBasedAuthorizationServiceTest` (ma trận 25 quyền).
- MySQL IT: `AuditLogMySqlIT` (9) — actor/thời gian/before-after, che PII, rollback khi audit lỗi / không session, wiring production, không log trùng (replay thanh toán, insert trùng, update mã không tồn tại), lọc theo người + ngày Bangkok + phân trang, ACCOUNTANT bị từ chối, append-only.

## 6. Cần PO/Lead xác nhận

1. Format che: chữ cái đầu tên, năm sinh, 3 số cuối CCCD — SRS chỉ nói "không lưu đầy đủ"/"che".
2. Chỉ ghi thao tác **thành công** (theo BR "thao tác ghi thành công"); thao tác bị từ chối/lỗi không ghi. Đăng nhập không nằm trong danh mục bắt buộc nên không ghi.
3. Lọc người theo username chính xác; ngày theo Asia/Bangkok (cùng múi giờ cutoff US-004).
4. Retention/purge: chưa duyệt → giữ vĩnh viễn, không có API xóa.
5. 3 permission mới trong ma trận US-018 (file của Dev-1) — Lead duyệt.
6. Chưa tích hợp: US-003/US-004 (Dev-1/Dev-2 gọi API trên), US-013 profile/mật khẩu/quyền và xuất dữ liệu nhạy cảm (US chưa có code, SRS còn PENDING), backup/restore (PR riêng `feature/s2-us019-backup-restore`).
