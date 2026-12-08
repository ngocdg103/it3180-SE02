# US-003 — contract reconciliation after PR #35/#42/#45

Status: DRAFT for peer acknowledgment. Baseline origin/main 34c4815.

@nqminhh-1711 @bbnahihi Dev-2 ACK sau fetch main `34c4815` (#35/#42/#45 đã merge).

| Điểm | Kết luận |
|---|---|
| Snapshot/API | ACK nguyên API từ Service `8943bd2`: `findById(long) -> Optional<ResidentSnapshot>`; `apply(UpdateRequest(expected,replacement,replacementHead))`, không actorId. Không API song song. |
| Outcomes | ACK `Updated(snapshot)/Missing/Stale/Rejected(fieldErrors)`; duplicate/SQL checked exceptions. Service mapping NOT_FOUND/CONFLICT/VALIDATION_ERROR/DUPLICATE/SYSTEM_ERROR giữ nguyên. |
| Version | ACK `version BIGINT NOT NULL DEFAULT 0`, backfill 0, migration idempotent. Đề xuất thực thi bằng BEFORE UPDATE trigger tăng OLD.version+1 cho MỌI writer, gồm US-002 head demotion và US-004; DAO kiểm expected version cả hai người dưới lock. Trigger không đổi khi migration chạy lại, không reset version. |
| Head/transaction | ACK lock hộ trước, cư dân theo ID; recheck snapshot/version/membership; demote KHAC trước promote CHU_HO; unique head key; fields + cả hai quan hệ/version cùng transaction, mọi failure rollback. |
| AuditTrail #42 A1–A4 | ACK constructor `ResidentUpdateDAO(DatabaseConnection,AuditTrail)`, production truyền SessionAuditTrail; cùng Connection trước commit, actions RESIDENT_UPDATE/HOUSEHOLD_HEAD_CHANGE, keys chính thức; migration us019_audit_log.sql bắt buộc. Không actor từ payload, không NONE mặc định. |
| AC01..06 | ACK allowlist tên/ngày sinh/giới tính/CCCD; ID/hộ/ngày đến giữ nguyên, không ghi status/billing; Service Dev-1 giữ RBAC/validation/confirmation. DAO giữ invariants/optimistic locks/uniqueness/atomic audit. |

Implementation riêng đang chuẩn bị tại `feature/s2-us003-dao-implementation` từ main mới, không sửa UI/Service Dev-1. Migration `database/migrations/us003_resident_version.sql`. Sẽ gửi PR/SHA và chạy adapter thật cho 13 assertions MySQL của Dev-1; chưa claim test PASS trước khi chạy. #37 giữ Draft tài liệu contract.
