package com.bluemoon.dao;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** US-004 effective projection, read through the statistics caller's snapshot. */
public final class CurrentVerifiedResidenceSource implements VerifiedResidenceSource {
    @Override public Map<Long, ResidentStatisticsRepository.Status> currentStatuses(
            Connection connection, Set<Long> residentIds)
            throws SQLException, IncompleteResidenceDataException {
        Objects.requireNonNull(connection);
        Objects.requireNonNull(residentIds);
        var result = new HashMap<Long, ResidentStatisticsRepository.Status>();
        try (var query = connection.prepareStatement("SELECT ma_ho FROM residents WHERE ma_nhan_khau = ?")) {
            for (long id : residentIds) {
                query.setLong(1, id);
                String household;
                try (var rows = query.executeQuery()) {
                    if (!rows.next()) { throw new IncompleteResidenceDataException(); }
                    household = rows.getString(1);
                }
                try {
                    // Reuse verification and correction replay; never count raw history rows.
                    var state = ResidenceTimeline.current(connection, id, false);
                    if (state == null || household == null || !household.equals(state.household())) {
                        throw new IncompleteResidenceDataException();
                    }
                    result.put(id, ResidentStatisticsRepository.Status.valueOf(state.after().name()));
                } catch (BaselineUnavailableException | ResidenceTimeline.Invalid
                        | IllegalArgumentException | NullPointerException invalid) {
                    throw new IncompleteResidenceDataException();
                }
            }
        }
        return Map.copyOf(result);
    }
}
