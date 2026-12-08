package com.bluemoon.dao;

import com.bluemoon.models.AuditAction;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;

/**
 * US-019: writes one audit row on the caller's connection, inside the caller's still-open transaction.
 * A thrown exception must abort that transaction (AC05: audit failure rolls the business write back).
 * The actor is never a parameter: the implementation takes it from the session (AC01).
 */
@FunctionalInterface
public interface AuditTrail {
    /** For read-only wiring and unit tests that do not exercise audit. Production writers get SessionAuditTrail. */
    AuditTrail NONE = (connection, action, objectId, before, after) -> { };

    void record(Connection connection, AuditAction action, String objectId,
                Map<String, ?> before, Map<String, ?> after) throws SQLException;
}
