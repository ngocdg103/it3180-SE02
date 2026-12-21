package com.bluemoon.services;

import com.bluemoon.config.DatabaseConfig;
import com.bluemoon.models.AuditAction;
import com.bluemoon.models.AuditEntry;
import com.bluemoon.models.AuditOutcome;
import com.bluemoon.models.AgencyReportLimits;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Objects;
import java.util.Properties;
import java.util.UUID;

/**
 * Deadline-aware durable JDBC adapter for US-017 {@link AgencyReportAudit.Appender} and
 * {@link AgencyReportAudit.Lookup} over the existing {@code audit_logs} table.
 * No new tables, no schema migrations, and no default {@code DatabaseConfig.load()} fallback.
 */
public final class AgencyReportJdbcAudit implements AgencyReportAudit.Appender, AgencyReportAudit.Lookup {
    static final int MAX_STATEMENT_TIMEOUT_SECONDS = 5;
    static final int MAX_TIMEOUT_MILLIS = MAX_STATEMENT_TIMEOUT_SECONDS * 1_000;
    private static final String INSERT_SQL = "INSERT INTO audit_logs (occurred_at, actor_user_id, "
            + "actor_username, actor_role, action, object_type, object_id, outcome, before_data, after_data) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
    private static final String LOOKUP_SQL = "SELECT outcome FROM audit_logs "
            + "WHERE action = ? AND object_id = ? "
            + "AND JSON_UNQUOTE(JSON_EXTRACT(after_data, '$.request_id')) = ? "
            + "ORDER BY id ASC";

    @FunctionalInterface
    public interface ConnectionFactory {
        /** Opens a fresh connection bounded by {@code timeoutMillis} (1..5000). */
        Connection open(int timeoutMillis) throws SQLException;
    }

    private final ConnectionFactory connections;

    public AgencyReportJdbcAudit(ConnectionFactory connections) {
        this.connections = Objects.requireNonNull(connections, "connections");
    }

    /**
     * Explicit vetted MySQL factory. Rejects competing timeout or multi-query URL parameters
     * so per-operation deadline bounds cannot be silently overridden by URL query strings.
     */
    public static AgencyReportJdbcAudit mysql(DatabaseConfig config) {
        Objects.requireNonNull(config, "config");
        validateUrl(config.url());
        return new AgencyReportJdbcAudit(timeoutMillis -> {
            var props = new Properties();
            props.setProperty("user", config.username());
            props.setProperty("password", config.password());
            props.setProperty("connectTimeout", Integer.toString(timeoutMillis));
            props.setProperty("socketTimeout", Integer.toString(timeoutMillis));
            props.setProperty("autoReconnect", "false");
            props.setProperty("allowMultiQueries", "false");
            return DriverManager.getConnection(config.url(), props);
        });
    }

    static void validateUrl(String url) {
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        String lower = url.toLowerCase(Locale.ROOT);
        if (lower.contains("connecttimeout=") || lower.contains("sockettimeout=")
                || lower.contains("autoreconnect=") || lower.contains("allowmultiqueries=")) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
    }

    static int boundedTimeoutMillis(AgencyReportWork work) {
        if (work == null || work.expired()) {
            return 0;
        }
        long remainingMs = work.remainingNanos() / 1_000_000L;
        if (remainingMs <= 0L) {
            return 0;
        }
        return (int) Math.min(remainingMs, MAX_TIMEOUT_MILLIS);
    }

    static int statementTimeoutSeconds(int timeoutMillis) {
        return Math.min(MAX_STATEMENT_TIMEOUT_SECONDS, Math.max(1, (timeoutMillis + 999) / 1_000));
    }

    @Override
    public void append(AuditEntry entry, AgencyReportWork work) throws SQLException {
        if (entry == null || work == null || work.expired()) {
            throw new AgencyReportAudit.NotWrittenException();
        }
        int timeoutMs = boundedTimeoutMillis(work);
        if (timeoutMs <= 0) {
            throw new AgencyReportAudit.NotWrittenException();
        }
        Connection connection;
        try {
            connection = connections.open(timeoutMs);
        } catch (SQLException beforeWrite) {
            throw new AgencyReportAudit.NotWrittenException();
        }
        try (connection) {
            PreparedStatement statement;
            try {
                connection.setAutoCommit(true);
                statement = connection.prepareStatement(INSERT_SQL, Statement.RETURN_GENERATED_KEYS);
                statement.setQueryTimeout(statementTimeoutSeconds(timeoutMs));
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
            } catch (SQLException beforeWrite) {
                throw new AgencyReportAudit.NotWrittenException();
            }
            try (statement) {
                if (work.expired()) {
                    throw new AgencyReportAudit.NotWrittenException();
                }
                // Any SQLException from executeUpdate() onward is ambiguous -> propagates as plain SQLException (UNKNOWN).
                int updated = statement.executeUpdate();
                if (updated != 1) {
                    throw new SQLException("AUDIT_WRITE_AMBIGUOUS");
                }
            }
        }
    }

    @Override
    public AgencyReportAudit.RequestState find(UUID requestId, AgencyReportWork work) throws SQLException {
        if (requestId == null || work == null || work.expired()) {
            throw new SQLException("AUDIT_LOOKUP_EXPIRED");
        }
        int timeoutMs = boundedTimeoutMillis(work);
        if (timeoutMs <= 0) {
            throw new SQLException("AUDIT_LOOKUP_EXPIRED");
        }
        try (Connection connection = connections.open(timeoutMs)) {
            connection.setReadOnly(true);
            try (PreparedStatement statement = connection.prepareStatement(LOOKUP_SQL)) {
                statement.setQueryTimeout(statementTimeoutSeconds(timeoutMs));
                statement.setFetchSize(16);
                statement.setString(1, AuditAction.AGENCY_REPORT_GENERATE.name());
                statement.setString(2, AgencyReportLimits.REFERENCE);
                statement.setString(3, requestId.toString());
                if (work.expired()) {
                    throw new SQLException("AUDIT_LOOKUP_EXPIRED");
                }
                boolean sawAny = false;
                boolean sawStarted = false;
                boolean sawFailed = false;
                try (ResultSet rows = statement.executeQuery()) {
                    while (rows.next()) {
                        sawAny = true;
                        String raw = rows.getString(1);
                        if (AuditOutcome.SUCCESS.name().equals(raw)) {
                            return AgencyReportAudit.RequestState.SUCCESS;
                        }
                        if (AuditOutcome.FAILED.name().equals(raw)) {
                            sawFailed = true;
                        } else if (AuditOutcome.STARTED.name().equals(raw)) {
                            sawStarted = true;
                        } else {
                            return AgencyReportAudit.RequestState.UNKNOWN;
                        }
                    }
                }
                if (!sawAny) {
                    return AgencyReportAudit.RequestState.ABSENT;
                }
                if (sawFailed) {
                    return AgencyReportAudit.RequestState.FAILED;
                }
                return sawStarted ? AgencyReportAudit.RequestState.STARTED : AgencyReportAudit.RequestState.UNKNOWN;
            }
        }
    }
}
