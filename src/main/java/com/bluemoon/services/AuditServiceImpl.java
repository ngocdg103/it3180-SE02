package com.bluemoon.services;

import com.bluemoon.dao.AuditLogDAO;
import com.bluemoon.models.AuditPage;
import com.bluemoon.models.AuditQuery;
import com.bluemoon.models.Permission;
import java.sql.SQLException;
import java.util.Map;
import java.util.Objects;

public final class AuditServiceImpl implements AuditService {
    static final String MSG_RANGE = "Khoảng thời gian không hợp lệ: \"Từ ngày\" phải trước hoặc bằng \"Đến ngày\".";
    static final String MSG_PAGE = "Trang hoặc số dòng mỗi trang không hợp lệ.";
    static final String MSG_SYSTEM = "Lỗi hệ thống, vui lòng thử lại sau.";

    private final AuditLogDAO logs;
    private final AuthorizationService authorization;

    public AuditServiceImpl(AuditLogDAO logs, AuthorizationService authorization) {
        this.logs = Objects.requireNonNull(logs);
        this.authorization = Objects.requireNonNull(authorization);
    }

    @Override
    public AuditLogResult<AuditPage> search(AuditQuery query) {
        authorization.requirePermission(Permission.AUDIT_LOG_VIEW);
        Objects.requireNonNull(query);
        if (query.fromDate() != null && query.toDate() != null && query.fromDate().isAfter(query.toDate())) {
            return AuditLogResult.failure(AuditLogResult.Status.VALIDATION_ERROR, MSG_RANGE,
                    Map.of("date_range", MSG_RANGE));
        }
        if (query.page() < 1 || query.pageSize() < 1 || query.pageSize() > AuditQuery.MAX_PAGE_SIZE) {
            return AuditLogResult.failure(AuditLogResult.Status.VALIDATION_ERROR, MSG_PAGE, Map.of("page", MSG_PAGE));
        }
        var actor = query.actorUsername() == null || query.actorUsername().isBlank()
                ? null : query.actorUsername().trim();
        try {
            var page = logs.search(actor, query.fromDate(), query.toDate(), query.page(), query.pageSize());
            return AuditLogResult.success(page, "Tìm thấy " + page.total() + " bản ghi nhật ký.");
        } catch (SQLException | RuntimeException failure) {
            return AuditLogResult.failure(AuditLogResult.Status.SYSTEM_ERROR, MSG_SYSTEM, Map.of());
        }
    }
}
