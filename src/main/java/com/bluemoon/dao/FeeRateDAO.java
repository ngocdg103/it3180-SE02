package com.bluemoon.dao;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.models.Account;
import com.bluemoon.models.FeeRate;
import com.bluemoon.services.AccessDeniedException;
import java.math.BigDecimal;
import java.sql.*;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Parent-first row locking serializes eligibility checks with FeeTypeDAO mutations. */
public final class FeeRateDAO implements FeeRateRepository {
    @FunctionalInterface interface Connections { Connection open() throws SQLException; }
    private static final String SELECT = "SELECT id, ma_loai_thu, don_gia, ngay_ap_dung, ghi_chu FROM fee_rates";
    private final Connections connections;
    private final AuditTrail audit;
    private final Clock clock;

    public FeeRateDAO(DatabaseConnection connections) { this(connections, AuditTrail.NONE, Clock.systemUTC()); }
    /** US-019: insert(rate) writes its audit row inside the same transaction. */
    public FeeRateDAO(DatabaseConnection connections, AuditTrail audit) {
        this(connections, audit, Clock.systemUTC());
    }
    public FeeRateDAO(DatabaseConnection connections, AuditTrail audit, Clock clock) {
        this(Objects.requireNonNull(connections)::getConnection, audit, clock);
    }
    FeeRateDAO(Connections connections) { this(connections, AuditTrail.NONE, Clock.systemUTC()); }
    FeeRateDAO(Connections connections, AuditTrail audit) { this(connections, audit, Clock.systemUTC()); }
    FeeRateDAO(Connections connections, AuditTrail audit, Clock clock) {
        this.connections = Objects.requireNonNull(connections);
        this.audit = Objects.requireNonNull(audit);
        this.clock = Objects.requireNonNull(clock);
    }

    @Override public FeeRate insert(FeeRate rate) throws SQLException {
        return insertInternal(rate, null, () -> true);
    }

    @Override public FeeRate insert(FeeRate rate, Account actor) throws SQLException {
        Objects.requireNonNull(actor, "actor");
        return insertInternal(rate, actor, () -> true);
    }

    @Override public FeeRate insert(FeeRate rate, Account actor, BooleanSupplier commitAdmission) throws SQLException {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(commitAdmission, "commitAdmission");
        return insertInternal(rate, actor, commitAdmission);
    }

    private FeeRate insertInternal(FeeRate rate, Account actor, BooleanSupplier commitAdmission) throws SQLException {
        Objects.requireNonNull(rate, "newRate");
        if (rate.id() != null) { throw new IllegalArgumentException("New rate must have null id"); }
        Long createdBy = actor == null ? null : actor.userId();
        Instant publishedAt = clock.instant();
        try (var c = connections.open()) {
            c.setAutoCommit(false);
            try {
                FeeRate stored = insert(c, rate, createdBy, publishedAt, rate.ghiChu());
                recordAudit(c, actor, com.bluemoon.models.AuditAction.FEE_RATE_CREATE, stored.maLoaiThu(), null,
                        Map.of("ma_loai_thu", stored.maLoaiThu(), "don_gia", stored.donGia(),
                                "ngay_ap_dung", stored.ngayApDung()));
                // Explicit O(1) commit-admission boundary after required writes/audit, before physical commit.
                if (!commitAdmission.getAsBoolean()) {
                    throw new AccessDeniedException("Phiên đăng nhập không còn hiệu lực.");
                }
                c.commit();
                return stored;
            } catch (SQLException | RuntimeException failure) {
                try { c.rollback(); } catch (SQLException rollback) { failure.addSuppressed(rollback); }
                throw failure;
            }
        }
    }

    private void recordAudit(Connection c, Account actor, com.bluemoon.models.AuditAction action,
                             String objectId, Map<String, ?> before, Map<String, ?> after) throws SQLException {
        if (actor != null && audit instanceof ActorAuditTrail bound) {
            bound.recordForActor(c, actor, action, objectId, before, after);
        } else {
            audit.record(c, action, objectId, before, after);
        }
    }

    /** Uses the caller's transaction; does not open, commit or close its connection. */
    static FeeRate insert(Connection c, FeeRate rate, Long createdBy, Instant publishedAt,
                          String announcementReason) throws SQLException {
        Objects.requireNonNull(publishedAt, "publishedAt");
        String feeTypeName;
        String calculationMethod;
        // US-005 update/deactivate acquire this same PK row lock first.
        try (var s = c.prepareStatement(
                "SELECT loai_thu, trang_thai, ten_loai_thu, phuong_thuc_tinh "
                + "FROM fee_types WHERE ma_loai_thu = ? FOR UPDATE")) {
            s.setString(1, rate.maLoaiThu());
            try (var rows = s.executeQuery()) {
                if (!rows.next()) { throw new SQLException("Fee type not found", "02000"); }
                if (!"BAT_BUOC".equals(rows.getString("loai_thu"))
                        || !"DANG_AP_DUNG".equals(rows.getString("trang_thai"))) {
                    throw new SQLException("Fee type is not eligible for a unit price", "45000");
                }
                feeTypeName = rows.getString("ten_loai_thu");
                calculationMethod = rows.getString("phuong_thuc_tinh");
            }
        }
        // Resolve chronological predecessor rate under the same parent fee_types lock.
        BigDecimal oldRate = null;
        try (var s = c.prepareStatement(
                "SELECT don_gia FROM fee_rates WHERE ma_loai_thu = ? AND ngay_ap_dung < ? "
                + "ORDER BY ngay_ap_dung DESC, id DESC LIMIT 1")) {
            s.setString(1, rate.maLoaiThu());
            s.setDate(2, java.sql.Date.valueOf(rate.ngayApDung()));
            try (var rows = s.executeQuery()) {
                if (rows.next()) {
                    oldRate = rows.getBigDecimal("don_gia");
                }
            }
        }
        FeeRate stored;
        try (var s = c.prepareStatement("INSERT INTO fee_rates (ma_loai_thu, don_gia, ngay_ap_dung, ghi_chu) VALUES (?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS)) {
            s.setString(1, rate.maLoaiThu());
            s.setBigDecimal(2, rate.donGia());
            s.setDate(3, java.sql.Date.valueOf(rate.ngayApDung()));
            if (rate.ghiChu() == null) { s.setNull(4, Types.VARCHAR); }
            else { s.setString(4, rate.ghiChu()); }
            if (s.executeUpdate() != 1) { throw new SQLException("Expected one inserted rate"); }
            try (var keys = s.getGeneratedKeys()) {
                if (!keys.next()) { throw new SQLException("Missing generated rate id"); }
                long id = keys.getLong(1);
                if (keys.wasNull() || id <= 0) { throw new SQLException("Invalid generated rate id"); }
                stored = new FeeRate(id, rate.maLoaiThu(), rate.donGia(), rate.ngayApDung(), rate.ghiChu());
            }
        }
        // CR-024 / US-024: atomically persist immutable building-wide announcement on the same connection.
        // Actor and timestamp are immutable values captured at the service/DAO boundary (no SessionContext read).
        FeeRateAnnouncementDAO.insertForRate(
                c,
                stored.id(),
                stored.maLoaiThu(),
                feeTypeName,
                calculationMethod,
                oldRate,
                stored.donGia(),
                stored.ngayApDung(),
                announcementReason,
                createdBy,
                publishedAt
        );
        return stored;
    }

    @Override public List<FeeRate> findHistory(String code) throws SQLException {
        FeeRate.requireCode(code);
        try (var c = connections.open(); var s = c.prepareStatement(SELECT + " WHERE ma_loai_thu = ? ORDER BY ngay_ap_dung DESC, id DESC")) {
            s.setString(1, code);
            try (var rows = s.executeQuery()) {
                var history = new ArrayList<FeeRate>();
                while (rows.next()) { history.add(map(rows)); }
                return List.copyOf(history);
            }
        }
    }

    @Override public Optional<FeeRate> findEffectiveRate(String code, LocalDate date) throws SQLException {
        FeeRate.requireCode(code); FeeRate.requireDate(date);
        try (var c = connections.open(); var s = c.prepareStatement(SELECT + " WHERE ma_loai_thu = ? AND ngay_ap_dung <= ? ORDER BY ngay_ap_dung DESC LIMIT 1")) {
            s.setString(1, code);
            s.setDate(2, java.sql.Date.valueOf(date));
            try (var rows = s.executeQuery()) { return rows.next() ? Optional.of(map(rows)) : Optional.empty(); }
        }
    }

    private static FeeRate map(ResultSet rows) throws SQLException {
        try {
            long id = rows.getLong("id");
            if (rows.wasNull()) { throw new SQLException("Null stored rate id"); }
            return new FeeRate(id, rows.getString("ma_loai_thu"), rows.getBigDecimal("don_gia"),
                    rows.getDate("ngay_ap_dung").toLocalDate(), rows.getString("ghi_chu"));
        } catch (IllegalArgumentException | NullPointerException invalid) {
            throw new SQLException("Invalid stored fee rate", invalid);
        }
    }
}
