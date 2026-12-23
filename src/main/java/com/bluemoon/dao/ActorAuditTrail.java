package com.bluemoon.dao;

import com.bluemoon.models.Account;
import com.bluemoon.models.AuditAction;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;

/**
 * Optional extension for {@link AuditTrail} implementations that can bind an
 * immutable actor captured at the service boundary without re-reading mutable session state.
 */
public interface ActorAuditTrail extends AuditTrail {
    void recordForActor(Connection connection, Account actor, AuditAction action, String objectId,
                        Map<String, ?> before, Map<String, ?> after) throws SQLException;
}
