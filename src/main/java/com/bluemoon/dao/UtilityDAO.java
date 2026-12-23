package com.bluemoon.dao;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.models.UtilityFilter;
import com.bluemoon.models.UtilityFullConfirmation;
import com.bluemoon.models.UtilityObligationView;
import com.bluemoon.models.UtilityPage;
import com.bluemoon.models.UtilityProvider;
import com.bluemoon.models.UtilityStatus;
import com.bluemoon.services.AccessDeniedException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * US-023 JDBC implementation of {@link UtilityRepository} and {@link UtilityTx}.
 * Enforces REPEATABLE_READ snapshots, 5s statement timeout, O(1) pre-commit admission outside session locks,
 * rollbackOnly on typed failures, and immutable receipt reconstruction.
 */
public final class UtilityDAO implements UtilityRepository {
    private static final int DUPLICATE_KEY = 1062;
    private static final int TIMEOUT_SECONDS = 5;

    /**
     * Rev 5 outcome boundary: thrown when commit outcome is ambiguous or rollback fails,
     * so Service maps to {@code UNKNOWN} rather than claiming definitive non-commit.
     */
    public static final class UncertainCommitException extends SQLException {
        public UncertainCommitException(String reason, Throwable cause) {
            super(reason, cause);
        }
    }
    private static final String SELECT_VIEW =
            "SELECT o.obligation_id, o.provider_code, o.external_invoice_key, o.ma_ho, o.entry_apartment_code, "
            + "o.period, o.amount, o.status, o.version, o.created_by, o.created_at, "
            + "c.confirmation_id, c.confirmed_amount, c.confirmed_by, c.confirmed_at "
            + "FROM utility_obligations o "
            + "LEFT JOIN utility_full_confirmations c ON c.obligation_id = o.obligation_id";

    private static final String SELECT_OBLIGATION =
            "SELECT obligation_id, provider_code, external_invoice_key, ma_ho, entry_apartment_code, "
            + "period, amount, status, version, created_by, created_at FROM utility_obligations";
    private static final String SELECT_CONFIRMATION_SHARE =
            "SELECT confirmation_id, obligation_id, confirmed_amount, confirmed_by, confirmed_at "
            + "FROM utility_full_confirmations WHERE obligation_id = ? FOR SHARE";

    @FunctionalInterface
    public interface Connections {
        Connection open() throws SQLException;
    }

    private final Connections connections;
    private final UtilityTxHooks hooks;

    public UtilityDAO(DatabaseConnection connections) {
        this(Objects.requireNonNull(connections, "connections")::getConnection, UtilityTxHooks.NOOP);
    }

    public UtilityDAO(Connections connections) {
        this(connections, UtilityTxHooks.NOOP);
    }

    public UtilityDAO(Connections connections, UtilityTxHooks hooks) {
        this.connections = Objects.requireNonNull(connections, "connections");
        this.hooks = Objects.requireNonNull(hooks, "hooks");
    }

    @Override
    public <T> T inTransaction(UtilityTxWork<T> work, BooleanSupplier admitCommit) throws SQLException {
        Objects.requireNonNull(work, "work");
        Objects.requireNonNull(admitCommit, "admitCommit");
        try (Connection conn = connections.open()) {
            conn.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            conn.setAutoCommit(false);
            var tx = new Tx(conn, hooks);
            try {
                T result = work.execute(tx);
                if (tx.rollbackOnly) {
                    rollbackOrUncertain(conn, "US023_ROLLBACK_ONLY_FAILED", null);
                    return result;
                }
                hooks.beforeAdmitCommit();
                if (!admitCommit.getAsBoolean()) {
                    rollbackOrUncertain(conn, "US023_ADMIT_DENIED_ROLLBACK_FAILED", null);
                    throw new AccessDeniedException("Phiên làm việc đã hết hiệu lực trước khi xác nhận giao dịch.");
                }
                hooks.afterAdmitCommitBeforeCommit();
                try {
                    conn.commit();
                } catch (SQLException commitFailure) {
                    throw new UncertainCommitException("US023_AMBIGUOUS_COMMIT", commitFailure);
                }
                return result;
            } catch (UncertainCommitException | AccessDeniedException propagated) {
                throw propagated;
            } catch (SQLException | RuntimeException failure) {
                rollbackOrUncertain(conn, "US023_FAILURE_ROLLBACK_FAILED", failure);
                throw failure;
            }
        }
    }

    private static void rollbackOrUncertain(Connection conn, String code, Throwable primary) throws UncertainCommitException {
        try {
            conn.rollback();
        } catch (SQLException rbFailure) {
            if (primary != null) { rbFailure.addSuppressed(primary); }
            throw new UncertainCommitException(code, rbFailure);
        }
    }

    @Override
    public UtilityPage<UtilityObligationView> search(UtilityFilter filter) throws SQLException {
        Objects.requireNonNull(filter, "filter");
        var where = new StringBuilder(" WHERE 1 = 1");
        var args = new ArrayList<Object>();
        if (filter.provider() != null) { where.append(" AND o.provider_code = ?"); args.add(filter.provider().name()); }
        if (filter.period() != null) { where.append(" AND o.period = ?"); args.add(filter.period()); }
        if (filter.maHo() != null) { where.append(" AND o.ma_ho = ?"); args.add(filter.maHo().trim()); }
        if (filter.status() != null) { where.append(" AND o.status = ?"); args.add(filter.status().name()); }

        try (Connection conn = connections.open()) {
            conn.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            conn.setReadOnly(true);
            conn.setAutoCommit(false);
            try {
                long totalCount;
                try (PreparedStatement countStmt = conn.prepareStatement("SELECT COUNT(*) FROM utility_obligations o" + where)) {
                    countStmt.setQueryTimeout(TIMEOUT_SECONDS);
                    bind(countStmt, args);
                    try (ResultSet rs = countStmt.executeQuery()) {
                        rs.next();
                        totalCount = rs.getLong(1);
                    }
                }
                long offset = (long) filter.page() * filter.pageSize();
                if (totalCount == 0 || offset >= totalCount) {
                    conn.rollback();
                    return new UtilityPage<>(List.of(), filter.page(), filter.pageSize(), totalCount, false);
                }
                var items = new ArrayList<UtilityObligationView>();
                String sql = SELECT_VIEW + where
                        + " ORDER BY o.period DESC, o.provider_code ASC, o.external_invoice_key ASC, o.obligation_id ASC"
                        + " LIMIT ? OFFSET ?";
                try (PreparedStatement listStmt = conn.prepareStatement(sql)) {
                    listStmt.setQueryTimeout(TIMEOUT_SECONDS);
                    bind(listStmt, args);
                    listStmt.setInt(args.size() + 1, filter.pageSize());
                    listStmt.setLong(args.size() + 2, offset);
                    try (ResultSet rs = listStmt.executeQuery()) {
                        while (rs.next()) { items.add(mapView(rs)); }
                    }
                }
                conn.rollback();
                boolean hasNext = offset + items.size() < totalCount;
                return new UtilityPage<>(items, filter.page(), filter.pageSize(), totalCount, hasNext);
            } catch (SQLException | RuntimeException failure) {
                try { conn.rollback(); } catch (SQLException rb) { failure.addSuppressed(rb); }
                throw failure;
            }
        }
    }

    @Override
    public Optional<UtilityObligationView> findById(long obligationId) throws SQLException {
        if (obligationId <= 0) { return Optional.empty(); }
        try (Connection conn = connections.open()) {
            conn.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            conn.setReadOnly(true);
            conn.setAutoCommit(false);
            try (PreparedStatement s = conn.prepareStatement(SELECT_VIEW + " WHERE o.obligation_id = ?")) {
                s.setQueryTimeout(TIMEOUT_SECONDS);
                s.setLong(1, obligationId);
                try (ResultSet rs = s.executeQuery()) {
                    Optional<UtilityObligationView> out = rs.next() ? Optional.of(mapView(rs)) : Optional.empty();
                    conn.rollback();
                    return out;
                }
            }
        }
    }

    private static final class Tx implements UtilityTx {
        private final Connection c;
        private final UtilityTxHooks hooks;
        private boolean rollbackOnly;

        Tx(Connection c, UtilityTxHooks hooks) { this.c = c; this.hooks = hooks; }

        @Override
        public Optional<UtilityMutationReceipt> claimOrLoadRequest(
                UUID requestId, String actionKind, long actorUserId, int payloadVersion, String payloadSha256)
                throws SQLException {
            try (PreparedStatement ins = c.prepareStatement(
                    "INSERT INTO utility_mutation_requests (request_id, action_kind, actor_user_id, "
                    + "payload_version, payload_sha256, state, created_at) VALUES (?, ?, ?, ?, ?, 'PENDING', ?)")) {
                ins.setQueryTimeout(TIMEOUT_SECONDS);
                ins.setString(1, requestId.toString());
                ins.setString(2, actionKind);
                ins.setLong(3, actorUserId);
                ins.setInt(4, payloadVersion);
                ins.setString(5, payloadSha256);
                ins.setObject(6, utc(Instant.now()));
                ins.executeUpdate();
                hooks.afterPendingClaim();
                return Optional.empty();
            } catch (SQLException ex) {
                if (ex.getErrorCode() != DUPLICATE_KEY) { throw ex; }
            }
            try (PreparedStatement sel = c.prepareStatement(
                    "SELECT request_id, action_kind, actor_user_id, payload_version, payload_sha256, state, "
                    + "obligation_id, confirmation_id, result_status, result_version "
                    + "FROM utility_mutation_requests WHERE request_id = ? FOR UPDATE")) {
                sel.setQueryTimeout(TIMEOUT_SECONDS);
                sel.setString(1, requestId.toString());
                try (ResultSet rs = sel.executeQuery()) {
                    if (!rs.next()) { throw new SQLException("US023_REQUEST_ROW_VANISHED"); }
                    Long oblId = rs.getObject("obligation_id", Long.class);
                    Long confId = rs.getObject("confirmation_id", Long.class);
                    String rStatus = rs.getString("result_status");
                    Long rVer = rs.getObject("result_version", Long.class);
                    return Optional.of(new UtilityMutationReceipt(
                            UUID.fromString(rs.getString("request_id")),
                            rs.getString("action_kind"),
                            rs.getLong("actor_user_id"),
                            rs.getInt("payload_version"),
                            rs.getString("payload_sha256"),
                            rs.getString("state"),
                            oblId, confId,
                            rStatus == null ? null : UtilityStatus.valueOf(rStatus),
                            rVer));
                }
            }
        }

        @Override
        public void completeRequest(UUID requestId, long obligationId, Long confirmationId,
                                    UtilityStatus resultStatus, long resultVersion) throws SQLException {
            try (PreparedStatement upd = c.prepareStatement(
                    "UPDATE utility_mutation_requests SET state = 'COMPLETED', obligation_id = ?, "
                    + "confirmation_id = ?, result_status = ?, result_version = ?, completed_at = ? "
                    + "WHERE request_id = ?")) {
                upd.setQueryTimeout(TIMEOUT_SECONDS);
                upd.setLong(1, obligationId);
                if (confirmationId == null) { upd.setNull(2, java.sql.Types.BIGINT); } else { upd.setLong(2, confirmationId); }
                upd.setString(3, resultStatus.name());
                upd.setLong(4, resultVersion);
                upd.setObject(5, utc(Instant.now()));
                upd.setString(6, requestId.toString());
                if (upd.executeUpdate() != 1) { throw new SQLException("US023_COMPLETE_REQUEST_FAILED"); }
            }
        }

        @Override
        public Optional<String> lockHouseholdApartmentSnapshot(String maHo) throws SQLException {
            try (PreparedStatement s = c.prepareStatement("SELECT so_can_ho FROM households WHERE ma_ho = ? FOR UPDATE")) {
                s.setQueryTimeout(TIMEOUT_SECONDS);
                s.setString(1, maHo);
                try (ResultSet rs = s.executeQuery()) {
                    return rs.next() ? Optional.of(rs.getString("so_can_ho")) : Optional.empty();
                }
            }
        }

        @Override
        public Optional<UtilityObligationView> findByBusinessKeyForUpdate(UtilityProvider provider, String externalInvoiceKey)
                throws SQLException {
            // QA-US023-BLK-01: lock ONLY utility_obligations (FOR UPDATE), then current-read confirmation (FOR SHARE, SELECT-only).
            try (PreparedStatement s = c.prepareStatement(
                    SELECT_OBLIGATION + " WHERE provider_code = ? AND external_invoice_key = ? FOR UPDATE")) {
                s.setQueryTimeout(TIMEOUT_SECONDS);
                s.setString(1, provider.name());
                s.setString(2, externalInvoiceKey);
                try (ResultSet rs = s.executeQuery()) {
                    if (!rs.next()) { return Optional.empty(); }
                    return Optional.of(mapObligationWithConfirmationShare(c, rs));
                }
            }
        }

        @Override
        public Optional<UtilityObligationView> findByIdForUpdate(long obligationId) throws SQLException {
            try (PreparedStatement s = c.prepareStatement(SELECT_OBLIGATION + " WHERE obligation_id = ? FOR UPDATE")) {
                s.setQueryTimeout(TIMEOUT_SECONDS);
                s.setLong(1, obligationId);
                try (ResultSet rs = s.executeQuery()) {
                    if (!rs.next()) { return Optional.empty(); }
                    return Optional.of(mapObligationWithConfirmationShare(c, rs));
                }
            }
        }

        private static UtilityObligationView mapObligationWithConfirmationShare(Connection c, ResultSet rs)
                throws SQLException {
            long oblId = rs.getLong("obligation_id");
            Optional<UtilityFullConfirmation> conf = Optional.empty();
            try (PreparedStatement cs = c.prepareStatement(SELECT_CONFIRMATION_SHARE)) {
                cs.setQueryTimeout(TIMEOUT_SECONDS);
                cs.setLong(1, oblId);
                try (ResultSet crs = cs.executeQuery()) {
                    if (crs.next()) {
                        conf = Optional.of(new UtilityFullConfirmation(
                                crs.getLong("confirmation_id"),
                                crs.getLong("obligation_id"),
                                crs.getBigDecimal("confirmed_amount"),
                                crs.getLong("confirmed_by"),
                                crs.getObject("confirmed_at", LocalDateTime.class).toInstant(ZoneOffset.UTC)));
                    }
                }
            }
            return new UtilityObligationView(
                    oblId,
                    UtilityProvider.valueOf(rs.getString("provider_code")),
                    rs.getString("external_invoice_key"),
                    rs.getString("ma_ho"),
                    rs.getString("entry_apartment_code"),
                    rs.getString("period"),
                    rs.getBigDecimal("amount"),
                    UtilityStatus.valueOf(rs.getString("status")),
                    rs.getLong("version"),
                    rs.getLong("created_by"),
                    rs.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                    conf);
        }

        @Override
        public UtilityObligationView insertObligation(
                UtilityProvider provider, String externalInvoiceKey, String maHo, String entryApartmentCode,
                String period, BigDecimal amount, long createdBy, Instant createdAt) throws SQLException {
            try (PreparedStatement ins = c.prepareStatement(
                    "INSERT INTO utility_obligations (provider_code, external_invoice_key, ma_ho, "
                    + "entry_apartment_code, period, amount, status, version, created_by, created_at) "
                    + "VALUES (?, ?, ?, ?, ?, ?, 'UNPAID', 0, ?, ?)", Statement.RETURN_GENERATED_KEYS)) {
                ins.setQueryTimeout(TIMEOUT_SECONDS);
                ins.setString(1, provider.name());
                ins.setString(2, externalInvoiceKey);
                ins.setString(3, maHo);
                ins.setString(4, entryApartmentCode);
                ins.setString(5, period);
                ins.setBigDecimal(6, amount);
                ins.setLong(7, createdBy);
                ins.setObject(8, utc(createdAt));
                ins.executeUpdate();
                try (ResultSet keys = ins.getGeneratedKeys()) {
                    if (!keys.next()) { throw new SQLException("US023_NO_GENERATED_OBLIGATION_ID"); }
                    long id = keys.getLong(1);
                    return new UtilityObligationView(id, provider, externalInvoiceKey, maHo, entryApartmentCode,
                            period, amount, UtilityStatus.UNPAID, 0L, createdBy, createdAt, Optional.empty());
                }
            }
        }

        @Override
        public UtilityObligationView insertFullConfirmation(
                long obligationId, long expectedVersion, BigDecimal confirmedAmount, long confirmedBy, Instant confirmedAt)
                throws SQLException {
            long confirmationId;
            try (PreparedStatement ins = c.prepareStatement(
                    "INSERT INTO utility_full_confirmations (obligation_id, confirmed_amount, confirmed_by, confirmed_at) "
                    + "VALUES (?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS)) {
                ins.setQueryTimeout(TIMEOUT_SECONDS);
                ins.setLong(1, obligationId);
                ins.setBigDecimal(2, confirmedAmount);
                ins.setLong(3, confirmedBy);
                ins.setObject(4, utc(confirmedAt));
                ins.executeUpdate();
                try (ResultSet keys = ins.getGeneratedKeys()) {
                    if (!keys.next()) { throw new SQLException("US023_NO_GENERATED_CONFIRMATION_ID"); }
                    confirmationId = keys.getLong(1);
                }
            }
            try (PreparedStatement upd = c.prepareStatement(
                    "UPDATE utility_obligations SET status = 'PAID', version = version + 1 "
                    + "WHERE obligation_id = ? AND status = 'UNPAID' AND version = ?")) {
                upd.setQueryTimeout(TIMEOUT_SECONDS);
                upd.setLong(1, obligationId);
                upd.setLong(2, expectedVersion);
                if (upd.executeUpdate() != 1) { throw new SQLException("US023_STALE_OR_ALREADY_PAID"); }
            }
            return findByIdForUpdate(obligationId)
                    .orElseThrow(() -> new SQLException("US023_OBLIGATION_MISSING_AFTER_CONFIRM:" + confirmationId));
        }

        @Override
        public UtilityObligationView loadImmutableResult(UtilityMutationReceipt receipt) throws SQLException {
            if (receipt.obligationId() == null || receipt.resultStatus() == null || receipt.resultVersion() == null) {
                throw new SQLException("US023_INCOMPLETE_RECEIPT");
            }
            UtilityObligationView current = findByIdForUpdate(receipt.obligationId())
                    .orElseThrow(() -> new SQLException("US023_RECEIPT_OBLIGATION_MISSING"));
            Optional<UtilityFullConfirmation> conf = Optional.empty();
            if (receipt.confirmationId() != null) {
                if (current.fullConfirmation().isEmpty()
                        || current.fullConfirmation().get().confirmationId() != receipt.confirmationId()) {
                    throw new SQLException("US023_RECEIPT_CONFIRMATION_MISMATCH");
                }
                conf = current.fullConfirmation();
            }
            return new UtilityObligationView(
                    current.obligationId(), current.provider(), current.externalInvoiceNumber(),
                    current.maHo(), current.entryApartmentCode(), current.period(), current.amount(),
                    receipt.resultStatus(), receipt.resultVersion(), current.createdBy(), current.createdAt(), conf);
        }

        @Override public Connection connection() { return c; }
        @Override public void rollbackOnly() { rollbackOnly = true; }
    }

    private static UtilityObligationView mapView(ResultSet rs) throws SQLException {
        Long confId = rs.getObject("confirmation_id", Long.class);
        Optional<UtilityFullConfirmation> conf = confId == null ? Optional.empty() : Optional.of(
                new UtilityFullConfirmation(confId, rs.getLong("obligation_id"),
                        rs.getBigDecimal("confirmed_amount"), rs.getLong("confirmed_by"),
                        rs.getObject("confirmed_at", LocalDateTime.class).toInstant(ZoneOffset.UTC)));
        return new UtilityObligationView(
                rs.getLong("obligation_id"),
                UtilityProvider.valueOf(rs.getString("provider_code")),
                rs.getString("external_invoice_key"),
                rs.getString("ma_ho"),
                rs.getString("entry_apartment_code"),
                rs.getString("period"),
                rs.getBigDecimal("amount"),
                UtilityStatus.valueOf(rs.getString("status")),
                rs.getLong("version"),
                rs.getLong("created_by"),
                rs.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                conf);
    }

    private static void bind(PreparedStatement s, List<Object> args) throws SQLException {
        for (int i = 0; i < args.size(); i++) { s.setObject(i + 1, args.get(i)); }
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
