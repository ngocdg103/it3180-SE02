package com.bluemoon.services;

import com.bluemoon.dao.AuditLogDAO;
import com.bluemoon.models.AuditAction;
import com.bluemoon.models.AuditEntry;
import com.bluemoon.models.Permission;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * US-019 AC09 reconciliation, read-only: lists NOTICE_EXPORT requests that have a STARTED row but no SUCCESS/FAILED
 * row (app stopped mid-export, or the result row could not be written). It writes nothing: never a SUCCESS because a
 * STARTED exists, never a FAILED it cannot prove, and it never touches files. The ADMIN follows the runbook in
 * docs/design/s2-us019-audit-contract.md section 3c. Rows are already redacted (codes and counts only).
 */
public final class NoticeExportReconciliation {
    /** Exports younger than this may still be running and are not reported. */
    public static final Duration DEFAULT_GRACE = Duration.ofMinutes(10);
    static final String MSG_GRACE = "Khoảng chờ không hợp lệ.";
    static final String MSG_SYSTEM = "Lỗi hệ thống, vui lòng thử lại sau.";

    private final AuditLogDAO logs;
    private final AuthorizationService authorization;
    private final Clock clock;

    public NoticeExportReconciliation(AuditLogDAO logs, AuthorizationService authorization, Clock clock) {
        this.logs = Objects.requireNonNull(logs);
        this.authorization = Objects.requireNonNull(authorization);
        this.clock = Objects.requireNonNull(clock);
    }

    /** ADMIN only (AUDIT_LOG_VIEW): AccessDeniedException before any read. STARTED rows older than {@code grace}. */
    public AuditLogResult<List<AuditEntry>> unfinished(Duration grace) {
        authorization.requirePermission(Permission.AUDIT_LOG_VIEW);
        if (grace == null || grace.isNegative()) {
            return AuditLogResult.failure(AuditLogResult.Status.VALIDATION_ERROR, MSG_GRACE, Map.of("grace", MSG_GRACE));
        }
        try {
            var rows = logs.unfinished(AuditAction.NOTICE_EXPORT, clock.instant().minus(grace));
            return AuditLogResult.success(rows, rows.size() + " yêu cầu xuất chưa có kết quả cuối.");
        } catch (SQLException | RuntimeException failure) {
            return AuditLogResult.failure(AuditLogResult.Status.SYSTEM_ERROR, MSG_SYSTEM, Map.of());
        }
    }
}
