package com.bluemoon.services;

import com.bluemoon.models.AuditPage;
import com.bluemoon.models.AuditQuery;

/**
 * US-019 read side for the Dev-2 audit-log screen (WBS 2.3.2.2.2). ADMIN only (AUDIT_LOG_VIEW):
 * other roles / no session get AccessDeniedException before any data access (AC02).
 * Field keys in fieldErrors: "date_range", "page".
 */
public interface AuditService {
    AuditLogResult<AuditPage> search(AuditQuery query);
}
