package com.bluemoon.dao;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.models.Gender;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Read-only US-015 aggregation on existing main tables; no lifecycle SQL guessed. */
public final class ResidentStatisticsDAO implements ResidentStatisticsRepository {
    private final DatabaseConnection connections;
    private final VerifiedResidenceSource residence;

    /** Main has no verified lifecycle source: fail closed for any nonempty population. */
    public ResidentStatisticsDAO(DatabaseConnection connections) {
        this(connections, (connection, ids) -> { throw new IncompleteResidenceDataException(); });
    }

    public ResidentStatisticsDAO(DatabaseConnection connections, VerifiedResidenceSource residence) {
        this.connections = Objects.requireNonNull(connections);
        this.residence = Objects.requireNonNull(residence);
    }

    @Override public Snapshot summarize(Filter filter) throws SQLException, IncompleteResidenceDataException {
        Objects.requireNonNull(filter, "filter");
        try (var connection = connections.getConnection()) {
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            connection.setReadOnly(true);
            connection.setAutoCommit(false);
            try {
                validateReferences(connection, filter);
                var candidates = new ArrayList<Row>();
                // Single row per primary identity; LEFT JOIN exposes broken/NULL membership.
                // Read all identities so filters cannot hide unverified lifecycle data.
                try (var query = connection.prepareStatement("SELECT r.ma_nhan_khau, r.ho_ten, r.gioi_tinh, "
                        + "r.ma_ho, h.so_can_ho, a.tang FROM residents r "
                        + "LEFT JOIN households h ON h.ma_ho = r.ma_ho "
                        + "LEFT JOIN apartments a ON a.so_can_ho = h.so_can_ho ORDER BY r.ma_nhan_khau" );
                     var rows = query.executeQuery()) {
                    while (rows.next()) {
                        Gender gender;
                        try { gender = Gender.valueOf(rows.getString(3)); }
                        catch (IllegalArgumentException | NullPointerException invalid) {
                            throw new IncompleteResidenceDataException();
                        }
                        int floor = rows.getInt(6);
                        if (rows.wasNull() || floor < 1 || floor > 30 || rows.getString(2) == null
                                || rows.getString(4) == null || rows.getString(5) == null) {
                            throw new IncompleteResidenceDataException();
                        }
                        candidates.add(new Row(rows.getLong(1), rows.getString(2), gender,
                                rows.getString(4), rows.getString(5), floor, null));
                    }
                }
                var ids = new HashSet<Long>();
                for (var row : candidates) { ids.add(row.residentId()); }
                Map<Long, Status> statuses = ids.isEmpty() ? Map.of()
                        : residence.currentStatuses(connection, java.util.Set.copyOf(ids));
                return aggregate(candidates, statuses, filter);
            } finally {
                connection.rollback();
            }
        }
    }

    private static void validateReferences(Connection connection, Filter filter) throws SQLException {
        if (filter.household() != null) {
            try (var query = connection.prepareStatement("SELECT 1 FROM households WHERE ma_ho = ?")) {
                query.setString(1, filter.household());
                try (var rows = query.executeQuery()) {
                    if (!rows.next()) { throw new IllegalArgumentException("Unknown household filter"); }
                }
            }
        }
        if (filter.floor() != null) {
            try (var query = connection.prepareStatement("SELECT 1 FROM apartments WHERE tang = ? LIMIT 1")) {
                query.setInt(1, filter.floor());
                try (var rows = query.executeQuery()) {
                    if (!rows.next()) { throw new IllegalArgumentException("Unknown floor filter"); }
                }
            }
        }
    }

    static Snapshot aggregate(List<Row> candidates, Map<Long, Status> statuses, Filter filter)
            throws IncompleteResidenceDataException {
        var unique = new HashSet<Long>();
        var result = new ArrayList<Row>();
        for (var row : candidates) {
            var status = statuses == null ? null : statuses.get(row.residentId());
            // Fail on duplicate identities rather than silently choosing conflicting data.
            if (!unique.add(row.residentId()) || status == null) {
                throw new IncompleteResidenceDataException();
            }
            if (filter.household() != null && !filter.household().equals(row.household())) { continue; }
            if (filter.floor() != null && filter.floor() != row.floor()) { continue; }
            if (filter.gender() != null && filter.gender() != row.gender()) { continue; }
            if (filter.status() == null ? status != Status.THUONG_TRU && status != Status.TAM_TRU
                    : status != filter.status()) { continue; }
            result.add(new Row(row.residentId(), row.name(), row.gender(), row.household(),
                    row.apartment(), row.floor(), status));
        }
        return new Snapshot(result);
    }
}
