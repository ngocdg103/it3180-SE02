package com.bluemoon.dao;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.Set;

/**
 * Dependency boundary, NOT a US-004 implementation. Adapter must replay approved
 * corrections and verify current status AND residents.ma_ho membership for every
 * supplied identity using only this connection's snapshot. Missing/unverified
 * history must throw or omit its identity; never infer status from row existence.
 * Adapter must not commit, close the connection, or write data.
 */
@FunctionalInterface
public interface VerifiedResidenceSource {
    Map<Long, ResidentStatisticsRepository.Status> currentStatuses(Connection connection, Set<Long> residentIds)
            throws SQLException, IncompleteResidenceDataException;
}
