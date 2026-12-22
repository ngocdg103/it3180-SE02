package com.bluemoon.dao;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.models.AuditAction;
import com.bluemoon.models.AuditEntry;
import com.bluemoon.models.AuditOutcome;
import com.bluemoon.models.AuditPage;
import com.bluemoon.models.Role;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * US-019 audit_logs persistence. Insert-only: there is no update or delete method, and the migration's
 * triggers refuse both. Timestamps are stored as UTC; day filters are Asia/Bangkok calendar days.
 */
public final class AuditLogDAO {
    public static final ZoneId ZONE = ZoneId.of("Asia/Bangkok");
    private static final String COLUMNS = "id, occurred_at, actor_user_id, actor_username, actor_role, action, "
            + "object_id, outcome, before_data, after_data";
    private final DatabaseConnection connections;

    public AuditLogDAO(DatabaseConnection connections) { this.connections = Objects.requireNonNull(connections); }

    /** Inside the caller's transaction: does not open, commit or close the connection. */
    public static void insert(Connection connection, AuditEntry entry) throws SQLException {
        // Auth and operator-only backup events retain the trusted raw INSERT path. Desktop has no such grant.
        boolean trusted = switch(entry.action()) {
            case ACCOUNT_PROFILE_UPDATE, ACCOUNT_PASSWORD_CHANGE, DATA_BACKUP, DATA_RESTORE -> true;
            default -> false;
        };
        String sql = trusted ? "INSERT INTO audit_logs (occurred_at, actor_user_id, actor_username, actor_role, action, "
                + "object_type, object_id, outcome, before_data, after_data) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"
                : "CALL append_desktop_audit(?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setObject(1, LocalDateTime.ofInstant(entry.occurredAt(), ZoneOffset.UTC));
            statement.setLong(2, entry.actorUserId());
            statement.setString(3, entry.actorUsername());
            statement.setString(4, entry.actorRole().name());
            statement.setString(5, entry.action().name());
            statement.setString(6, entry.objectType());
            statement.setString(7, entry.objectId());
            statement.setString(8, entry.outcome().name());
            statement.setString(9, entry.beforeData());
            statement.setString(10, entry.afterData());
            if (statement.executeUpdate() != 1) { throw new SQLException("Audit insert did not affect one row"); }
        }
    }

    /** Its own committed write, for backup/restore intent and result rows (written outside any business tx). */
    public void append(AuditEntry entry) throws SQLException {
        try (var connection = connections.getConnection()) {
            connection.setAutoCommit(true);
            insert(connection, entry);
        }
    }

    /**
     * STARTED rows of {@code action} written before {@code startedBefore} whose request_id has no SUCCESS/FAILED row
     * (US-019 AC09 reconciliation; read-only). A STARTED row without request_id is listed too.
     */
    // ponytail: JSON scan without index, fine for audit volumes of this app; add a generated column if it grows.
    public List<AuditEntry> unfinished(AuditAction action, Instant startedBefore) throws SQLException {
        try (var connection = connections.getConnection(); var statement = connection.prepareStatement(
                "SELECT " + COLUMNS + " FROM audit_logs s WHERE s.action = ? AND s.outcome = 'STARTED' "
                + "AND s.occurred_at < ? AND NOT EXISTS (SELECT 1 FROM audit_logs r WHERE r.action = s.action "
                + "AND r.outcome IN ('SUCCESS', 'FAILED') AND JSON_UNQUOTE(JSON_EXTRACT(r.after_data, '$.request_id')) "
                + "= JSON_UNQUOTE(JSON_EXTRACT(s.after_data, '$.request_id'))) ORDER BY s.occurred_at, s.id")) {
            statement.setString(1, action.name());
            statement.setObject(2, LocalDateTime.ofInstant(startedBefore, ZoneOffset.UTC));
            var items = new ArrayList<AuditEntry>();
            try (var rows = statement.executeQuery()) { while (rows.next()) { items.add(map(rows)); } }
            return items;
        }
    }

    /** Filters are optional; the caller (AuditServiceImpl) has already validated range and paging. */
    public AuditPage search(String actorUsername, LocalDate fromDate, LocalDate toDate, int page, int pageSize)
            throws SQLException {
        var where = new StringBuilder(" WHERE 1 = 1");
        var args = new ArrayList<Object>();
        if (actorUsername != null) { where.append(" AND actor_username = ?"); args.add(actorUsername); }
        if (fromDate != null) { where.append(" AND occurred_at >= ?"); args.add(utc(fromDate)); }
        if (toDate != null) { where.append(" AND occurred_at < ?"); args.add(utc(toDate.plusDays(1))); }
        try (var connection = connections.getConnection()) {
            long total;
            try (var statement = connection.prepareStatement("SELECT COUNT(*) FROM audit_logs" + where)) {
                bind(statement, args);
                try (var rows = statement.executeQuery()) { rows.next(); total = rows.getLong(1); }
            }
            var items = new ArrayList<AuditEntry>();
            try (var statement = connection.prepareStatement("SELECT " + COLUMNS + " FROM audit_logs" + where
                    + " ORDER BY occurred_at DESC, id DESC LIMIT ? OFFSET ?")) {
                bind(statement, args);
                statement.setInt(args.size() + 1, pageSize);
                statement.setLong(args.size() + 2, (long) (page - 1) * pageSize);
                try (var rows = statement.executeQuery()) { while (rows.next()) { items.add(map(rows)); } }
            }
            return new AuditPage(items, page, pageSize, total);
        }
    }

    private static LocalDateTime utc(LocalDate day) {
        return LocalDateTime.ofInstant(day.atStartOfDay(ZONE).toInstant(), ZoneOffset.UTC);
    }

    private static void bind(PreparedStatement statement, List<Object> args) throws SQLException {
        for (int i = 0; i < args.size(); i++) { statement.setObject(i + 1, args.get(i)); }
    }

    private static AuditEntry map(ResultSet rows) throws SQLException {
        try {
            Instant at = rows.getObject("occurred_at", LocalDateTime.class).toInstant(ZoneOffset.UTC);
            return new AuditEntry(rows.getLong("id"), at, rows.getLong("actor_user_id"),
                    rows.getString("actor_username"), Role.valueOf(rows.getString("actor_role")),
                    AuditAction.valueOf(rows.getString("action")), rows.getString("object_id"),
                    AuditOutcome.valueOf(rows.getString("outcome")), rows.getString("before_data"),
                    rows.getString("after_data"));
        } catch (IllegalArgumentException | NullPointerException invalid) {
            throw new SQLException("Invalid stored audit row", invalid);
        }
    }
}
