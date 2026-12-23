package com.bluemoon.dao;

import com.bluemoon.models.VehicleViewRow;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** US-022 repository port (signature only; DAO implementation owned by Dev-2 when activated). */
public interface VehicleRepository {
    /**
     * Executes {@code work} in a REPEATABLE_READ transaction. Immediately before {@code connection.commit()},
     * invokes O(1) nonblocking {@code admitCommit} (no JDBC inside session lock); if false, rolls back
     * without committing and throws AccessDeniedException. JDBC commit/rollback execute outside session locks.
     */
    <T> T inTransaction(TxWork<T> work, BooleanSupplier admitCommit) throws SQLException;

    List<VehicleViewRow> listByHousehold(String maHo) throws SQLException;

    Map<String, VehicleBillingSource> loadVerifiedSources(Connection c, Instant cutoffUtc, String configVersion)
            throws SQLException;
}
